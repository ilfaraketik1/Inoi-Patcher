import { useEffect, useRef, useState } from "react";
import type { DragEvent, FormEvent } from "react";
import {
  Check,
  ChevronDown,
  ChevronRight,
  Copy,
  Download,
  ExternalLink,
  FolderOpen,
  RefreshCw,
  Upload,
} from "lucide-react";
import type { ImageHeaderInfo, PatchResult, ProfileSummary } from "../types.ts";
import { formatBytes, inspectImageHeader } from "../lib/format.ts";

interface DriverTabProps {
  profile: ProfileSummary;
  compressors: string[];
  onProfileUpdated: (updated: ProfileSummary) => void;
}

export function DriverTab({ profile, compressors, onProfileUpdated }: DriverTabProps) {
  const [inputFile, setInputFile] = useState<File | null>(null);
  const [headerInfo, setHeaderInfo] = useState<ImageHeaderInfo | null>(null);
  const [outputName, setOutputName] = useState(`vendor_a75_${profile.id}.img`);
  const [dragging, setDragging] = useState(false);

  const [advancedOpen, setAdvancedOpen] = useState(false);
  const [detailsOpen, setDetailsOpen] = useState(false);
  const [compression, setCompression] = useState("lz4hc");
  const [level, setLevel] = useState(9);
  const [utcTimestamp, setUtcTimestamp] = useState("");
  const [hwuiUseVulkan, setHwuiUseVulkan] = useState<"" | "true" | "false">("");
  const [outputFs, setOutputFs] = useState<"auto" | "erofs" | "ext4">("auto");
  const [ext4SizeMode, setExt4SizeMode] = useState<"tight" | "normal" | "roomy">("tight");
  const [outputSparse, setOutputSparse] = useState<"auto" | "true" | "false">("auto");

  const [syncing, setSyncing] = useState(false);
  const [busy, setBusy] = useState(false);
  const [progressStep, setProgressStep] = useState(0);
  const [progressTotal, setProgressTotal] = useState(6);
  const [logs, setLogs] = useState<string[]>([]);
  const [result, setResult] = useState<PatchResult | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [copiedId, setCopiedId] = useState<string | null>(null);

  const fileInputRef = useRef<HTMLInputElement>(null);
  const logEndRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    setOutputName(`vendor_a75_${profile.id}.img`);
    setResult(null);
    setErrorMsg(null);
    setProgressStep(0);
    setLogs([]);
  }, [profile.id]);

  useEffect(() => {
    logEndRef.current?.scrollIntoView({ behavior: "auto" });
  }, [logs]);

  const handleFilePicked = async (file: File | null) => {
    if (!file) return;
    setInputFile(file);
    setOutputFs("auto");
    setResult(null);
    setErrorMsg(null);
    try {
      const info = await inspectImageHeader(file);
      setHeaderInfo(info);
    } catch {
      setHeaderInfo(null);
    }
  };

  const detectedRawFs =
    headerInfo && !headerInfo.isSparse && (headerInfo.fs === "erofs" || headerInfo.fs === "ext4")
      ? headerInfo.fs
      : null;
  const effectiveFs: "erofs" | "ext4" | null =
    outputFs === "erofs" ? "erofs" : outputFs === "ext4" ? "ext4" : detectedRawFs;

  const handleDrop = (e: DragEvent<HTMLDivElement>) => {
    e.preventDefault();
    setDragging(false);
    if (busy) return;
    const file = e.dataTransfer.files?.[0];
    if (file) void handleFilePicked(file);
  };

  const handleSyncPayload = async () => {
    if (syncing || busy) return;
    setSyncing(true);
    setErrorMsg(null);
    setLogs([`Syncing latest ${profile.id} release from ${profile.repo}...`]);
    try {
      const response = await fetch(`/api/payload/sync/${profile.id}`, { method: "POST" });
      if (!response.ok || !response.body) throw new Error(`HTTP ${response.status}`);
      const reader = response.body.getReader();
      const decoder = new TextDecoder();
      let buf = "";
      while (true) {
        const { value, done } = await reader.read();
        if (done) break;
        buf += decoder.decode(value, { stream: true });
        const lines = buf.split("\n");
        buf = lines.pop() ?? "";
        for (const raw of lines) {
          if (!raw.trim()) continue;
          const ev = JSON.parse(raw) as
            | { type: "log"; line: string }
            | { type: "done"; summary: ProfileSummary }
            | { type: "error"; error: string };
          if (ev.type === "log") setLogs((p) => [...p, ev.line]);
          else if (ev.type === "done") onProfileUpdated(ev.summary);
          else if (ev.type === "error") setErrorMsg(ev.error);
        }
      }
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : "Failed to sync payload");
    } finally {
      setSyncing(false);
    }
  };

  const handlePatch = async (e: FormEvent) => {
    e.preventDefault();
    if (busy || !inputFile) return;
    setBusy(true);
    setProgressStep(0);
    setProgressTotal(6);
    setResult(null);
    setErrorMsg(null);
    setLogs([`Uploading ${inputFile.name} (${formatBytes(inputFile.size)})...`]);

    const fd = new FormData();
    fd.append("profile", profile.id);
    fd.append("image", inputFile);
    fd.append("outputName", outputName.trim() || `vendor_a75_${profile.id}.img`);
    fd.append("compression", compression);
    fd.append("level", String(level));
    fd.append("outputFs", outputFs);
    fd.append("ext4SizeMode", ext4SizeMode);
    if (outputSparse !== "auto") fd.append("outputSparse", outputSparse);
    if (utcTimestamp.trim()) fd.append("timestamp", utcTimestamp.trim());
    if (profile.id === "mesa" && hwuiUseVulkan) {
      fd.append("hwuiUseVulkan", hwuiUseVulkan);
    }

    try {
      const response = await fetch("/api/patch", { method: "POST", body: fd });
      if (!response.ok || !response.body) throw new Error(`HTTP ${response.status}`);
      const reader = response.body.getReader();
      const decoder = new TextDecoder();
      let buf = "";
      while (true) {
        const { value, done } = await reader.read();
        if (done) break;
        buf += decoder.decode(value, { stream: true });
        const lines = buf.split("\n");
        buf = lines.pop() ?? "";
        for (const raw of lines) {
          if (!raw.trim()) continue;
          const ev = JSON.parse(raw) as
            | { type: "log"; line: string }
            | { type: "progress"; step: number; total: number }
            | { type: "done"; result: PatchResult }
            | { type: "error"; error: string };
          if (ev.type === "log") setLogs((p) => [...p, ev.line]);
          else if (ev.type === "progress") {
            setProgressStep(ev.step);
            setProgressTotal(ev.total);
          } else if (ev.type === "done") {
            setResult(ev.result);
            setProgressStep(6);
          } else if (ev.type === "error") {
            setErrorMsg(ev.error);
          }
        }
      }
    } catch (err) {
      const msg = err instanceof Error ? err.message : "Patch failed";
      setErrorMsg(msg);
      setLogs((p) => [...p, `FAILED: ${msg}`]);
    } finally {
      setBusy(false);
    }
  };

  const copyCmd = async (id: string, cmd: string) => {
    try {
      await navigator.clipboard.writeText(cmd);
      setCopiedId(id);
      setTimeout(() => setCopiedId((prev) => (prev === id ? null : prev)), 1500);
    } catch {
      // ignore clipboard errors
    }
  };

  const progressPct = progressTotal > 0 ? Math.round((progressStep / progressTotal) * 100) : 0;
  const flashVendor = `fastboot flash vendor ${result?.outputName ?? `vendor_a75_${profile.id}.img`}`;

  return (
    <form onSubmit={handlePatch} className="flex flex-col gap-3.5 flex-1">
      {/* Payload source card */}
      <section className="rounded-xl border border-[var(--border)] bg-[var(--panel)] p-4 flex flex-col gap-2">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h2 className="text-sm font-semibold">{profile.title}</h2>
            <a
              href={profile.repoUrl}
              target="_blank"
              rel="noreferrer"
              className="inline-flex items-center gap-1 text-xs font-mono text-[var(--muted)] hover:text-[var(--fg)]"
            >
              <span>{profile.repo}</span>
              <span>({profile.releaseTag})</span>
              <ExternalLink className="w-3 h-3" />
            </a>
          </div>
          <button
            type="button"
            disabled={syncing || busy}
            onClick={() => void handleSyncPayload()}
            className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg text-xs font-semibold border border-[var(--border)] bg-[var(--entry-bg)] hover:bg-[var(--select-bg)] disabled:opacity-50 transition-colors cursor-pointer"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${syncing ? "animate-spin" : ""}`} />
            <span>
              {syncing
                ? "Downloading..."
                : profile.cached
                  ? `Refresh (${profile.cachedFileCount} files)`
                  : "Fetch Payload"}
            </span>
          </button>
        </div>

        <p className="text-xs text-[var(--muted)] leading-relaxed">
          {profile.id === "mesa"
            ? "Downloads mesa-inoi-a75-overlay.zip (Panfrost/PanVK: libEGL_mesa, libgallium_dri, vulkan.panvk) and merges ro.hardware.egl=mesa / ro.hardware.vulkan=panvk into vendor/build.prop."
            : "Downloads inoi-a75-payload-r54p1-packaged.zip (71 Mali r54p1 libraries), merges 12 YUV buckets (egl-yuv-buckets.prop), and appends 4 SELinux rules (file_contexts.add)."}
        </p>

        <button
          type="button"
          onClick={() => setDetailsOpen((p) => !p)}
          className="inline-flex items-center gap-1 text-xs text-[var(--muted)] hover:text-[var(--fg)] w-fit cursor-pointer"
        >
          {detailsOpen ? <ChevronDown className="w-3.5 h-3.5" /> : <ChevronRight className="w-3.5 h-3.5" />}
          <span>
            Inspect {profile.propFile} ({profile.props.length} props)
            {profile.fileContextsAddRaw ? " & file_contexts.add" : ""}
          </span>
        </button>

        {detailsOpen && (
          <div className="mt-1 flex flex-col gap-2">
            <pre className="p-2.5 rounded-lg border border-[var(--border)] bg-[var(--log-bg)] text-[var(--log-fg)] font-mono text-[11px] overflow-x-auto max-h-44">
              {profile.propRaw}
            </pre>
            {profile.fileContextsAddRaw && (
              <pre className="p-2.5 rounded-lg border border-[var(--border)] bg-[var(--log-bg)] text-[var(--log-fg)] font-mono text-[11px] overflow-x-auto max-h-36">
                {profile.fileContextsAddRaw}
              </pre>
            )}
          </div>
        )}
      </section>

      {/* File picker card */}
      <section
        onDragOver={(e) => {
          e.preventDefault();
          if (!busy) setDragging(true);
        }}
        onDragLeave={() => setDragging(false)}
        onDrop={handleDrop}
        className={`rounded-xl border bg-[var(--panel)] p-4 flex flex-col gap-3 transition-colors ${
          dragging ? "border-[var(--accent)]" : "border-[var(--border)]"
        }`}
      >
        <div>
          <label className="block text-xs font-semibold mb-1.5">Input vendor.img</label>
          <div className="flex items-center gap-2">
            <input
              ref={fileInputRef}
              type="file"
              accept=".img,application/octet-stream,*/*"
              className="hidden"
              disabled={busy}
              onChange={(e) => void handleFilePicked(e.target.files?.[0] ?? null)}
            />
            <div
              onClick={() => !busy && fileInputRef.current?.click()}
              className="flex-1 min-w-0 px-3 py-2 rounded-lg border border-[var(--border)] bg-[var(--entry-bg)] text-xs font-mono flex items-center gap-2 cursor-pointer hover:border-[var(--muted)]"
            >
              <Upload className="w-4 h-4 text-[var(--muted)] shrink-0" />
              <span className={`truncate ${inputFile ? "text-[var(--entry-fg)]" : "text-[var(--muted)]"}`}>
                {inputFile ? inputFile.name : "Drop vendor.img here or click Browse"}
              </span>
            </div>
            <button
              type="button"
              disabled={busy}
              onClick={() => fileInputRef.current?.click()}
              className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg text-xs font-semibold border border-[var(--border)] bg-[var(--entry-bg)] hover:bg-[var(--select-bg)] disabled:opacity-50 cursor-pointer shrink-0"
            >
              <FolderOpen className="w-3.5 h-3.5" />
              <span>Browse</span>
            </button>
          </div>
          {inputFile && (
            <div className="mt-1.5 flex flex-wrap gap-x-4 gap-y-1 text-[11px] font-mono text-[var(--muted)]">
              <span>size: {formatBytes(inputFile.size)}</span>
              {headerInfo && (
                <>
                  <span>
                    partisi:{" "}
                    <strong
                      className={
                        headerInfo.isSparse || headerInfo.fs === "unknown"
                          ? "text-[var(--warn-fg)]"
                          : "text-[var(--ok-fg)]"
                      }
                    >
                      {headerInfo.isSparse
                        ? "SPARSE (de-sparse otomatis)"
                        : headerInfo.fs === "erofs" || headerInfo.fs === "ext4"
                          ? headerInfo.fs.toUpperCase()
                          : "TIDAK DIKENAL"}
                    </strong>
                  </span>
                </>
              )}
            </div>
          )}
        </div>

        <div>
          <label htmlFor={`out-${profile.id}`} className="block text-xs font-semibold mb-1.5">
            Output filename
          </label>
          <input
            id={`out-${profile.id}`}
            type="text"
            disabled={busy}
            value={outputName}
            onChange={(e) => setOutputName(e.target.value)}
            className="w-full px-3 py-2 rounded-lg border border-[var(--border)] bg-[var(--entry-bg)] text-[var(--entry-fg)] font-mono text-xs focus:outline-none focus:border-[var(--accent)]"
          />
        </div>

        {profile.id === "mesa" && (
          <div className="pt-1 flex flex-wrap items-center justify-between gap-2">
            <div>
              <span className="block text-xs font-semibold font-mono">ro.hwui.use_vulkan</span>
              <span className="text-[11px] text-[var(--muted)]">
                {hwuiUseVulkan === "true"
                  ? "Aktifkan Vulkan untuk HWUI"
                  : hwuiUseVulkan === "false"
                    ? "Paksa GLES untuk HWUI"
                    : "Biarkan bawaan (tidak ditambahkan ke build.prop)"}
              </span>
            </div>
            <div className="flex gap-1.5">
              {(
                [
                  { value: "", label: "Default" },
                  { value: "true", label: "true" },
                  { value: "false", label: "false" },
                ] as const
              ).map((opt) => (
                <button
                  key={opt.label}
                  type="button"
                  disabled={busy}
                  onClick={() => setHwuiUseVulkan(opt.value)}
                  className={`px-3 py-1 rounded-md text-xs font-mono font-semibold border transition-colors cursor-pointer disabled:opacity-50 ${
                    hwuiUseVulkan === opt.value
                      ? "bg-[var(--accent)] text-[var(--accent-fg)] border-[var(--accent)]"
                      : "bg-[var(--entry-bg)] text-[var(--fg)] border-[var(--border)] hover:bg-[var(--select-bg)]"
                  }`}
                >
                  {opt.label}
                </button>
              ))}
            </div>
          </div>
        )}
      </section>

      {/* Advanced pack options */}
      <div>
        <button
          type="button"
          disabled={busy}
          onClick={() => setAdvancedOpen((p) => !p)}
          className="inline-flex items-center gap-1 text-xs font-medium text-[var(--fg)] hover:text-[var(--muted)] cursor-pointer py-0.5"
        >
          {advancedOpen ? <ChevronDown className="w-3.5 h-3.5" /> : <ChevronRight className="w-3.5 h-3.5" />}
          <span>Advanced pack options</span>
        </button>
        {advancedOpen && (
          <div className="mt-2 rounded-xl border border-[var(--border)] bg-[var(--panel)] p-4 grid grid-cols-1 sm:grid-cols-2 gap-4">
            <div className="sm:col-span-2">
              <label className="block text-xs font-semibold mb-1.5">Output filesystem</label>
              <div className="flex flex-wrap gap-1.5">
                {(
                  [
                    {
                      value: "auto",
                      label: detectedRawFs ? `Auto (${detectedRawFs === "erofs" ? "EROFS" : "ext4"})` : "Auto (ikut input)",
                    },
                    { value: "erofs", label: "EROFS (kompresi)" },
                    { value: "ext4", label: "ext4 (tanpa kompresi)" },
                  ] as const
                ).map((opt) => (
                  <button
                    key={opt.value}
                    type="button"
                    disabled={busy}
                    onClick={() => setOutputFs(opt.value)}
                    className={`px-3 py-1.5 rounded-md text-xs font-semibold border transition-colors cursor-pointer disabled:opacity-50 ${
                      outputFs === opt.value
                        ? "bg-[var(--accent)] text-[var(--accent-fg)] border-[var(--accent)]"
                        : "bg-[var(--entry-bg)] text-[var(--fg)] border-[var(--border)] hover:bg-[var(--select-bg)]"
                    }`}
                  >
                    {opt.label}
                  </button>
                ))}
              </div>
              {outputFs === "erofs" && detectedRawFs === "ext4" && (
                <p className="mt-1 text-[11px] text-[var(--muted)]">
                  Mengonversi ext4 ke EROFS terkompresi. Pastikan kernel &amp; fstab mendukung EROFS di /vendor.
                </p>
              )}
              {outputFs === "ext4" && detectedRawFs === "erofs" && (
                <p className="mt-1 text-[11px] text-[var(--muted)]">
                  Mengonversi EROFS ke ext4. Pastikan kernel &amp; fstab mendukung ext4 di /vendor.
                </p>
              )}
            </div>

            {effectiveFs === "ext4" && (
              <div>
                <label className="block text-xs font-semibold mb-1">ext4 ukuran / headroom</label>
                <select
                  disabled={busy}
                  value={ext4SizeMode}
                  onChange={(e) => setExt4SizeMode(e.target.value as "tight" | "normal" | "roomy")}
                  className="w-full px-3 py-2 rounded-lg border border-[var(--border)] bg-[var(--entry-bg)] text-[var(--entry-fg)] text-xs"
                >
                  <option value="tight">Minimal (e2fsck + tune2fs -m 0 + resize2fs -M)</option>
                  <option value="normal">Normal (+5%, -m 0)</option>
                  <option value="roomy">Lega (+15%)</option>
                </select>
                <p className="mt-1 text-[11px] text-[var(--muted)]">
                  ext4 tidak mendukung kompresi filesystem bawaan; Minimal mengecilkan image ke batas minimum.
                </p>
              </div>
            )}

            {effectiveFs === "erofs" && (
              <>
                <div>
                  <label className="block text-xs font-semibold mb-1">EROFS compression</label>
                  <select
                    disabled={busy}
                    value={compression}
                    onChange={(e) => setCompression(e.target.value)}
                    className="w-full px-3 py-2 rounded-lg border border-[var(--border)] bg-[var(--entry-bg)] text-[var(--entry-fg)] font-mono text-xs"
                  >
                    {compressors.map((c) => (
                      <option key={c} value={c}>
                        {c}
                      </option>
                    ))}
                  </select>
                </div>
                <div>
                  <div className="flex justify-between text-xs mb-1">
                    <span className="font-semibold">Level</span>
                    <span className="font-mono text-[var(--muted)]">{level === 0 ? "0 (default)" : level}</span>
                  </div>
                  <input
                    type="range"
                    min={0}
                    max={9}
                    value={level}
                    onChange={(e) => setLevel(Number(e.target.value))}
                    className="w-full accent-[var(--accent)]"
                  />
                </div>
              </>
            )}

            {effectiveFs === null && (
              <div className="sm:col-span-2 text-[11px] text-[var(--muted)]">
                {headerInfo?.isSparse
                  ? "Image SPARSE akan di-de-sparse terlebih dahulu saat patch; opsi kompresi menyesuaikan format partisi di dalamnya."
                  : "Pilih input vendor.img terlebih dahulu agar opsi kompresi menyesuaikan format partisi (ext4 / EROFS)."}
              </div>
            )}

            <div>
              <label className="block text-xs font-semibold mb-1">Sparse output (img2simg)</label>
              <select
                disabled={busy}
                value={outputSparse}
                onChange={(e) => setOutputSparse(e.target.value as "auto" | "true" | "false")}
                className="w-full px-3 py-2 rounded-lg border border-[var(--border)] bg-[var(--entry-bg)] text-[var(--entry-fg)] text-xs"
              >
                <option value="auto">Ikut input</option>
                <option value="true">Sparse (hapus ruang kosong)</option>
                <option value="false">Raw</option>
              </select>
            </div>
            <div className="sm:col-span-2">
              <label className="block text-xs font-semibold mb-1">Fixed UTC timestamp</label>
              <div className="flex gap-2">
                <input
                  type="text"
                  inputMode="numeric"
                  value={utcTimestamp}
                  onChange={(e) => setUtcTimestamp(e.target.value.replace(/[^\d]/g, ""))}
                  placeholder="Blank = original timestamp"
                  className="flex-1 px-3 py-2 rounded-lg border border-[var(--border)] bg-[var(--entry-bg)] text-[var(--entry-fg)] font-mono text-xs"
                />
                <button
                  type="button"
                  onClick={() => setUtcTimestamp(String(Math.floor(Date.now() / 1000)))}
                  className="px-3 py-2 rounded-lg text-xs border border-[var(--border)] bg-[var(--entry-bg)] hover:bg-[var(--select-bg)] cursor-pointer"
                >
                  Now
                </button>
              </div>
            </div>
          </div>
        )}
      </div>

      {/* Patch button */}
      <button
        type="submit"
        disabled={busy || !inputFile}
        className="w-full py-3 rounded-xl font-semibold text-sm bg-[var(--accent)] text-[var(--accent-fg)] hover:opacity-90 disabled:opacity-40 disabled:cursor-not-allowed cursor-pointer"
      >
        {busy ? "Patching…" : `Patch ${profile.id === "mesa" ? "Mesa" : "R54"}`}
      </button>

      {/* Progress */}
      <div className="w-full h-1.5 rounded-full bg-[var(--trough)] overflow-hidden">
        <div
          className="h-full bg-[var(--accent)] transition-all duration-200"
          style={{ width: `${busy || result ? progressPct : 0}%` }}
        />
      </div>

      {result && (
        <div className="rounded-xl border border-[var(--border)] bg-[var(--panel)] p-4 flex flex-col gap-2.5">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <p className="text-sm font-semibold text-[var(--ok-fg)]">Ready: {result.outputName}</p>
              <p className="text-xs font-mono text-[var(--muted)]">
                {result.inputFormat.toUpperCase()} &rarr; {result.outputFormat.toUpperCase()}
                {result.outputSparse ? " (sparse)" : ""} · {formatBytes(result.outputSize)} ·{" "}
                {result.overlaidCount} files · {result.propsReplaced} replaced, {result.propsAppended} appended
                {result.selinuxRulesAdded > 0 ? ` · ${result.selinuxRulesAdded} SELinux rules` : ""}
              </p>
            </div>
            <a
              href={`/api/download/${encodeURIComponent(result.jobId)}`}
              download={result.outputName}
              className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg text-xs font-semibold bg-[var(--accent)] text-[var(--accent-fg)]"
            >
              <Download className="w-3.5 h-3.5" />
              <span>Download</span>
            </a>
          </div>
          <div className="flex items-center justify-between gap-2 rounded-lg border border-[var(--border)] bg-[var(--log-bg)] px-2.5 py-2 font-mono text-xs">
            <span className="truncate">{flashVendor}</span>
            <button
              type="button"
              onClick={() => void copyCmd("vendor", flashVendor)}
              className="text-[var(--muted)] hover:text-[var(--fg)] cursor-pointer shrink-0"
              aria-label="Copy fastboot command"
            >
              {copiedId === "vendor" ? <Check className="w-3.5 h-3.5 text-[var(--ok-fg)]" /> : <Copy className="w-3.5 h-3.5" />}
            </button>
          </div>
        </div>
      )}

      {errorMsg && (
        <div className="rounded-lg border border-[var(--err-fg)]/40 bg-[var(--err-fg)]/10 text-[var(--err-fg)] px-3.5 py-2 text-xs font-mono">
          {errorMsg}
        </div>
      )}

      <div className="rounded-xl border border-[var(--border)] bg-[var(--log-bg)] p-3.5 flex-1 min-h-[200px] max-h-[340px] overflow-y-auto font-mono text-xs leading-relaxed text-[var(--log-fg)]">
        {logs.length === 0 ? (
          <p className="text-[var(--muted)]">Logs will appear here.</p>
        ) : (
          logs.map((line, i) => (
            <div
              key={i}
              className={
                line.startsWith("FAILED") || line.startsWith("ERROR")
                  ? "text-[var(--err-fg)]"
                  : line.includes("WARNING:")
                    ? "text-[var(--warn-fg)]"
                    : line.startsWith("DONE:")
                      ? "text-[var(--ok-fg)] font-semibold"
                      : ""
              }
            >
              {line}
            </div>
          ))
        )}
        <div ref={logEndRef} />
      </div>
    </form>
  );
}
