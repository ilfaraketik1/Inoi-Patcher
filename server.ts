import express from "express";
import type { Request, Response } from "express";
import multer from "multer";
import fs from "node:fs";
import path from "node:path";
import os from "node:os";
import crypto from "node:crypto";
import { spawn } from "node:child_process";
import { fileURLToPath } from "node:url";

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const REPO_ROOT = __dirname;
const BIN_DIR = path.join(REPO_ROOT, "bin", "Linux", "x86_64");
const PAYLOAD_DIR = path.join(REPO_ROOT, "payload");
const JOBS_ROOT = path.join(os.tmpdir(), "a75patcher_jobs");
const CACHE_ROOT = path.join(os.tmpdir(), "a75patcher_payload_cache");

const SPARSE_MAGIC = Buffer.from([0x3a, 0xff, 0x26, 0xed]);
const EROFS_MAGIC = Buffer.from([0xe2, 0xe1, 0xf5, 0xe0]);
const EROFS_MAGIC_OFFSET = 1024;
const EXT4_MAGIC = Buffer.from([0x53, 0xef]);
const EXT4_MAGIC_OFFSET = 1080;

const EROFS_COMPRESSORS = ["lz4", "lz4hc", "lzma", "deflate", "zstd"] as const;
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const JOB_TTL_MS = 30 * 60 * 1000;

type ProfileId = "mesa" | "r54";

interface ProfileConfig {
  id: ProfileId;
  title: string;
  repo: string;
  repoUrl: string;
  releaseTag: string;
  zipUrl: string;
  zipName: string;
  zipSubdir: string;
  propFile: string;
  fileContextsAdd?: string;
}

const PROFILES: Record<ProfileId, ProfileConfig> = {
  mesa: {
    id: "mesa",
    title: "Mesa (Panfrost / PanVK)",
    repo: "ilfaraketik1/inoi-mesa",
    repoUrl: "https://github.com/ilfaraketik1/inoi-mesa",
    releaseTag: "inoi-a75-latest",
    zipUrl:
      "https://github.com/ilfaraketik1/inoi-mesa/releases/download/inoi-a75-latest/mesa-inoi-a75-overlay.zip",
    zipName: "mesa-inoi-a75-overlay.zip",
    zipSubdir: "system/vendor",
    propFile: "system.prop",
  },
  r54: {
    id: "r54",
    title: "Mali r54p1 (Full Payload)",
    repo: "ilfaraketik1/inoi-r54",
    repoUrl: "https://github.com/ilfaraketik1/inoi-r54",
    releaseTag: "r54p1-inoi-latest",
    zipUrl:
      "https://github.com/ilfaraketik1/inoi-r54/releases/download/r54p1-inoi-latest/inoi-a75-payload-r54p1-packaged.zip",
    zipName: "inoi-a75-payload-r54p1-packaged.zip",
    zipSubdir: "vendor",
    propFile: "egl-yuv-buckets.prop",
    fileContextsAdd: "file_contexts.add",
  },
};

interface JobRecord {
  id: string;
  outputPath: string;
  outputName: string;
  workdir: string;
  createdAt: number;
  size: number;
}

const jobs = new Map<string, JobRecord>();

fs.mkdirSync(JOBS_ROOT, { recursive: true });
fs.mkdirSync(CACHE_ROOT, { recursive: true });

for (const tool of ["extract.erofs", "mkfs.erofs", "simg2img", "img2simg", "mke2fs", "e2fsdroid"]) {
  const full = path.join(BIN_DIR, tool);
  if (fs.existsSync(full)) {
    try {
      fs.chmodSync(full, 0o755);
    } catch {
      // Ignore chmod errors
    }
  }
}

function cleanupOldJobs(): void {
  const now = Date.now();
  for (const [id, job] of jobs.entries()) {
    if (now - job.createdAt > JOB_TTL_MS) {
      fs.rmSync(job.workdir, { recursive: true, force: true });
      jobs.delete(id);
    }
  }
}
setInterval(cleanupOldJobs, 5 * 60 * 1000).unref();

function parseProp(text: string): Array<{ key: string; value: string }> {
  const out: Array<{ key: string; value: string }> = [];
  for (const line of text.split(/\r?\n/)) {
    const s = line.trim();
    if (!s || s.startsWith("#") || !s.includes("=")) continue;
    const eq = s.indexOf("=");
    const key = s.slice(0, eq).trim();
    const value = s.slice(eq + 1).trim();
    if (key) out.push({ key, value });
  }
  return out;
}

function mergeBuildPropText(
  existingText: string,
  propsToSet: Array<{ key: string; value: string }>,
  banner: string,
): { text: string; replaced: number; appended: number } {
  const existing = existingText ? existingText.split(/\r?\n/) : [];
  const lookup = new Map<string, string>();
  for (const p of propsToSet) lookup.set(p.key, p.value);

  const newLines: string[] = [];
  const written = new Set<string>();

  for (const line of existing) {
    const s = line.trim();
    if (!s || s.startsWith("#") || !s.includes("=")) {
      newLines.push(line);
      continue;
    }
    const eq = s.indexOf("=");
    const k = s.slice(0, eq).trim();
    if (lookup.has(k)) {
      newLines.push(`${k}=${lookup.get(k)}`);
      written.add(k);
    } else {
      newLines.push(line);
    }
  }

  const appendedLines: string[] = [];
  const appendedSeen = new Set<string>();
  for (const { key, value } of propsToSet) {
    if (!written.has(key) && !appendedSeen.has(key)) {
      appendedLines.push(`${key}=${value}`);
      appendedSeen.add(key);
    }
  }

  if (appendedLines.length > 0) {
    if (newLines.length > 0 && newLines[newLines.length - 1].trim() !== "") {
      newLines.push("");
    }
    newLines.push(`# ${banner}`);
    newLines.push(...appendedLines);
  }

  return {
    text: newLines.join("\n") + "\n",
    replaced: written.size,
    appended: appendedLines.length,
  };
}

function findInPath(binName: string): string | null {
  const searchPaths = (process.env.PATH || "").split(path.delimiter);
  for (const dir of searchPaths) {
    if (!dir) continue;
    const candidate = path.join(dir, binName);
    if (fs.existsSync(candidate)) return candidate;
  }
  const sbinCandidate = path.join("/usr/sbin", binName);
  if (fs.existsSync(sbinCandidate)) {
    return sbinCandidate;
  }
  return null;
}

function resolveBin(name: string): string {
  const bundled = path.join(BIN_DIR, name);
  if (fs.existsSync(bundled)) return bundled;
  throw new Error(`Required tool not found: ${bundled}`);
}

function sanitizeOutputName(rawName: string | undefined, profileId: string): string {
  const defaultName = `vendor_a75_${profileId}.img`;
  if (!rawName || !rawName.trim()) return defaultName;
  const cleaned = path.basename(rawName.trim()).replace(/[^a-zA-Z0-9._-]/g, "_");
  if (!cleaned || cleaned === "." || cleaned === "..") return defaultName;
  return cleaned.endsWith(".img") ? cleaned : `${cleaned}.img`;
}

function detectImageFile(filePath: string): { isSparse: boolean; fs: "erofs" | "ext4" | "unknown"; size: number } {
  const stat = fs.statSync(filePath);
  if (stat.size < 4096) {
    throw new Error(`Input image is suspiciously small (${stat.size} bytes)`);
  }
  const fd = fs.openSync(filePath, "r");
  const head = Buffer.alloc(4096);
  try {
    fs.readSync(fd, head, 0, 4096, 0);
  } finally {
    fs.closeSync(fd);
  }
  const isSparse = head.subarray(0, 4).equals(SPARSE_MAGIC);
  let fsType: "erofs" | "ext4" | "unknown" = "unknown";
  if (!isSparse) {
    if (head.subarray(EROFS_MAGIC_OFFSET, EROFS_MAGIC_OFFSET + 4).equals(EROFS_MAGIC)) {
      fsType = "erofs";
    } else if (head.subarray(EXT4_MAGIC_OFFSET, EXT4_MAGIC_OFFSET + 2).equals(EXT4_MAGIC)) {
      fsType = "ext4";
    }
  }
  return { isSparse, fs: fsType, size: stat.size };
}

function runCommand(
  cmd: string,
  args: string[],
  log: (line: string) => void,
  allowedCodes: number[] = [0],
): Promise<void> {
  return new Promise((resolve, reject) => {
    log(`$ ${path.basename(cmd)} ${args.join(" ")}`);
    const child = spawn(cmd, args, { stdio: ["ignore", "pipe", "pipe"] });
    let buffer = "";
    const stripAnsi = (s: string) => s.replace(/\u001b\[[0-9;]*m/g, "");

    const handleChunk = (chunk: Buffer) => {
      buffer += chunk.toString("utf-8");
      const lines = buffer.split(/\r?\n/);
      buffer = lines.pop() ?? "";
      for (const line of lines) {
        const clean = stripAnsi(line);
        if (clean.trim()) log(`  ${clean}`);
      }
    };

    child.stdout.on("data", handleChunk);
    child.stderr.on("data", handleChunk);
    child.on("error", (err) => reject(new Error(`Failed to run ${path.basename(cmd)}: ${err.message}`)));
    child.on("close", (code) => {
      const tail = stripAnsi(buffer);
      if (tail.trim()) log(`  ${tail.trim()}`);
      if (code !== null && allowedCodes.includes(code)) resolve();
      else reject(new Error(`Command ${path.basename(cmd)} exited with status ${code}`));
    });
  });
}

function listFilesRecursive(root: string, prefix = ""): string[] {
  if (!fs.existsSync(root)) return [];
  const results: string[] = [];
  for (const entry of fs.readdirSync(root, { withFileTypes: true })) {
    const rel = prefix ? `${prefix}/${entry.name}` : entry.name;
    const full = path.join(root, entry.name);
    if (entry.isDirectory()) {
      results.push(...listFilesRecursive(full, rel));
    } else if (entry.isFile()) {
      results.push(rel);
    }
  }
  return results.sort();
}

function profileCacheDir(id: ProfileId): string {
  return path.join(CACHE_ROOT, id);
}

function cachedVendorDir(id: ProfileId): string {
  return path.join(profileCacheDir(id), "vendor");
}

function isProfileCached(id: ProfileId): boolean {
  const dir = cachedVendorDir(id);
  return fs.existsSync(dir) && fs.existsSync(path.join(profileCacheDir(id), ".ready"));
}

async function ensureProfilePayload(
  profile: ProfileConfig,
  forceRefresh: boolean,
  log: (line: string) => void,
): Promise<string> {
  const cacheDir = profileCacheDir(profile.id);
  const vendorOut = cachedVendorDir(profile.id);
  const readyMarker = path.join(cacheDir, ".ready");

  if (!forceRefresh && isProfileCached(profile.id)) {
    const count = listFilesRecursive(vendorOut).length;
    log(`  using cached ${profile.id} payload (${count} files)`);
    return vendorOut;
  }

  fs.rmSync(cacheDir, { recursive: true, force: true });
  fs.mkdirSync(cacheDir, { recursive: true });
  const zipPath = path.join(cacheDir, profile.zipName);
  const extractTmp = path.join(cacheDir, "extract");
  fs.mkdirSync(extractTmp, { recursive: true });

  log(`downloading ${profile.zipName} from ${profile.repo} (${profile.releaseTag})...`);
  await runCommand("curl", ["-fsSL", "-o", zipPath, profile.zipUrl], log);
  log(`  downloaded ${fs.statSync(zipPath).size.toLocaleString()} bytes`);

  log(`extracting ${profile.zipName}...`);
  await runCommand(
    "python3",
    [
      "-c",
      `import zipfile, sys; zipfile.ZipFile(sys.argv[1]).extractall(sys.argv[2])`,
      zipPath,
      extractTmp,
    ],
    log,
  );

  const srcVendor = path.join(extractTmp, profile.zipSubdir);
  if (!fs.existsSync(srcVendor)) {
    throw new Error(`Expected directory '${profile.zipSubdir}' not found inside ${profile.zipName}`);
  }
  fs.cpSync(srcVendor, vendorOut, { recursive: true });
  fs.rmSync(extractTmp, { recursive: true, force: true });
  fs.rmSync(zipPath, { force: true });
  const files = listFilesRecursive(vendorOut);
  fs.writeFileSync(readyMarker, JSON.stringify({ syncedAt: new Date().toISOString(), fileCount: files.length }));
  log(`  cached ${files.length} overlay file(s) for ${profile.id}`);
  return vendorOut;
}

function normalizeVendorLayout(
  unpackDir: string,
  sourceBasename: string,
  log: (line: string) => void,
): { vendorRoot: string; fsConfig: string | null; fileContexts: string | null } {
  const srcRoot = path.join(unpackDir, sourceBasename);
  const canonicalRoot = path.join(unpackDir, "vendor");
  if (fs.existsSync(srcRoot) && srcRoot !== canonicalRoot) {
    if (fs.existsSync(canonicalRoot)) fs.rmSync(canonicalRoot, { recursive: true, force: true });
    fs.renameSync(srcRoot, canonicalRoot);
    log(`  normalized vendor root: ${sourceBasename} -> vendor`);
  }

  const configDir = path.join(unpackDir, "config");
  let fsConfig: string | null = null;
  let fileContexts: string | null = null;

  if (fs.existsSync(configDir)) {
    for (const entry of fs.readdirSync(configDir)) {
      const full = path.join(configDir, entry);
      if (entry.endsWith("_fs_config")) fsConfig = full;
      else if (entry.endsWith("_file_contexts")) fileContexts = full;
    }
  }

  if (fsConfig && fs.existsSync(fsConfig)) {
    const text = fs.readFileSync(fsConfig, "utf-8");
    const oldPrefix = `${sourceBasename}/`;
    const oldDirEntry = `${sourceBasename} `;
    const rewritten = text.split(/\r?\n/).map((line) => {
      if (line.startsWith(oldPrefix)) return `vendor/${line.slice(oldPrefix.length)}`;
      if (line.startsWith(oldDirEntry)) return `vendor ${line.slice(oldDirEntry.length)}`;
      return line;
    });
    const newPath = path.join(configDir, "vendor_fs_config");
    fs.writeFileSync(newPath, rewritten.join("\n") + "\n", "utf-8");
    if (newPath !== fsConfig) fs.rmSync(fsConfig, { force: true });
    fsConfig = newPath;
  }

  if (fileContexts && fs.existsSync(fileContexts)) {
    const newPath = path.join(configDir, "vendor_file_contexts");
    if (newPath !== fileContexts) {
      fs.copyFileSync(fileContexts, newPath);
      fs.rmSync(fileContexts, { force: true });
    }
    fileContexts = newPath;
  }

  return { vendorRoot: canonicalRoot, fsConfig, fileContexts };
}

function ensureFsConfigEntries(
  fsConfigPath: string,
  overlaidRelpaths: string[],
  log: (line: string) => void,
): void {
  const text = fs.existsSync(fsConfigPath) ? fs.readFileSync(fsConfigPath, "utf-8") : "";
  const lines = text.split(/\r?\n/);
  const existingKeys = new Set<string>();
  for (const line of lines) {
    const s = line.trim();
    if (!s) continue;
    existingKeys.add(s.split(" ", 1)[0].replace(/\/+$/, ""));
  }

  const additions: string[] = [];
  const seen = new Set<string>();
  for (const rel of overlaidRelpaths) {
    const parts = rel.split("/");
    for (let i = 1; i < parts.length; i++) {
      const dirKey = `vendor/${parts.slice(0, i).join("/")}`;
      if (!seen.has(dirKey) && !existingKeys.has(dirKey)) {
        seen.add(dirKey);
        additions.push(`${dirKey} 0 2000 0755`);
      }
    }
    const fileKey = `vendor/${rel}`;
    if (!seen.has(fileKey) && !existingKeys.has(fileKey)) {
      seen.add(fileKey);
      additions.push(`${fileKey} 0 0 0644`);
    }
  }

  if (additions.length > 0) {
    const kept = lines.filter((ln) => ln.trim() && !ln.trimStart().startsWith("#"));
    kept.push(...additions);
    fs.writeFileSync(fsConfigPath, kept.join("\n") + "\n", "utf-8");
    log(`  added ${additions.length} fs_config entries`);
  }
}

function mergeFileContexts(fileContextsPath: string, addFilePath: string, log: (line: string) => void): number {
  const existing = fs.existsSync(fileContextsPath)
    ? fs.readFileSync(fileContextsPath, "utf-8").split(/\r?\n/)
    : [];
  const existingSet = new Set(existing.map((l) => l.trim()));
  const added: string[] = [];
  for (const line of fs.readFileSync(addFilePath, "utf-8").split(/\r?\n/)) {
    const s = line.trim();
    if (!s || s.startsWith("#")) continue;
    if (!existingSet.has(s)) added.push(s);
  }
  if (added.length > 0) {
    existing.push(...added);
    fs.writeFileSync(fileContextsPath, existing.join("\n") + "\n", "utf-8");
    log(`  added ${added.length} SELinux file_contexts rule(s)`);
  }
  return added.length;
}

function loadProfileSummary(id: ProfileId) {
  const cfg = PROFILES[id];
  const baseDir = path.join(PAYLOAD_DIR, id);
  const metaPath = path.join(baseDir, "payload-metadata.json");
  const propPath = path.join(baseDir, cfg.propFile);
  const metadata = fs.existsSync(metaPath) ? JSON.parse(fs.readFileSync(metaPath, "utf-8")) : null;
  const propRaw = fs.existsSync(propPath) ? fs.readFileSync(propPath, "utf-8") : "";
  const fileContextsAddRaw =
    cfg.fileContextsAdd && fs.existsSync(path.join(baseDir, cfg.fileContextsAdd))
      ? fs.readFileSync(path.join(baseDir, cfg.fileContextsAdd), "utf-8")
      : "";
  const cached = isProfileCached(id);
  const cachedFiles = cached ? listFilesRecursive(cachedVendorDir(id)) : [];
  return {
    id: cfg.id,
    title: cfg.title,
    repo: cfg.repo,
    repoUrl: cfg.repoUrl,
    releaseTag: cfg.releaseTag,
    zipName: cfg.zipName,
    propFile: cfg.propFile,
    props: parseProp(propRaw),
    propRaw,
    fileContextsAddRaw,
    metadata,
    cached,
    cachedFileCount: cachedFiles.length,
    cachedFiles,
  };
}

const upload = multer({
  storage: multer.diskStorage({
    destination: (_req, _file, cb) => {
      const jobId = crypto.randomUUID();
      const jobDir = path.join(JOBS_ROOT, jobId);
      fs.mkdirSync(jobDir, { recursive: true });
      cb(null, jobDir);
    },
    filename: (_req, file, cb) => {
      const safe = path.basename(file.originalname || "vendor.img").replace(/[^a-zA-Z0-9._-]/g, "_");
      cb(null, safe || "vendor.img");
    },
  }),
  limits: { fileSize: 4 * 1024 * 1024 * 1024 },
});

const app = express();
app.use(express.json({ limit: "2mb" }));

app.get("/api/info", (_req: Request, res: Response) => {
  try {
    const toolNames = ["extract.erofs", "mkfs.erofs", "simg2img", "img2simg", "mke2fs", "e2fsdroid"];
    const tools = toolNames.map((name) => ({
      name,
      available: fs.existsSync(path.join(BIN_DIR, name)),
    }));
    tools.push({ name: "debugfs", available: findInPath("debugfs") !== null });
    tools.push({ name: "e2fsck", available: findInPath("e2fsck") !== null });
    tools.push({ name: "tune2fs", available: findInPath("tune2fs") !== null });
    tools.push({ name: "resize2fs", available: findInPath("resize2fs") !== null });

    res.json({
      appName: "A75 Patcher",
      packageId: "com.driver.patcher",
      profiles: {
        mesa: loadProfileSummary("mesa"),
        r54: loadProfileSummary("r54"),
      },
      tools,
      compressors: EROFS_COMPRESSORS,
    });
  } catch (err) {
    res.status(500).json({ error: err instanceof Error ? err.message : "Failed to load info" });
  }
});

app.post("/api/payload/sync/:profile", async (req: Request, res: Response) => {
  const id = String(req.params.profile) as ProfileId;
  if (id !== "mesa" && id !== "r54") {
    res.status(400).json({ error: "Invalid profile" });
    return;
  }
  res.setHeader("Content-Type", "application/x-ndjson; charset=utf-8");
  res.setHeader("Cache-Control", "no-cache");
  const send = (payload: Record<string, unknown>) => {
    if (!res.writableEnded) res.write(JSON.stringify(payload) + "\n");
  };
  try {
    await ensureProfilePayload(PROFILES[id], true, (line) => send({ type: "log", line }));
    send({ type: "done", summary: loadProfileSummary(id) });
  } catch (err) {
    send({ type: "error", error: err instanceof Error ? err.message : "Payload sync failed" });
  } finally {
    res.end();
  }
});

app.post("/api/patch", upload.single("image"), async (req: Request, res: Response) => {
  res.setHeader("Content-Type", "application/x-ndjson; charset=utf-8");
  res.setHeader("Cache-Control", "no-cache");
  res.setHeader("X-Accel-Buffering", "no");

  const send = (payload: Record<string, unknown>) => {
    if (!res.writableEnded) res.write(JSON.stringify(payload) + "\n");
  };
  const log = (line: string) => send({ type: "log", line });

  if (!req.file) {
    send({ type: "error", error: "No input vendor.img uploaded." });
    res.end();
    return;
  }

  const profileId = (typeof req.body?.profile === "string" ? req.body.profile : "mesa") as ProfileId;
  const profile = PROFILES[profileId === "r54" ? "r54" : "mesa"];
  const inputPath = req.file.path;
  const jobDir = path.dirname(inputPath);
  const jobId = path.basename(jobDir);
  const outputName = sanitizeOutputName(
    typeof req.body?.outputName === "string" ? req.body.outputName : undefined,
    profile.id,
  );
  const outputPath = path.join(jobDir, outputName);

  const compressionRaw = typeof req.body?.compression === "string" ? req.body.compression.trim() : "lz4hc";
  const compression = EROFS_COMPRESSORS.includes(compressionRaw as (typeof EROFS_COMPRESSORS)[number])
    ? compressionRaw
    : "lz4hc";

  let level: number | null = 9;
  if (req.body?.level !== undefined && req.body?.level !== "") {
    const parsedLevel = Number(req.body.level);
    if (Number.isInteger(parsedLevel) && parsedLevel >= 0 && parsedLevel <= 9) {
      level = parsedLevel === 0 ? null : parsedLevel;
    }
  }

  let timestamp: number | null = null;
  if (typeof req.body?.timestamp === "string" && req.body.timestamp.trim() !== "") {
    const parsedTs = Number(req.body.timestamp.trim());
    if (!Number.isInteger(parsedTs) || parsedTs < 0) {
      fs.rmSync(jobDir, { recursive: true, force: true });
      send({ type: "error", error: "UTC timestamp must be a non-negative Unix integer (or blank)." });
      res.end();
      return;
    }
    timestamp = parsedTs;
  }

  const workdir = path.join(jobDir, "work");
  fs.mkdirSync(workdir, { recursive: true });

  try {
    log(`profile: ${profile.title} (${profile.repo})`);
    const info = detectImageFile(inputPath);
    log(`input: ${req.file.originalname} (${info.size.toLocaleString()} B, sparse=${info.isSparse})`);

    send({ type: "progress", step: 1, total: 6 });
    let rawImage = inputPath;
    if (info.isSparse) {
      log("[1/6] de-sparsing input image (simg2img)");
      rawImage = path.join(workdir, "vendor.raw.img");
      await runCommand(resolveBin("simg2img"), [inputPath, rawImage], log);
      info.fs = detectImageFile(rawImage).fs;
    } else {
      log("[1/6] image is already raw, skipping sparse conversion");
    }
    log(`  fs: ${info.fs}`);
    if (info.fs !== "erofs" && info.fs !== "ext4") {
      throw new Error("Could not detect vendor filesystem type. Only EROFS and ext4 are supported.");
    }

    send({ type: "progress", step: 2, total: 6 });
    const unpackDir = path.join(workdir, "vendor_unpacked");
    fs.mkdirSync(unpackDir, { recursive: true });
    log(`[2/6] unpacking ${info.fs} image`);
    if (info.fs === "erofs") {
      await runCommand(resolveBin("extract.erofs"), ["-i", rawImage, "-x", "-f", "-s", "-o", unpackDir], log);
    } else {
      const debugfs = findInPath("debugfs");
      if (!debugfs) throw new Error("ext4 input requires debugfs on PATH.");
      await runCommand(debugfs, ["-R", `rdump / ${unpackDir}`, rawImage], log);
    }

    let sourceBasename = path.basename(rawImage, path.extname(rawImage));
    for (const trim of [".raw", ".patched"]) {
      if (sourceBasename.endsWith(trim)) sourceBasename = sourceBasename.slice(0, -trim.length);
    }
    const nonConfig = fs.readdirSync(unpackDir, { withFileTypes: true }).filter((e) => e.isDirectory() && e.name !== "config");
    const detectedDir = fs.existsSync(path.join(unpackDir, sourceBasename))
      ? sourceBasename
      : fs.existsSync(path.join(unpackDir, "vendor"))
        ? "vendor"
        : nonConfig.length === 1
          ? nonConfig[0].name
          : "vendor";

    const { vendorRoot, fsConfig, fileContexts } = normalizeVendorLayout(unpackDir, detectedDir, log);

    send({ type: "progress", step: 3, total: 6 });
    log(`[3/6] preparing & overlaying ${profile.title} payload`);
    const payloadVendorRoot = await ensureProfilePayload(profile, false, log);
    const relFiles = listFilesRecursive(payloadVendorRoot);
    for (const rel of relFiles) {
      const src = path.join(payloadVendorRoot, rel);
      const dst = path.join(vendorRoot, rel);
      fs.mkdirSync(path.dirname(dst), { recursive: true });
      fs.copyFileSync(src, dst);
    }
    log(`  overlaid ${relFiles.length} file(s) into vendor tree`);
    if (fsConfig && relFiles.length > 0) {
      ensureFsConfigEntries(fsConfig, relFiles, log);
    }

    let selinuxAdded = 0;
    if (profile.fileContextsAdd && fileContexts) {
      const addPath = path.join(PAYLOAD_DIR, profile.id, profile.fileContextsAdd);
      if (fs.existsSync(addPath)) {
        selinuxAdded = mergeFileContexts(fileContexts, addPath, log);
      }
    }

    send({ type: "progress", step: 4, total: 6 });
    log(`[4/6] merging ${profile.propFile} into vendor/build.prop`);
    const buildPropPath = path.join(vendorRoot, "build.prop");
    const propSrcPath = path.join(PAYLOAD_DIR, profile.id, profile.propFile);
    const existingProp = fs.existsSync(buildPropPath) ? fs.readFileSync(buildPropPath, "utf-8") : "";
    const props = fs.existsSync(propSrcPath) ? parseProp(fs.readFileSync(propSrcPath, "utf-8")) : [];
    const hwuiUseVulkanRaw = typeof req.body?.hwuiUseVulkan === "string" ? req.body.hwuiUseVulkan.trim().toLowerCase() : "";
    if (profile.id === "mesa" && (hwuiUseVulkanRaw === "true" || hwuiUseVulkanRaw === "false")) {
      const existingIdx = props.findIndex((p) => p.key === "ro.hwui.use_vulkan");
      if (existingIdx >= 0) props[existingIdx] = { key: "ro.hwui.use_vulkan", value: hwuiUseVulkanRaw };
      else props.push({ key: "ro.hwui.use_vulkan", value: hwuiUseVulkanRaw });
      log(`  option: ro.hwui.use_vulkan=${hwuiUseVulkanRaw}`);
    }
    const merged = mergeBuildPropText(existingProp, props, `A75 Patcher (${profile.title})`);
    fs.writeFileSync(buildPropPath, merged.text, "utf-8");
    log(`  merged ${props.length} prop key(s); replaced ${merged.replaced}, appended ${merged.appended}`);

    send({ type: "progress", step: 5, total: 6 });
    const outFsReq = typeof req.body?.outputFs === "string" ? req.body.outputFs.trim().toLowerCase() : "auto";
    const targetFs: "erofs" | "ext4" = outFsReq === "erofs" || outFsReq === "ext4" ? outFsReq : info.fs;
    const ext4SizeReq = typeof req.body?.ext4SizeMode === "string" ? req.body.ext4SizeMode.trim().toLowerCase() : "tight";
    const ext4SizeMode: "tight" | "normal" | "roomy" =
      ext4SizeReq === "normal" || ext4SizeReq === "roomy" ? ext4SizeReq : "tight";
    const sparseReq = typeof req.body?.outputSparse === "string" ? req.body.outputSparse.trim().toLowerCase() : "";
    const outputSparse = sparseReq === "true" ? true : sparseReq === "false" ? false : info.isSparse;

    const ensureCannedFsConfig = (cfgPath: string): string => {
      const rawCfg = fs.readFileSync(cfgPath, "utf-8");
      const hasRoot = rawCfg.split(/\r?\n/).some((l) => {
        const t = l.trim();
        return t === "/" || t.startsWith("/ ");
      });
      if (hasRoot) return cfgPath;
      const outCfg = path.join(workdir, "canned_fs_config");
      fs.writeFileSync(outCfg, "/ 0 2000 0755\n" + rawCfg, "utf-8");
      return outCfg;
    };

    const outRaw = path.join(workdir, "vendor.patched.raw.img");
    log(`[5/6] repacking ${targetFs} image`);
    const fsUuid = crypto.randomUUID();
    if (targetFs === "erofs") {
      if (info.fs === "ext4") {
        log("  NOTE: converting ext4 -> EROFS (ensure kernel/fstab supports EROFS on /vendor)");
      }
      const compressArg = level === null ? compression : `${compression},${level}`;
      const args = [`-z${compressArg}`, "--mount-point=/vendor", `-U${fsUuid}`];
      if (timestamp !== null) args.push(`-T${timestamp}`);
      if (fsConfig && fs.existsSync(fsConfig)) args.push(`--fs-config-file=${ensureCannedFsConfig(fsConfig)}`);
      if (fileContexts && fs.existsSync(fileContexts)) args.push(`--file-contexts=${fileContexts}`);
      args.push(outRaw, vendorRoot);
      await runCommand(resolveBin("mkfs.erofs"), args, log);
    } else {
      const blockSize = 4096;
      let allocatedBytes = 0;
      let entryCount = 0;
      const walk = (dir: string) => {
        for (const ent of fs.readdirSync(dir, { withFileTypes: true })) {
          entryCount++;
          const full = path.join(dir, ent.name);
          if (ent.isDirectory()) {
            allocatedBytes += blockSize;
            walk(full);
          } else if (ent.isFile()) {
            const len = fs.statSync(full).size;
            allocatedBytes += Math.ceil(len / blockSize) * blockSize;
          }
        }
      };
      walk(vendorRoot);
      const tightInodes = Math.max(entryCount + 128, 256);
      const inodeTableBytes = tightInodes * 256;
      let extraHeadroom =
        ext4SizeMode === "tight"
          ? Math.max(Math.ceil(allocatedBytes * 0.05), 8 * 1024 * 1024) + inodeTableBytes
          : ext4SizeMode === "normal"
            ? Math.max(Math.ceil(allocatedBytes * 0.05), 8 * 1024 * 1024)
            : Math.max(Math.ceil(allocatedBytes * 0.15), 16 * 1024 * 1024);

      const cannedCfg = fsConfig && fs.existsSync(fsConfig) ? ensureCannedFsConfig(fsConfig) : null;
      let packedOk = false;
      let lastErr: unknown = null;
      for (let attempt = 0; attempt <= 1; attempt++) {
        const target = Math.max(allocatedBytes + extraHeadroom, 16 * 1024 * 1024);
        const blocks = Math.ceil(target / blockSize);
        if (fs.existsSync(outRaw)) fs.rmSync(outRaw, { force: true });
        log(`  ext4 mode=${ext4SizeMode} blocks=${blocks} (${Math.round((blocks * blockSize) / (1024 * 1024))} MiB${attempt > 0 ? ", retry" : ""})`);
        const mkArgs = ["-t", "ext4", "-L", "vendor", "-b", String(blockSize), "-I", "256"];
        if (ext4SizeMode !== "roomy") mkArgs.push("-m", "0");
        if (ext4SizeMode === "tight" && attempt === 0) mkArgs.push("-N", String(tightInodes));
        mkArgs.push("-M", "/vendor", "-O", "^has_journal", "-d", vendorRoot, "-U", fsUuid, outRaw, String(blocks));
        try {
          await runCommand(resolveBin("mke2fs"), mkArgs, log);
          const e2Args = ["-e"];
          if (fileContexts && fs.existsSync(fileContexts)) e2Args.push("-S", fileContexts);
          if (cannedCfg) e2Args.push("-C", cannedCfg);
          e2Args.push("-a", "/vendor", outRaw);
          await runCommand(resolveBin("e2fsdroid"), e2Args, log);
          if (ext4SizeMode === "tight") {
            const e2fsck = findInPath("e2fsck");
            const tune2fs = findInPath("tune2fs");
            const resize2fs = findInPath("resize2fs");
            if (e2fsck && tune2fs && resize2fs) {
              const beforeSz = fs.statSync(outRaw).size;
              log("  shrinking ext4 (e2fsck -fy -> tune2fs -m 0 -> resize2fs -M)");
              await runCommand(e2fsck, ["-fy", outRaw], log, [0, 1]);
              await runCommand(tune2fs, ["-m", "0", outRaw], log);
              await runCommand(resize2fs, ["-M", outRaw], log);
              const afterSz = fs.statSync(outRaw).size;
              log(`  shrunk ext4: ${(beforeSz / (1024 * 1024)).toFixed(2)} MiB -> ${(afterSz / (1024 * 1024)).toFixed(2)} MiB`);
            } else {
              log("  NOTE: e2fsck/tune2fs/resize2fs not found on PATH; skipping resize2fs -M shrink");
            }
          }
          packedOk = true;
          break;
        } catch (err) {
          lastErr = err;
          if (attempt === 0) {
            extraHeadroom = extraHeadroom * 2 + 16 * 1024 * 1024;
            log(`  WARNING: ext4 pack failed, retrying with extra headroom`);
          }
        }
      }
      if (!packedOk) throw lastErr instanceof Error ? lastErr : new Error("ext4 repack failed");
    }

    send({ type: "progress", step: 6, total: 6 });
    log(`[6/6] finalizing output image: ${outputName}`);
    if (outputSparse) {
      await runCommand(resolveBin("img2simg"), [outRaw, outputPath], log);
    } else {
      fs.copyFileSync(outRaw, outputPath);
    }

    const outSize = fs.statSync(outputPath).size;
    fs.rmSync(workdir, { recursive: true, force: true });
    fs.rmSync(inputPath, { force: true });

    jobs.set(jobId, {
      id: jobId,
      outputPath,
      outputName,
      workdir: jobDir,
      createdAt: Date.now(),
      size: outSize,
    });

    const result = {
      jobId,
      profile: profile.id,
      outputName,
      inputFormat: info.fs,
      outputFormat: targetFs,
      inputWasSparse: info.isSparse,
      outputSparse,
      inputSize: info.size,
      outputSize: outSize,
      overlaidCount: relFiles.length,
      propsReplaced: merged.replaced,
      propsAppended: merged.appended,
      selinuxRulesAdded: selinuxAdded,
    };
    log(`DONE: wrote ${outSize.toLocaleString()} bytes (${outputName})`);
    send({ type: "done", result });
  } catch (err) {
    fs.rmSync(jobDir, { recursive: true, force: true });
    const message = err instanceof Error ? err.message : "Unknown patch error";
    log(`FAILED: ${message}`);
    send({ type: "error", error: message });
  } finally {
    res.end();
  }
});

app.get("/api/download/:jobId", (req: Request, res: Response) => {
  const jobId = String(req.params.jobId || "");
  if (!UUID_RE.test(jobId)) {
    res.status(400).json({ error: "Invalid job ID" });
    return;
  }
  const job = jobs.get(jobId);
  if (!job || !fs.existsSync(job.outputPath)) {
    res.status(404).json({ error: "Patched image not found or expired" });
    return;
  }
  res.download(job.outputPath, job.outputName);
});

async function startServer(): Promise<void> {
  const isProd = process.env.NODE_ENV === "production";
  const distDir = path.join(REPO_ROOT, "dist");

  if (!isProd) {
    const { createServer: createViteServer } = await import("vite");
    const vite = await createViteServer({
      server: { middlewareMode: true, allowedHosts: true },
      appType: "spa",
    });
    app.use(vite.middlewares);
  } else if (fs.existsSync(distDir)) {
    app.use(express.static(distDir));
    app.get(/^(?!\/api\/).*/, (_req: Request, res: Response) => {
      res.sendFile(path.join(distDir, "index.html"));
    });
  }

  const port = Number(process.env.PORT || 3000);
  app.listen(port, "0.0.0.0", () => {
    console.log(`A75 Patcher server listening on http://0.0.0.0:${port}`);
  });
}

startServer().catch((err) => {
  console.error("Failed to start server:", err);
  process.exit(1);
});
