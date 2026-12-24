import { useRef, useState } from "react";
import type { DragEvent } from "react";
import { Download, FolderOpen, Upload } from "lucide-react";
import {
  FT8725_KO_NAME,
  analyzeFt8725,
  patchFt8725,
  type Ft8725Context,
  type Ft8725PatchResult,
  type OcMode,
} from "../lib/ft8725.ts";
import { formatBytes } from "../lib/format.ts";

export function OcPanelTab() {
  const [ctx, setCtx] = useState<Ft8725Context | null>(null);
  const [fileName, setFileName] = useState("");
  const [fileSize, setFileSize] = useState(0);
  const [dragging, setDragging] = useState(false);

  const [mode, setMode] = useState<OcMode>("3");
  const [slot0, setSlot0] = useState(30);
  const [slot1, setSlot1] = useState(60);
  const [slot2, setSlot2] = useState(90);
  const [slot3, setSlot3] = useState(120);
  const [slot4, setSlot4] = useState(144);

  const [busy, setBusy] = useState(false);
  const [logs, setLogs] = useState<string[]>([]);
  const [result, setResult] = useState<Ft8725PatchResult | null>(null);
  const fileInputRef = useRef<HTMLInputElement>(null);

  const handleFile = async (file: File | null) => {
    if (!file) return;
    setFileName(file.name);
    setFileSize(file.size);
    setCtx(null);
    setResult(null);
    setLogs([`Membaca ${file.name} (${formatBytes(file.size)})...`]);
    await new Promise((r) => setTimeout(r, 20));
    try {
      const buf = await file.arrayBuffer();
      const analyzed = analyzeFt8725(buf);
      setCtx(analyzed);
      setMode(analyzed.detectedMode);
      setSlot0(analyzed.extra30);
      setSlot1(analyzed.cur[0]);
      setSlot2(analyzed.hz3);
      setSlot3(analyzed.cur[1]);
      setSlot4(analyzed.extra144);
      const activeList =
        analyzed.detectedMode === "5"
          ? [analyzed.extra30, analyzed.cur[0], analyzed.hz3, analyzed.cur[1], analyzed.extra144]
          : analyzed.detectedMode === "3"
            ? [analyzed.cur[0], analyzed.hz3, analyzed.cur[1]]
            : [analyzed.cur[0], analyzed.cur[1]];
      setLogs([
        `Terdeteksi: OFox FT8725 (${FT8725_KO_NAME})`,
        `Mode sekarang: ${activeList.join(" / ")} Hz (${analyzed.detectedMode} slot)`,
      ]);
    } catch (err) {
      setLogs([`FAILED: ${err instanceof Error ? err.message : String(err)}`]);
    }
  };

  const handleDrop = (e: DragEvent<HTMLDivElement>) => {
    e.preventDefault();
    setDragging(false);
    const f = e.dataTransfer.files?.[0];
    if (f) void handleFile(f);
  };

  const handlePatch = async () => {
    if (!ctx || busy) return;
    setBusy(true);
    setResult(null);
    const lines: string[] = [];
    setLogs([]);
    await new Promise((r) => setTimeout(r, 20));
    try {
      const res = patchFt8725(ctx, mode, { slot0, slot1, slot2, slot3, slot4 }, (line) => {
        lines.push(line);
      });
      lines.push(`DONE: Mode baru ${res.orderedHz.join(" / ")} Hz`);
      res.info.forEach((v, i) => {
        lines.push(
          `Slot ${mode === "5" ? i : i + 1}: ${v.hz} Hz | VFP ${v.vfp} | clock mode ${v.clock} kHz${v.vfp > 4095 ? " (VFP >4095, risiko)" : ""}`,
        );
      });
      lines.push(
        `Data rate DSI: ${res.info[0].dr} Mbps (PLL ${Math.round(res.info[0].dr / 2)})${res.factor > 1 ? " → dinaikkan di semua slot" : " (bawaan)"}`,
      );
      setLogs(lines);
      setResult(res);
    } catch (err) {
      lines.push(`FAILED: ${err instanceof Error ? err.message : String(err)}`);
      setLogs(lines);
    } finally {
      setBusy(false);
    }
  };

  const handleDownload = () => {
    if (!result) return;
    const blob = new Blob([result.out as Uint8Array<ArrayBuffer>], {
      type: "application/octet-stream",
    });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = result.filename;
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
  };

  return (
    <div className="flex flex-col gap-3.5 flex-1">
      <section className="rounded-xl border border-[var(--border)] bg-[var(--panel)] p-4 flex flex-col gap-1.5">
        <h2 className="text-sm font-semibold">OC Panel — INOI A75 Elegance (OFox FT8725)</h2>
        <p className="text-xs text-[var(--muted)] leading-relaxed">
          Khusus modul <code className="font-mono text-[var(--fg)]">{FT8725_KO_NAME}</code> (tidak menyertakan Advan X1 / ICNL9922). Semua diproses lokal di browser: Hz harus berurutan naik, berbeda, rentang 30–240 Hz, dan footer AVB dipertahankan.
        </p>
      </section>

      <section
        onDragOver={(e) => {
          e.preventDefault();
          setDragging(true);
        }}
        onDragLeave={() => setDragging(false)}
        onDrop={handleDrop}
        className={`rounded-xl border bg-[var(--panel)] p-4 transition-colors ${
          dragging ? "border-[var(--accent)]" : "border-[var(--border)]"
        }`}
      >
        <label className="block text-xs font-semibold mb-1.5">
          Input vendor_boot / OFox FT8725 (.img)
        </label>
        <div className="flex items-center gap-2">
          <input
            ref={fileInputRef}
            type="file"
            accept=".img,application/octet-stream,*/*"
            className="hidden"
            onChange={(e) => void handleFile(e.target.files?.[0] ?? null)}
          />
          <div
            onClick={() => fileInputRef.current?.click()}
            className="flex-1 min-w-0 px-3 py-2 rounded-lg border border-[var(--border)] bg-[var(--entry-bg)] text-xs font-mono flex items-center gap-2 cursor-pointer hover:border-[var(--muted)]"
          >
            <Upload className="w-4 h-4 text-[var(--muted)] shrink-0" />
            <span className={`truncate ${fileName ? "text-[var(--entry-fg)]" : "text-[var(--muted)]"}`}>
              {fileName ? `${fileName} (${formatBytes(fileSize)})` : "Drop OFox / vendor_boot.img here or click Browse"}
            </span>
          </div>
          <button
            type="button"
            onClick={() => fileInputRef.current?.click()}
            className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg text-xs font-semibold border border-[var(--border)] bg-[var(--entry-bg)] hover:bg-[var(--select-bg)] cursor-pointer shrink-0"
          >
            <FolderOpen className="w-3.5 h-3.5" />
            <span>Browse</span>
          </button>
        </div>
      </section>

      {ctx && (
        <section className="rounded-xl border border-[var(--border)] bg-[var(--panel)] p-4 flex flex-col gap-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span className="text-xs font-semibold">Jumlah slot</span>
            <div className="flex gap-1.5">
              {(
                [
                  { id: "2", label: "2 slot (60/120)" },
                  { id: "3", label: "3 slot (60/90/120)" },
                  { id: "5", label: "5 mode (30–144)" },
                ] as const
              ).map((opt) => (
                <button
                  key={opt.id}
                  type="button"
                  onClick={() => {
                    setMode(opt.id);
                    setResult(null);
                  }}
                  className={`px-2.5 py-1 rounded-md text-xs font-semibold border cursor-pointer ${
                    mode === opt.id
                      ? "bg-[var(--accent)] text-[var(--accent-fg)] border-[var(--accent)]"
                      : "bg-[var(--entry-bg)] text-[var(--fg)] border-[var(--border)]"
                  }`}
                >
                  {opt.label}
                </button>
              ))}
            </div>
          </div>

          <div className="divide-y divide-[var(--border)]">
            {mode === "5" && (
              <SlotRow label="Slot 0 (tambahan, awal 30 Hz)" value={slot0} onChange={setSlot0} />
            )}
            <SlotRow label="Slot 1 (awal 60 Hz)" value={slot1} onChange={setSlot1} />
            {mode !== "2" && (
              <SlotRow label="Slot 2 (awal 90 Hz)" value={slot2} onChange={setSlot2} />
            )}
            <SlotRow
              label={mode === "2" ? "Slot 2 (awal 120 Hz)" : "Slot 3 (awal 120 Hz)"}
              value={slot3}
              onChange={setSlot3}
            />
            {mode === "5" && (
              <SlotRow label="Slot 4 (tambahan, awal 144 Hz)" value={slot4} onChange={setSlot4} />
            )}
          </div>

          <p className="text-[11px] text-[var(--muted)]">
            Di atas ±120 Hz clock dan data rate DSI dinaikkan (overclock). Simpan image asli untuk cadangan.
          </p>
        </section>
      )}

      <button
        type="button"
        disabled={!ctx || busy}
        onClick={() => void handlePatch()}
        className="w-full py-3 rounded-xl font-semibold text-sm bg-[var(--accent)] text-[var(--accent-fg)] hover:opacity-90 disabled:opacity-40 disabled:cursor-not-allowed cursor-pointer"
      >
        {busy ? "Patching…" : "Patch OC Panel"}
      </button>

      {result && (
        <div className="rounded-xl border border-[var(--border)] bg-[var(--panel)] p-4 flex flex-wrap items-center justify-between gap-2">
          <div>
            <p className="text-sm font-semibold text-[var(--ok-fg)]">Ready: {result.filename}</p>
            <p className="text-xs font-mono text-[var(--muted)]">
              {result.orderedHz.join(" / ")} Hz · {formatBytes(result.out.length)} · AVB{" "}
              {result.hasAvbFooter ? "preserved" : "none"}
            </p>
          </div>
          <button
            type="button"
            onClick={handleDownload}
            className="inline-flex items-center gap-1.5 px-4 py-2 rounded-lg text-xs font-semibold bg-[var(--accent)] text-[var(--accent-fg)] cursor-pointer"
          >
            <Download className="w-3.5 h-3.5" />
            <span>Simpan hasil</span>
          </button>
        </div>
      )}

      <div className="rounded-xl border border-[var(--border)] bg-[var(--log-bg)] p-3.5 flex-1 min-h-[180px] max-h-[320px] overflow-y-auto font-mono text-xs leading-relaxed text-[var(--log-fg)]">
        {logs.length === 0 ? (
          <p className="text-[var(--muted)]">Pilih image OFox / vendor_boot INOI A75 untuk mulai.</p>
        ) : (
          logs.map((line, i) => (
            <div
              key={i}
              className={
                line.startsWith("FAILED")
                  ? "text-[var(--err-fg)]"
                  : line.startsWith("DONE:") || line.startsWith("Terdeteksi:")
                    ? "text-[var(--ok-fg)]"
                    : ""
              }
            >
              {line}
            </div>
          ))
        )}
      </div>
    </div>
  );
}

function SlotRow({
  label,
  value,
  onChange,
}: {
  label: string;
  value: number;
  onChange: (v: number) => void;
}) {
  return (
    <label className="py-2 flex items-center justify-between gap-3 text-xs">
      <span>{label}</span>
      <span className="inline-flex items-center gap-1.5">
        <input
          type="number"
          min={30}
          max={240}
          value={value}
          onChange={(e) => onChange(Number(e.target.value))}
          className="w-20 px-2.5 py-1.5 rounded-md border border-[var(--border)] bg-[var(--entry-bg)] text-[var(--entry-fg)] font-mono text-xs text-right"
        />
        <span className="font-mono text-[var(--muted)]">Hz</span>
      </span>
    </label>
  );
}
