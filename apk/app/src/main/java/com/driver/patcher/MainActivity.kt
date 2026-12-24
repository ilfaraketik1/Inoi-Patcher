package com.driver.patcher

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.driver.patcher.core.DetectedImageInfo
import com.driver.patcher.core.Ext4SizeMode
import com.driver.patcher.core.Ft8725OcPatcher
import com.driver.patcher.core.OutputFsMode
import com.driver.patcher.core.PayloadProfile
import com.driver.patcher.core.VendorPackOptions
import com.driver.patcher.core.VendorPatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val DarkPalette = darkColorScheme(
    primary = Color(0xFFFFFFFF),
    onPrimary = Color(0xFF0E0E10),
    secondary = Color(0xFFE6E6EA),
    onSecondary = Color(0xFF0E0E10),
    background = Color(0xFF0E0E10),
    onBackground = Color(0xFFF5F5F7),
    surface = Color(0xFF17171A),
    onSurface = Color(0xFFF5F5F7),
    surfaceVariant = Color(0xFF1C1C20),
    onSurfaceVariant = Color(0xFF8A8A91),
    outline = Color(0xFF2A2A2F),
)

private val LightPalette = lightColorScheme(
    primary = Color(0xFF111114),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF1D1D1F),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF111114),
    surface = Color(0xFFF6F6F7),
    onSurface = Color(0xFF111114),
    surfaceVariant = Color(0xFFEAEAEE),
    onSurfaceVariant = Color(0xFF6B6B73),
    outline = Color(0xFFDCDCE0),
)

private val EROFS_COMPRESSORS = listOf("lz4", "lz4hc", "lzma", "deflate", "zstd")
private const val MAX_LOG_LINES = 800

private fun appendLog(logLines: SnapshotStateList<String>, line: String) {
    if (logLines.size >= MAX_LOG_LINES) {
        val drop = logLines.size - MAX_LOG_LINES + 1
        repeat(drop) { logLines.removeAt(0) }
    }
    logLines.add(line)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            var darkTheme by remember { mutableStateOf<Boolean?>(null) }
            val systemDark = isSystemInDarkTheme()
            val effectiveDark = darkTheme ?: systemDark
            MaterialTheme(colorScheme = if (effectiveDark) DarkPalette else LightPalette) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.safeDrawing),
                    ) {
                        A75PatcherScreen(
                            isDark = effectiveDark,
                            onToggleTheme = { darkTheme = !effectiveDark },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun A75PatcherScreen(
    isDark: Boolean,
    onToggleTheme: () -> Unit,
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var settingsOpen by remember { mutableStateOf(false) }

    val tabs = listOf("Mesa", "R54", "OC Panel")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = context.getString(R.string.title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { settingsOpen = true }) {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = "Settings",
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
        }

        Text(
            text = context.getString(R.string.subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.primary,
            indicator = { tabPositions ->
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                    color = MaterialTheme.colorScheme.primary,
                )
            },
        ) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    text = {
                        Text(
                            text = title,
                            fontWeight = if (selectedTab == index) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
                )
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            when (selectedTab) {
                0 -> DriverPatcherTab(profile = PayloadProfile.MESA)
                1 -> DriverPatcherTab(profile = PayloadProfile.R54)
                2 -> OcPanelTab()
            }
        }

        CreditsRow()
    }

    if (settingsOpen) {
        SettingsDialog(
            isDark = isDark,
            onSelectTheme = { dark -> if (dark != isDark) onToggleTheme() },
            onDismiss = { settingsOpen = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DriverPatcherTab(profile: PayloadProfile) {
    val context = LocalContext.current
    val activity = context as ComponentActivity
    var inputUri by remember(profile) { mutableStateOf<Uri?>(null) }
    var outputUri by remember(profile) { mutableStateOf<Uri?>(null) }
    var inputName by remember(profile) { mutableStateOf("") }
    var outputName by remember(profile) { mutableStateOf("") }
    var detectedInfo by remember(profile) { mutableStateOf<DetectedImageInfo?>(null) }
    var detecting by remember(profile) { mutableStateOf(false) }
    var busy by remember(profile) { mutableStateOf(false) }
    val logLines = remember(profile) { mutableStateListOf<String>() }

    var advancedOpen by remember(profile) { mutableStateOf(false) }
    var compressionAlgo by remember(profile) { mutableStateOf("lz4hc") }
    var compressionLevel by remember(profile) { mutableStateOf(9f) }
    var utcInput by remember(profile) { mutableStateOf("") }
    var hwuiUseVulkan by remember(profile) { mutableStateOf<Boolean?>(null) }
    var outputFs by remember(profile) { mutableStateOf(OutputFsMode.AUTO) }
    var ext4SizeMode by remember(profile) { mutableStateOf(Ext4SizeMode.TIGHT) }
    var outputSparse by remember(profile) { mutableStateOf(false) }

    val effectiveFs: String? = when (outputFs) {
        OutputFsMode.EROFS -> "erofs"
        OutputFsMode.EXT4 -> "ext4"
        OutputFsMode.AUTO -> detectedInfo?.takeIf { !it.isSparse && (it.fs == "erofs" || it.fs == "ext4") }?.fs
    }

    val defaultOutName = "vendor_a75_${profile.id}.img"

    val pickInput = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        inputUri = uri
        inputName = displayName(context, uri)
        outputFs = OutputFsMode.AUTO
        detectedInfo = null
        detecting = true
        activity.lifecycleScope.launch {
            val info = withContext(Dispatchers.IO) {
                runCatching { VendorPatcher(context).inspectHeader(uri) }.getOrNull()
            }
            if (inputUri == uri) {
                detectedInfo = info
                detecting = false
                if (info != null) {
                    val sz = if (info.sizeBytes > 0) " (${String.format("%.2f MiB", info.sizeBytes / (1024.0 * 1024.0))})" else ""
                    val desc = when {
                        info.isSparse -> "SPARSE (konversi ke raw dulu di PC)"
                        info.fs == "erofs" -> "EROFS"
                        info.fs == "ext4" -> "EXT4"
                        else -> "tidak dikenal"
                    }
                    logLines.add("Cek partisi: $desc$sz")
                }
            }
        }
    }

    val pickOutput = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        outputUri = uri
        outputName = displayName(context, uri)
    }

    LaunchedEffect(profile) {
        VendorPatcher(context).preparePayloadAsync(profile)
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (profile == PayloadProfile.MESA) {
                        "Mesa Panfrost / PanVK (ilfaraketik1/inoi-mesa)"
                    } else {
                        "Mali r54p1 Full Payload (ilfaraketik1/inoi-r54)"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = if (profile == PayloadProfile.MESA) {
                        "Overlays libEGL_mesa, libgallium_dri, vulkan.panvk and merges ro.hardware.egl=mesa / ro.hardware.vulkan=panvk."
                    } else {
                        "Overlays 71 r54p1 libraries, merges 12 YUV buckets (egl-yuv-buckets.prop) and 4 SELinux rules (file_contexts.add)."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FileRow(
                    label = "Input vendor.img",
                    value = inputName,
                    buttonText = "Browse",
                    enabled = !busy,
                    onClick = {
                        pickInput.launch(
                            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                addCategory(Intent.CATEGORY_OPENABLE)
                                type = "*/*"
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                            },
                        )
                    },
                )
                if (detecting) {
                    Text(
                        text = "Memeriksa jenis partisi...",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    detectedInfo?.let { info ->
                        val sizeText = if (info.sizeBytes > 0) {
                            " · " + String.format("%.2f MiB", info.sizeBytes / (1024.0 * 1024.0))
                        } else {
                            ""
                        }
                        val labelText = when {
                            info.isSparse -> "Partisi terdeteksi: SPARSE$sizeText (konversi ke raw dulu di PC)"
                            info.fs == "erofs" -> "Partisi terdeteksi: EROFS$sizeText"
                            info.fs == "ext4" -> "Partisi terdeteksi: EXT4$sizeText"
                            else -> "Partisi terdeteksi: tidak dikenal$sizeText"
                        }
                        val tint = if (info.isSparse || info.fs == "unknown") {
                            Color(0xFFE07A5F)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Text(
                            text = labelText,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = tint,
                        )
                    }
                }
                FileRow(
                    label = "Output vendor.img",
                    value = outputName,
                    buttonText = "Save as",
                    enabled = !busy,
                    onClick = {
                        pickOutput.launch(
                            Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                                addCategory(Intent.CATEGORY_OPENABLE)
                                type = "application/octet-stream"
                                putExtra(Intent.EXTRA_TITLE, defaultOutName)
                                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                                addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                            },
                        )
                    },
                )
                if (profile == PayloadProfile.MESA) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "ro.hwui.use_vulkan",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(null to "Default", true to "true", false to "false").forEach { (value, label) ->
                                FilterChip(
                                    selected = hwuiUseVulkan == value,
                                    enabled = !busy,
                                    onClick = { hwuiUseVulkan = value },
                                    label = { Text(label, fontFamily = FontFamily.Monospace) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }

        TextButton(onClick = { advancedOpen = !advancedOpen }, enabled = !busy) {
            Text(
                text = (if (advancedOpen) "▾ " else "▸ ") + "Advanced pack options",
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        AnimatedVisibility(visible = advancedOpen) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Output filesystem", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                        val autoLabel = when (detectedInfo?.takeIf { !it.isSparse && (it.fs == "erofs" || it.fs == "ext4") }?.fs) {
                            "erofs" -> "Auto (EROFS)"
                            "ext4" -> "Auto (ext4)"
                            else -> "Auto"
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutputFsMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = outputFs == mode,
                                    enabled = !busy,
                                    onClick = { outputFs = mode },
                                    label = {
                                        Text(
                                            when (mode) {
                                                OutputFsMode.AUTO -> autoLabel
                                                OutputFsMode.EROFS -> "EROFS"
                                                OutputFsMode.EXT4 -> "ext4"
                                            },
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                    ),
                                )
                            }
                        }
                        if (outputFs == OutputFsMode.EROFS && detectedInfo?.fs == "ext4") {
                            Text(
                                text = "Mengonversi ext4 ke EROFS terkompresi. Pastikan kernel & fstab mendukung EROFS di /vendor.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else if (outputFs == OutputFsMode.EXT4 && detectedInfo?.fs == "erofs") {
                            Text(
                                text = "Mengonversi EROFS ke ext4. Pastikan kernel & fstab mendukung ext4 di /vendor.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    when (effectiveFs) {
                        "ext4" -> {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("ext4 ukuran / headroom", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                                Text(
                                    text = "ext4 tidak mendukung kompresi filesystem. Mode Minimal menjalankan e2fsck -fy, tune2fs -m 0, dan resize2fs -M.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Ext4SizeMode.entries.forEach { mode ->
                                        FilterChip(
                                            selected = ext4SizeMode == mode,
                                            enabled = !busy,
                                            onClick = { ext4SizeMode = mode },
                                            label = {
                                                Text(
                                                    when (mode) {
                                                        Ext4SizeMode.TIGHT -> "Minimal"
                                                        Ext4SizeMode.NORMAL -> "Normal"
                                                        Ext4SizeMode.ROOMY -> "Lega"
                                                    },
                                                )
                                            },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                        "erofs" -> {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("EROFS compression", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                                EROFS_COMPRESSORS.chunked(3).forEach { rowAlgos ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        rowAlgos.forEach { algo ->
                                            FilterChip(
                                                selected = compressionAlgo == algo,
                                                enabled = !busy,
                                                onClick = { compressionAlgo = algo },
                                                label = { Text(algo, fontFamily = FontFamily.Monospace) },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                                ),
                                            )
                                        }
                                    }
                                }
                            }

                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Level", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    Text(compressionLevel.toInt().toString())
                                }
                                Slider(
                                    value = compressionLevel,
                                    onValueChange = { compressionLevel = it },
                                    valueRange = 0f..9f,
                                    steps = 8,
                                    enabled = !busy,
                                )
                            }
                        }
                        else -> {
                            Text(
                                text = "Pilih input vendor.img terlebih dahulu agar opsi kompresi menyesuaikan format partisi (ext4 / EROFS).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Sparse output (img2simg)",
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.weight(1f),
                        )
                        FilterChip(
                            selected = outputSparse,
                            enabled = !busy,
                            onClick = { outputSparse = !outputSparse },
                            label = { Text(if (outputSparse) "Aktif" else "Mati") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = utcInput,
                            onValueChange = { utcInput = it.filter(Char::isDigit) },
                            label = { Text("Fixed UTC timestamp") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = {
                            utcInput = (System.currentTimeMillis() / 1000).toString()
                        }) { Text("Now") }
                    }
                }
            }
        }

        Button(
            onClick = {
                val inUri = inputUri ?: return@Button
                val outUri = outputUri ?: return@Button
                val pack = VendorPackOptions(
                    erofsCompression = compressionAlgo,
                    erofsLevel = compressionLevel.toInt().let { if (it == 0) null else it },
                    timestamp = utcInput.trim().toLongOrNull(),
                    hwuiUseVulkan = if (profile == PayloadProfile.MESA) hwuiUseVulkan else null,
                    outputFs = outputFs,
                    ext4SizeMode = ext4SizeMode,
                    outputSparse = outputSparse,
                )
                busy = true
                logLines.clear()
                activity.lifecycleScope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            VendorPatcher(context).run(profile, inUri, outUri, pack) { line ->
                                activity.runOnUiThread { appendLog(logLines, line) }
                            }
                        }
                    }
                    busy = false
                    result.onSuccess { meta ->
                        val fmt = "${meta.inputFormat} -> ${meta.outputFormat}" +
                            if (meta.outputSparse) " (sparse)" else ""
                        appendLog(logLines, "")
                        appendLog(logLines, "DONE [$fmt] — wrote ${meta.outputSize} bytes (${meta.overlaidFiles} files, ${meta.propsReplaced} replaced, ${meta.propsAppended} appended, ${meta.selinuxRulesAdded} SELinux rules).")
                    }.onFailure { err ->
                        appendLog(logLines, "")
                        appendLog(logLines, "FAILED: ${err.message}")
                    }
                }
            },
            enabled = !busy && inputUri != null && outputUri != null,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
        ) {
            Text(if (busy) "Patching…" else "Patch ${profile.id.uppercase()}", fontWeight = FontWeight.SemiBold)
        }

        Box(modifier = Modifier.height(5.dp)) {
            if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        LogPanel(logLines = logLines, modifier = Modifier.fillMaxWidth().height(220.dp))
    }
}

@Composable
private fun OcPanelTab() {
    val context = LocalContext.current
    val activity = context as ComponentActivity
    var inputUri by remember { mutableStateOf<Uri?>(null) }
    var outputUri by remember { mutableStateOf<Uri?>(null) }
    var inputName by remember { mutableStateOf("") }
    var outputName by remember { mutableStateOf("") }
    var mode by remember { mutableIntStateOf(3) } // 2, 3, or 5
    var slot0 by remember { mutableStateOf("30") }
    var slot1 by remember { mutableStateOf("60") }
    var slot2 by remember { mutableStateOf("90") }
    var slot3 by remember { mutableStateOf("120") }
    var slot4 by remember { mutableStateOf("144") }
    var busy by remember { mutableStateOf(false) }
    val logLines = remember { mutableStateListOf<String>() }

    val pickInput = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult
        inputUri = uri
        inputName = displayName(context, uri)
        activity.lifecycleScope.launch {
            val inspected = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Cannot read image")
                    Ft8725OcPatcher.analyze(bytes)
                }
            }
            inspected.onSuccess { ctx ->
                mode = ctx.detectedMode
                slot0 = ctx.extra30.toString()
                slot1 = ctx.cur[0].toString()
                slot2 = ctx.hz3.toString()
                slot3 = ctx.cur[1].toString()
                slot4 = ctx.extra144.toString()
                logLines.clear()
                logLines.add("Terdeteksi: OFox FT8725 (${Ft8725OcPatcher.KO_NAME})")
                logLines.add("Mode sekarang: ${ctx.detectedMode} slot")
            }.onFailure { err ->
                logLines.clear()
                logLines.add("FAILED: ${err.message}")
            }
        }
    }

    val pickOutput = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult
        outputUri = uri
        outputName = displayName(context, uri)
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "OC Panel — INOI A75 Elegance (OFox FT8725)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Targets panel-truly-ft8725-vdo-m9903.ko inside vendor_boot/OFox v4. Ascending 30–240 Hz, distinct values, AVB footer preserved.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FileRow(
                    label = "Input vendor_boot / OFox (.img)",
                    value = inputName,
                    buttonText = "Browse",
                    enabled = !busy,
                    onClick = {
                        pickInput.launch(
                            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                addCategory(Intent.CATEGORY_OPENABLE)
                                type = "*/*"
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            },
                        )
                    },
                )
                FileRow(
                    label = "Output patched image",
                    value = outputName,
                    buttonText = "Save as",
                    enabled = !busy,
                    onClick = {
                        pickOutput.launch(
                            Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                                addCategory(Intent.CATEGORY_OPENABLE)
                                type = "application/octet-stream"
                                putExtra(Intent.EXTRA_TITLE, "OFox_ft8725_patched.img")
                                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                            },
                        )
                    },
                )
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Jumlah slot", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2 to "2 slot", 3 to "3 slot", 5 to "5 mode").forEach { (m, label) ->
                        FilterChip(
                            selected = mode == m,
                            onClick = { mode = m },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        )
                    }
                }

                if (mode == 5) {
                    HzField("Slot 0 (tambahan, awal 30 Hz)", slot0) { slot0 = it }
                }
                HzField("Slot 1 (awal 60 Hz)", slot1) { slot1 = it }
                if (mode != 2) {
                    HzField("Slot 2 (awal 90 Hz)", slot2) { slot2 = it }
                }
                HzField(if (mode == 2) "Slot 2 (awal 120 Hz)" else "Slot 3 (awal 120 Hz)", slot3) { slot3 = it }
                if (mode == 5) {
                    HzField("Slot 4 (tambahan, awal 144 Hz)", slot4) { slot4 = it }
                }
            }
        }

        Button(
            onClick = {
                val inUri = inputUri ?: return@Button
                val outUri = outputUri ?: return@Button
                busy = true
                logLines.clear()
                activity.lifecycleScope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            Ft8725OcPatcher.patch(
                                context = context,
                                inputUri = inUri,
                                outputUri = outUri,
                                mode = mode,
                                slot0 = slot0.toIntOrNull() ?: 30,
                                slot1 = slot1.toIntOrNull() ?: 60,
                                slot2 = slot2.toIntOrNull() ?: 90,
                                slot3 = slot3.toIntOrNull() ?: 120,
                                slot4 = slot4.toIntOrNull() ?: 144,
                            ) { line -> activity.runOnUiThread { appendLog(logLines, line) } }
                        }
                    }
                    busy = false
                    result.onSuccess { res ->
                        appendLog(logLines, "Selesai. Mode baru: ${res.orderedHz.joinToString(" / ")} Hz")
                        res.info.forEachIndexed { i, v ->
                            appendLog(logLines, "Slot ${i + 1}: ${v.hz} Hz | VFP ${v.vfp} | clock ${v.clock} kHz")
                        }
                    }.onFailure { err ->
                        appendLog(logLines, "FAILED: ${err.message}")
                    }
                }
            },
            enabled = !busy && inputUri != null && outputUri != null,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
        ) {
            Text(if (busy) "Patching…" else "Patch OC Panel", fontWeight = FontWeight.SemiBold)
        }

        Box(modifier = Modifier.height(5.dp)) {
            if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        LogPanel(logLines = logLines, modifier = Modifier.fillMaxWidth().height(200.dp))
    }
}

@Composable
private fun HzField(label: String, value: String, onChange: (String) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        OutlinedTextField(
            value = value,
            onValueChange = { onChange(it.filter(Char::isDigit)) },
            singleLine = true,
            suffix = { Text("Hz") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.width(105.dp),
        )
    }
}

@Composable
private fun FileRow(
    label: String,
    value: String,
    buttonText: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = value,
                onValueChange = {},
                readOnly = true,
                placeholder = { Text("Not selected") },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onClick,
                enabled = enabled,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(buttonText)
            }
        }
    }
}

@Composable
private fun CreditsRow() {
    val uriHandler = LocalUriHandler.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        TextButton(
            onClick = { uriHandler.openUri("https://github.com/ilfaraketik1/inoi-mesa") },
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
        ) {
            Text(
                text = "inoi-mesa / inoi-r54",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(
            onClick = { uriHandler.openUri("https://github.com/ilfaraketik1/Inoi-Patcher") },
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_github),
                contentDescription = "GitHub",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.height(14.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "com.driver.patcher",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SettingsDialog(
    isDark: Boolean,
    onSelectTheme: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Theme", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = isDark,
                        onClick = { onSelectTheme(true) },
                        label = { Text("Dark") },
                    )
                    FilterChip(
                        selected = !isDark,
                        onClick = { onSelectTheme(false) },
                        label = { Text("Light") },
                    )
                }
                Text(
                    text = "A75 Patcher (com.driver.patcher). Always keep backups of your stock vendor.img, vendor_boot.img, and vbmeta.img before flashing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
private fun LogPanel(
    logLines: SnapshotStateList<String>,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(logLines.size) {
        if (logLines.isNotEmpty()) listState.scrollToItem(logLines.size - 1)
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier,
    ) {
        if (logLines.isEmpty()) {
            Text(
                text = "Logs will appear here.",
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp),
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(12.dp),
            ) {
                items(logLines) { line ->
                    Text(
                        text = line,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

private fun displayName(context: android.content.Context, uri: Uri): String =
    try {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && idx >= 0) cursor.getString(idx) else uri.toString()
        } ?: uri.toString()
    } catch (_: Exception) {
        uri.toString()
    }
