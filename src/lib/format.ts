import type { ImageHeaderInfo } from "../types.ts";

const SPARSE_MAGIC = [0x3a, 0xff, 0x26, 0xed];
const EROFS_MAGIC = [0xe2, 0xe1, 0xf5, 0xe0];
const EROFS_MAGIC_OFFSET = 1024;
const EXT4_MAGIC = [0x53, 0xef];
const EXT4_MAGIC_OFFSET = 1080;

function matchesBytes(buf: Uint8Array, offset: number, expected: number[]): boolean {
  if (buf.length < offset + expected.length) return false;
  for (let i = 0; i < expected.length; i++) {
    if (buf[offset + i] !== expected[i]) return false;
  }
  return true;
}

export async function inspectImageHeader(file: File): Promise<ImageHeaderInfo> {
  const slice = file.slice(0, 4096);
  const buffer = await slice.arrayBuffer();
  const bytes = new Uint8Array(buffer);

  const isSparse = matchesBytes(bytes, 0, SPARSE_MAGIC);
  let fs: ImageHeaderInfo["fs"] = "unknown";
  if (!isSparse) {
    if (matchesBytes(bytes, EROFS_MAGIC_OFFSET, EROFS_MAGIC)) {
      fs = "erofs";
    } else if (matchesBytes(bytes, EXT4_MAGIC_OFFSET, EXT4_MAGIC)) {
      fs = "ext4";
    }
  }
  return { isSparse, fs, size: file.size };
}

export function formatBytes(bytes: number): string {
  if (bytes === 0) return "0 B";
  const units = ["B", "KB", "MB", "GB"];
  const idx = Math.min(Math.floor(Math.log(bytes) / Math.log(1024)), units.length - 1);
  const value = bytes / Math.pow(1024, idx);
  return `${value >= 100 || idx === 0 ? value.toFixed(0) : value.toFixed(1)} ${units[idx]}`;
}

export function suggestOutputName(inputName: string): string {
  const dot = inputName.lastIndexOf(".");
  if (dot > 0) {
    return `${inputName.slice(0, dot)}_mali_vk13${inputName.slice(dot)}`;
  }
  return `${inputName || "vendor"}_mali_vk13.img`;
}
