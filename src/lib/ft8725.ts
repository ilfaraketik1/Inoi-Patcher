// INOI A75 Elegance (OFox FT8725 / panel-truly-ft8725-vdo-m9903.ko) refresh-rate patcher
// Extracted strictly from the FT module of Refresh_Patcher_Gabungan_761de6cb.html (no Advan X1 code).

const PAGE = 4096;
const BS = 8 << 20;
const alignPage = (x: number) => Math.ceil(x / PAGE) * PAGE;

const u32 = (b: Uint8Array, o: number) =>
  (b[o] | (b[o + 1] << 8) | (b[o + 2] << 16) | (b[o + 3] << 24)) >>> 0;
const u16 = (b: Uint8Array, o: number) => b[o] | (b[o + 1] << 8);
const w32 = (b: Uint8Array, o: number, v: number) => {
  b[o] = v & 255;
  b[o + 1] = (v >>> 8) & 255;
  b[o + 2] = (v >>> 16) & 255;
  b[o + 3] = (v >>> 24) & 255;
};
const w16 = (b: Uint8Array, o: number, v: number) => {
  b[o] = v & 255;
  b[o + 1] = (v >>> 8) & 255;
};

const LZ4_MAGIC = [0x02, 0x21, 0x4c, 0x18];
const isLz4 = (b: Uint8Array, o: number) => LZ4_MAGIC.every((m, i) => b[o + i] === m);

const MODE = [0x24788, 0x24800];
const EXT = [0x6b28, 0x159d0];
const CMP = [0x1878, 0x1894];
const STOCK_CLOCK = [351221, 351568];
const STOCK_RATE = 930;

export const FT8725_KO_NAME = "panel-truly-ft8725-vdo-m9903.ko";
export const FT8725_KO_LEN = 237600;

type DiffEntry = readonly [number, string, string];
const DIFF: readonly DiffEntry[] = [[6296, "610100", "41ffff"], [8152, "1400009083", "f30301aa60"], [8159, "39f30301aa00", "f90100009021"], [8167, "9001", "9100"], [8171, "90", "94"], [8173, "00", "06"], [8175, "912100", "b4f503"], [8179, "918289805200000094880240", "aa0000009408098052a8fa00"], [8192, "1f0500716102005408", "e00313aae10315aa00"], [8203, "900801", "946002"], [8207, "b90a05", "f90100"], [8211, "515f69267168", "902100009100"], [8219, "540900", "948004"], [8223, "902801", "b4f503"], [8227, "7909", "aa00"], [8231, "90290140b92b05", "9408088052a8fa"], [8239, "517fd91071690500545f692671a90500547fd9107168", "39e00313aae10315aa00000094600240f90100009021"], [8263, "5408", "9100"], [8267, "900901", "940003"], [8271, "79600240f9140000909402", "b4f50300aa88a18152a822"], [8283, "91e10314aa0000", "79c8a18152a826"], [8291, "94000500b4f503", "7948a58152a82a"], [8299, "aa", "79"], [8305, "09", "08"], [8308, "e00313aae1", "a8fa0039e0"], [8314, "15", "13"], [8316, "a8fa0039", "e10315aa"], [8324, "600240f91400009094020091e10314aa00000094400500b4f50300aa0000009408088052e0", "a80880d2c813c0f260008052686200f9f44f42a9f65741a9fd7bc3a85e8e5ff8bf2303d5c0"], [8362, "13aae10315aaa8fa003900000094a80880d2c813c0f220008052686200f9f44f42a9f65741a9fd7bc3a85e8e5ff8bf23", "5fd660018012f44f42a9f65741a9fd7bc3a85e8e5ff8bf2303d5c0035fd61f2003d51f2003d51f2003d51f2003d51f20"], [8412, "c0035fd60c000090890100795f692671a8faff540a000090480100797fd9107169faff54d4ffff17680240f9930a4079961e4079e00314aa150d40f90000009401000090e403002a21000091e00315aae203132ae303162a0000009460018012e3ffff17680240f9930a4079961e4079e00314aa150d40f90000009401000090e403002a21000091e00315aae203132ae303162a0000009460018012d4ffff17", "1f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d5"], [163240, "d8", "e0"], [163252, "3c", "3d"], [163256, "040000", "28dd01"], [163264, "dc", "e4"], [163272, "16", "15"], [163276, "3c", "3d"], [163280, "040000", "28dd01"], [163288, "e4", "e8"], [163296, "13", "1b"], [163300, "3e", "69"], [163304, "4c01", "0000"], [163312, "e8", "f4"], [163320, "13", "1b"], [163324, "3e", "6b"], [163328, "9a01", "0000"], [163336, "ec0f", "0810"], [163344, "15", "1b"], [163348, "3e", "6c"], [163352, "4c01", "0000"], [163360, "f00f", "1010"], [163368, "15", "13"], [163372, "3e", "3d"], [163376, "9a0100", "a0dd01"], [163384, "f80f", "1410"], [163392, "1b", "15"], [163396, "52", "3d"], [163400, "000000", "a0dd01"], [163408, "fc0f", "1810"], [163416, "16", "1b"], [163420, "3c", "69"], [163424, "04", "00"], [163432, "08", "24"], [163440, "13", "1b"], [163444, "3d", "6b"], [163448, "60ef", "0000"], [163456, "0c", "38"], [163464, "1d", "1b"], [163468, "3d", "6c"], [163472, "60ef", "0000"], [163480, "1c", "40"], [163496, "36", "28"], [163504, "20", "44"], [163512, "1c", "15"], [163520, "36", "28"], [163528, "24", "48"], [163536, "13", "1b"], [163540, "3d", "69"], [163544, "64ef", "0000"], [163552, "28", "6c"], [163560, "1d", "1b"], [163564, "3d", "6b"], [163568, "64ef", "0000"], [163576, "48", "80"], [163584, "13", "1b"], [163588, "3d", "6c"], [163592, "a4dd01", "000000"], [163608, "1c01", "0000"], [163612, "3d02", "0000"], [163616, "a4dd01", "000000"], [163632, "1301", "0000"], [163636, "3d02", "0000"], [163640, "28dd01", "000000"], [163656, "1501", "0000"], [163660, "3d02", "0000"], [163664, "28dd01", "000000"], [163680, "1b01", "0000"], [163684, "6902", "0000"], [163704, "1b01", "0000"], [163708, "6b02", "0000"], [163728, "1b01", "0000"], [163732, "6c02", "0000"], [163752, "1301", "0000"], [163756, "3d02", "0000"], [163760, "a0dd01", "000000"], [163776, "1501", "0000"], [163780, "3d02", "0000"], [163784, "a0dd01", "000000"], [163800, "1b01", "0000"], [163804, "6902", "0000"], [163824, "1b01", "0000"], [163828, "6b02", "0000"], [163848, "1b01", "0000"], [163852, "6c02", "0000"], [163872, "1301", "0000"], [163876, "3d02", "0000"], [163880, "2cdd01", "000000"], [163896, "1c01", "0000"], [163900, "3d02", "0000"], [163904, "2cdd01", "000000"], [163920, "1301", "0000"], [163924, "3d02", "0000"], [163928, "aedd01", "000000"], [163944, "1c01", "0000"], [163948, "3d02", "0000"], [163952, "aedd01", "000000"], [163968, "1b01", "0000"], [163972, "6a02", "0000"], [163992, "1301", "0000"], [163996, "3e02", "0000"], [164000, "cb", "00"], [164016, "1501", "0000"], [164020, "3e02", "0000"], [164024, "cb", "00"], [164040, "1b01", "0000"], [164044, "5602", "0000"], [164064, "1b01", "0000"], [164068, "6a02", "0000"], [164088, "1301", "0000"], [164092, "3e02", "0000"], [164096, "cb", "00"], [164112, "1501", "0000"], [164116, "3e02", "0000"], [164120, "cb", "00"], [164136, "1b01", "0000"], [164140, "6d02", "0000"]];
const VT3: readonly number[] = [8276, 8284, 8292];
const DIFF5: readonly DiffEntry[] = [[6296, "610100", "4bffff"], [8152, "1400009083024039f30301aa00", "f30301aa010000902100009135"], [8167, "90010000900000", "940809805288fa"], [8175, "9121", "3901"], [8179, "918289805200", "902100009130"], [8188, "880240391f05", "0808805288fa"], [8195, "716102", "390100"], [8199, "5408", "9021"], [8203, "90080140b90a0500515f692671680000540900", "912b000094c874825288220079087582528826"], [8223, "90280100790900", "7988788252882a"], [8231, "90290140b92b05", "790808805288fa"], [8239, "517fd910716905", "39010000902100"], [8247, "545f692671a90500547fd91071680000540800", "9120000094c874825288220079087582528826"], [8267, "9009010079600240f9140000909402", "7988788252882a00790808805288fa"], [8283, "91e10314aa00", "390100009021"], [8291, "940005", "911500"], [8295, "b4f50300aa0000", "94883881528822"], [8303, "94080980", "79c83881"], [8308, "e00313aae10315aaa8fa", "88260079483c8152882a"], [8319, "3900000094600240f91400009094020091e10314aa0000", "790808805288fa0039a80880d2c813c0f2a00080526862"], [8343, "94400500b4f50300aa0000009408088052e00313aae1", "f9f44f42a9f65741a9fd7bc3a85e8e5ff8bf2303d5c0"], [8366, "15aaa8fa003900000094a80880d2c813c0f220", "5fd660018012f9ffff17f5031eaa600240f900"], [8386, "8052686200f9", "009460ffffb4"], [8393, "4f42a9f65741a9fd7bc3a85e8e5ff8bf2303d5c003", "0300aa00000094e00313aae10314aa00000094a002"], [8416, "0c000090890100795f692671a8faff540a000090480100797fd9107169faff54d4ffff17680240f9930a4079961e4079e00314aa150d40f90000009401000090e403002a21000091e00315aae203132ae303162a0000009460018012e3ffff17680240f9930a4079961e4079e00314aa150d40f90000009401000090e403002a21000091e00315aae203132ae303162a0000009460018012d4ffff17", "1f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d5"], [163240, "d8", "dc"], [163252, "3c", "3d"], [163256, "040000", "28dd01"], [163264, "dc", "e0"], [163272, "16", "15"], [163276, "3c", "3d"], [163280, "040000", "28dd01"], [163288, "e4", "f0"], [163300, "3e", "3d"], [163304, "4c0100", "a0dd01"], [163312, "e8", "f4"], [163320, "13", "15"], [163324, "3e", "3d"], [163328, "9a0100", "a0dd01"], [163336, "ec0f", "0410"], [163344, "15", "13"], [163348, "3e", "3d"], [163352, "4c0100", "28dd01"], [163360, "f00f", "0810"], [163372, "3e", "3d"], [163376, "9a0100", "28dd01"], [163384, "f80f", "3010"], [163392, "1b", "13"], [163396, "52", "3d"], [163400, "000000", "28dd01"], [163408, "fc0f", "3410"], [163416, "16", "15"], [163420, "3c", "3d"], [163424, "040000", "28dd01"], [163432, "08", "5c"], [163448, "60ef00", "a0dd01"], [163456, "0c", "60"], [163464, "1d", "15"], [163472, "60ef00", "a0dd01"], [163480, "1c", "c0"], [163488, "13", "1b"], [163492, "3d", "69"], [163496, "36dd01", "000000"], [163504, "20", "cc"], [163512, "1c", "1b"], [163516, "3d", "6b"], [163520, "36dd01", "000000"], [163528, "24", "d8"], [163536, "13", "1b"], [163540, "3d", "6c"], [163544, "64ef", "0000"], [163560, "1d01", "0000"], [163564, "3d02", "0000"], [163568, "64ef", "0000"], [163584, "1301", "0000"], [163588, "3d02", "0000"], [163592, "a4dd01", "000000"], [163608, "1c01", "0000"], [163612, "3d02", "0000"], [163616, "a4dd01", "000000"], [163632, "1301", "0000"], [163636, "3d02", "0000"], [163640, "28dd01", "000000"], [163656, "1501", "0000"], [163660, "3d02", "0000"], [163664, "28dd01", "000000"], [163680, "1b01", "0000"], [163684, "6902", "0000"], [163704, "1b01", "0000"], [163708, "6b02", "0000"], [163728, "1b01", "0000"], [163732, "6c02", "0000"], [163752, "1301", "0000"], [163756, "3d02", "0000"], [163760, "a0dd01", "000000"], [163776, "1501", "0000"], [163780, "3d02", "0000"], [163784, "a0dd01", "000000"], [163800, "1b01", "0000"], [163804, "6902", "0000"], [163824, "1b01", "0000"], [163828, "6b02", "0000"], [163848, "1b01", "0000"], [163852, "6c02", "0000"], [163872, "1301", "0000"], [163876, "3d02", "0000"], [163880, "2cdd01", "000000"], [163896, "1c01", "0000"], [163900, "3d02", "0000"], [163904, "2cdd01", "000000"], [163920, "1301", "0000"], [163924, "3d02", "0000"], [163928, "aedd01", "000000"], [163944, "1c01", "0000"], [163948, "3d02", "0000"], [163952, "aedd01", "000000"], [163968, "1b01", "0000"], [163972, "6a02", "0000"], [163992, "1301", "0000"], [163996, "3e02", "0000"], [164000, "cb", "00"], [164016, "1501", "0000"], [164020, "3e02", "0000"], [164024, "cb", "00"], [164040, "1b01", "0000"], [164044, "5602", "0000"], [164064, "1b01", "0000"], [164068, "6a02", "0000"], [164088, "1301", "0000"], [164092, "3e02", "0000"], [164096, "cb", "00"], [164112, "1501", "0000"], [164116, "3e02", "0000"], [164120, "cb", "00"], [164136, "1b01", "0000"], [164140, "6d02", "0000"]];
const V5: Record<string, readonly number[]> = {"90": [8208, 8216, 8224], "30": [8252, 8260, 8268], "144": [8296, 8304, 8312]};

const hx = (h: string): number[] => {
  const out: number[] = [];
  for (let i = 0; i < h.length; i += 2) out.push(parseInt(h.slice(i, i + 2), 16));
  return out;
};

function lz4Dec(src: Uint8Array, s: number, e: number, out: Uint8Array, oStart: number): number {
  let i = s;
  let o = oStart;
  while (i < e) {
    const t = src[i++];
    let l = t >> 4;
    if (l === 15) {
      let b: number;
      do {
        b = src[i++];
        l += b;
      } while (b === 255);
    }
    out.set(src.subarray(i, i + l), o);
    i += l;
    o += l;
    if (i >= e) break;
    const off = src[i] | (src[i + 1] << 8);
    i += 2;
    let m = t & 15;
    if (m === 15) {
      let b: number;
      do {
        b = src[i++];
        m += b;
      } while (b === 255);
    }
    m += 4;
    let p = o - off;
    for (let k = 0; k < m; k++) out[o++] = out[p++];
  }
  return o;
}

function lz4Enc(src: Uint8Array): Uint8Array {
  const n = src.length;
  const out = new Uint8Array(n + ((n / 255) | 0) + 64);
  let op = 0;
  let anchor = 0;
  let i = 0;
  const ht = new Int32Array(1 << 16).fill(-1);

  const emit = (ls: number, le: number, off: number, ml: number) => {
    const ll = le - ls;
    let tk = Math.min(ll, 15) << 4;
    if (ml) tk |= Math.min(ml - 4, 15);
    out[op++] = tk;
    if (ll >= 15) {
      let r = ll - 15;
      while (r >= 255) {
        out[op++] = 255;
        r -= 255;
      }
      out[op++] = r;
    }
    out.set(src.subarray(ls, le), op);
    op += ll;
    if (ml) {
      out[op++] = off & 255;
      out[op++] = off >> 8;
      if (ml - 4 >= 15) {
        let r = ml - 19;
        while (r >= 255) {
          out[op++] = 255;
          r -= 255;
        }
        out[op++] = r;
      }
    }
  };

  while (i < n - 12) {
    const v =
      src[i] | (src[i + 1] << 8) | (src[i + 2] << 16) | (src[i + 3] << 24);
    const h = Math.imul(v, 2654435761) >>> 16;
    const r = ht[h];
    ht[h] = i;
    if (
      r >= 0 &&
      i - r <= 65535 &&
      (src[r] | (src[r + 1] << 8) | (src[r + 2] << 16) | (src[r + 3] << 24)) === v
    ) {
      let m = 4;
      const mx = n - 5 - i;
      while (m < mx && src[r + m] === src[i + m]) m++;
      emit(anchor, i, i - r, m);
      i += m;
      anchor = i;
    } else {
      i++;
    }
  }
  emit(anchor, n, 0, 0);
  return out.slice(0, op);
}

interface SlotTiming {
  hz: number;
  clock: number;
  ht: number;
  vd: number;
  vss: number;
  vse: number;
  vt: number;
}

export interface SlotPatchInfo {
  hz: number;
  vfp: number;
  clock: number;
  dr: number;
}

export type OcMode = "2" | "3" | "5";

export interface Ft8725Context {
  img: Uint8Array;
  rsz: number;
  dtbsz: number;
  tsz: number;
  en: number;
  es: number;
  bsz: number;
  tOff: number;
  ents: Array<{ size: number; off: number }>;
  ei: number;
  blocks: Array<[number, number]>;
  big: Uint8Array;
  lens: number[];
  koOff: number;
  ko: Uint8Array;
  cur: [number, number];
  hz3: number;
  detectedMode: OcMode;
  extra30: number;
  extra144: number;
}

export interface Ft8725PatchResult {
  out: Uint8Array;
  info: SlotPatchInfo[];
  orderedHz: number[];
  factor: number;
  filename: string;
  hasAvbFooter: boolean;
}

function readSlot(ko: Uint8Array, s: number): SlotTiming {
  const m = MODE[s];
  const clock = u32(ko, m);
  const hd = u16(ko, m + 4);
  const ht = u16(ko, m + 10);
  const vd = u16(ko, m + 14);
  const vss = u16(ko, m + 16);
  const vse = u16(ko, m + 18);
  const vt = u16(ko, m + 20);
  if (hd !== 1080 || ht !== 1158 || vd !== 2460) {
    throw new Error("Modul panel tidak dikenal (timing mode FT8725 tidak cocok)");
  }
  const w = u32(ko, CMP[s]);
  if ((w & ~(0xfff << 10)) >>> 0 !== (0x7100001f | (w & 0x3e0)) >>> 0) {
    throw new Error("Modul panel tidak dikenal (kode pembanding FT8725 beda)");
  }
  const hz = Math.round((clock * 1000) / (ht * vt));
  if (hz !== ((w >>> 10) & 0xfff)) {
    throw new Error(`Slot ${s + 1} tidak konsisten`);
  }
  if (Math.abs(u32(ko, EXT[s] + 4) * 2 - u32(ko, EXT[s] + 8)) > 1) {
    throw new Error(`Slot ${s + 1}: ext_params tidak cocok`);
  }
  return { hz, clock, ht, vd, vss, vse, vt };
}

function setSlot(ko: Uint8Array, s: number, hz: number, f: number, c: SlotTiming): SlotPatchInfo {
  const vbp = c.vt - c.vse;
  const vsa = c.vse - c.vss;
  const vmin = c.vd + vsa + vbp + 32;
  let clock = Math.round(STOCK_CLOCK[s] * f);
  let vt = Math.round((clock * 1000) / (c.ht * hz));
  if (vt < vmin) {
    vt = vmin;
    clock = Math.round((c.ht * vt * hz) / 1000);
  }
  if (vt > 65535) {
    vt = 65535;
    clock = Math.round((c.ht * vt * hz) / 1000);
  }
  const dr = Math.round(STOCK_RATE * f);
  const vse = vt - vbp;
  const vss = vse - vsa;
  const vfp = vss - c.vd;
  w32(ko, MODE[s], clock);
  w16(ko, MODE[s] + 16, vss);
  w16(ko, MODE[s] + 18, vse);
  w16(ko, MODE[s] + 20, vt);
  w32(ko, EXT[s] + 4, Math.round(dr / 2));
  w32(ko, EXT[s] + 8, dr);
  w32(ko, CMP[s], ((u32(ko, CMP[s]) & ~(0xfff << 10)) | (hz << 10)) >>> 0);
  return { hz, vfp, clock, dr };
}

function is5(ko: Uint8Array): boolean {
  const skip = new Set<number>();
  for (const arr of Object.values(V5)) {
    for (const o of arr) {
      skip.add(o);
      skip.add(o + 1);
      skip.add(o + 2);
      skip.add(o + 3);
    }
  }
  return DIFF5.every(([p, , y]) =>
    hx(y).every((v, k) => skip.has(p + k) || ko[p + k] === v),
  );
}

function un5(ko: Uint8Array): Uint8Array {
  if (is5(ko)) {
    for (const [p, a] of DIFF5) ko.set(hx(a), p);
  }
  return ko;
}

function hz5(ko: Uint8Array, k: string, s: number): number {
  return Math.round((u32(ko, MODE[s]) * 1000) / (1158 * ((u32(ko, V5[k][2]) >>> 5) & 0xffff)));
}

function is3(ko: Uint8Array): boolean {
  if (is5(ko)) return false;
  const vtSkip = new Set<number>();
  for (const o of VT3) {
    vtSkip.add(o);
    vtSkip.add(o + 1);
    vtSkip.add(o + 2);
    vtSkip.add(o + 3);
  }
  let orig = true;
  let patched = true;
  for (const [p, x, y] of DIFF) {
    const X = hx(x);
    const Y = hx(y);
    X.forEach((v, k) => {
      if (vtSkip.has(p + k)) return;
      if (ko[p + k] !== v) orig = false;
      if (ko[p + k] !== Y[k]) patched = false;
    });
  }
  if (patched) return true;
  if (orig) return false;
  throw new Error("Modul panel FT8725 tidak dikenal (kode beda)");
}

function to2(ko: Uint8Array): Uint8Array {
  un5(ko);
  if (is3(ko)) {
    for (const [p, x] of DIFF) ko.set(hx(x), p);
  }
  return ko;
}

function to3(ko: Uint8Array): Uint8Array {
  un5(ko);
  if (!is3(ko)) {
    for (const [p, , y] of DIFF) ko.set(hx(y), p);
  }
  return ko;
}

const imm = (ko: Uint8Array, o: number) => (u32(ko, o) >>> 5) & 0xffff;

function hz3(ko: Uint8Array): number {
  if (is5(ko)) return hz5(ko, "90", 0);
  if (!is3(ko)) return 90;
  return Math.round((u32(ko, MODE[0]) * 1000) / (1158 * imm(ko, VT3[2])));
}

export function analyzeFt8725(buf: ArrayBuffer): Ft8725Context {
  const img = new Uint8Array(buf);
  const magic = String.fromCharCode(...img.subarray(0, 8));
  if (magic !== "VNDRBOOT") {
    throw new Error("Bukan image vendor_boot / OFox (magic VNDRBOOT tidak ditemukan)");
  }
  const ver = u32(img, 8);
  if (ver !== 4) {
    throw new Error(`Hanya header vendor_boot v4 yang didukung (ini v${ver})`);
  }
  const rsz = u32(img, 24);
  const dtbsz = u32(img, 2100);
  const tsz = u32(img, 2112);
  const en = u32(img, 2116);
  const es = u32(img, 2120);
  const bsz = u32(img, 2124);
  const tOff = PAGE + alignPage(rsz) + alignPage(dtbsz);
  const ents: Array<{ size: number; off: number }> = [];
  for (let i = 0; i < en; i++) {
    const o = tOff + i * es;
    ents.push({ size: u32(img, o), off: u32(img, o + 4) });
  }

  const dec = new TextDecoder();
  for (let ei = 0; ei < en; ei++) {
    const e = ents[ei];
    const fo = PAGE + e.off;
    if (!isLz4(img, fo)) continue;
    const blocks: Array<[number, number]> = [];
    let p = fo + 4;
    while (p + 4 <= fo + e.size) {
      const sz = u32(img, p);
      blocks.push([p + 4, sz]);
      p += 4 + sz;
    }
    const big = new Uint8Array(blocks.length * BS);
    const lens: number[] = [];
    blocks.forEach(([s, sz], idx) => {
      lens.push(lz4Dec(img, s, s + sz, big, idx * BS) - idx * BS);
    });

    let pos = 0;
    let koOff = -1;
    while (pos + 110 < big.length && dec.decode(big.subarray(pos, pos + 6)) === "070701") {
      const h = (k: number) =>
        parseInt(dec.decode(big.subarray(pos + 6 + 8 * k, pos + 14 + 8 * k)), 16);
      const fsz = h(6);
      const nsz = h(11);
      const name = dec.decode(big.subarray(pos + 110, pos + 109 + nsz));
      const p2 = (pos + 110 + nsz + 3) & ~3;
      if (name.endsWith(FT8725_KO_NAME)) {
        koOff = p2;
        if (fsz !== FT8725_KO_LEN) {
          throw new Error("Ukuran modul FT8725 berbeda dari yang dikenal");
        }
        break;
      }
      if (name === "TRAILER!!!") break;
      pos = (p2 + fsz + 3) & ~3;
    }
    if (koOff < 0) continue;

    const ko = big.slice(koOff, koOff + FT8725_KO_LEN);
    const five = is5(ko);
    const three = !five && is3(ko);
    const cur: [number, number] = [readSlot(ko, 0).hz, readSlot(ko, 1).hz];
    return {
      img,
      rsz,
      dtbsz,
      tsz,
      en,
      es,
      bsz,
      tOff,
      ents,
      ei,
      blocks,
      big,
      lens,
      koOff,
      ko,
      cur,
      hz3: hz3(ko),
      detectedMode: five ? "5" : three ? "3" : "2",
      extra30: five ? hz5(ko, "30", 0) : 30,
      extra144: five ? hz5(ko, "144", 1) : 144,
    };
  }

  throw new Error(
    `Modul panel INOI A75 (${FT8725_KO_NAME}) tidak ditemukan di image ini`,
  );
}

function patch5(src: Uint8Array, hz: number[]): { ko: Uint8Array; info: SlotPatchInfo[]; f: number } {
  const ko = src.slice();
  un5(ko);
  if (is3(ko)) {
    for (const [p, a] of DIFF) ko.set(hx(a), p);
  }
  for (const [p, , y] of DIFF5) ko.set(hx(y), p);

  const cs = MODE.map((_, x) => readSlot(ko, x));
  const T = [0, 0, 1, 0, 1];
  let f = 1;
  hz.forEach((h, i) => {
    const c = cs[T[i]];
    const need = (c.ht * (c.vd + c.vt - c.vse + c.vse - c.vss + 32) * h) / (STOCK_CLOCK[T[i]] * 1000);
    if (need > 1.0005 && need > f) f = need;
  });

  const info: SlotPatchInfo[] = [];
  info[0] = setSlot(ko, 0, hz[0], f, cs[0]);
  info[2] = setSlot(ko, 1, hz[2], f, cs[1]);

  const extra = (key: string, i: number) => {
    const s = T[i];
    const c = cs[s];
    const h = hz[i];
    const clock = u32(ko, MODE[s]);
    const vbp = c.vt - c.vse;
    const vsa = c.vse - c.vss;
    const vt = Math.round((clock * 1000) / (c.ht * h));
    const vse = vt - vbp;
    const vss = vse - vsa;
    if (vss - c.vd < 32 || vt > 65535) {
      throw new Error(`${h} Hz di luar batas timing FT8725`);
    }
    [vss, vse, vt].forEach((v, k) => {
      w32(ko, V5[key][k], (0x52800008 | (v << 5)) >>> 0);
    });
    info[i] = { hz: h, vfp: vss - c.vd, clock, dr: u32(ko, EXT[s] + 8) };
  };

  extra("90", 1);
  extra("30", 3);
  extra("144", 4);
  EXT.forEach((e) => w32(ko, e + 0x84, hz[4]));
  return { ko, info, f };
}

export function patchFt8725(
  ctx: Ft8725Context,
  mode: OcMode,
  slots: { slot0: number; slot1: number; slot2: number; slot3: number; slot4: number },
  log: (line: string) => void,
): Ft8725PatchResult {
  // Build internal hz array matching the original FT module layout:
  // mode 2: [h0(60), h2(120)]
  // mode 3: [h0(60), h1(90), h2(120)]
  // mode 5: [h0(60), h1(90), h2(120), h3(30), h4(144)]
  const hz =
    mode === "2"
      ? [slots.slot1, slots.slot3]
      : mode === "3"
        ? [slots.slot1, slots.slot2, slots.slot3]
        : [slots.slot1, slots.slot2, slots.slot3, slots.slot0, slots.slot4];

  if (hz.some((h) => !Number.isInteger(h) || h < 30 || h > 240)) {
    throw new Error("Hz harus bilangan bulat dalam rentang 30–240 Hz");
  }
  const orderedHz = mode === "5" ? [hz[3], hz[0], hz[1], hz[2], hz[4]] : [...hz];
  if (orderedHz.some((h, i) => i > 0 && h <= orderedHz[i - 1])) {
    throw new Error("Hz harus berurutan naik (contoh: 30 < 60 < 90 < 120 < 144)");
  }
  if (new Set(hz).size !== hz.length) {
    throw new Error("Semua angka Hz harus berbeda");
  }

  const { img, big, lens, blocks, ents, ei } = ctx;
  let ko: Uint8Array;
  let info: SlotPatchInfo[];
  let f: number;

  if (hz.length === 5) {
    ({ ko, info, f } = patch5(ctx.ko, hz));
  } else {
    const two = hz.length === 2;
    ko = (two ? to2 : to3)(ctx.ko.slice());
    const cs = [0, 1].map((x) => readSlot(ko, x));
    const ha = hz[0];
    const hb = two ? null : hz[1];
    const hc = hz[hz.length - 1];
    const m = cs[0];
    f = 1;
    const checks: Array<[number, number]> = two
      ? [
          [ha, 0],
          [hc, 1],
        ]
      : [
          [ha, 0],
          [hb!, 0],
          [hc, 1],
        ];
    for (const [h, x] of checks) {
      const c = cs[x];
      const need = (c.ht * (c.vd + c.vt - c.vse + c.vse - c.vss + 32) * h) / (STOCK_CLOCK[x] * 1000);
      if (need > 1.0005 && need > f) f = need;
    }
    const keep = (k: number, h: number): SlotPatchInfo =>
      f === 1 && h === cs[k].hz && cs[k].clock === STOCK_CLOCK[k]
        ? {
            hz: h,
            vfp: cs[k].vss - cs[k].vd,
            clock: cs[k].clock,
            dr: u32(ko, EXT[k] + 8),
          }
        : setSlot(ko, k, h, f, cs[k]);

    const A = keep(0, ha);
    const C = keep(1, hc);
    info = [A, C];
    if (!two) {
      const vbp = m.vt - m.vse;
      const vsa = m.vse - m.vss;
      const vt = Math.round((A.clock * 1000) / (m.ht * hb!));
      const vse = vt - vbp;
      const vss = vse - vsa;
      if (vss - m.vd < 32 || vt > 65535) {
        throw new Error("Slot 2 di luar batas timing FT8725");
      }
      [vss, vse, vt].forEach((v, k) => {
        w32(ko, VT3[k], (0x52800008 | (v << 5)) >>> 0);
      });
      info = [A, { hz: hb!, vfp: vss - m.vd, clock: A.clock, dr: A.dr }, C];
    }
    EXT.forEach((e) => w32(ko, e + 0x84, hc));
  }

  const changedIndices: number[] = [];
  for (let i = 0; i < FT8725_KO_LEN; i++) {
    if (ko[i] !== ctx.ko[i]) changedIndices.push(i);
  }
  if (changedIndices.length === 0) {
    throw new Error("Tidak ada perubahan pada modul panel");
  }

  const bigCopy = big.slice();
  bigCopy.set(ko, ctx.koOff);
  const t0 = Math.floor((ctx.koOff + changedIndices[0]) / BS);
  const t1 = Math.floor((ctx.koOff + changedIndices[changedIndices.length - 1]) / BS);
  const parts: Uint8Array[] = [];
  blocks.forEach(([s, sz], i) => {
    if (i >= t0 && i <= t1) {
      const raw = bigCopy.subarray(i * BS, i * BS + lens[i]);
      const c = lz4Enc(raw);
      const chk = new Uint8Array(BS);
      const decLen = lz4Dec(c, 0, c.length, chk, 0);
      if (decLen !== raw.length || chk.subarray(0, raw.length).some((v, k) => v !== raw[k])) {
        throw new Error("Verifikasi kompresi LZ4 gagal");
      }
      log(`Blok ${i}: ${sz.toLocaleString()} → ${c.length.toLocaleString()} byte`);
      parts.push(c);
    } else {
      parts.push(img.subarray(s, s + sz));
    }
  });

  const frag = new Uint8Array(4 + parts.reduce((a, b) => a + 4 + b.length, 0));
  frag.set(LZ4_MAGIC, 0);
  let o = 4;
  for (const b of parts) {
    w32(frag, o, b.length);
    frag.set(b, o + 4);
    o += 4 + b.length;
  }

  const delta = frag.length - ents[ei].size;
  const newR = ctx.rsz + delta;
  const pf = PAGE + ents[ei].off;
  const out = new Uint8Array(img.length);
  out.set(img.subarray(0, PAGE));
  w32(out, 24, newR);
  out.set(img.subarray(PAGE, pf), PAGE);
  out.set(frag, pf);

  const after = ents[ei].off + ents[ei].size;
  out.set(img.subarray(PAGE + after, PAGE + ctx.rsz), PAGE + after + delta);
  const dtbO = PAGE + alignPage(ctx.rsz);
  const nDtb = PAGE + alignPage(newR);
  out.set(img.subarray(dtbO, dtbO + ctx.dtbsz), nDtb);

  const oT = ctx.tOff;
  const nT = nDtb + alignPage(ctx.dtbsz);
  const tab = img.slice(oT, oT + ctx.tsz);
  for (let i = 0; i < ctx.en; i++) {
    const q = i * ctx.es;
    if (i === ei) w32(tab, q, frag.length);
    else if (ents[i].off >= after) w32(tab, q + 4, ents[i].off + delta);
  }
  out.set(tab, nT);
  if (ctx.bsz) {
    const oB = oT + alignPage(ctx.tsz);
    out.set(img.subarray(oB, oB + ctx.bsz), nT + alignPage(ctx.tsz));
  }

  const hasAvbFooter = String.fromCharCode(...img.subarray(img.length - 64, img.length - 60)) === "AVBf";
  const end = nT + alignPage(ctx.tsz) + (ctx.bsz ? alignPage(ctx.bsz) : 0);
  if (end > img.length - (hasAvbFooter ? PAGE : 0)) {
    throw new Error("Image hasil tidak muat di ukuran partisi");
  }
  if (hasAvbFooter) {
    const ft = img.length - 64;
    const be = (off: number) => new DataView(img.buffer, img.byteOffset).getUint32(off + 4);
    const vo = be(ft + 20);
    const vs = be(ft + 28);
    if (end + vs > img.length - PAGE) {
      throw new Error("Image hasil tidak muat (vbmeta)");
    }
    out.set(img.subarray(img.length - PAGE), img.length - PAGE);
    out.set(img.subarray(vo, vo + vs), end);
    const dv = new DataView(out.buffer);
    dv.setUint32(ft + 16, end);
    dv.setUint32(ft + 24, end);
  }

  log(
    `Ukuran image tetap ${out.length.toLocaleString()} byte (footer AVB ${hasAvbFooter ? "dipertahankan" : "tidak ada"})`,
  );

  const orderedInfo =
    mode === "5" ? [info[3], info[0], info[1], info[2], info[4]] : info;

  return {
    out,
    info: orderedInfo,
    orderedHz,
    factor: f,
    filename: `OFox_ft8725_${orderedHz.join("-")}hz.img`,
    hasAvbFooter,
  };
}
