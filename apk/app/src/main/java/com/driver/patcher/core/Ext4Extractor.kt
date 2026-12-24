package com.driver.patcher.core

import android.system.Os
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.min

/**
 * Pure Kotlin read-only ext4 extractor for Android arm64 (removes the need for `debugfs`).
 *
 * Extracts:
 *  - regular files (streamed directly to disk using RandomAccessFile — low memory footprint)
 *  - directories
 *  - symlinks (fast inline <= 60 bytes and external block symlinks)
 *  - `config/vendor_fs_config` (uid, gid, octal mode per entry)
 *  - `config/vendor_file_contexts` (exact `security.selinux` xattr contexts per entry)
 *
 * Supports:
 *  - 32-byte and 64-byte block group descriptors (EXT4_FEATURE_INCOMPAT_64BIT)
 *  - Extent trees (EXT4_EXTENTS_FL, multi-level + unwritten/sparse extents)
 *  - Legacy direct / indirect / double-indirect / triple-indirect block maps
 *  - Inline & external extended attribute blocks for `security.selinux`
 */
object Ext4Extractor {

    private const val SUPERBLOCK_OFFSET = 1024L
    private const val EXT4_MAGIC = 0xEF53
    private const val EXT4_ROOT_INO = 2

    private const val INCOMPAT_64BIT = 0x80
    private const val INODE_FLAG_EXTENTS = 0x00080000
    private const val INODE_FLAG_INLINE_DATA = 0x10000000

    private const val S_IFMT = 0xF000
    private const val S_IFDIR = 0x4000
    private const val S_IFREG = 0x8000
    private const val S_IFLNK = 0xA000

    private const val EXT4_FT_REG_FILE = 1
    private const val EXT4_FT_DIR = 2
    private const val EXT4_FT_SYMLINK = 7

    private const val EXTENT_MAGIC = 0xF30A
    private const val XATTR_MAGIC = 0xEA020000L
    private const val XATTR_INDEX_SECURITY = 6

    private const val DEFAULT_COPY_CHUNK = 64 * 1024

    data class ExtractResult(
        val vendorRoot: File,
        val fsConfig: File,
        val fileContexts: File,
        val volumeLabel: String,
        val uuid: String?,
        val fileCount: Int,
        val dirCount: Int,
        val symlinkCount: Int,
        val selinuxCount: Int,
    )

    private data class Superblock(
        val inodesCount: Long,
        val blocksCount: Long,
        val firstDataBlock: Long,
        val blockSize: Int,
        val blocksPerGroup: Long,
        val inodesPerGroup: Long,
        val inodeSize: Int,
        val descSize: Int,
        val is64Bit: Boolean,
        val volumeName: String,
        val uuid: String?,
    )

    private data class Inode(
        val number: Int,
        val mode: Int,
        val uid: Int,
        val gid: Int,
        val size: Long,
        val flags: Int,
        val fileAcl: Long,
        val extraIsize: Int,
        val iBlock: ByteArray,
        val raw: ByteArray,
    ) {
        val fileType: Int get() = mode and S_IFMT
        val permMode: Int get() = mode and 0x0FFF
    }

    private data class DirEntry(val inode: Int, val fileType: Int, val name: String)

    fun extract(
        imageFile: File,
        unpackDir: File,
        mountPoint: String = "vendor",
        log: (String) -> Unit,
    ): ExtractResult {
        val vendorRoot = File(unpackDir, mountPoint).apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        val configDir = File(unpackDir, "config").apply { mkdirs() }
        val fsConfigFile = File(configDir, "${mountPoint}_fs_config")
        val fileContextsFile = File(configDir, "${mountPoint}_file_contexts")

        val fsConfigLines = ArrayList<String>(4096)
        val fileContextLines = ArrayList<String>(4096)
        val visitedDirs = HashSet<Int>()

        var fileCount = 0
        var dirCount = 0
        var symlinkCount = 0
        var selinuxCount = 0
        var skippedSpecial = 0

        RandomAccessFile(imageFile, "r").use { raf ->
            val sb = readSuperblock(raf)
            log(
                "  ext4: blockSize=${sb.blockSize} inodeSize=${sb.inodeSize} " +
                    "descSize=${sb.descSize} label='${sb.volumeName}'",
            )
            val blockBuf = ByteArray(sb.blockSize)
            val inodeTableCache = HashMap<Long, Long>()

            fun getInodeTableBlock(group: Long): Long {
                inodeTableCache[group]?.let { return it }
                val gdtStartBlock = if (sb.blockSize == 1024) 2L else 1L
                val descOffset = gdtStartBlock * sb.blockSize + group * sb.descSize
                val buf = ByteArray(sb.descSize)
                raf.seek(descOffset)
                raf.readFully(buf)
                val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
                val lo = bb.getInt(8).toLong() and 0xFFFFFFFFL
                val hi = if (sb.is64Bit && sb.descSize >= 64) {
                    bb.getInt(40).toLong() and 0xFFFFFFFFL
                } else {
                    0L
                }
                val tableBlock = lo or (hi shl 32)
                inodeTableCache[group] = tableBlock
                return tableBlock
            }

            fun readInode(ino: Int): Inode {
                val idx = (ino - 1).toLong()
                val group = idx / sb.inodesPerGroup
                val localIdx = idx % sb.inodesPerGroup
                val tableBlock = getInodeTableBlock(group)
                val offset = tableBlock * sb.blockSize + localIdx * sb.inodeSize
                val raw = ByteArray(sb.inodeSize)
                raf.seek(offset)
                raf.readFully(raw)
                val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
                val mode = bb.getShort(0).toInt() and 0xFFFF
                val uidLo = bb.getShort(2).toInt() and 0xFFFF
                val sizeLo = bb.getInt(4).toLong() and 0xFFFFFFFFL
                val gidLo = bb.getShort(24).toInt() and 0xFFFF
                val flags = bb.getInt(32)
                val iBlock = raw.copyOfRange(40, 100)
                val fileAclLo = bb.getInt(104).toLong() and 0xFFFFFFFFL
                val sizeHi = bb.getInt(108).toLong() and 0xFFFFFFFFL
                val fileAclHi = if (raw.size >= 120) bb.getShort(118).toInt() and 0xFFFF else 0
                val uidHi = if (raw.size >= 122) bb.getShort(120).toInt() and 0xFFFF else 0
                val gidHi = if (raw.size >= 124) bb.getShort(122).toInt() and 0xFFFF else 0
                val extraIsize = if (raw.size >= 130 && sb.inodeSize > 128) {
                    bb.getShort(128).toInt() and 0xFFFF
                } else {
                    0
                }
                val fileType = mode and S_IFMT
                val fullSize = if (fileType == S_IFREG) sizeLo or (sizeHi shl 32) else sizeLo
                return Inode(
                    number = ino,
                    mode = mode,
                    uid = uidLo or (uidHi shl 16),
                    gid = gidLo or (gidHi shl 16),
                    size = fullSize,
                    flags = flags,
                    fileAcl = fileAclLo or (fileAclHi.toLong() shl 32),
                    extraIsize = extraIsize,
                    iBlock = iBlock,
                    raw = raw,
                )
            }

            fun forEachExtent(
                nodeBytes: ByteArray,
                nodeOffset: Int,
                out: (logicalBlock: Long, physicalBlock: Long, len: Int, unwritten: Boolean) -> Unit,
            ) {
                val bb = ByteBuffer.wrap(nodeBytes).order(ByteOrder.LITTLE_ENDIAN)
                val magic = bb.getShort(nodeOffset).toInt() and 0xFFFF
                if (magic != EXTENT_MAGIC) {
                    throw PatchException("Invalid ext4 extent header magic: 0x${magic.toString(16)}")
                }
                val entries = bb.getShort(nodeOffset + 2).toInt() and 0xFFFF
                val depth = bb.getShort(nodeOffset + 6).toInt() and 0xFFFF
                if (depth == 0) {
                    for (i in 0 until entries) {
                        val eo = nodeOffset + 12 + i * 12
                        val eeBlock = bb.getInt(eo).toLong() and 0xFFFFFFFFL
                        val rawLen = bb.getShort(eo + 4).toInt() and 0xFFFF
                        val unwritten = rawLen > 32768
                        val eeLen = if (unwritten) rawLen - 32768 else rawLen
                        val eeStartHi = bb.getShort(eo + 6).toLong() and 0xFFFFL
                        val eeStartLo = bb.getInt(eo + 8).toLong() and 0xFFFFFFFFL
                        val phys = eeStartLo or (eeStartHi shl 32)
                        out(eeBlock, phys, eeLen, unwritten)
                    }
                } else {
                    for (i in 0 until entries) {
                        val io = nodeOffset + 12 + i * 12
                        val leafLo = bb.getInt(io + 4).toLong() and 0xFFFFFFFFL
                        val leafHi = bb.getShort(io + 8).toLong() and 0xFFFFL
                        val leafBlock = leafLo or (leafHi shl 32)
                        val childBuf = ByteArray(sb.blockSize)
                        raf.seek(leafBlock * sb.blockSize)
                        raf.readFully(childBuf)
                        forEachExtent(childBuf, 0, out)
                    }
                }
            }

            fun forEachIndirectBlock(
                blockNum: Long,
                level: Int,
                remainingBlocks: LongArray,
                logicalCounter: LongArray,
                out: (logicalBlock: Long, physicalBlock: Long) -> Unit,
            ) {
                if (remainingBlocks[0] <= 0) return
                if (level == 0) {
                    out(logicalCounter[0], blockNum)
                    logicalCounter[0]++
                    remainingBlocks[0]--
                    return
                }
                if (blockNum == 0L) {
                    val ptrsPerBlock = (sb.blockSize / 4).toLong()
                    var count = 1L
                    repeat(level) { count *= ptrsPerBlock }
                    val skip = min(count, remainingBlocks[0])
                    logicalCounter[0] += skip
                    remainingBlocks[0] -= skip
                    return
                }
                val buf = ByteArray(sb.blockSize)
                raf.seek(blockNum * sb.blockSize)
                raf.readFully(buf)
                val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
                val ptrs = sb.blockSize / 4
                for (i in 0 until ptrs) {
                    if (remainingBlocks[0] <= 0) break
                    val ptr = bb.getInt(i * 4).toLong() and 0xFFFFFFFFL
                    forEachIndirectBlock(ptr, level - 1, remainingBlocks, logicalCounter, out)
                }
            }

            fun readAllBytes(inode: Inode): ByteArray {
                if (inode.size == 0L) return ByteArray(0)
                if (inode.size > Int.MAX_VALUE) {
                    throw PatchException("Entry too large to buffer in memory (inode ${inode.number})")
                }
                val out = ByteArray(inode.size.toInt())
                val bs = sb.blockSize
                if ((inode.flags and INODE_FLAG_INLINE_DATA) != 0) {
                    val take = min(out.size, inode.iBlock.size)
                    System.arraycopy(inode.iBlock, 0, out, 0, take)
                    return out
                }
                if ((inode.flags and INODE_FLAG_EXTENTS) != 0) {
                    forEachExtent(inode.iBlock, 0) { logical, phys, len, unwritten ->
                        if (unwritten || phys == 0L) return@forEachExtent
                        val dstStart = logical * bs
                        if (dstStart >= out.size) return@forEachExtent
                        val totalBytes = min(len.toLong() * bs, out.size - dstStart).toInt()
                        raf.seek(phys * bs)
                        raf.readFully(out, dstStart.toInt(), totalBytes)
                    }
                } else {
                    val totalBlocks = (inode.size + bs - 1) / bs
                    val rem = longArrayOf(totalBlocks)
                    val cur = longArrayOf(0L)
                    val bb = ByteBuffer.wrap(inode.iBlock).order(ByteOrder.LITTLE_ENDIAN)
                    val writeBlock = { logical: Long, phys: Long ->
                        if (phys != 0L) {
                            val dstStart = logical * bs
                            if (dstStart < out.size) {
                                val take = min(bs.toLong(), out.size - dstStart).toInt()
                                raf.seek(phys * bs)
                                raf.readFully(out, dstStart.toInt(), take)
                            }
                        }
                    }
                    for (i in 0 until 12) {
                        if (rem[0] <= 0) break
                        writeBlock(cur[0], bb.getInt(i * 4).toLong() and 0xFFFFFFFFL)
                        cur[0]++
                        rem[0]--
                    }
                    if (rem[0] > 0) forEachIndirectBlock(bb.getInt(12 * 4).toLong() and 0xFFFFFFFFL, 1, rem, cur, writeBlock)
                    if (rem[0] > 0) forEachIndirectBlock(bb.getInt(13 * 4).toLong() and 0xFFFFFFFFL, 2, rem, cur, writeBlock)
                    if (rem[0] > 0) forEachIndirectBlock(bb.getInt(14 * 4).toLong() and 0xFFFFFFFFL, 3, rem, cur, writeBlock)
                }
                return out
            }

            fun extractRegularFile(inode: Inode, dest: File) {
                dest.parentFile?.mkdirs()
                val bs = sb.blockSize
                val fileSize = inode.size
                if (fileSize == 0L) {
                    dest.writeBytes(ByteArray(0))
                    return
                }
                if ((inode.flags and INODE_FLAG_INLINE_DATA) != 0) {
                    val take = min(fileSize.toInt(), inode.iBlock.size)
                    dest.writeBytes(inode.iBlock.copyOf(take))
                    return
                }
                val chunkBuf = ByteArray(DEFAULT_COPY_CHUNK)
                val zeroBuf = ByteArray(bs)
                FileOutputStream(dest).use { fos ->
                    if ((inode.flags and INODE_FLAG_EXTENTS) != 0) {
                        var cursor = 0L
                        forEachExtent(inode.iBlock, 0) { logical, phys, len, unwritten ->
                            val startByte = logical * bs
                            if (startByte > cursor) {
                                var gap = min(startByte, fileSize) - cursor
                                while (gap > 0) {
                                    val w = min(gap, zeroBuf.size.toLong()).toInt()
                                    fos.write(zeroBuf, 0, w)
                                    gap -= w
                                    cursor += w
                                }
                            }
                            if (cursor >= fileSize) return@forEachExtent
                            var remaining = min(len.toLong() * bs, fileSize - cursor)
                            if (unwritten || phys == 0L) {
                                while (remaining > 0) {
                                    val w = min(remaining, zeroBuf.size.toLong()).toInt()
                                    fos.write(zeroBuf, 0, w)
                                    remaining -= w
                                    cursor += w
                                }
                            } else {
                                raf.seek(phys * bs)
                                while (remaining > 0) {
                                    val r = min(remaining, chunkBuf.size.toLong()).toInt()
                                    raf.readFully(chunkBuf, 0, r)
                                    fos.write(chunkBuf, 0, r)
                                    remaining -= r
                                    cursor += r
                                }
                            }
                        }
                        if (cursor < fileSize) {
                            var tail = fileSize - cursor
                            while (tail > 0) {
                                val w = min(tail, zeroBuf.size.toLong()).toInt()
                                fos.write(zeroBuf, 0, w)
                                tail -= w
                            }
                        }
                    } else {
                        val totalBlocks = (fileSize + bs - 1) / bs
                        val rem = longArrayOf(totalBlocks)
                        val cur = longArrayOf(0L)
                        val bb = ByteBuffer.wrap(inode.iBlock).order(ByteOrder.LITTLE_ENDIAN)
                        val writeBlock = { logical: Long, phys: Long ->
                            val byteStart = logical * bs
                            if (byteStart < fileSize) {
                                val take = min(bs.toLong(), fileSize - byteStart).toInt()
                                if (phys == 0L) {
                                    fos.write(zeroBuf, 0, take)
                                } else {
                                    raf.seek(phys * bs)
                                    raf.readFully(blockBuf, 0, take)
                                    fos.write(blockBuf, 0, take)
                                }
                            }
                        }
                        for (i in 0 until 12) {
                            if (rem[0] <= 0) break
                            writeBlock(cur[0], bb.getInt(i * 4).toLong() and 0xFFFFFFFFL)
                            cur[0]++
                            rem[0]--
                        }
                        if (rem[0] > 0) forEachIndirectBlock(bb.getInt(12 * 4).toLong() and 0xFFFFFFFFL, 1, rem, cur, writeBlock)
                        if (rem[0] > 0) forEachIndirectBlock(bb.getInt(13 * 4).toLong() and 0xFFFFFFFFL, 2, rem, cur, writeBlock)
                        if (rem[0] > 0) forEachIndirectBlock(bb.getInt(14 * 4).toLong() and 0xFFFFFFFFL, 3, rem, cur, writeBlock)
                    }
                }
            }

            fun findSelinuxInXattrEntries(
                buf: ByteArray,
                entryStart: Int,
                valueBase: Int,
            ): String? {
                val bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
                var pos = entryStart
                while (pos + 16 <= buf.size) {
                    val nameLen = buf[pos].toInt() and 0xFF
                    val nameIndex = buf[pos + 1].toInt() and 0xFF
                    if (nameLen == 0 && nameIndex == 0) break
                    val valueOffs = bb.getShort(pos + 2).toInt() and 0xFFFF
                    val valueInum = bb.getInt(pos + 4)
                    val valueSize = bb.getInt(pos + 8)
                    val nameBytesStart = pos + 16
                    if (nameBytesStart + nameLen > buf.size) break
                    if (nameIndex == XATTR_INDEX_SECURITY && nameLen == 7 && valueInum == 0 && valueSize > 0) {
                        val name = String(buf, nameBytesStart, nameLen, Charsets.US_ASCII)
                        if (name == "selinux") {
                            val vStart = valueBase + valueOffs
                            if (vStart >= 0 && vStart + valueSize <= buf.size) {
                                val ctx = String(buf, vStart, valueSize, Charsets.UTF_8)
                                    .trimEnd('\u0000')
                                    .trim()
                                if (ctx.isNotEmpty()) return ctx
                            }
                        }
                    }
                    val step = (16 + nameLen + 3) and 3.inv()
                    pos += step
                }
                return null
            }

            fun readSelinuxContext(inode: Inode): String? {
                // 1. Check inline xattr area inside the inode
                if (sb.inodeSize > 128 && inode.extraIsize > 0) {
                    val inlineBase = 128 + inode.extraIsize
                    if (inlineBase + 4 <= inode.raw.size) {
                        val bb = ByteBuffer.wrap(inode.raw).order(ByteOrder.LITTLE_ENDIAN)
                        val magic = bb.getInt(inlineBase).toLong() and 0xFFFFFFFFL
                        if (magic == XATTR_MAGIC) {
                            val found = findSelinuxInXattrEntries(
                                buf = inode.raw,
                                entryStart = inlineBase + 4,
                                valueBase = inlineBase + 4,
                            )
                            if (found != null) return found
                        }
                    }
                }
                // 2. Check external xattr block
                if (inode.fileAcl > 0L) {
                    val xattrBuf = ByteArray(sb.blockSize)
                    raf.seek(inode.fileAcl * sb.blockSize)
                    raf.readFully(xattrBuf)
                    val bb = ByteBuffer.wrap(xattrBuf).order(ByteOrder.LITTLE_ENDIAN)
                    val magic = bb.getInt(0).toLong() and 0xFFFFFFFFL
                    if (magic == XATTR_MAGIC) {
                        return findSelinuxInXattrEntries(
                            buf = xattrBuf,
                            entryStart = 32,
                            valueBase = 0,
                        )
                    }
                }
                return null
            }

            fun readDirEntries(inode: Inode): List<DirEntry> {
                val data = readAllBytes(inode)
                val entries = ArrayList<DirEntry>()
                val bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
                var pos = 0
                while (pos + 8 <= data.size) {
                    val ino = bb.getInt(pos)
                    val recLen = bb.getShort(pos + 4).toInt() and 0xFFFF
                    if (recLen < 8 || pos + recLen > data.size) break
                    val nameLen = data[pos + 6].toInt() and 0xFF
                    val ft = data[pos + 7].toInt() and 0xFF
                    if (ino != 0 && nameLen > 0 && pos + 8 + nameLen <= data.size) {
                        val name = String(data, pos + 8, nameLen, Charsets.UTF_8)
                        if (name != "." && name != "..") {
                            entries.add(DirEntry(ino, ft, name))
                        }
                    }
                    pos += recLen
                }
                return entries
            }

            fun recordMetadata(relPath: String, inode: Inode) {
                val key = if (relPath.isEmpty()) mountPoint else "$mountPoint/$relPath"
                val modeOct = inode.permMode.toString(8).padStart(4, '0')
                fsConfigLines.add("$key ${inode.uid} ${inode.gid} $modeOct")
                val ctx = readSelinuxContext(inode)
                if (ctx != null) {
                    val ctxPath = if (relPath.isEmpty()) "/$mountPoint" else "/$mountPoint/${escapeRegexPath(relPath)}"
                    fileContextLines.add("$ctxPath $ctx")
                    selinuxCount++
                }
            }

            fun walkDirectory(dirIno: Int, relPrefix: String, destDir: File) {
                if (!visitedDirs.add(dirIno)) return
                val dirInode = readInode(dirIno)
                destDir.mkdirs()
                recordMetadata(relPrefix, dirInode)
                dirCount++

                val entries = readDirEntries(dirInode)
                for (entry in entries) {
                    if (relPrefix.isEmpty() && entry.name == "lost+found") continue
                    if (entry.name.contains('/') || entry.name.contains('\u0000')) continue
                    val childRel = if (relPrefix.isEmpty()) entry.name else "$relPrefix/${entry.name}"
                    val childDest = File(destDir, entry.name)
                    val childInode = readInode(entry.inode)
                    val ft = childInode.fileType
                    when {
                        ft == S_IFDIR || (ft == 0 && entry.fileType == EXT4_FT_DIR) -> {
                            walkDirectory(entry.inode, childRel, childDest)
                        }
                        ft == S_IFREG || (ft == 0 && entry.fileType == EXT4_FT_REG_FILE) -> {
                            extractRegularFile(childInode, childDest)
                            recordMetadata(childRel, childInode)
                            fileCount++
                        }
                        ft == S_IFLNK || (ft == 0 && entry.fileType == EXT4_FT_SYMLINK) -> {
                            val target = if (childInode.size <= 60L && (childInode.flags and INODE_FLAG_EXTENTS) == 0) {
                                String(childInode.iBlock, 0, childInode.size.toInt(), Charsets.UTF_8)
                            } else {
                                String(readAllBytes(childInode), Charsets.UTF_8)
                            }
                            childDest.parentFile?.mkdirs()
                            childDest.delete()
                            Os.symlink(target, childDest.absolutePath)
                            recordMetadata(childRel, childInode)
                            symlinkCount++
                        }
                        else -> {
                            skippedSpecial++
                        }
                    }
                }
            }

            walkDirectory(EXT4_ROOT_INO, "", vendorRoot)

            // Ensure root & fallback file_contexts entries exist (required for e2fsdroid -S)
            if (fileContextLines.none { it.startsWith("/$mountPoint(/") }) {
                fileContextLines.add(0, "/$mountPoint(/.*)? u:object_r:vendor_file:s0")
            }
            if (fileContextLines.none { it.startsWith("/$mountPoint ") }) {
                fileContextLines.add(0, "/$mountPoint u:object_r:vendor_file:s0")
            }

            fsConfigFile.writeText(fsConfigLines.joinToString("\n") + "\n")
            fileContextsFile.writeText(fileContextLines.joinToString("\n") + "\n")

            log(
                "  extracted ext4: $fileCount files, $dirCount dirs, $symlinkCount symlinks, " +
                    "$selinuxCount selinux labels" +
                    if (skippedSpecial > 0) " ($skippedSpecial special skipped)" else "",
            )

            return ExtractResult(
                vendorRoot = vendorRoot,
                fsConfig = fsConfigFile,
                fileContexts = fileContextsFile,
                volumeLabel = sb.volumeName.ifBlank { mountPoint },
                uuid = sb.uuid,
                fileCount = fileCount,
                dirCount = dirCount,
                symlinkCount = symlinkCount,
                selinuxCount = selinuxCount,
            )
        }
    }

    private fun readSuperblock(raf: RandomAccessFile): Superblock {
        val sbBuf = ByteArray(1024)
        raf.seek(SUPERBLOCK_OFFSET)
        raf.readFully(sbBuf)
        val bb = ByteBuffer.wrap(sbBuf).order(ByteOrder.LITTLE_ENDIAN)

        val magic = bb.getShort(0x38).toInt() and 0xFFFF
        if (magic != EXT4_MAGIC) {
            throw PatchException("Not a valid ext4 filesystem (magic=0x${magic.toString(16)})")
        }

        val inodesCount = bb.getInt(0x00).toLong() and 0xFFFFFFFFL
        val blocksCountLo = bb.getInt(0x04).toLong() and 0xFFFFFFFFL
        val firstDataBlock = bb.getInt(0x14).toLong() and 0xFFFFFFFFL
        val logBlockSize = bb.getInt(0x18)
        val blockSize = 1024 shl logBlockSize
        val blocksPerGroup = bb.getInt(0x20).toLong() and 0xFFFFFFFFL
        val inodesPerGroup = bb.getInt(0x28).toLong() and 0xFFFFFFFFL
        val revLevel = bb.getInt(0x4C)
        val inodeSize = if (revLevel >= 1) bb.getShort(0x58).toInt() and 0xFFFF else 128
        val featureIncompat = bb.getInt(0x60)
        val is64Bit = (featureIncompat and INCOMPAT_64BIT) != 0
        val descSize = if (is64Bit) {
            (bb.getShort(0xFE).toInt() and 0xFFFF).coerceAtLeast(32)
        } else {
            32
        }
        val blocksCountHi = if (is64Bit) bb.getInt(0x150).toLong() and 0xFFFFFFFFL else 0L
        val blocksCount = blocksCountLo or (blocksCountHi shl 32)

        val uuidBytes = sbBuf.copyOfRange(0x68, 0x78)
        val uuidStr = if (uuidBytes.any { it != 0.toByte() }) {
            val ubb = ByteBuffer.wrap(uuidBytes)
            UUID(ubb.long, ubb.long).toString()
        } else {
            null
        }

        val labelBytes = sbBuf.copyOfRange(0x78, 0x88)
        val nullIdx = labelBytes.indexOf(0)
        val volumeName = if (nullIdx >= 0) {
            String(labelBytes, 0, nullIdx, Charsets.UTF_8)
        } else {
            String(labelBytes, Charsets.UTF_8)
        }.trim()

        return Superblock(
            inodesCount = inodesCount,
            blocksCount = blocksCount,
            firstDataBlock = firstDataBlock,
            blockSize = blockSize,
            blocksPerGroup = blocksPerGroup,
            inodesPerGroup = inodesPerGroup,
            inodeSize = inodeSize,
            descSize = descSize,
            is64Bit = is64Bit,
            volumeName = volumeName,
            uuid = uuidStr,
        )
    }

    private fun escapeRegexPath(path: String): String =
        buildString(path.length + 8) {
            for (ch in path) {
                if (ch in "\\.^$|?*+()[]{}") append('\\')
                append(ch)
            }
        }
}
