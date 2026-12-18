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

private const val MAX_STAGED_PREVIEW_BYTES = 64L * 1024 * 1024

@Composable
private fun RotexDroidApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var parts by remember { mutableStateOf<List<ApkPart>>(emptyList()) }
    var replacements by remember { mutableStateOf<Map<String, File>>(emptyMap()) }
    var newAssetPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var deletedAssets by remember { mutableStateOf<Set<String>>(emptySet()) }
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
    var previewIsRawMap by remember { mutableStateOf(false) }
    var pendingFontTargets by remember { mutableStateOf<List<String>>(emptyList()) }
    var patchOutputName by remember { mutableStateOf("RotexDroid-patched.apk") }
    var showClearStagedConfirmation by remember { mutableStateOf(false) }
    var showDeleteAssetConfirmation by remember { mutableStateOf(false) }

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
                        val preservePackChanges = parts.isEmpty()
                        parts = imported
                        if (preservePackChanges) {
                            val pathsAlreadyPresent = withContext(Dispatchers.IO) {
                                replacements.keys.filter { path -> imported.any { ApkAssetRepository.containsEntry(it.file, path) } }.toSet()
                            }
                            newAssetPaths = replacements.keys - pathsAlreadyPresent
                        } else {
                            replacements = emptyMap()
                            newAssetPaths = emptySet()
                            deletedAssets = emptySet()
                        }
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
                        val targetExtension = targetAsset.substringAfterLast('.', "").lowercase()
                        val replacementExtension = file.extension.lowercase()
                        val sameFormat = targetExtension == replacementExtension ||
                            (targetExtension in setOf("jpg", "jpeg") && replacementExtension in setOf("jpg", "jpeg"))
                        require(sameFormat) {
                            "Choose a .$targetExtension file so the asset keeps a valid file format."
                        }
                        if (ApkAssetRepository.isPreviewableFont(targetAsset)) {
                            require(ApkAssetRepository.FONT_EXTENSIONS.contains(replacementExtension)) {
                                "Choose a .ttf, .otf, or .ttc font file."
                            }
                            Typeface.createFromFile(file)
                        }
                        file
                    }
                    replacements = replacements + (targetAsset to copied)
                    deletedAssets = deletedAssets - targetAsset
                    val replacementData = withContext(Dispatchers.IO) {
                        if (copied.length() <= MAX_STAGED_PREVIEW_BYTES) copied.readBytes() else null
                    }
                    previewBytes = replacementData
                    if (replacementData == null) {
                        previewBitmap = null
                        previewTypeface = null
                        previewText = null
                        previewIsRawMap = false
                        previewError = "Replacement staged, but preview is skipped because the file exceeds the 64 MB preview limit."
                    } else {
                        val realBitmap = withContext(Dispatchers.IO) {
                            if (ApkAssetRepository.isPreviewableImage(targetAsset)) {
                                runCatching { AssetPreviewDecoder.decodeBitmap(replacementData, targetAsset) }.getOrNull()
                            } else null
                        }
                        val canShowRawMap = !ApkAssetRepository.isPreviewableFont(targetAsset) && !ApkAssetRepository.isPreviewableText(targetAsset)
                        val rawBitmap = if (realBitmap == null && canShowRawMap) {
                            withContext(Dispatchers.IO) { AssetPreviewDecoder.createByteVisualization(replacementData) }
                        } else null
                        previewBitmap = realBitmap ?: rawBitmap
                        previewIsRawMap = realBitmap == null && rawBitmap != null
                        previewTypeface = if (ApkAssetRepository.isPreviewableFont(targetAsset)) {
                            withContext(Dispatchers.IO) { Typeface.createFromFile(copied) }
                        } else null
                        previewText = if (ApkAssetRepository.isPreviewableText(targetAsset)) {
                            String(replacementData, Charsets.UTF_8).take(16_000)
                        } else null
                        previewError = null
                    }
                    notice = "Replacement staged for ${targetAsset.substringAfterLast('/')}"
                } catch (error: Exception) {
                    notice = "Could not use that replacement: ${error.message ?: error.javaClass.simpleName}"
                } finally {
                    busy = false
                }
            }
        }
    }

    val importNewAssets = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                busy = true
                try {
                    val imported = withContext(Dispatchers.IO) {
                        WorkspaceManager.copyImportedAssets(context, context.contentResolver, uris)
                    }
                    val folderPrefix = currentFolder.trim('/').let { if (it.isEmpty()) "" else "$it/" }
                    val staged = imported.associate { (name, file) -> "assets/content/$folderPrefix$name" to file }
                    require(staged.isNotEmpty()) { "No selected assets could be read." }
                    require(staged.keys.size == imported.size) { "The selected files contain duplicate names." }
                    val foundInApk = withContext(Dispatchers.IO) {
                        staged.keys.filter { path -> parts.any { ApkAssetRepository.containsEntry(it.file, path) } }.toSet()
                    }
                    val added = staged.keys - foundInApk
                    replacements = replacements + staged
                    newAssetPaths = (newAssetPaths + added) - foundInApk
                    deletedAssets = deletedAssets - staged.keys
                    notice = "Imported ${staged.size} asset(s): ${added.size} new, ${foundInApk.size} replacement(s)."
                } catch (error: Exception) {
                    notice = "Asset import failed: ${error.message ?: error.javaClass.simpleName}"
                } finally {
                    busy = false
                }
            }
        }
    }

    val importPack = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                busy = true
                try {
                    val importedPack = withContext(Dispatchers.IO) {
                        val archive = WorkspaceManager.copyReplacement(context, context.contentResolver, uri)
                        TexturePackImporter.read(archive, File(WorkspaceManager.workspace(context), "pack-import-${System.nanoTime()}"))
                    }
                    val existing = withContext(Dispatchers.IO) {
                        importedPack.files.keys.filter { path -> parts.any { ApkAssetRepository.containsEntry(it.file, path) } }.toSet()
                    }
                    val resolvedNew = (importedPack.additions + (importedPack.files.keys - existing)) - existing
                    replacements = (replacements - importedPack.deletions) + importedPack.files
                    newAssetPaths = (newAssetPaths + resolvedNew) - importedPack.deletions
                    deletedAssets = (deletedAssets - importedPack.files.keys) + importedPack.deletions
                    notice = "Imported .rotexpack: ${importedPack.files.size} file(s), ${importedPack.deletions.size} deletion(s)."
                } catch (error: Exception) {
                    notice = "Pack import failed: ${error.message ?: error.javaClass.simpleName}"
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
                    deletedAssets = deletedAssets - targets.toSet()
                    newAssetPaths = newAssetPaths - targets.toSet()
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
                        output.use { TexturePackExporter.write(it, replacements, newAssetPaths, deletedAssets) }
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
                        ApkPatchBuilder.build(parts, replacements, requireNotNull(temporaryOutput), identity, deletedAssets)
                    }
                    withContext(Dispatchers.IO) {
                        val destination = context.contentResolver.openOutputStream(uri)
                            ?: error("Android could not create the selected output file.")
                        destination.use { output ->
                            requireNotNull(temporaryOutput).inputStream().use { it.copyTo(output, 128 * 1024) }
                        }
                    }
                    notice = if (result.isSplitPackage) {
                        "Built and signed ${result.patchedApkCount} APK splits with ${result.patchedAssetCount} asset change(s). Extract the ZIP and install all APKs together."
                    } else {
                        "Built and signed the patched APK with ${result.patchedAssetCount} asset change(s). Uninstall the official Roblox app before installing this differently signed build."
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
            newAssetPaths = newAssetPaths,
            deletedAssets = deletedAssets,
            onFolderChange = { currentFolder = it },
            onBack = { browserOpen = false },
            onImportAssets = { importNewAssets.launch(arrayOf("*/*")) },
            onImportPack = { importPack.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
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
                previewIsRawMap = false
                scope.launch {
                    busy = true
                    try {
                        val replacement = replacements[assetPath]
                        val preview = withContext(Dispatchers.IO) {
                            val bytes = if (replacement != null) {
                                require(replacement.length() <= MAX_STAGED_PREVIEW_BYTES) {
                                    "Asset is larger than the 64 MB preview limit. The file can still be included in the build."
                                }
                                replacement.readBytes()
                            } else {
                                ApkAssetRepository.readEntry(basePart.file, assetPath)
                            }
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
                            val decoded = if (bytes != null && ApkAssetRepository.isPreviewableImage(assetPath)) {
                                runCatching { AssetPreviewDecoder.decodeBitmap(bytes, assetPath) }.getOrNull()
                            } else null
                            val rawMap = if (bytes != null && decoded == null && font == null && text == null) {
                                AssetPreviewDecoder.createByteVisualization(bytes)
                            } else null
                            AssetPreviewData(bytes, font, text, decoded ?: rawMap, decoded == null && rawMap != null)
                        }
                        previewBytes = preview.bytes
                        previewTypeface = preview.typeface
                        previewText = preview.text
                        previewBitmap = preview.bitmap
                        previewIsRawMap = preview.isRawMap
                        if (preview.bytes == null) previewError = "This entry could not be read."
                    } catch (error: Exception) {
                        previewError = error.message ?: "Preview unavailable."
                    } finally {
                        busy = false
                    }
                }
            },
        )
    } else {
        HomeScreen(
            parts = parts,
            replacementsCount = replacements.size + deletedAssets.size,
            notice = notice,
            busy = busy,
            onDetect = {
                scope.launch {
                    busy = true
                    notice = "Looking for the installed Roblox package…"
                    try {
                        val found = withContext(Dispatchers.IO) { discoverAndCopyRoblox(context) }
                        val preservePackChanges = parts.isEmpty()
                        parts = found
                        if (preservePackChanges) {
                            val pathsAlreadyPresent = withContext(Dispatchers.IO) {
                                replacements.keys.filter { path -> found.any { ApkAssetRepository.containsEntry(it.file, path) } }.toSet()
                            }
                            newAssetPaths = replacements.keys - pathsAlreadyPresent
                        } else {
                            replacements = emptyMap()
                            newAssetPaths = emptySet()
                            deletedAssets = emptySet()
                        }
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
            onImportPack = { importPack.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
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
            onDismissRequest = { selectedAsset = null; previewBytes = null; previewBitmap = null; previewTypeface = null; previewText = null; previewError = null; previewIsRawMap = false },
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
                        Text(
                            if (previewIsRawMap) "Raw-data visual · not a decoded render · ${formatBytes(bytes?.size?.toLong() ?: 0L)}"
                            else "${previewBitmap?.width ?: 0} × ${previewBitmap?.height ?: 0} px · ${formatBytes(bytes?.size?.toLong() ?: 0L)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (previewIsRawMap && bytes != null) {
                            AssetPreviewDecoder.inspect(assetPath, bytes).take(5).forEach { detail ->
                                Text(detail, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            }
                        }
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
                        Text("A visual is not available for this file yet. The details below are taken from its raw bytes.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    val isNewAsset = assetPath in newAssetPaths
                    val isDeletedAsset = assetPath in deletedAssets
                    Button(
                        onClick = { importAssetReplacement.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy
                    ) {
                        Text(if (replacements.containsKey(assetPath)) "Import another file version" else "Import replacement file")
                    }
                    if (replacements.containsKey(assetPath)) {
                        OutlinedButton(
                            onClick = {
                                replacements = replacements - assetPath
                                if (isNewAsset) newAssetPaths = newAssetPaths - assetPath
                                selectedAsset = null
                                previewBytes = null
                                previewBitmap = null
                                previewTypeface = null
                                previewText = null
                                previewError = null
                                previewIsRawMap = false
                                notice = if (isNewAsset) "Imported asset removed from the staged changes." else "Staged replacement removed for ${assetPath.substringAfterLast('/')}"
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy
                        ) { Text(if (isNewAsset) "Remove imported asset" else "Undo replacement") }
                    }
                    if (!isNewAsset) {
                        if (isDeletedAsset) {
                            OutlinedButton(
                                onClick = {
                                    deletedAssets = deletedAssets - assetPath
                                    notice = "Asset restored."
                                },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !busy
                            ) { Text("Restore asset") }
                        } else {
                            OutlinedButton(
                                onClick = { showDeleteAssetConfirmation = true },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !busy
                            ) { Text("Delete from patched APK") }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { selectedAsset = null; previewBytes = null; previewBitmap = null; previewTypeface = null; previewText = null; previewError = null; previewIsRawMap = false }) { Text("Close") }
                    }
                }
            }
        }
    }

    if (showDeleteAssetConfirmation && selectedAsset != null) {
        AlertDialog(
            onDismissRequest = { showDeleteAssetConfirmation = false },
            title = { Text("Delete this asset from the build?") },
            text = { Text("${selectedAsset!!.substringAfterLast('/')} will be removed from the patched APK. The original imported APK stays unchanged.") },
            confirmButton = {
                TextButton(onClick = {
                    selectedAsset?.let { path ->
                        deletedAssets = deletedAssets + path
                        replacements = replacements - path
                        notice = "Asset marked for deletion in the patched APK."
                    }
                    showDeleteAssetConfirmation = false
                    selectedAsset = null
                    previewBytes = null
                    previewBitmap = null
                    previewTypeface = null
                    previewText = null
                    previewError = null
                    previewIsRawMap = false
                }) { Text("Delete asset") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAssetConfirmation = false }) { Text("Cancel") }
            }
        )
    }

    if (showClearStagedConfirmation) {
        AlertDialog(
            onDismissRequest = { showClearStagedConfirmation = false },
            title = { Text("Clear staged changes?") },
            text = { Text("This clears ${replacements.size} imported/replacement file(s) and ${deletedAssets.size} deletion(s). Your original APK files stay untouched.") },
            confirmButton = {
                TextButton(onClick = {
                    replacements = emptyMap()
                    newAssetPaths = emptySet()
                    deletedAssets = emptySet()
                    showClearStagedConfirmation = false
                    notice = "All staged changes were cleared."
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
    val bitmap: Bitmap?,
    val isRawMap: Boolean = false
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
    onImportPack: () -> Unit,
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
                OutlinedButton(onClick = onImportPack, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Import .rotexpack / .rotexpacks")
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
                    "Applies replacements, adds imported assets under assets/content/, removes staged deletions, then rebuilds and signs the APK with this device's RotexDroid key.",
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
                Text("$replacementsCount staged change(s)", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onImportPack, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Text("Import pack")
                    }
                    Button(onClick = onExport, enabled = replacementsCount > 0 && !busy, modifier = Modifier.weight(1f)) {
                        Text("Export pack")
                    }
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

        Text("RotexDroid 0.5.0 · raw-data previews, asset import/delete and .rotexpack import/export", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AssetBrowserScreen(
    part: ApkPart,
    folder: String,
    replacements: Map<String, File>,
    newAssetPaths: Set<String>,
    deletedAssets: Set<String>,
    onFolderChange: (String) -> Unit,
    onBack: () -> Unit,
    onImportAssets: () -> Unit,
    onImportPack: () -> Unit,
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

    val folderPrefix = "assets/content/" + folder.trim('/').let { if (it.isEmpty()) "" else "$it/" }
    val stagedNodes = buildList {
        newAssetPaths.forEach { path ->
            if (!path.startsWith(folderPrefix)) return@forEach
            val remainder = path.removePrefix(folderPrefix)
            if (remainder.isBlank()) return@forEach
            if (searchQuery.isBlank()) {
                val childFolder = remainder.substringBefore('/', "")
                if (childFolder.isNotEmpty()) {
                    add(AssetNode("$folderPrefix$childFolder/", childFolder, true))
                } else {
                    add(AssetNode(path, remainder, false, replacements[path]?.length() ?: 0L))
                }
            } else if (path.contains(searchQuery.trim(), ignoreCase = true)) {
                add(AssetNode(path, path.substringAfterLast('/'), false, replacements[path]?.length() ?: 0L))
            }
        }
    }
    val sourceNodes = (if (searchQuery.isBlank()) nodes else searchResults) + stagedNodes
    val uniqueSourceNodes = sourceNodes.distinctBy { it.path }
    val filteredNodes = uniqueSourceNodes.filter { node ->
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
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onImportAssets, modifier = Modifier.weight(1f)) { Text("＋ Add assets") }
            OutlinedButton(onClick = onImportPack, modifier = Modifier.weight(1f)) { Text("Import pack") }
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
        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Font tools", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        fontScanError ?: "${fontAssetPaths.size} fonts found · .ttf / .otf / .ttc",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (fontScanError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = { onReplaceAllFonts(fontAssetPaths) },
                    enabled = fontAssetPaths.isNotEmpty(),
                    modifier = Modifier.height(36.dp)
                ) { Text("Replace all") }
            }
        }
        Text("${replacements.size} staged file(s) · ${deletedAssets.size} deletion(s)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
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
                                    if (node.isDirectory) "Folder" else "${ApkAssetRepository.categoryFor(node.path)} · ${formatBytes(node.sizeBytes)}${if (replacements.containsKey(node.path)) " · staged" else ""}${if (node.path in deletedAssets) " · marked for deletion" else if (node.path in newAssetPaths) " · new asset" else ""}",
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
