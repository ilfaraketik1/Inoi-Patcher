package com.driver.patcher.core

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Native Kotlin port of the INOI A75 Elegance (OFox FT8725 / panel-truly-ft8725-vdo-m9903.ko)
 * refresh-rate patcher from Refresh_Patcher_Gabungan_761de6cb.html.
 * Strictly contains only INOI FT8725 logic (no Advan X1 / ICNL9922 code).
 */
object Ft8725OcPatcher {
    private const val PAGE = 4096
    private const val BS = 8 shl 20
    private val LZ4_MAGIC = byteArrayOf(0x02, 0x21, 0x4c, 0x18)

    private val MODE = intArrayOf(0x24788, 0x24800)
    private val EXT = intArrayOf(0x6b28, 0x159d0)
    private val CMP = intArrayOf(0x1878, 0x1894)
    private val STOCK_CLOCK = intArrayOf(351221, 351568)
    private const val STOCK_RATE = 930
    private val VT3 = intArrayOf(8276, 8284, 8292)
    private val V5 = mapOf(
        "90" to intArrayOf(8208, 8216, 8224),
        "30" to intArrayOf(8252, 8260, 8268),
        "144" to intArrayOf(8296, 8304, 8312),
    )

    const val KO_NAME = "panel-truly-ft8725-vdo-m9903.ko"
    const val KO_LEN = 237600

    private data class DiffEntry(val offset: Int, val origHex: String, val newHex: String)

    private val DIFF = listOf(
        DiffEntry(6296, "610100", "41ffff"),
        DiffEntry(8152, "1400009083", "f30301aa60"),
        DiffEntry(8159, "39f30301aa00", "f90100009021"),
        DiffEntry(8167, "9001", "9100"),
        DiffEntry(8171, "90", "94"),
        DiffEntry(8173, "00", "06"),
        DiffEntry(8175, "912100", "b4f503"),
        DiffEntry(8179, "918289805200000094880240", "aa0000009408098052a8fa00"),
        DiffEntry(8192, "1f0500716102005408", "e00313aae10315aa00"),
        DiffEntry(8203, "900801", "946002"),
        DiffEntry(8207, "b90a05", "f90100"),
        DiffEntry(8211, "515f69267168", "902100009100"),
        DiffEntry(8219, "540900", "948004"),
        DiffEntry(8223, "902801", "b4f503"),
        DiffEntry(8227, "7909", "aa00"),
        DiffEntry(8231, "90290140b92b05", "9408088052a8fa"),
        DiffEntry(8239, "517fd91071690500545f692671a90500547fd9107168", "39e00313aae10315aa00000094600240f90100009021"),
        DiffEntry(8263, "5408", "9100"),
        DiffEntry(8267, "900901", "940003"),
        DiffEntry(8271, "79600240f9140000909402", "b4f50300aa88a18152a822"),
        DiffEntry(8283, "91e10314aa0000", "79c8a18152a826"),
        DiffEntry(8291, "94000500b4f503", "7948a58152a82a"),
        DiffEntry(8299, "aa", "79"),
        DiffEntry(8305, "09", "08"),
        DiffEntry(8308, "e00313aae1", "a8fa0039e0"),
        DiffEntry(8314, "15", "13"),
        DiffEntry(8316, "a8fa0039", "e10315aa"),
        DiffEntry(8324, "600240f91400009094020091e10314aa00000094400500b4f50300aa0000009408088052e0", "a80880d2c813c0f260008052686200f9f44f42a9f65741a9fd7bc3a85e8e5ff8bf2303d5c0"),
        DiffEntry(8362, "13aae10315aaa8fa003900000094a80880d2c813c0f220008052686200f9f44f42a9f65741a9fd7bc3a85e8e5ff8bf23", "5fd660018012f44f42a9f65741a9fd7bc3a85e8e5ff8bf2303d5c0035fd61f2003d51f2003d51f2003d51f2003d51f20"),
        DiffEntry(8412, "c0035fd60c000090890100795f692671a8faff540a000090480100797fd9107169faff54d4ffff17680240f9930a4079961e4079e00314aa150d40f90000009401000090e403002a21000091e00315aae203132ae303162a0000009460018012e3ffff17680240f9930a4079961e4079e00314aa150d40f90000009401000090e403002a21000091e00315aae203132ae303162a0000009460018012d4ffff17", "1f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d5"),
        DiffEntry(163240, "d8", "e0"),
        DiffEntry(163252, "3c", "3d"),
        DiffEntry(163256, "040000", "28dd01"),
        DiffEntry(163264, "dc", "e4"),
        DiffEntry(163272, "16", "15"),
        DiffEntry(163276, "3c", "3d"),
        DiffEntry(163280, "040000", "28dd01"),
        DiffEntry(163288, "e4", "e8"),
        DiffEntry(163296, "13", "1b"),
        DiffEntry(163300, "3e", "69"),
        DiffEntry(163304, "4c01", "0000"),
        DiffEntry(163312, "e8", "f4"),
        DiffEntry(163320, "13", "1b"),
        DiffEntry(163324, "3e", "6b"),
        DiffEntry(163328, "9a01", "0000"),
        DiffEntry(163336, "ec0f", "0810"),
        DiffEntry(163344, "15", "1b"),
        DiffEntry(163348, "3e", "6c"),
        DiffEntry(163352, "4c01", "0000"),
        DiffEntry(163360, "f00f", "1010"),
        DiffEntry(163368, "15", "13"),
        DiffEntry(163372, "3e", "3d"),
        DiffEntry(163376, "9a0100", "a0dd01"),
        DiffEntry(163384, "f80f", "1410"),
        DiffEntry(163392, "1b", "15"),
        DiffEntry(163396, "52", "3d"),
        DiffEntry(163400, "000000", "a0dd01"),
        DiffEntry(163408, "fc0f", "1810"),
        DiffEntry(163416, "16", "1b"),
        DiffEntry(163420, "3c", "69"),
        DiffEntry(163424, "04", "00"),
        DiffEntry(163432, "08", "24"),
        DiffEntry(163440, "13", "1b"),
        DiffEntry(163444, "3d", "6b"),
        DiffEntry(163448, "60ef", "0000"),
        DiffEntry(163456, "0c", "38"),
        DiffEntry(163464, "1d", "1b"),
        DiffEntry(163468, "3d", "6c"),
        DiffEntry(163472, "60ef", "0000"),
        DiffEntry(163480, "1c", "40"),
        DiffEntry(163496, "36", "28"),
        DiffEntry(163504, "20", "44"),
        DiffEntry(163512, "1c", "15"),
        DiffEntry(163520, "36", "28"),
        DiffEntry(163528, "24", "48"),
        DiffEntry(163536, "13", "1b"),
        DiffEntry(163540, "3d", "69"),
        DiffEntry(163544, "64ef", "0000"),
        DiffEntry(163552, "28", "6c"),
        DiffEntry(163560, "1d", "1b"),
        DiffEntry(163564, "3d", "6b"),
        DiffEntry(163568, "64ef", "0000"),
        DiffEntry(163576, "48", "80"),
        DiffEntry(163584, "13", "1b"),
        DiffEntry(163588, "3d", "6c"),
        DiffEntry(163592, "a4dd01", "000000"),
        DiffEntry(163608, "1c01", "0000"),
        DiffEntry(163612, "3d02", "0000"),
        DiffEntry(163616, "a4dd01", "000000"),
        DiffEntry(163632, "1301", "0000"),
        DiffEntry(163636, "3d02", "0000"),
        DiffEntry(163640, "28dd01", "000000"),
        DiffEntry(163656, "1501", "0000"),
        DiffEntry(163660, "3d02", "0000"),
        DiffEntry(163664, "28dd01", "000000"),
        DiffEntry(163680, "1b01", "0000"),
        DiffEntry(163684, "6902", "0000"),
        DiffEntry(163704, "1b01", "0000"),
        DiffEntry(163708, "6b02", "0000"),
        DiffEntry(163728, "1b01", "0000"),
        DiffEntry(163732, "6c02", "0000"),
        DiffEntry(163752, "1301", "0000"),
        DiffEntry(163756, "3d02", "0000"),
        DiffEntry(163760, "a0dd01", "000000"),
        DiffEntry(163776, "1501", "0000"),
        DiffEntry(163780, "3d02", "0000"),
        DiffEntry(163784, "a0dd01", "000000"),
        DiffEntry(163800, "1b01", "0000"),
        DiffEntry(163804, "6902", "0000"),
        DiffEntry(163824, "1b01", "0000"),
        DiffEntry(163828, "6b02", "0000"),
        DiffEntry(163848, "1b01", "0000"),
        DiffEntry(163852, "6c02", "0000"),
        DiffEntry(163872, "1301", "0000"),
        DiffEntry(163876, "3d02", "0000"),
        DiffEntry(163880, "2cdd01", "000000"),
        DiffEntry(163896, "1c01", "0000"),
        DiffEntry(163900, "3d02", "0000"),
        DiffEntry(163904, "2cdd01", "000000"),
        DiffEntry(163920, "1301", "0000"),
        DiffEntry(163924, "3d02", "0000"),
        DiffEntry(163928, "aedd01", "000000"),
        DiffEntry(163944, "1c01", "0000"),
        DiffEntry(163948, "3d02", "0000"),
        DiffEntry(163952, "aedd01", "000000"),
        DiffEntry(163968, "1b01", "0000"),
        DiffEntry(163972, "6a02", "0000"),
        DiffEntry(163992, "1301", "0000"),
        DiffEntry(163996, "3e02", "0000"),
        DiffEntry(164000, "cb", "00"),
        DiffEntry(164016, "1501", "0000"),
        DiffEntry(164020, "3e02", "0000"),
        DiffEntry(164024, "cb", "00"),
        DiffEntry(164040, "1b01", "0000"),
        DiffEntry(164044, "5602", "0000"),
        DiffEntry(164064, "1b01", "0000"),
        DiffEntry(164068, "6a02", "0000"),
        DiffEntry(164088, "1301", "0000"),
        DiffEntry(164092, "3e02", "0000"),
        DiffEntry(164096, "cb", "00"),
        DiffEntry(164112, "1501", "0000"),
        DiffEntry(164116, "3e02", "0000"),
        DiffEntry(164120, "cb", "00"),
        DiffEntry(164136, "1b01", "0000"),
        DiffEntry(164140, "6d02", "0000"),
    )

    private val DIFF5 = listOf(
        DiffEntry(6296, "610100", "4bffff"),
        DiffEntry(8152, "1400009083024039f30301aa00", "f30301aa010000902100009135"),
        DiffEntry(8167, "90010000900000", "940809805288fa"),
        DiffEntry(8175, "9121", "3901"),
        DiffEntry(8179, "918289805200", "902100009130"),
        DiffEntry(8188, "880240391f05", "0808805288fa"),
        DiffEntry(8195, "716102", "390100"),
        DiffEntry(8199, "5408", "9021"),
        DiffEntry(8203, "90080140b90a0500515f692671680000540900", "912b000094c874825288220079087582528826"),
        DiffEntry(8223, "90280100790900", "7988788252882a"),
        DiffEntry(8231, "90290140b92b05", "790808805288fa"),
        DiffEntry(8239, "517fd910716905", "39010000902100"),
        DiffEntry(8247, "545f692671a90500547fd91071680000540800", "9120000094c874825288220079087582528826"),
        DiffEntry(8267, "9009010079600240f9140000909402", "7988788252882a00790808805288fa"),
        DiffEntry(8283, "91e10314aa00", "390100009021"),
        DiffEntry(8291, "940005", "911500"),
        DiffEntry(8295, "b4f50300aa0000", "94883881528822"),
        DiffEntry(8303, "94080980", "79c83881"),
        DiffEntry(8308, "e00313aae10315aaa8fa", "88260079483c8152882a"),
        DiffEntry(8319, "3900000094600240f91400009094020091e10314aa0000", "790808805288fa0039a80880d2c813c0f2a00080526862"),
        DiffEntry(8343, "94400500b4f50300aa0000009408088052e00313aae1", "f9f44f42a9f65741a9fd7bc3a85e8e5ff8bf2303d5c0"),
        DiffEntry(8366, "15aaa8fa003900000094a80880d2c813c0f220", "5fd660018012f9ffff17f5031eaa600240f900"),
        DiffEntry(8386, "8052686200f9", "009460ffffb4"),
        DiffEntry(8393, "4f42a9f65741a9fd7bc3a85e8e5ff8bf2303d5c003", "0300aa00000094e00313aae10314aa00000094a002"),
        DiffEntry(8416, "0c000090890100795f692671a8faff540a000090480100797fd9107169faff54d4ffff17680240f9930a4079961e4079e00314aa150d40f90000009401000090e403002a21000091e00315aae203132ae303162a0000009460018012e3ffff17680240f9930a4079961e4079e00314aa150d40f90000009401000090e403002a21000091e00315aae203132ae303162a0000009460018012d4ffff17", "1f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d51f2003d5"),
        DiffEntry(163240, "d8", "dc"),
        DiffEntry(163252, "3c", "3d"),
        DiffEntry(163256, "040000", "28dd01"),
        DiffEntry(163264, "dc", "e0"),
        DiffEntry(163272, "16", "15"),
        DiffEntry(163276, "3c", "3d"),
        DiffEntry(163280, "040000", "28dd01"),
        DiffEntry(163288, "e4", "f0"),
        DiffEntry(163300, "3e", "3d"),
        DiffEntry(163304, "4c0100", "a0dd01"),
        DiffEntry(163312, "e8", "f4"),
        DiffEntry(163320, "13", "15"),
        DiffEntry(163324, "3e", "3d"),
        DiffEntry(163328, "9a0100", "a0dd01"),
        DiffEntry(163336, "ec0f", "0410"),
        DiffEntry(163344, "15", "13"),
        DiffEntry(163348, "3e", "3d"),
        DiffEntry(163352, "4c0100", "28dd01"),
        DiffEntry(163360, "f00f", "0810"),
        DiffEntry(163372, "3e", "3d"),
        DiffEntry(163376, "9a0100", "28dd01"),
        DiffEntry(163384, "f80f", "3010"),
        DiffEntry(163392, "1b", "13"),
        DiffEntry(163396, "52", "3d"),
        DiffEntry(163400, "000000", "28dd01"),
        DiffEntry(163408, "fc0f", "3410"),
        DiffEntry(163416, "16", "15"),
        DiffEntry(163420, "3c", "3d"),
        DiffEntry(163424, "040000", "28dd01"),
        DiffEntry(163432, "08", "5c"),
        DiffEntry(163448, "60ef00", "a0dd01"),
        DiffEntry(163456, "0c", "60"),
        DiffEntry(163464, "1d", "15"),
        DiffEntry(163472, "60ef00", "a0dd01"),
        DiffEntry(163480, "1c", "c0"),
        DiffEntry(163488, "13", "1b"),
        DiffEntry(163492, "3d", "69"),
        DiffEntry(163496, "36dd01", "000000"),
        DiffEntry(163504, "20", "cc"),
        DiffEntry(163512, "1c", "1b"),
        DiffEntry(163516, "3d", "6b"),
        DiffEntry(163520, "36dd01", "000000"),
        DiffEntry(163528, "24", "d8"),
        DiffEntry(163536, "13", "1b"),
        DiffEntry(163540, "3d", "6c"),
        DiffEntry(163544, "64ef", "0000"),
        DiffEntry(163560, "1d01", "0000"),
        DiffEntry(163564, "3d02", "0000"),
        DiffEntry(163568, "64ef", "0000"),
        DiffEntry(163584, "1301", "0000"),
        DiffEntry(163588, "3d02", "0000"),
        DiffEntry(163592, "a4dd01", "000000"),
        DiffEntry(163608, "1c01", "0000"),
        DiffEntry(163612, "3d02", "0000"),
        DiffEntry(163616, "a4dd01", "000000"),
        DiffEntry(163632, "1301", "0000"),
        DiffEntry(163636, "3d02", "0000"),
        DiffEntry(163640, "28dd01", "000000"),
        DiffEntry(163656, "1501", "0000"),
        DiffEntry(163660, "3d02", "0000"),
        DiffEntry(163664, "28dd01", "000000"),
        DiffEntry(163680, "1b01", "0000"),
        DiffEntry(163684, "6902", "0000"),
        DiffEntry(163704, "1b01", "0000"),
        DiffEntry(163708, "6b02", "0000"),
        DiffEntry(163728, "1b01", "0000"),
        DiffEntry(163732, "6c02", "0000"),
        DiffEntry(163752, "1301", "0000"),
        DiffEntry(163756, "3d02", "0000"),
        DiffEntry(163760, "a0dd01", "000000"),
        DiffEntry(163776, "1501", "0000"),
        DiffEntry(163780, "3d02", "0000"),
        DiffEntry(163784, "a0dd01", "000000"),
        DiffEntry(163800, "1b01", "0000"),
        DiffEntry(163804, "6902", "0000"),
        DiffEntry(163824, "1b01", "0000"),
        DiffEntry(163828, "6b02", "0000"),
        DiffEntry(163848, "1b01", "0000"),
        DiffEntry(163852, "6c02", "0000"),
        DiffEntry(163872, "1301", "0000"),
        DiffEntry(163876, "3d02", "0000"),
        DiffEntry(163880, "2cdd01", "000000"),
        DiffEntry(163896, "1c01", "0000"),
        DiffEntry(163900, "3d02", "0000"),
        DiffEntry(163904, "2cdd01", "000000"),
        DiffEntry(163920, "1301", "0000"),
        DiffEntry(163924, "3d02", "0000"),
        DiffEntry(163928, "aedd01", "000000"),
        DiffEntry(163944, "1c01", "0000"),
        DiffEntry(163948, "3d02", "0000"),
        DiffEntry(163952, "aedd01", "000000"),
        DiffEntry(163968, "1b01", "0000"),
        DiffEntry(163972, "6a02", "0000"),
        DiffEntry(163992, "1301", "0000"),
        DiffEntry(163996, "3e02", "0000"),
        DiffEntry(164000, "cb", "00"),
        DiffEntry(164016, "1501", "0000"),
        DiffEntry(164020, "3e02", "0000"),
        DiffEntry(164024, "cb", "00"),
        DiffEntry(164040, "1b01", "0000"),
        DiffEntry(164044, "5602", "0000"),
        DiffEntry(164064, "1b01", "0000"),
        DiffEntry(164068, "6a02", "0000"),
        DiffEntry(164088, "1301", "0000"),
        DiffEntry(164092, "3e02", "0000"),
        DiffEntry(164096, "cb", "00"),
        DiffEntry(164112, "1501", "0000"),
        DiffEntry(164116, "3e02", "0000"),
        DiffEntry(164120, "cb", "00"),
        DiffEntry(164136, "1b01", "0000"),
        DiffEntry(164140, "6d02", "0000"),
    )

    data class SlotTiming(
        val hz: Int,
        val clock: Long,
        val ht: Int,
        val vd: Int,
        val vss: Int,
        val vse: Int,
        val vt: Int,
    )

    data class SlotInfo(val hz: Int, val vfp: Int, val clock: Long, val dr: Long)

    data class ContextData(
        val img: ByteArray,
        val rsz: Int,
        val dtbsz: Int,
        val tsz: Int,
        val en: Int,
        val es: Int,
        val bsz: Int,
        val tOff: Int,
        val ents: List<Pair<Int, Int>>,
        val ei: Int,
        val blocks: List<Pair<Int, Int>>,
        val big: ByteArray,
        val lens: IntArray,
        val koOff: Int,
        val ko: ByteArray,
        val cur: IntArray,
        val hz3: Int,
        val detectedMode: Int,
        val extra30: Int,
        val extra144: Int,
    )

    data class Result(
        val info: List<SlotInfo>,
        val orderedHz: List<Int>,
        val factor: Double,
        val sizeBytes: Int,
        val hasAvbFooter: Boolean,
    )

    private fun alignPage(x: Int): Int = ceil(x.toDouble() / PAGE).toInt() * PAGE
    private fun u16(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8)
    private fun u32(b: ByteArray, o: Int): Long =
        ((b[o].toLong() and 0xffL) or
            ((b[o + 1].toLong() and 0xffL) shl 8) or
            ((b[o + 2].toLong() and 0xffL) shl 16) or
            ((b[o + 3].toLong() and 0xffL) shl 24)) and 0xffffffffL

    private fun w16(b: ByteArray, o: Int, v: Int) {
        b[o] = (v and 0xff).toByte()
        b[o + 1] = ((v ushr 8) and 0xff).toByte()
    }

    private fun w32(b: ByteArray, o: Int, v: Long) {
        b[o] = (v and 0xffL).toByte()
        b[o + 1] = ((v ushr 8) and 0xffL).toByte()
        b[o + 2] = ((v ushr 16) and 0xffL).toByte()
        b[o + 3] = ((v ushr 24) and 0xffL).toByte()
    }

    private fun hexBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }

    private fun isLz4(b: ByteArray, o: Int): Boolean =
        o + 4 <= b.size && LZ4_MAGIC.indices.all { b[o + it] == LZ4_MAGIC[it] }

    private fun lz4Dec(src: ByteArray, s: Int, e: Int, out: ByteArray, oStart: Int): Int {
        var i = s
        var o = oStart
        while (i < e) {
            val t = src[i++].toInt() and 0xff
            var l = t ushr 4
            if (l == 15) {
                var b: Int
                do {
                    b = src[i++].toInt() and 0xff
                    l += b
                } while (b == 255)
            }
            System.arraycopy(src, i, out, o, l)
            i += l
            o += l
            if (i >= e) break
            val off = (src[i].toInt() and 0xff) or ((src[i + 1].toInt() and 0xff) shl 8)
            i += 2
            var m = t and 15
            if (m == 15) {
                var b: Int
                do {
                    b = src[i++].toInt() and 0xff
                    m += b
                } while (b == 255)
            }
            m += 4
            var p = o - off
            repeat(m) { out[o++] = out[p++] }
        }
        return o
    }

    private fun lz4Enc(src: ByteArray): ByteArray {
        val n = src.size
        val out = ByteArray(n + (n / 255) + 64)
        var op = 0
        var anchor = 0
        var i = 0
        val ht = IntArray(1 shl 16) { -1 }

        fun emit(ls: Int, le: Int, off: Int, ml: Int) {
            val ll = le - ls
            var tk = min(ll, 15) shl 4
            if (ml > 0) tk = tk or min(ml - 4, 15)
            out[op++] = tk.toByte()
            if (ll >= 15) {
                var r = ll - 15
                while (r >= 255) {
                    out[op++] = 255.toByte()
                    r -= 255
                }
                out[op++] = r.toByte()
            }
            System.arraycopy(src, ls, out, op, ll)
            op += ll
            if (ml > 0) {
                out[op++] = (off and 255).toByte()
                out[op++] = (off ushr 8).toByte()
                if (ml - 4 >= 15) {
                    var r = ml - 19
                    while (r >= 255) {
                        out[op++] = 255.toByte()
                        r -= 255
                    }
                    out[op++] = r.toByte()
                }
            }
        }

        fun readIntLE(p: Int): Int =
            (src[p].toInt() and 0xff) or
                ((src[p + 1].toInt() and 0xff) shl 8) or
                ((src[p + 2].toInt() and 0xff) shl 16) or
                ((src[p + 3].toInt() and 0xff) shl 24)

        while (i < n - 12) {
            val v = readIntLE(i)
            val h = (v * -1640531535) ushr 16 // 2654435761u.toInt()
            val r = ht[h]
            ht[h] = i
            if (r >= 0 && i - r <= 65535 && readIntLE(r) == v) {
                var m = 4
                val mx = n - 5 - i
                while (m < mx && src[r + m] == src[i + m]) m++
                emit(anchor, i, i - r, m)
                i += m
                anchor = i
            } else {
                i++
            }
        }
        emit(anchor, n, 0, 0)
        return out.copyOf(op)
    }

    private fun readSlot(ko: ByteArray, s: Int): SlotTiming {
        val m = MODE[s]
        val clock = u32(ko, m)
        val hd = u16(ko, m + 4)
        val ht = u16(ko, m + 10)
        val vd = u16(ko, m + 14)
        val vss = u16(ko, m + 16)
        val vse = u16(ko, m + 18)
        val vt = u16(ko, m + 20)
        if (hd != 1080 || ht != 1158 || vd != 2460) {
            throw PatchException("Modul panel tidak dikenal (timing mode FT8725 tidak cocok)")
        }
        val w = u32(ko, CMP[s])
        val mask = (0xfffL shl 10).inv() and 0xffffffffL
        if ((w and mask) != ((0x7100001fL or (w and 0x3e0L)) and 0xffffffffL)) {
            throw PatchException("Modul panel tidak dikenal (kode pembanding FT8725 beda)")
        }
        val hz = (clock.toDouble() * 1000.0 / (ht * vt)).roundToInt()
        if (hz != ((w ushr 10) and 0xfffL).toInt()) {
            throw PatchException("Slot ${s + 1} tidak konsisten")
        }
        if (abs(u32(ko, EXT[s] + 4) * 2L - u32(ko, EXT[s] + 8)) > 1L) {
            throw PatchException("Slot ${s + 1}: ext_params tidak cocok")
        }
        return SlotTiming(hz, clock, ht, vd, vss, vse, vt)
    }

    private fun setSlot(ko: ByteArray, s: Int, hz: Int, f: Double, c: SlotTiming): SlotInfo {
        val vbp = c.vt - c.vse
        val vsa = c.vse - c.vss
        val vmin = c.vd + vsa + vbp + 32
        var clock = (STOCK_CLOCK[s] * f).roundToInt().toLong()
        var vt = (clock.toDouble() * 1000.0 / (c.ht * hz)).roundToInt()
        if (vt < vmin) {
            vt = vmin
            clock = (c.ht.toDouble() * vt * hz / 1000.0).roundToInt().toLong()
        }
        if (vt > 65535) {
            vt = 65535
            clock = (c.ht.toDouble() * vt * hz / 1000.0).roundToInt().toLong()
        }
        val dr = (STOCK_RATE * f).roundToInt().toLong()
        val vse = vt - vbp
        val vss = vse - vsa
        val vfp = vss - c.vd
        w32(ko, MODE[s], clock)
        w16(ko, MODE[s] + 16, vss)
        w16(ko, MODE[s] + 18, vse)
        w16(ko, MODE[s] + 20, vt)
        w32(ko, EXT[s] + 4, (dr.toDouble() / 2.0).roundToInt().toLong())
        w32(ko, EXT[s] + 8, dr)
        val cleared = u32(ko, CMP[s]) and ((0xfffL shl 10).inv() and 0xffffffffL)
        w32(ko, CMP[s], cleared or (hz.toLong() shl 10))
        return SlotInfo(hz, vfp, clock, dr)
    }

    private fun applyDiff(ko: ByteArray, list: List<DiffEntry>, useNew: Boolean) {
        for (e in list) {
            val bytes = hexBytes(if (useNew) e.newHex else e.origHex)
            System.arraycopy(bytes, 0, ko, e.offset, bytes.size)
        }
    }

    private fun is5(ko: ByteArray): Boolean {
        val skip = V5.values.flatMap { arr -> arr.flatMap { o -> listOf(o, o + 1, o + 2, o + 3) } }.toSet()
        return DIFF5.all { e ->
            val y = hexBytes(e.newHex)
            y.indices.all { k -> (e.offset + k) in skip || ko[e.offset + k] == y[k] }
        }
    }

    private fun un5(ko: ByteArray) {
        if (is5(ko)) applyDiff(ko, DIFF5, useNew = false)
    }

    private fun hz5(ko: ByteArray, key: String, s: Int): Int {
        val vt = ((u32(ko, V5.getValue(key)[2]) ushr 5) and 0xffffL).toInt()
        return (u32(ko, MODE[s]).toDouble() * 1000.0 / (1158 * vt)).roundToInt()
    }

    private fun is3(ko: ByteArray): Boolean {
        if (is5(ko)) return false
        val skip = VT3.flatMap { o -> listOf(o, o + 1, o + 2, o + 3) }.toSet()
        var orig = true
        var patched = true
        for (e in DIFF) {
            val x = hexBytes(e.origHex)
            val y = hexBytes(e.newHex)
            for (k in x.indices) {
                if ((e.offset + k) in skip) continue
                if (ko[e.offset + k] != x[k]) orig = false
                if (ko[e.offset + k] != y[k]) patched = false
            }
        }
        if (patched) return true
        if (orig) return false
        throw PatchException("Modul panel FT8725 tidak dikenal (kode beda)")
    }

    private fun hz3(ko: ByteArray): Int {
        if (is5(ko)) return hz5(ko, "90", 0)
        if (!is3(ko)) return 90
        val vt = ((u32(ko, VT3[2]) ushr 5) and 0xffffL).toInt()
        return (u32(ko, MODE[0]).toDouble() * 1000.0 / (1158 * vt)).roundToInt()
    }

    fun analyze(img: ByteArray): ContextData {
        val magic = String(img, 0, min(8, img.size), Charsets.US_ASCII)
        if (magic != "VNDRBOOT") throw PatchException("Bukan image vendor_boot / OFox")
        val ver = u32(img, 8).toInt()
        if (ver != 4) throw PatchException("Hanya header v4 yang didukung (ini v$ver)")

        val rsz = u32(img, 24).toInt()
        val dtbsz = u32(img, 2100).toInt()
        val tsz = u32(img, 2112).toInt()
        val en = u32(img, 2116).toInt()
        val es = u32(img, 2120).toInt()
        val bsz = u32(img, 2124).toInt()
        val tOff = PAGE + alignPage(rsz) + alignPage(dtbsz)
        val ents = (0 until en).map { i ->
            val o = tOff + i * es
            u32(img, o).toInt() to u32(img, o + 4).toInt()
        }

        for (ei in ents.indices) {
            val (esize, eoff) = ents[ei]
            val fo = PAGE + eoff
            if (!isLz4(img, fo)) continue
            val blocks = mutableListOf<Pair<Int, Int>>()
            var p = fo + 4
            while (p + 4 <= fo + esize) {
                val sz = u32(img, p).toInt()
                blocks.add((p + 4) to sz)
                p += 4 + sz
            }
            val big = ByteArray(blocks.size * BS)
            val lens = IntArray(blocks.size)
            blocks.forEachIndexed { idx, (s, sz) ->
                lens[idx] = lz4Dec(img, s, s + sz, big, idx * BS) - idx * BS
            }

            var pos = 0
            var koOff = -1
            while (pos + 110 < big.size && String(big, pos, 6, Charsets.US_ASCII) == "070701") {
                fun h(k: Int) = String(big, pos + 6 + 8 * k, 8, Charsets.US_ASCII).toInt(16)
                val fsz = h(6)
                val nsz = h(11)
                val name = String(big, pos + 110, nsz - 1, Charsets.US_ASCII)
                val p2 = (pos + 110 + nsz + 3) and 3.inv()
                if (name.endsWith(KO_NAME)) {
                    koOff = p2
                    if (fsz != KO_LEN) throw PatchException("Ukuran modul FT8725 berbeda")
                    break
                }
                if (name == "TRAILER!!!") break
                pos = (p2 + fsz + 3) and 3.inv()
            }
            if (koOff < 0) continue

            val ko = big.copyOfRange(koOff, koOff + KO_LEN)
            val five = is5(ko)
            val three = !five && is3(ko)
            val cur = intArrayOf(readSlot(ko, 0).hz, readSlot(ko, 1).hz)
            return ContextData(
                img = img, rsz = rsz, dtbsz = dtbsz, tsz = tsz, en = en, es = es, bsz = bsz,
                tOff = tOff, ents = ents, ei = ei, blocks = blocks, big = big, lens = lens,
                koOff = koOff, ko = ko, cur = cur, hz3 = hz3(ko),
                detectedMode = if (five) 5 else if (three) 3 else 2,
                extra30 = if (five) hz5(ko, "30", 0) else 30,
                extra144 = if (five) hz5(ko, "144", 1) else 144,
            )
        }
        throw PatchException("Modul panel INOI A75 ($KO_NAME) tidak ditemukan di image ini")
    }

    fun patch(
        context: Context,
        inputUri: Uri,
        outputUri: Uri,
        mode: Int,
        slot0: Int,
        slot1: Int,
        slot2: Int,
        slot3: Int,
        slot4: Int,
        log: (String) -> Unit,
    ): Result {
        val img = context.contentResolver.openInputStream(inputUri)?.use { it.readBytes() }
            ?: throw PatchException("Tidak bisa membaca file vendor_boot / OFox")
        val ctx = analyze(img)
        log("Terdeteksi: OFox FT8725 ($KO_NAME)")

        val hz = when (mode) {
            2 -> intArrayOf(slot1, slot3)
            3 -> intArrayOf(slot1, slot2, slot3)
            5 -> intArrayOf(slot1, slot2, slot3, slot0, slot4)
            else -> throw PatchException("Mode slot tidak valid: $mode")
        }
        if (hz.any { it < 30 || it > 240 }) throw PatchException("Hz harus 30–240")
        val ordered = if (mode == 5) listOf(hz[3], hz[0], hz[1], hz[2], hz[4]) else hz.toList()
        if (ordered.zipWithNext().any { (a, b) -> b <= a }) {
            throw PatchException("Hz harus berurutan naik")
        }
        if (hz.toSet().size != hz.size) throw PatchException("Angka Hz harus berbeda")

        val ko = ctx.ko.copyOf()
        var factor = 1.0
        val infoList: List<SlotInfo>

        if (mode == 5) {
            un5(ko)
            if (is3(ko)) applyDiff(ko, DIFF, useNew = false)
            applyDiff(ko, DIFF5, useNew = true)
            val cs = MODE.indices.map { readSlot(ko, it) }
            val tIdx = intArrayOf(0, 0, 1, 0, 1)
            hz.forEachIndexed { i, h ->
                val c = cs[tIdx[i]]
                val need = c.ht.toDouble() * (c.vd + c.vt - c.vse + c.vse - c.vss + 32) * h / (STOCK_CLOCK[tIdx[i]] * 1000.0)
                if (need > 1.0005 && need > factor) factor = need
            }
            val arr = Array<SlotInfo?>(5) { null }
            arr[0] = setSlot(ko, 0, hz[0], factor, cs[0])
            arr[2] = setSlot(ko, 1, hz[2], factor, cs[1])
            fun extra(key: String, idx: Int) {
                val s = tIdx[idx]
                val c = cs[s]
                val h = hz[idx]
                val clock = u32(ko, MODE[s])
                val vbp = c.vt - c.vse
                val vsa = c.vse - c.vss
                val vt = (clock.toDouble() * 1000.0 / (c.ht * h)).roundToInt()
                val vse = vt - vbp
                val vss = vse - vsa
                if (vss - c.vd < 32 || vt > 65535) throw PatchException("$h Hz di luar batas timing")
                val vals = intArrayOf(vss, vse, vt)
                V5.getValue(key).forEachIndexed { k, off ->
                    w32(ko, off, 0x52800008L or (vals[k].toLong() shl 5))
                }
                arr[idx] = SlotInfo(h, vss - c.vd, clock, u32(ko, EXT[s] + 8))
            }
            extra("90", 1)
            extra("30", 3)
            extra("144", 4)
            EXT.forEach { e -> w32(ko, e + 0x84, hz[4].toLong()) }
            infoList = listOf(arr[3]!!, arr[0]!!, arr[1]!!, arr[2]!!, arr[4]!!)
        } else {
            val two = mode == 2
            un5(ko)
            if (two && is3(ko)) applyDiff(ko, DIFF, useNew = false)
            if (!two && !is3(ko)) applyDiff(ko, DIFF, useNew = true)
            val cs = listOf(readSlot(ko, 0), readSlot(ko, 1))
            val ha = hz[0]
            val hb = if (two) null else hz[1]
            val hc = hz.last()
            val checks = if (two) listOf(ha to 0, hc to 1) else listOf(ha to 0, hb!! to 0, hc to 1)
            for ((h, x) in checks) {
                val c = cs[x]
                val need = c.ht.toDouble() * (c.vd + c.vt - c.vse + c.vse - c.vss + 32) * h / (STOCK_CLOCK[x] * 1000.0)
                if (need > 1.0005 && need > factor) factor = need
            }
            fun keep(k: Int, h: Int): SlotInfo =
                if (factor == 1.0 && h == cs[k].hz && cs[k].clock == STOCK_CLOCK[k].toLong()) {
                    SlotInfo(h, cs[k].vss - cs[k].vd, cs[k].clock, u32(ko, EXT[k] + 8))
                } else {
                    setSlot(ko, k, h, factor, cs[k])
                }
            val a = keep(0, ha)
            val c = keep(1, hc)
            infoList = if (two) {
                listOf(a, c)
            } else {
                val m = cs[0]
                val vbp = m.vt - m.vse
                val vsa = m.vse - m.vss
                val vt = (a.clock.toDouble() * 1000.0 / (m.ht * hb!!)).roundToInt()
                val vse = vt - vbp
                val vss = vse - vsa
                if (vss - m.vd < 32 || vt > 65535) throw PatchException("Slot 2 di luar batas timing")
                intArrayOf(vss, vse, vt).forEachIndexed { k, v ->
                    w32(ko, VT3[k], 0x52800008L or (v.toLong() shl 5))
                }
                listOf(a, SlotInfo(hb, vss - m.vd, a.clock, a.dr), c)
            }
            EXT.forEach { e -> w32(ko, e + 0x84, hc.toLong()) }
        }

        val changed = (0 until KO_LEN).filter { ko[it] != ctx.ko[it] }
        if (changed.isEmpty()) throw PatchException("Tidak ada perubahan pada modul panel")

        val big = ctx.big.copyOf()
        System.arraycopy(ko, 0, big, ctx.koOff, KO_LEN)
        val t0 = (ctx.koOff + changed.first()) / BS
        val t1 = (ctx.koOff + changed.last()) / BS
        val fragOut = ByteArrayOutputStream()
        fragOut.write(LZ4_MAGIC)
        ctx.blocks.forEachIndexed { i, (s, sz) ->
            val part = if (i in t0..t1) {
                val raw = big.copyOfRange(i * BS, i * BS + ctx.lens[i])
                val comp = lz4Enc(raw)
                val chk = ByteArray(BS)
                val decLen = lz4Dec(comp, 0, comp.size, chk, 0)
                if (decLen != raw.size || !raw.contentEquals(chk.copyOf(raw.size))) {
                    throw PatchException("Verifikasi kompresi LZ4 gagal")
                }
                log("Blok $i: $sz → ${comp.size} byte")
                comp
            } else {
                img.copyOfRange(s, s + sz)
            }
            val szBuf = ByteArray(4)
            w32(szBuf, 0, part.size.toLong())
            fragOut.write(szBuf)
            fragOut.write(part)
        }

        val frag = fragOut.toByteArray()
        val (origSize, origOff) = ctx.ents[ctx.ei]
        val delta = frag.size - origSize
        val newR = ctx.rsz + delta
        val pf = PAGE + origOff
        val out = ByteArray(img.size)
        System.arraycopy(img, 0, out, 0, PAGE)
        w32(out, 24, newR.toLong())
        System.arraycopy(img, PAGE, out, PAGE, origOff)
        System.arraycopy(frag, 0, out, pf, frag.size)
        val after = origOff + origSize
        System.arraycopy(img, PAGE + after, out, PAGE + after + delta, ctx.rsz - after)

        val dtbO = PAGE + alignPage(ctx.rsz)
        val nDtb = PAGE + alignPage(newR)
        System.arraycopy(img, dtbO, out, nDtb, ctx.dtbsz)

        val oT = ctx.tOff
        val nT = nDtb + alignPage(ctx.dtbsz)
        val tab = img.copyOfRange(oT, oT + ctx.tsz)
        for (i in 0 until ctx.en) {
            val q = i * ctx.es
            if (i == ctx.ei) w32(tab, q, frag.size.toLong())
            else if (ctx.ents[i].second >= after) w32(tab, q + 4, (ctx.ents[i].second + delta).toLong())
        }
        System.arraycopy(tab, 0, out, nT, ctx.tsz)
        if (ctx.bsz > 0) {
            val oB = oT + alignPage(ctx.tsz)
            System.arraycopy(img, oB, out, nT + alignPage(ctx.tsz), ctx.bsz)
        }

        val hasAvb = img.size >= 64 && String(img, img.size - 64, 4, Charsets.US_ASCII) == "AVBf"
        val end = nT + alignPage(ctx.tsz) + (if (ctx.bsz > 0) alignPage(ctx.bsz) else 0)
        if (end > img.size - if (hasAvb) PAGE else 0) {
            throw PatchException("Image hasil tidak muat di ukuran partisi")
        }
        if (hasAvb) {
            val ft = img.size - 64
            val dvIn = ByteBuffer.wrap(img).order(ByteOrder.BIG_ENDIAN)
            val vo = dvIn.getInt(ft + 20 + 4)
            val vs = dvIn.getInt(ft + 28 + 4)
            if (end + vs > img.size - PAGE) throw PatchException("Image hasil tidak muat (vbmeta)")
            System.arraycopy(img, img.size - PAGE, out, img.size - PAGE, PAGE)
            System.arraycopy(img, vo, out, end, vs)
            val dvOut = ByteBuffer.wrap(out).order(ByteOrder.BIG_ENDIAN)
            dvOut.putInt(ft + 16, end)
            dvOut.putInt(ft + 24, end)
        }

        context.contentResolver.openOutputStream(outputUri, "wt")?.use { it.write(out) }
            ?: throw PatchException("Tidak bisa menulis file output")

        log("Ukuran image tetap ${out.size} byte (footer AVB ${if (hasAvb) "dipertahankan" else "tidak ada"})")
        return Result(infoList, ordered, factor, out.size, hasAvb)
    }
}
