package com.driver.patcher.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import kotlin.math.ceil

enum class PayloadProfile(
    val id: String,
    val title: String,
    val assetPrefix: String,
    val propFileName: String,
    val fileContextsAddName: String?,
) {
    MESA(
        id = "mesa",
        title = "Mesa (Panfrost/PanVK)",
        assetPrefix = "payload/mesa",
        propFileName = "system.prop",
        fileContextsAddName = null,
    ),
    R54(
        id = "r54",
        title = "Mali r54p1",
        assetPrefix = "payload/r54",
        propFileName = "egl-yuv-buckets.prop",
        fileContextsAddName = "file_contexts.add",
    ),
}

enum class OutputFsMode(val id: String, val label: String) {
    AUTO("auto", "Auto (ikut input)"),
    EROFS("erofs", "EROFS (kompresi)"),
    EXT4("ext4", "ext4 (tanpa kompresi)"),
}

enum class Ext4SizeMode(val id: String, val label: String) {
    TIGHT("tight", "Minimal (resize2fs -M)"),
    NORMAL("normal", "Normal (+5%, -m 0)"),
    ROOMY("roomy", "Lega (+15%)"),
}

data class VendorPackOptions(
    val erofsCompression: String = "lz4hc",
    val erofsLevel: Int? = 9,
    val timestamp: Long? = null,
    val hwuiUseVulkan: Boolean? = null,
    val outputFs: OutputFsMode = OutputFsMode.AUTO,
    val ext4SizeMode: Ext4SizeMode = Ext4SizeMode.TIGHT,
    val outputSparse: Boolean = false,
) {
    fun erofsCompressArg(): String =
        if (erofsLevel == null) erofsCompression else "$erofsCompression,$erofsLevel"
}

data class VendorPatchResult(
    val profile: PayloadProfile,
    val inputFormat: String,
    val outputFormat: String,
    val outputSparse: Boolean,
    val inputSize: Long,
    val outputSize: Long,
    val overlaidFiles: Int,
    val propsReplaced: Int,
    val propsAppended: Int,
    val selinuxRulesAdded: Int,
)

data class DetectedImageInfo(
    val isSparse: Boolean,
    val fs: String,
    val sizeBytes: Long,
)

class PatchException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

class VendorPatcher(private val context: Context) {

    private val workspace: File by lazy {
        File(context.cacheDir, "a75patcher").apply { mkdirs() }
    }

    private val nativeBinDir: String
        get() = context.applicationInfo.nativeLibraryDir

    suspend fun preparePayloadAsync(profile: PayloadProfile) {
        withContext(Dispatchers.IO) { extractProfileAssets(profile) }
    }

    fun inspectHeader(uri: Uri): DetectedImageInfo {
        var size = -1L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !c.isNull(idx)) size = c.getLong(idx)
                }
            }
        }
        val head = ByteArray(4096)
        var readTotal = 0
        context.contentResolver.openInputStream(uri)?.use { input ->
            while (readTotal < head.size) {
                val r = input.read(head, readTotal, head.size - readTotal)
                if (r <= 0) break
                readTotal += r
            }
        } ?: throw IOException("Unable to open input URI: $uri")
        if (readTotal < 1082) {
            return DetectedImageInfo(isSparse = false, fs = "unknown", sizeBytes = size)
        }
        val parsed = detectFromHeader(head)
        return DetectedImageInfo(
            isSparse = parsed.isSparse,
            fs = parsed.fs,
            sizeBytes = size,
        )
    }

    fun run(
        profile: PayloadProfile,
        input: Uri,
        output: Uri,
        pack: VendorPackOptions = VendorPackOptions(),
        log: (String) -> Unit,
    ): VendorPatchResult {
        log("profile: ${profile.title}")
        val profileDir = extractProfileAssets(profile)
        val workdir = File(workspace, "work_${profile.id}_${System.currentTimeMillis()}")
        workdir.mkdirs()

        try {
            val stagedInput = File(workdir, "vendor.img")
            log("[1/6] copying input vendor.img from SAF")
            copyUriToFile(input, stagedInput)
            log("  ${stagedInput.length()} bytes copied")

            val info = detect(stagedInput)
            log("  sparse=${info.isSparse} fs=${info.fs}")
            if (info.isSparse) {
                throw PatchException(
                    "Sparse vendor.img is not supported on Android (no arm64 simg2img). " +
                        "Convert to raw on PC first (simg2img vendor.img vendor.raw.img).",
                )
            }
            if (info.fs != "erofs" && info.fs != "ext4") {
                throw PatchException(
                    "Detected fs=${info.fs}. Supported formats on Android are raw EROFS and raw ext4.",
                )
            }

            val unpackDir = File(workdir, "vendor_unpacked").apply { mkdirs() }
            val vendorRoot: File
            val fsConfig: File?
            val fileContexts: File?
            var ext4Label = "vendor"
            var ext4Uuid: String? = null

            if (info.fs == "erofs") {
                log("[2/6] unpacking EROFS image")
                runTool(
                    "libextract_erofs.so",
                    listOf("-i", stagedInput.absolutePath, "-x", "-f", "-s", "-o", unpackDir.absolutePath),
                    log,
                )
                val layout = normalizeVendorLayout(unpackDir, "vendor", log)
                vendorRoot = layout.vendorRoot
                fsConfig = layout.fsConfig
                fileContexts = layout.fileContexts
            } else {
                log("[2/6] unpacking ext4 image (pure Kotlin extractor)")
                val extracted = Ext4Extractor.extract(stagedInput, unpackDir, "vendor", log)
                vendorRoot = extracted.vendorRoot
                fsConfig = extracted.fsConfig
                fileContexts = extracted.fileContexts
                ext4Label = extracted.volumeLabel
                ext4Uuid = extracted.uuid
            }

            log("[3/6] overlaying ${profile.title} payload")
            val filesList = File(profileDir, "files.txt")
            val payloadVendorDir = File(profileDir, "vendor")
            if (!filesList.exists() || !payloadVendorDir.exists()) {
                throw PatchException(
                    "Bundled ${profile.id} payload is missing in APK assets (${profile.assetPrefix}).",
                )
            }
            val relFiles = filesList.readLines().map { it.trim() }.filter { it.isNotEmpty() }
            val overlaid = mutableListOf<String>()
            for (rel in relFiles) {
                val src = File(payloadVendorDir, rel)
                val dst = File(vendorRoot, rel)
                if (!src.exists()) {
                    log("  WARNING: missing payload file, skipping: $rel")
                    continue
                }
                dst.parentFile?.mkdirs()
                src.copyTo(dst, overwrite = true)
                log("  overlay: $rel (${src.length()} B)")
                overlaid.add(rel)
            }
            if (fsConfig != null && overlaid.isNotEmpty()) {
                ensureFsConfigEntries(fsConfig, overlaid, log)
            }

            var selinuxAdded = 0
            if (fileContexts != null && overlaid.isNotEmpty() && info.fs == "ext4") {
                selinuxAdded += ensureHalFileContexts(fileContexts, overlaid, log)
            }
            val ctxAddName = profile.fileContextsAddName
            if (ctxAddName != null && fileContexts != null) {
                val addFile = File(profileDir, ctxAddName)
                if (addFile.exists()) {
                    selinuxAdded += mergeFileContexts(fileContexts, addFile, log)
                }
            }

            log("[4/6] merging ${profile.propFileName} into vendor/build.prop")
            val buildProp = File(vendorRoot, "build.prop")
            val propSrc = File(profileDir, profile.propFileName)
            val propsToMerge = if (propSrc.exists()) parseProp(propSrc.readText()).toMutableList() else mutableListOf()
            if (profile == PayloadProfile.MESA && pack.hwuiUseVulkan != null) {
                val value = if (pack.hwuiUseVulkan) "true" else "false"
                propsToMerge.removeAll { it.first == "ro.hwui.use_vulkan" }
                propsToMerge.add("ro.hwui.use_vulkan" to value)
                log("  option: ro.hwui.use_vulkan=$value")
            }
            val mergeStats = if (propsToMerge.isNotEmpty()) {
                mergeBuildProp(buildProp, propsToMerge, profile, log)
            } else {
                log("  no prop entries to merge, skipping")
                0 to 0
            }

            val targetFs = when (pack.outputFs) {
                OutputFsMode.AUTO -> info.fs
                OutputFsMode.EROFS -> "erofs"
                OutputFsMode.EXT4 -> "ext4"
            }
            val outRaw = File(workdir, "vendor.patched.raw.img")
            if (targetFs == "erofs") {
                if (info.fs == "ext4") {
                    log("  NOTE: converting ext4 -> EROFS (ensure kernel/fstab supports EROFS on /vendor)")
                }
                log("[5/6] repacking EROFS image (${pack.erofsCompressArg()})")
                val args = mutableListOf(
                    "-z${pack.erofsCompressArg()}",
                    "--mount-point=/vendor",
                    "-U${UUID.randomUUID()}",
                )
                pack.timestamp?.let { args.add("-T$it") }
                if (fsConfig != null && fsConfig.exists()) {
                    val preparedCfg = prepareCannedFsConfig(workdir, fsConfig)
                    args.add("--fs-config-file=${preparedCfg.absolutePath}")
                }
                if (fileContexts != null && fileContexts.exists()) {
                    args.add("--file-contexts=${fileContexts.absolutePath}")
                }
                args.add(outRaw.absolutePath)
                args.add(vendorRoot.absolutePath)
                runTool("libmkfs_erofs.so", args, log)
            } else {
                val blockSize = 4096L
                var allocatedBytes = 0L
                var entryCount = 0
                vendorRoot.walkTopDown().forEach { f ->
                    entryCount++
                    if (f.isFile) {
                        val len = f.length()
                        allocatedBytes += ((len + blockSize - 1L) / blockSize) * blockSize
                    } else if (f.isDirectory) {
                        allocatedBytes += blockSize
                    }
                }
                val origSize = stagedInput.length()
                val tightInodes = maxOf(entryCount + 128, 256)
                val inodeTableBytes = tightInodes.toLong() * 256L
                var extraHeadroom = when (pack.ext4SizeMode) {
                    Ext4SizeMode.TIGHT -> maxOf(ceil(allocatedBytes * 0.05).toLong(), 8L * 1024L * 1024L) + inodeTableBytes
                    Ext4SizeMode.NORMAL -> maxOf(ceil(allocatedBytes * 0.05).toLong(), 8L * 1024L * 1024L)
                    Ext4SizeMode.ROOMY -> maxOf(ceil(allocatedBytes * 0.15).toLong(), 16L * 1024L * 1024L)
                }
                val fsUuid = ext4Uuid?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
                val e2FsConfig = if (fsConfig != null && fsConfig.exists()) {
                    prepareCannedFsConfig(workdir, fsConfig)
                } else {
                    null
                }

                var packedOk = false
                var lastErr: Exception? = null
                for (attempt in 0..1) {
                    val targetBytes = maxOf(allocatedBytes + extraHeadroom, 16L * 1024L * 1024L)
                    val blocks = (targetBytes + blockSize - 1L) / blockSize
                    val finalBytes = blocks * blockSize
                    log(
                        "[5/6] repacking ext4 image (mode=${pack.ext4SizeMode.id}, label=$ext4Label, " +
                            "blocks=$blocks, ${finalBytes / (1024L * 1024L)} MiB" +
                            (if (attempt > 0) ", retry" else "") + ")",
                    )
                    if (outRaw.exists()) outRaw.delete()
                    val mkfsArgs = mutableListOf(
                        "-t", "ext4",
                        "-L", ext4Label,
                        "-b", blockSize.toString(),
                        "-I", "256",
                    )
                    if (pack.ext4SizeMode != Ext4SizeMode.ROOMY) {
                        mkfsArgs.addAll(listOf("-m", "0"))
                    }
                    if (pack.ext4SizeMode == Ext4SizeMode.TIGHT && attempt == 0) {
                        mkfsArgs.addAll(listOf("-N", tightInodes.toString()))
                    }
                    mkfsArgs.addAll(
                        listOf(
                            "-M", "/vendor",
                            "-O", "^has_journal",
                            "-d", vendorRoot.absolutePath,
                            "-U", fsUuid,
                            outRaw.absolutePath,
                            blocks.toString(),
                        ),
                    )
                    try {
                        runTool("libmke2fs.so", mkfsArgs, log)
                        val e2Args = mutableListOf("-e")
                        if (fileContexts != null && fileContexts.exists()) {
                            e2Args.addAll(listOf("-S", fileContexts.absolutePath))
                        }
                        if (e2FsConfig != null) {
                            e2Args.addAll(listOf("-C", e2FsConfig.absolutePath))
                        }
                        e2Args.addAll(listOf("-a", "/vendor", outRaw.absolutePath))
                        runTool("libe2fsdroid.so", e2Args, log)
                        if (pack.ext4SizeMode == Ext4SizeMode.TIGHT) {
                            shrinkExt4Image(outRaw, log)
                        }
                        val postBytes = outRaw.length()
                        if (postBytes > origSize) {
                            log(
                                "  WARNING: final ext4 (${postBytes / (1024L * 1024L)} MiB) is larger than " +
                                    "input (${origSize / (1024L * 1024L)} MiB)",
                            )
                        }
                        packedOk = true
                        break
                    } catch (err: Exception) {
                        lastErr = err
                        if (attempt == 0) {
                            extraHeadroom = extraHeadroom * 2L + 16L * 1024L * 1024L
                            log("  WARNING: ext4 pack failed (${err.message}); retrying with extra headroom")
                        }
                    }
                }
                if (!packedOk) throw lastErr ?: PatchException("ext4 repack failed")
            }

            val outFinal = if (pack.outputSparse) {
                val sparseFile = File(workdir, "vendor.patched.sparse.img")
                log("[6/6] converting to Android sparse image (libimg2simg.so)")
                runTool("libimg2simg.so", listOf(outRaw.absolutePath, sparseFile.absolutePath), log)
                log("  raw=${outRaw.length()} B -> sparse=${sparseFile.length()} B")
                sparseFile
            } else {
                outRaw
            }

            log("[6/6] writing patched image to output URI")
            copyFileToUri(outFinal, output)

            return VendorPatchResult(
                profile = profile,
                inputFormat = info.fs,
                outputFormat = targetFs,
                outputSparse = pack.outputSparse,
                inputSize = stagedInput.length(),
                outputSize = outFinal.length(),
                overlaidFiles = overlaid.size,
                propsReplaced = mergeStats.first,
                propsAppended = mergeStats.second,
                selinuxRulesAdded = selinuxAdded,
            )
        } finally {
            workdir.deleteRecursively()
        }
    }

    private fun extractProfileAssets(profile: PayloadProfile): File {
        val dstRoot = File(workspace, profile.assetPrefix)
        val marker = File(dstRoot, ".ready")
        if (marker.exists()) return dstRoot
        dstRoot.mkdirs()
        copyAssetDir(profile.assetPrefix, dstRoot)
        marker.writeText("ok")
        return dstRoot
    }

    private fun copyAssetDir(assetPath: String, outDir: File) {
        val entries = context.assets.list(assetPath) ?: return
        if (entries.isEmpty()) {
            outDir.parentFile?.mkdirs()
            context.assets.open(assetPath).use { input ->
                FileOutputStream(outDir).use { output -> input.copyTo(output) }
            }
            return
        }
        outDir.mkdirs()
        for (name in entries) {
            copyAssetDir("$assetPath/$name", File(outDir, name))
        }
    }

    private data class ImageInfo(val isSparse: Boolean, val fs: String)

    private fun detect(file: File): ImageInfo {
        if (file.length() < 4096) {
            throw PatchException("Input image is too small (${file.length()} bytes).")
        }
        val head = ByteArray(4096)
        var readTotal = 0
        file.inputStream().use { input ->
            while (readTotal < head.size) {
                val r = input.read(head, readTotal, head.size - readTotal)
                if (r <= 0) break
                readTotal += r
            }
        }
        return detectFromHeader(head)
    }

    private fun detectFromHeader(head: ByteArray): ImageInfo {
        val isSparse =
            head[0] == 0x3a.toByte() &&
                head[1] == 0xff.toByte() &&
                head[2] == 0x26.toByte() &&
                head[3] == 0xed.toByte()
        var fs = "unknown"
        if (!isSparse) {
            val erofs =
                head[1024] == 0xe2.toByte() &&
                    head[1025] == 0xe1.toByte() &&
                    head[1026] == 0xf5.toByte() &&
                    head[1027] == 0xe0.toByte()
            val ext4 = head[1080] == 0x53.toByte() && head[1081] == 0xef.toByte()
            if (erofs) fs = "erofs"
            else if (ext4) fs = "ext4"
        }
        return ImageInfo(isSparse, fs)
    }

    private data class VendorLayout(
        val vendorRoot: File,
        val fsConfig: File?,
        val fileContexts: File?,
    )

    private fun normalizeVendorLayout(
        unpackDir: File,
        defaultName: String,
        log: (String) -> Unit,
    ): VendorLayout {
        val canonical = File(unpackDir, "vendor")
        val sourceDir = unpackDir.listFiles()?.firstOrNull {
            it.isDirectory && it.name != "config"
        }
        val detectedBase = sourceDir?.name ?: defaultName
        if (sourceDir != null && sourceDir != canonical) {
            if (canonical.exists()) canonical.deleteRecursively()
            sourceDir.renameTo(canonical)
            log("  normalized vendor root: $detectedBase -> vendor")
        }

        val configDir = File(unpackDir, "config")
        var fsConfig: File? = null
        var fileContexts: File? = null
        if (configDir.exists()) {
            configDir.listFiles()?.forEach { f ->
                when {
                    f.name.endsWith("_fs_config") -> fsConfig = f
                    f.name.endsWith("_file_contexts") -> fileContexts = f
                }
            }
        }
        if (fsConfig != null && fsConfig!!.exists()) {
            val oldPrefix = "$detectedBase/"
            val oldDir = "$detectedBase "
            val rewritten = fsConfig!!.readLines().map { line ->
                when {
                    line.startsWith(oldPrefix) -> "vendor/" + line.removePrefix(oldPrefix)
                    line.startsWith(oldDir) -> "vendor " + line.removePrefix(oldDir)
                    else -> line
                }
            }
            val newCfg = File(configDir, "vendor_fs_config")
            newCfg.writeText(rewritten.joinToString("\n") + "\n")
            if (newCfg != fsConfig) fsConfig?.delete()
            fsConfig = newCfg
        }
        if (fileContexts != null && fileContexts!!.exists()) {
            val newCtx = File(configDir, "vendor_file_contexts")
            if (newCtx != fileContexts) {
                fileContexts!!.copyTo(newCtx, overwrite = true)
                fileContexts?.delete()
            }
            fileContexts = newCtx
        }
        return VendorLayout(
            vendorRoot = if (canonical.exists()) canonical else unpackDir,
            fsConfig = fsConfig,
            fileContexts = fileContexts,
        )
    }

    private fun ensureFsConfigEntries(
        fsConfig: File,
        overlaid: List<String>,
        log: (String) -> Unit,
    ) {
        val lines = fsConfig.readLines()
        val existing = lines.mapNotNull {
            val s = it.trim()
            if (s.isEmpty()) null else s.substringBefore(' ').trimEnd('/')
        }.toSet()
        val additions = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        for (rel in overlaid) {
            val parts = rel.split('/')
            for (i in 1 until parts.size) {
                val d = "vendor/" + parts.take(i).joinToString("/")
                if (d !in existing && seen.add(d)) additions.add("$d 0 2000 0755")
            }
            val f = "vendor/$rel"
            if (f !in existing && seen.add(f)) additions.add("$f 0 0 0644")
        }
        if (additions.isNotEmpty()) {
            val kept = lines.filter { it.trim().isNotEmpty() && !it.trimStart().startsWith('#') }
            fsConfig.writeText((kept + additions).joinToString("\n") + "\n")
            log("  added ${additions.size} fs_config entries")
        }
    }

    private fun mergeFileContexts(
        fileContexts: File,
        addFile: File,
        log: (String) -> Unit,
    ): Int {
        val existing = fileContexts.readLines().toMutableList()
        val existingSet = existing.map { it.trim() }.toSet()
        val added = mutableListOf<String>()
        for (line in addFile.readLines()) {
            val s = line.trim()
            if (s.isEmpty() || s.startsWith('#')) continue
            if (s !in existingSet) added.add(s)
        }
        if (added.isNotEmpty()) {
            existing.addAll(added)
            fileContexts.writeText(existing.joinToString("\n") + "\n")
            log("  added ${added.size} SELinux file_contexts rule(s)")
        }
        return added.size
    }

    private fun ensureHalFileContexts(
        fileContexts: File,
        overlaid: List<String>,
        log: (String) -> Unit,
    ): Int {
        val existing = if (fileContexts.exists()) fileContexts.readLines().toMutableList() else mutableListOf()
        val existingPaths = existing.mapNotNull {
            val s = it.trim()
            if (s.isEmpty() || s.startsWith('#')) null else s.substringBefore(' ')
        }.toSet()
        val additions = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        for (rel in overlaid) {
            if (!rel.endsWith(".so")) continue
            if (!rel.startsWith("lib/") && !rel.startsWith("lib64/")) continue
            val escaped = "/vendor/" + buildString(rel.length + 8) {
                for (ch in rel) {
                    if (ch in "\\.^$|?*+()[]{}") append('\\')
                    append(ch)
                }
            }
            if (escaped !in existingPaths && seen.add(escaped)) {
                additions.add("$escaped u:object_r:same_process_hal_file:s0")
            }
        }
        if (additions.isNotEmpty()) {
            existing.addAll(additions)
            fileContexts.writeText(existing.joinToString("\n") + "\n")
            log("  added ${additions.size} same_process_hal_file rule(s) for overlaid libs")
        }
        return additions.size
    }

    private fun prepareCannedFsConfig(workdir: File, fsConfig: File): File {
        val lines = fsConfig.readLines()
        val hasRoot = lines.any {
            val s = it.trim()
            s == "/" || s.startsWith("/ ")
        }
        if (hasRoot) return fsConfig
        val out = File(workdir, "canned_fs_config")
        val content = buildString {
            append("/ 0 2000 0755\n")
            for (line in lines) {
                if (line.isNotBlank()) append(line).append('\n')
            }
        }
        out.writeText(content)
        return out
    }

    private fun parseProp(text: String): List<Pair<String, String>> =
        text.lines().mapNotNull { line ->
            val s = line.trim()
            if (s.isEmpty() || s.startsWith('#') || !s.contains('=')) null
            else s.substringBefore('=').trim() to s.substringAfter('=').trim()
        }

    private fun mergeBuildProp(
        buildProp: File,
        props: List<Pair<String, String>>,
        profile: PayloadProfile,
        log: (String) -> Unit,
    ): Pair<Int, Int> {
        val existing = if (buildProp.exists()) buildProp.readLines() else emptyList()
        val lookup = props.toMap()
        val out = mutableListOf<String>()
        val written = mutableSetOf<String>()
        for (line in existing) {
            val s = line.trim()
            if (s.isEmpty() || s.startsWith('#') || !s.contains('=')) {
                out.add(line)
                continue
            }
            val k = s.substringBefore('=').trim()
            if (k in lookup) {
                out.add("$k=${lookup[k]}")
                written.add(k)
            } else {
                out.add(line)
            }
        }
        val appended = props.filter { it.first !in written }
        if (appended.isNotEmpty()) {
            if (out.isNotEmpty() && out.last().isNotBlank()) out.add("")
            out.add("# A75 Patcher (${profile.title})")
            appended.forEach { (k, v) -> out.add("$k=$v") }
        }
        buildProp.writeText(out.joinToString("\n") + "\n")
        log("  merged ${props.size} prop(s); replaced ${written.size}, appended ${appended.size}")
        return written.size to appended.size
    }

    private fun shrinkExt4Image(image: File, log: (String) -> Unit) {
        val e2fsck = File(nativeBinDir, "libe2fsck.so")
        val tune2fs = File(nativeBinDir, "libtune2fs.so")
        val resize2fs = File(nativeBinDir, "libresize2fs.so")
        if (!e2fsck.exists() || !tune2fs.exists() || !resize2fs.exists()) {
            log("  NOTE: e2fsck/tune2fs/resize2fs not bundled; skipping resize2fs -M shrink")
            return
        }
        val before = image.length()
        log("  shrinking ext4 (e2fsck -fy -> tune2fs -m 0 -> resize2fs -M)")
        val shrinkResult = runCatching {
            runToolAllowCodes("libe2fsck.so", listOf("-fy", image.absolutePath), setOf(0, 1), log)
            runTool("libtune2fs.so", listOf("-m", "0", image.absolutePath), log)
            runTool("libresize2fs.so", listOf("-M", image.absolutePath), log)
        }
        shrinkResult.onSuccess {
            val after = image.length()
            log("  shrunk ext4: ${before / (1024L * 1024L)} MiB -> ${after / (1024L * 1024L)} MiB")
        }.onFailure { err ->
            val msg = err.message ?: "unknown error"
            if (msg.contains("status 159")) {
                log("  WARNING: shrink tool diblokir Android seccomp (SIGSYS/159); memakai image ext4 hasil e2fsdroid tanpa resize2fs")
            } else {
                log("  WARNING: shrink ext4 dilewati ($msg); memakai image ext4 hasil e2fsdroid")
            }
        }
    }

    private fun runTool(libName: String, args: List<String>, log: (String) -> Unit) {
        runToolAllowCodes(libName, args, setOf(0), log)
    }

    private fun runToolAllowCodes(
        libName: String,
        args: List<String>,
        allowedCodes: Set<Int>,
        log: (String) -> Unit,
    ): Int {
        val bin = File(nativeBinDir, libName)
        if (!bin.exists()) throw PatchException("Native tool missing: $libName")
        val cmd = listOf(bin.absolutePath) + args
        log("$ $libName ${args.joinToString(" ")}")
        val process = ProcessBuilder(cmd).redirectErrorStream(true).start()
        var processingCount = 0
        process.inputStream.bufferedReader().forEachLine { line ->
            val clean = line.replace(Regex("\u001B\\[[0-9;]*m"), "")
            if (clean.isBlank()) return@forEachLine
            if (clean.startsWith("Processing ")) {
                processingCount++
                if (processingCount == 1 || processingCount % 200 == 0) {
                    log("  $clean ($processingCount entries...)")
                }
            } else {
                log("  $clean")
            }
        }
        val exit = process.waitFor()
        if (exit !in allowedCodes) throw PatchException("$libName exited with status $exit")
        return exit
    }

    private fun copyUriToFile(uri: Uri, dest: File) {
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { output -> input.copyTo(output) }
        } ?: throw IOException("Unable to open input URI: $uri")
    }

    private fun copyFileToUri(src: File, uri: Uri) {
        context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
            src.inputStream().use { input -> input.copyTo(output) }
        } ?: throw IOException("Unable to open output URI: $uri")
    }
}
