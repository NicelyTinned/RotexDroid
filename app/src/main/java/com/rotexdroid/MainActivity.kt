package com.rotexdroid

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    RotexDroidApp()
                }
            }
        }
    }
}

@Composable
private fun RotexDroidApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var parts by remember { mutableStateOf<List<ApkPart>>(emptyList()) }
    var replacements by remember { mutableStateOf<Map<String, File>>(emptyMap()) }
    var notice by remember { mutableStateOf("Import Roblox APK files or try detecting the installed app.") }
    var busy by remember { mutableStateOf(false) }
    var browserOpen by remember { mutableStateOf(false) }
    var currentFolder by remember { mutableStateOf("") }
    var selectedAsset by remember { mutableStateOf<String?>(null) }
    var previewBytes by remember { mutableStateOf<ByteArray?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewTypeface by remember { mutableStateOf<Typeface?>(null) }
    var previewText by remember { mutableStateOf<String?>(null) }
    var previewError by remember { mutableStateOf<String?>(null) }
    var pendingFontTargets by remember { mutableStateOf<List<String>>(emptyList()) }
    var patchOutputName by remember { mutableStateOf("RotexDroid-patched.apk") }
    var showClearStagedConfirmation by remember { mutableStateOf(false) }

    val basePart = parts.firstOrNull { it.isBase } ?: parts.firstOrNull()

    val importApks = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                busy = true
                try {
                    val imported = withContext(Dispatchers.IO) {
                        WorkspaceManager.copyImportedApks(context, context.contentResolver, uris)
                    }
                    if (imported.isEmpty()) {
                        notice = "No .apk files were imported. Select base.apk and any split APKs."
                    } else {
                        parts = imported
                        replacements = emptyMap()
                        browserOpen = false
                        notice = "Imported ${imported.size} APK file(s). Base package: ${imported.firstOrNull { it.isBase }?.displayName ?: "not identified"}."
                    }
                } catch (error: Exception) {
                    notice = "Import failed: ${error.message ?: error.javaClass.simpleName}"
                } finally {
                    busy = false
                }
            }
        }
    }

    val importAssetReplacement = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val targetAsset = selectedAsset
        if (uri != null && targetAsset != null) {
            scope.launch {
                busy = true
                try {
                    val copied = withContext(Dispatchers.IO) {
                        val file = WorkspaceManager.copyReplacement(context, context.contentResolver, uri)
                        when {
                            ApkAssetRepository.isPreviewableImage(targetAsset) -> {
                                val targetExtension = targetAsset.substringAfterLast('.', "").lowercase()
                                val replacementExtension = file.extension.lowercase()
                                val sameFormat = targetExtension == replacementExtension ||
                                    (targetExtension in setOf("jpg", "jpeg") && replacementExtension in setOf("jpg", "jpeg"))
                                require(sameFormat) { "Choose a .$targetExtension file so the asset keeps a valid file format." }
                            }
                            ApkAssetRepository.isPreviewableFont(targetAsset) -> {
                                require(ApkAssetRepository.FONT_EXTENSIONS.contains(file.extension.lowercase())) {
                                    "Choose a .ttf, .otf, or .ttc font file."
                                }
                                Typeface.createFromFile(file)
                            }
                            else -> error("This asset type cannot be replaced from the current editor.")
                        }
                        file
                    }
                    replacements = replacements + (targetAsset to copied)
                    val replacementData = withContext(Dispatchers.IO) { copied.readBytes() }
                    previewBytes = replacementData
                    previewBitmap = if (ApkAssetRepository.isPreviewableImage(targetAsset)) {
                        withContext(Dispatchers.IO) { AssetPreviewDecoder.decodeBitmap(replacementData, targetAsset) }
                    } else null
                    previewTypeface = if (ApkAssetRepository.isPreviewableFont(targetAsset)) {
                        withContext(Dispatchers.IO) { Typeface.createFromFile(copied) }
                    } else null
                    previewText = if (ApkAssetRepository.isPreviewableText(targetAsset)) {
                        String(replacementData, Charsets.UTF_8).take(16_000)
                    } else null
                    previewError = null
                    notice = "Replacement staged for ${targetAsset.substringAfterLast('/')}"
                } catch (error: Exception) {
                    notice = "Could not use that replacement: ${error.message ?: error.javaClass.simpleName}"
                } finally {
                    busy = false
                }
            }
        }
    }

    val importFonts = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val targets = pendingFontTargets
        if (uri != null && targets.isNotEmpty()) {
            scope.launch {
                busy = true
                try {
                    val fontFile = withContext(Dispatchers.IO) {
                        val file = WorkspaceManager.copyReplacement(context, context.contentResolver, uri)
                        require(ApkAssetRepository.FONT_EXTENSIONS.contains(file.extension.lowercase())) {
                            "Choose a .ttf, .otf, or .ttc font file."
                        }
                        Typeface.createFromFile(file)
                        file
                    }
                    replacements = replacements + targets.associateWith { fontFile }
                    notice = "Applied ${fontFile.name} to ${targets.size} font asset(s). Export the pack to save the changes."
                } catch (error: Exception) {
                    notice = "Bulk font replacement failed: ${error.message ?: error.javaClass.simpleName}"
                } finally {
                    pendingFontTargets = emptyList()
                    busy = false
                }
            }
        } else {
            pendingFontTargets = emptyList()
        }
    }

    val exportPack = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                busy = true
                try {
                    withContext(Dispatchers.IO) {
                        val output = context.contentResolver.openOutputStream(uri)
                            ?: error("Android could not create the selected output file.")
                        output.use { TexturePackExporter.write(it, replacements) }
                    }
                    notice = "Asset pack exported successfully."
                } catch (error: Exception) {
                    notice = "Export failed: ${error.message ?: error.javaClass.simpleName}"
                } finally {
                    busy = false
                }
            }
        }
    }

    val buildPatchedApk = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                busy = true
                notice = "Building and signing the patched APK package…"
                var temporaryOutput: File? = null
                try {
                    val result = withContext(Dispatchers.IO) {
                        validateRobloxPackageSet(parts)
                        val extension = if (parts.size > 1) ".zip" else ".apk"
                        temporaryOutput = File(context.cacheDir, "rotexdroid-patched-${System.nanoTime()}$extension")
                        val identity = ApkSigningIdentity.loadOrCreate()
                        ApkPatchBuilder.build(parts, replacements, requireNotNull(temporaryOutput), identity)
                    }
                    withContext(Dispatchers.IO) {
                        val destination = context.contentResolver.openOutputStream(uri)
                            ?: error("Android could not create the selected output file.")
                        destination.use { output ->
                            requireNotNull(temporaryOutput).inputStream().use { it.copyTo(output, 128 * 1024) }
                        }
                    }
                    notice = if (result.isSplitPackage) {
                        "Built and signed ${result.patchedApkCount} APK splits with ${result.patchedAssetCount} asset replacement(s). Extract the ZIP and install all APKs together."
                    } else {
                        "Built and signed the patched APK with ${result.patchedAssetCount} asset replacement(s). Uninstall the official Roblox app before installing this differently signed build."
                    }
                } catch (error: Exception) {
                    notice = "APK build failed: ${error.message ?: error.javaClass.simpleName}"
                } finally {
                    temporaryOutput?.delete()
                    busy = false
                }
            }
        }
    }

    if (browserOpen && basePart != null) {
        AssetBrowserScreen(
            part = basePart,
            folder = currentFolder,
            replacements = replacements,
            onFolderChange = { currentFolder = it },
            onBack = { browserOpen = false },
            onReplaceAllFonts = { fontTargets ->
                if (fontTargets.isEmpty()) {
                    notice = "No .ttf, .otf, or .ttc font files were found in assets/content/."
                } else {
                    pendingFontTargets = fontTargets
                    importFonts.launch(arrayOf("font/ttf", "font/otf", "application/octet-stream", "*/*"))
                }
            },
            onAssetClick = { assetPath ->
                selectedAsset = assetPath
                previewBytes = null
                previewBitmap = null
                previewTypeface = null
                previewText = null
                previewError = null
                scope.launch {
                    busy = true
                    try {
                        val replacement = replacements[assetPath]
                        val preview = withContext(Dispatchers.IO) {
                            val bytes = replacement?.readBytes() ?: ApkAssetRepository.readEntry(basePart.file, assetPath)
                            val font = if (bytes != null && ApkAssetRepository.isPreviewableFont(assetPath)) {
                                runCatching {
                                    val extension = assetPath.substringAfterLast('.', "ttf")
                                    val temp = File(context.cacheDir, "font-preview-${System.nanoTime()}.$extension")
                                    temp.writeBytes(bytes)
                                    Typeface.createFromFile(temp)
                                }.getOrNull()
                            } else null
                            val text = if (bytes != null && ApkAssetRepository.isPreviewableText(assetPath)) {
                                String(bytes, Charsets.UTF_8).take(32_000)
                            } else if (bytes != null && assetPath.endsWith(".glb", ignoreCase = true)) {
                                AssetPreviewDecoder.extractGlbJson(bytes)
                            } else null
                            val bitmap = if (bytes != null && ApkAssetRepository.isPreviewableImage(assetPath)) {
                                runCatching { AssetPreviewDecoder.decodeBitmap(bytes, assetPath) }.getOrNull()
                            } else null
                            AssetPreviewData(bytes, font, text, bitmap)
                        }
                        previewBytes = preview.bytes
                        previewTypeface = preview.typeface
                        previewText = preview.text
                        previewBitmap = preview.bitmap
                        if (preview.bytes == null) previewError = "This entry could not be read."
                        else if (ApkAssetRepository.isPreviewableFont(assetPath) && preview.typeface == null) {
                            previewError = "Android could not load this font file. It may be unsupported or damaged."
                        }
                    } catch (error: Exception) {
                        previewError = error.message ?: "Preview unavailable."
                    } finally {
                        busy = false
                    }
                }
            }
        )
    } else {
        HomeScreen(
            parts = parts,
            replacementsCount = replacements.size,
            notice = notice,
            busy = busy,
            onDetect = {
                scope.launch {
                    busy = true
                    notice = "Looking for the installed Roblox package…"
                    try {
                        val found = withContext(Dispatchers.IO) { discoverAndCopyRoblox(context) }
                        parts = found
                        replacements = emptyMap()
                        browserOpen = false
                        notice = "Found and copied ${found.size} package file(s)."
                    } catch (error: Exception) {
                        notice = error.message ?: "Could not access the installed Roblox package. Try importing APK files manually."
                    } finally {
                        busy = false
                    }
                }
            },
            onImport = { importApks.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream")) },
            onBrowse = {
                if (basePart != null) {
                    currentFolder = ""
                    browserOpen = true
                }
            },
            onExport = { exportPack.launch("RotexDroid-asset-pack.rotexpack") },
            onClearStaged = { showClearStagedConfirmation = true },
            onBuildPatch = {
                patchOutputName = if (parts.size > 1) "RotexDroid-patched-split-set.zip" else "RotexDroid-patched.apk"
                buildPatchedApk.launch(patchOutputName)
            }
        )
    }

    if (selectedAsset != null) {
        val assetPath = selectedAsset!!
        Dialog(
            onDismissRequest = { selectedAsset = null; previewBytes = null; previewBitmap = null; previewTypeface = null; previewText = null; previewError = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(assetPath.substringAfterLast('/'), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(assetPath, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val bytes = previewBytes
                    val decoded = remember(previewBitmap) { previewBitmap?.asImageBitmap() }
                    if (decoded != null) {
                        Image(
                            bitmap = decoded,
                            contentDescription = "Texture preview",
                            modifier = Modifier.fillMaxWidth().sizeIn(maxHeight = 320.dp),
                            contentScale = ContentScale.Fit
                        )
                        Text("${previewBitmap?.width ?: 0} × ${previewBitmap?.height ?: 0} px · ${formatBytes(bytes?.size?.toLong() ?: 0L)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else if (previewTypeface != null) {
                        Column(
                            modifier = Modifier.fillMaxWidth().height(250.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Font specimen", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            Text(
                                "Aa Bb Cc Dd Ee Ff Gg\nHh Ii Jj Kk Ll Mm Nn\n0123456789  !?@#&",
                                fontFamily = FontFamily(previewTypeface!!),
                                fontSize = 28.sp,
                                lineHeight = 38.sp
                            )
                            Text("The quick brown fox jumps over the lazy dog.", fontFamily = FontFamily(previewTypeface!!), fontSize = 20.sp)
                        }
                    } else if (previewText != null) {
                        Column(
                            modifier = Modifier.fillMaxWidth().height(250.dp).verticalScroll(rememberScrollState())
                        ) {
                            Text(previewText!!, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                        }
                    } else if (previewError != null) {
                        Text(previewError!!, color = MaterialTheme.colorScheme.error)
                    } else if (bytes != null) {
                        Text("${formatBytes(bytes.size.toLong())} · ${assetPath.substringAfterLast('.', "unknown").uppercase()} file", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        AssetPreviewDecoder.inspect(assetPath, bytes).forEach { detail ->
                            Text(detail, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        }
                        Text("This file is available for inspection, but its encoding is not currently decoded into a visual preview.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    val supported = ApkAssetRepository.isPreviewableImage(assetPath) || ApkAssetRepository.isPreviewableFont(assetPath)
                    if (supported) {
                        Button(
                            onClick = {
                                if (ApkAssetRepository.isPreviewableFont(assetPath)) {
                                    importAssetReplacement.launch(arrayOf("font/ttf", "font/otf", "application/octet-stream", "*/*"))
                                } else {
                                    importAssetReplacement.launch(arrayOf("image/*", "application/octet-stream", "*/*"))
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy
                        ) {
                            Text(
                                when {
                                    ApkAssetRepository.isPreviewableFont(assetPath) && replacements.containsKey(assetPath) -> "Replace staged font"
                                    ApkAssetRepository.isPreviewableFont(assetPath) -> "Choose replacement font"
                                    replacements.containsKey(assetPath) -> "Replace staged texture"
                                    else -> "Choose replacement texture"
                                }
                            )
                        }
                    }
                    if (replacements.containsKey(assetPath)) {
                        OutlinedButton(
                            onClick = {
                                replacements = replacements - assetPath
                                selectedAsset = null
                                previewBytes = null
                                previewBitmap = null
                                previewTypeface = null
                                previewText = null
                                previewError = null
                                notice = "Staged replacement removed for ${assetPath.substringAfterLast('/')}"
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy
                        ) { Text("Undo this replacement") }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { selectedAsset = null; previewBytes = null; previewBitmap = null; previewTypeface = null; previewText = null; previewError = null }) { Text("Close") }
                    }
                }
            }
        }
    }

    if (showClearStagedConfirmation) {
        AlertDialog(
            onDismissRequest = { showClearStagedConfirmation = false },
            title = { Text("Clear staged changes?") },
            text = { Text("This removes all ${replacements.size} staged replacements from the current workspace. Your original APK files stay untouched.") },
            confirmButton = {
                TextButton(onClick = {
                    replacements = emptyMap()
                    showClearStagedConfirmation = false
                    notice = "All staged replacements were cleared."
                }) { Text("Clear changes") }
            },
            dismissButton = {
                TextButton(onClick = { showClearStagedConfirmation = false }) { Text("Cancel") }
            }
        )
    }
}

private data class AssetPreviewData(
    val bytes: ByteArray?,
    val typeface: Typeface?,
    val text: String?,
    val bitmap: Bitmap?
)

private fun validateRobloxPackageSet(parts: List<ApkPart>) {
    require(parts.isNotEmpty()) { "Import the Roblox APK files first." }
    require(parts.count { it.isBase } == 1) { "The imported package set must contain exactly one base.apk." }

    // A configuration split is not a standalone APK. Android's archive parser may return
    // null for it, so read the binary manifest from each APK instead of calling
    // PackageManager.getPackageArchiveInfo() on every split.
    val metadata = parts.map { part ->
        val parsed = runCatching { AndroidManifestMetadata.readFromApk(part.file) }
            .getOrElse { failure ->
                error("Could not read package metadata from ${part.displayName}: ${failure.message ?: "invalid APK manifest"}")
            }
        part to parsed
    }

    val baseEntry = metadata.single { it.first.isBase }
    val baseMetadata = baseEntry.second
    require(baseMetadata.packageName == "com.roblox.client") {
        "The base APK is ${baseMetadata.packageName}, not the Roblox Android package (com.roblox.client)."
    }
    require(baseMetadata.splitName == null) {
        "The selected base APK declares itself as split '${baseMetadata.splitName}'. Select the actual base.apk."
    }

    val splitNames = mutableSetOf<String>()
    metadata.filterNot { it.first.isBase }.forEach { (part, split) ->
        require(split.packageName == baseMetadata.packageName) {
            "${part.displayName} belongs to ${split.packageName}, not ${baseMetadata.packageName}."
        }
        require(split.versionCode == baseMetadata.versionCode) {
            "${part.displayName} has a different version code. Import matching files from the same Roblox install."
        }
        val splitName = split.splitName
            ?: error("${part.displayName} has no split name in its manifest. Select a valid Roblox split APK.")
        require(splitNames.add(splitName)) {
            "The split '$splitName' was selected more than once. Remove the duplicate APK."
        }
    }
}

private suspend fun discoverAndCopyRoblox(context: android.content.Context): List<ApkPart> {
    val packageName = "com.roblox.client"
    val info = try {
        if (Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getApplicationInfo(
                packageName,
                PackageManager.ApplicationInfoFlags.of(0)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getApplicationInfo(packageName, 0)
        }
    } catch (missing: PackageManager.NameNotFoundException) {
        error("Roblox was not found. You can import base.apk and its split APKs manually.")
    }

    val pathGroups = listOf(
        buildList {
            add(info.sourceDir)
            info.splitSourceDirs?.let { addAll(it) }
        }.distinct(),
        buildList {
            add(info.publicSourceDir)
            info.splitPublicSourceDirs?.let { addAll(it) }
        }.distinct()
    ).distinct()

    var lastFailure: Exception? = null
    pathGroups.forEach { paths ->
        try {
            val copied = WorkspaceManager.copyInstalledApks(context, paths)
            if (copied.isNotEmpty()) return copied
        } catch (failure: Exception) {
            lastFailure = failure
        }
    }
    error(
        "Android reported the Roblox APK paths, but RotexDroid could not read them. " +
            "Use the file picker to import base.apk and any split APKs. " +
            (lastFailure?.message?.let { "Details: $it" } ?: "")
    )
}

@Composable
private fun HomeScreen(
    parts: List<ApkPart>,
    replacementsCount: Int,
    notice: String,
    busy: Boolean,
    onDetect: () -> Unit,
    onImport: () -> Unit,
    onBrowse: () -> Unit,
    onExport: () -> Unit,
    onClearStaged: () -> Unit,
    onBuildPatch: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("ROTEXDROID", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
        Text("Roblox texture customization for Android", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Start a workspace", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Button(onClick = onDetect, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Detect installed Roblox")
                }
                OutlinedButton(onClick = onImport, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Import APK / split APK files")
                }
                Text("Direct access depends on Android filesystem permissions. Manual import is the fallback.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            Text("Working…")
        }

        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Package files", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (parts.isEmpty()) {
                    Text("No APK files loaded yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    parts.forEach { part ->
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(part.displayName, fontWeight = FontWeight.SemiBold)
                                Text(if (part.isBase) "Base package" else "Split package", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(formatBytes(part.file.length()), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Button(onClick = onBrowse, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text("Browse base APK assets")
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("APK Patch Builder", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "Replaces staged files at their original assets/content/ paths, rebuilds the APK, and signs it with a RotexDroid key stored on this device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onBuildPatch,
                    enabled = parts.isNotEmpty() && replacementsCount > 0 && !busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (parts.size > 1) "Build patched split APK set" else "Build patched APK")
                }
                Text(
                    "The signature will differ from the official app. The official Roblox install must be removed first. This builder changes assets only; it does not alter executable code or bypass client integrity checks. Keep RotexDroid installed to retain its device-local signing key.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Asset pack", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("$replacementsCount replacement(s) staged", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = onExport, enabled = replacementsCount > 0 && !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Export .rotexpack")
                }
                if (replacementsCount > 0) {
                    TextButton(onClick = onClearStaged, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text("Clear all staged changes")
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Text(notice, modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall)
        }

        Text("RotexDroid 0.4.0 · expanded texture previews, asset search, filters and staged-change tools", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AssetBrowserScreen(
    part: ApkPart,
    folder: String,
    replacements: Map<String, File>,
    onFolderChange: (String) -> Unit,
    onBack: () -> Unit,
    onReplaceAllFonts: (List<String>) -> Unit,
    onAssetClick: (String) -> Unit
) {
    var nodes by remember(part.file, folder) { mutableStateOf<List<AssetNode>>(emptyList()) }
    var searchResults by remember(part.file) { mutableStateOf<List<AssetNode>>(emptyList()) }
    var error by remember(part.file, folder) { mutableStateOf<String?>(null) }
    var loading by remember(part.file, folder) { mutableStateOf(true) }
    var searching by remember(part.file) { mutableStateOf(false) }
    var searchQuery by remember(part.file) { mutableStateOf("") }
    var selectedFilter by remember(part.file) { mutableStateOf("All") }
    var sortBySize by remember(part.file) { mutableStateOf(false) }
    var fontAssetPaths by remember(part.file) { mutableStateOf<List<String>>(emptyList()) }
    var fontScanError by remember(part.file) { mutableStateOf<String?>(null) }

    androidx.compose.runtime.LaunchedEffect(part.file) {
        try {
            fontAssetPaths = withContext(Dispatchers.IO) {
                ApkAssetRepository.findAssetsByExtensions(part.file, ApkAssetRepository.FONT_EXTENSIONS)
            }
            fontScanError = null
        } catch (failure: Exception) {
            fontAssetPaths = emptyList()
            fontScanError = failure.message ?: "Could not scan font assets."
        }
    }

    androidx.compose.runtime.LaunchedEffect(part.file, folder) {
        loading = true
        error = null
        try {
            nodes = withContext(Dispatchers.IO) { ApkAssetRepository.listNodes(part.file, folder) }
        } catch (failure: Exception) {
            nodes = emptyList()
            error = failure.message ?: "Could not read APK assets."
        } finally {
            loading = false
        }
    }

    androidx.compose.runtime.LaunchedEffect(part.file, searchQuery) {
        val query = searchQuery.trim()
        if (query.isEmpty()) {
            searchResults = emptyList()
            searching = false
        } else {
            searching = true
            searchResults = emptyList()
            error = null
            kotlinx.coroutines.delay(220)
            try {
                searchResults = withContext(Dispatchers.IO) { ApkAssetRepository.searchAssets(part.file, query) }
            } catch (failure: Exception) {
                searchResults = emptyList()
                error = failure.message ?: "Search failed."
            } finally {
                searching = false
            }
        }
    }

    val sourceNodes = if (searchQuery.isBlank()) nodes else searchResults
    val filteredNodes = sourceNodes.filter { node ->
        node.isDirectory || selectedFilter == "All" || ApkAssetRepository.categoryFor(node.path) == selectedFilter
    }.let { list ->
        if (sortBySize && searchQuery.isNotBlank()) list.sortedByDescending { it.sizeBytes }
        else if (sortBySize) list.sortedWith(compareBy<AssetNode> { !it.isDirectory }.thenByDescending { it.sizeBytes })
        else list.sortedWith(compareBy<AssetNode> { !it.isDirectory }.thenBy { it.displayName.lowercase() })
    }

    Column(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← Home") }
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Asset browser", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("${part.displayName} · assets/content/${folder}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Search all assets") },
            placeholder = { Text("Try .dds, skybox, font, avatar…") }
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf("All", "Images", "Fonts", "Text", "Models", "Audio", "Other").forEach { filter ->
                FilterChip(
                    selected = selectedFilter == filter,
                    onClick = { selectedFilter = filter },
                    label = { Text(filter) }
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (searchQuery.isBlank()) "${filteredNodes.size} item(s) in this folder" else "${filteredNodes.size} search result(s) across assets/content/",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(onClick = { sortBySize = !sortBySize }) {
                Text(if (sortBySize) "Sort: Size" else "Sort: Name")
            }
        }
        if (folder.isNotEmpty() && searchQuery.isBlank()) {
            OutlinedButton(onClick = { onFolderChange(folder.trimEnd('/').substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }) }) {
                Text("↑ Parent folder")
            }
        }
        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Font tools", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    fontScanError ?: "${fontAssetPaths.size} font file(s) found recursively (.ttf, .otf, .ttc).",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (fontScanError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = { onReplaceAllFonts(fontAssetPaths) },
                    enabled = fontAssetPaths.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Replace all fonts") }
            }
        }
        Text("${replacements.size} staged replacement(s)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        when {
            loading && searchQuery.isBlank() -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            searching -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            error != null -> Text(error!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
            filteredNodes.isEmpty() -> Text(
                if (searchQuery.isBlank()) "No entries found in this folder." else "No assets match that search and filter.",
                modifier = Modifier.padding(12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(filteredNodes, key = { it.path }) { node ->
                    Card(modifier = Modifier.fillMaxWidth().clickable {
                        if (node.isDirectory && searchQuery.isBlank()) {
                            val next = folder + node.displayName + "/"
                            onFolderChange(next)
                        } else if (!node.isDirectory) {
                            onAssetClick(node.path)
                        }
                    }) {
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(if (node.isDirectory) "📁  ${node.displayName}" else "▧  ${node.displayName}", fontWeight = FontWeight.Medium)
                                Text(
                                    if (node.isDirectory) "Folder" else "${ApkAssetRepository.categoryFor(node.path)} · ${formatBytes(node.sizeBytes)}${if (replacements.containsKey(node.path)) " · staged" else ""}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (searchQuery.isNotBlank() && !node.isDirectory) {
                                    Text(node.path.removePrefix("assets/content/"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Text(if (node.isDirectory) "Open" else "Preview", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> "${bytes / (1024 * 1024)} MB"
}
