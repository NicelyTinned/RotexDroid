package com.rotexdroid

import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
    var previewError by remember { mutableStateOf<String?>(null) }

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

    val importTexture = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val targetAsset = selectedAsset
        if (uri != null && targetAsset != null) {
            scope.launch {
                busy = true
                try {
                    val copied = withContext(Dispatchers.IO) {
                        val file = WorkspaceManager.copyReplacement(context, context.contentResolver, uri)
                        val bitmap = file.inputStream().use { stream -> BitmapFactory.decodeStream(stream) }
                        require(bitmap != null) { "The selected file is not a supported Android image." }
                        file
                    }
                    replacements = replacements + (targetAsset to copied)
                    previewBytes = withContext(Dispatchers.IO) { copied.readBytes() }
                    previewError = null
                    notice = "Replacement staged for ${targetAsset.substringAfterLast('/')}"
                } catch (error: Exception) {
                    notice = "Could not use that image: ${error.message ?: error.javaClass.simpleName}"
                } finally {
                    busy = false
                }
            }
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
                    notice = "Texture pack exported successfully."
                } catch (error: Exception) {
                    notice = "Export failed: ${error.message ?: error.javaClass.simpleName}"
                } finally {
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
            onAssetClick = { assetPath ->
                selectedAsset = assetPath
                previewBytes = null
                previewError = null
                scope.launch {
                    busy = true
                    try {
                        val replacement = replacements[assetPath]
                        val bytes = withContext(Dispatchers.IO) {
                            replacement?.readBytes() ?: ApkAssetRepository.readEntry(basePart.file, assetPath)
                        }
                        previewBytes = bytes
                        if (bytes == null) previewError = "This entry could not be read."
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
            onExport = { exportPack.launch("RotexDroid-texture-pack.rotexpack") }
        )
    }

    if (selectedAsset != null) {
        val assetPath = selectedAsset!!
        Dialog(
            onDismissRequest = { selectedAsset = null; previewBytes = null; previewError = null },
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
                    val decoded = remember(bytes) { bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
                    if (decoded != null) {
                        Image(
                            bitmap = decoded,
                            contentDescription = "Texture preview",
                            modifier = Modifier.fillMaxWidth().sizeIn(maxHeight = 320.dp),
                            contentScale = ContentScale.Fit
                        )
                    } else if (previewError != null) {
                        Text(previewError!!, color = MaterialTheme.colorScheme.error)
                    } else if (!ApkAssetRepository.isPreviewableImage(assetPath)) {
                        Text("This file format is not previewable in this MVP. Texture replacement is limited to supported image files.")
                    } else {
                        Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    val supported = ApkAssetRepository.isPreviewableImage(assetPath)
                    if (supported) {
                        Button(
                            onClick = { importTexture.launch(arrayOf("image/png", "image/jpeg", "image/webp", "image/*")) },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy
                        ) { Text(if (replacements.containsKey(assetPath)) "Replace staged image" else "Choose replacement image") }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { selectedAsset = null; previewBytes = null; previewError = null }) { Text("Close") }
                    }
                }
            }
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
    onExport: () -> Unit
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
                Text("Texture pack", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("$replacementsCount replacement(s) staged", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = onExport, enabled = replacementsCount > 0 && !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Export .rotexpack")
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Text(notice, modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall)
        }

        Text("MVP 0.1.0 · asset inspection and texture-pack export", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AssetBrowserScreen(
    part: ApkPart,
    folder: String,
    replacements: Map<String, File>,
    onFolderChange: (String) -> Unit,
    onBack: () -> Unit,
    onAssetClick: (String) -> Unit
) {
    var nodes by remember(part.file, folder) { mutableStateOf<List<AssetNode>>(emptyList()) }
    var error by remember(part.file, folder) { mutableStateOf<String?>(null) }
    var loading by remember(part.file, folder) { mutableStateOf(true) }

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

    Column(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← Home") }
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text("Asset browser", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("${part.displayName} · assets/content/${folder}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (folder.isNotEmpty()) {
            OutlinedButton(onClick = { onFolderChange(folder.trimEnd('/').substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }) }) {
                Text("↑ Parent folder")
            }
        }
        when {
            loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            error != null -> Text(error!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
            nodes.isEmpty() -> Text("No entries found in this folder.", modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(nodes, key = { it.path }) { node ->
                    Card(modifier = Modifier.fillMaxWidth().clickable {
                        if (node.isDirectory) {
                            val next = folder + node.displayName + "/"
                            onFolderChange(next)
                        } else {
                            onAssetClick(node.path)
                        }
                    }) {
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(if (node.isDirectory) "📁  ${node.displayName}" else "▧  ${node.displayName}", fontWeight = FontWeight.Medium)
                                Text(
                                    if (node.isDirectory) "Folder" else "${formatBytes(node.sizeBytes)}${if (replacements.containsKey(node.path)) " · replacement staged" else ""}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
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
