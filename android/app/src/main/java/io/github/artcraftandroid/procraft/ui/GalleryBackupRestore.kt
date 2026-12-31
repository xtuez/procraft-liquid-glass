package io.github.artcraftandroid.procraft.ui

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.ColumnScope
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

private const val BACKUP_META_ENTRY = "procraft_backup_meta.json"
private const val SEPARATE_TAG_ENTRY = "procraft_tag.json"
private const val ARTWORKS_PREFIX = "artworks/"
private val ALREADY_COMPRESSED_EXT = setOf("png", "jpg", "jpeg", "webp", "mp4", "m4v", "mov", "zip", "gz")
private val SKIP_BACKUP_FILES = setOf("unsaved.new", "making.run", "import.run", "unreadable.txt")

private data class BackupArtworkItem(
    val dir: File,
    val name: String,
    val stackPath: List<String>,
)

private data class RestoredSeparateTag(
    val folderName: String,
    val id: String?,
    val label: String,
    val colorArgb: Long,
)

private data class RestoreResult(
    val restoredCount: Int,
    val allInOneMetaTags: JSONObject?,
    val separateTags: List<RestoredSeparateTag>,
    val summary: String,
)

@Stable
internal class BackupRestoreController(
    private val context: Context,
    private val vm: CanvasViewModel,
    private val tagStore: GalleryTagStore,
    private val onRefreshAll: () -> Unit,
    private val scope: kotlinx.coroutines.CoroutineScope,
) {
    var backupChoiceOpen by mutableStateOf(false)
    var restoreChoiceOpen by mutableStateOf(false)
    var busyTitle by mutableStateOf<String?>(null)
    var busyDetail by mutableStateOf("")
    var busyProgress by mutableFloatStateOf(0f)
    var resultTitle by mutableStateOf<String?>(null)
    var resultMessage by mutableStateOf("")

    private var activeJob: Job? = null
    private val cancelFlag = AtomicBoolean(false)

    val isBusy: Boolean get() = busyTitle != null

    fun cancelActive() {
        cancelFlag.set(true)
        activeJob?.cancel()
    }

    fun runAllInOneBackup(destUri: Uri) {
        if (isBusy) return
        val tagsJson = tagStore.exportBackupJson()
        val rootDir = vm.store.root
        cancelFlag.set(false)
        busyTitle = "Creating Backup (All in One)"
        busyDetail = "Scanning projects…"
        busyProgress = 0f

        activeJob = scope.launch {
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    performAllInOneBackup(
                        context = context,
                        rootDir = rootDir,
                        destUri = destUri,
                        tagsJson = tagsJson,
                        cancelled = cancelFlag,
                    ) { frac, detail ->
                        scope.launch(Dispatchers.Main) {
                            busyProgress = frac
                            busyDetail = detail
                        }
                    }
                }
            }
            busyTitle = null
            activeJob = null
            outcome.fold(
                onSuccess = { (count, bytes) ->
                    resultTitle = "Backup Complete"
                    resultMessage = "Saved $count project(s) into one ZIP file (${formatPro6Bytes(bytes)})."
                },
                onFailure = { err ->
                    if (err is CancellationException || cancelFlag.get()) {
                        runCatching { DocumentsContract.deleteDocument(context.contentResolver, destUri) }
                        resultTitle = "Backup Cancelled"
                        resultMessage = "No backup file was kept."
                    } else {
                        resultTitle = "Backup Failed"
                        resultMessage = err.message ?: "Could not write backup archive."
                    }
                },
            )
        }
    }

    fun runSeparateBackup(treeUri: Uri) {
        if (isBusy) return
        val tagSnapshot = HashMap<String, GalleryTag>()
        val rootDir = vm.store.root
        val allArtworks = collectArtworksForBackup(rootDir)
        for (a in allArtworks) {
            tagStore.tagOf(a.dir.name)?.let { tagSnapshot[a.dir.name] = it }
        }
        cancelFlag.set(false)
        busyTitle = "Creating Separate Backups"
        busyDetail = "Preparing ${allArtworks.size} project(s)…"
        busyProgress = 0f

        activeJob = scope.launch {
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    performSeparateBackup(
                        context = context,
                        artworks = allArtworks,
                        treeUri = treeUri,
                        tagsByFolder = tagSnapshot,
                        cancelled = cancelFlag,
                    ) { frac, detail ->
                        scope.launch(Dispatchers.Main) {
                            busyProgress = frac
                            busyDetail = detail
                        }
                    }
                }
            }
            busyTitle = null
            activeJob = null
            outcome.fold(
                onSuccess = { (count, bytes) ->
                    resultTitle = "Separate Backup Complete"
                    resultMessage = "Exported $count project ZIP file(s) (${formatPro6Bytes(bytes)})."
                },
                onFailure = { err ->
                    if (err is CancellationException || cancelFlag.get()) {
                        resultTitle = "Backup Cancelled"
                        resultMessage = "Stopped exporting remaining projects."
                    } else {
                        resultTitle = "Backup Failed"
                        resultMessage = err.message ?: "Could not write files to the selected folder."
                    }
                },
            )
        }
    }

    fun runRestoreFromUris(uris: List<Uri>) {
        if (isBusy || uris.isEmpty()) return
        val rootDir = vm.store.root
        cancelFlag.set(false)
        busyTitle = "Restoring Backup"
        busyDetail = "Reading archive…"
        busyProgress = 0f

        activeJob = scope.launch {
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    performRestoreFromUris(
                        context = context,
                        rootDir = rootDir,
                        vm = vm,
                        uris = uris,
                        cancelled = cancelFlag,
                    ) { frac, detail ->
                        scope.launch(Dispatchers.Main) {
                            busyProgress = frac
                            busyDetail = detail
                        }
                    }
                }
            }
            busyTitle = null
            activeJob = null
            outcome.fold(
                onSuccess = { res ->
                    applyRestoredTags(res)
                    vm.refreshGallery()
                    vm.syncDiskCache()
                    onRefreshAll()
                    resultTitle = "Restore Complete"
                    resultMessage = res.summary
                },
                onFailure = { err ->
                    if (err is CancellationException || cancelFlag.get()) {
                        vm.refreshGallery()
                        onRefreshAll()
                        resultTitle = "Restore Cancelled"
                        resultMessage = "Restore was stopped."
                    } else {
                        resultTitle = "Restore Failed"
                        resultMessage = err.message ?: "This file is not a valid ProCraft backup."
                    }
                },
            )
        }
    }

    fun runRestoreFromFolder(treeUri: Uri) {
        if (isBusy) return
        val rootDir = vm.store.root
        cancelFlag.set(false)
        busyTitle = "Restoring Backup Folder"
        busyDetail = "Scanning folder…"
        busyProgress = 0f

        activeJob = scope.launch {
            val outcome = runCatching {
                withContext(Dispatchers.IO) {
                    performRestoreFromFolder(
                        context = context,
                        rootDir = rootDir,
                        vm = vm,
                        treeUri = treeUri,
                        cancelled = cancelFlag,
                    ) { frac, detail ->
                        scope.launch(Dispatchers.Main) {
                            busyProgress = frac
                            busyDetail = detail
                        }
                    }
                }
            }
            busyTitle = null
            activeJob = null
            outcome.fold(
                onSuccess = { res ->
                    applyRestoredTags(res)
                    vm.refreshGallery()
                    vm.syncDiskCache()
                    onRefreshAll()
                    resultTitle = "Restore Complete"
                    resultMessage = res.summary
                },
                onFailure = { err ->
                    if (err is CancellationException || cancelFlag.get()) {
                        vm.refreshGallery()
                        onRefreshAll()
                        resultTitle = "Restore Cancelled"
                        resultMessage = "Restore was stopped."
                    } else {
                        resultTitle = "Restore Failed"
                        resultMessage = err.message ?: "No valid project backups found in this folder."
                    }
                },
            )
        }
    }

    private fun applyRestoredTags(res: RestoreResult) {
        res.allInOneMetaTags?.let { tagStore.importBackupJson(it) }
        for (st in res.separateTags) {
            val tag = tagStore.ensureTag(st.id, st.label, st.colorArgb)
            tagStore.setTag(st.folderName, tag)
        }
    }
}

@Composable
internal fun rememberBackupRestoreController(
    vm: CanvasViewModel,
    tagStore: GalleryTagStore,
    onRefreshAll: () -> Unit,
): BackupRestoreController {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(context, vm, tagStore) {
        BackupRestoreController(context, vm, tagStore, onRefreshAll, scope)
    }
}

// =========================================================================
// Low-level Backup & Restore Engine
// =========================================================================

private fun readJsonName(file: File, fallback: String): String =
    runCatching {
        if (!file.isFile) return@runCatching fallback
        JSONObject(file.readText()).optString("name", "").trim().ifEmpty { fallback }
    }.getOrDefault(fallback)

private fun isSkippableDirName(name: String): Boolean =
    name.startsWith(".") || name.endsWith(".gone")

private fun isSkippableFileName(name: String): Boolean =
    name in SKIP_BACKUP_FILES || name.endsWith(".tmp") || name.endsWith(".copying")

private fun collectArtworksForBackup(
    dir: File,
    stackPath: List<String> = emptyList(),
    depth: Int = 0,
    out: MutableList<BackupArtworkItem> = mutableListOf(),
): List<BackupArtworkItem> {
    if (depth > 16 || !dir.isDirectory) return out
    val children = dir.listFiles()?.filter { it.isDirectory && !isSkippableDirName(it.name) } ?: return out
    for (child in children) {
        val artJson = File(child, "artwork.json")
        val stackJson = File(child, "stack.json")
        if (artJson.isFile) {
            out.add(BackupArtworkItem(child, readJsonName(artJson, "Untitled Artwork"), stackPath))
        } else if (stackJson.isFile) {
            val sName = readJsonName(stackJson, "Stack")
            collectArtworksForBackup(child, stackPath + sName, depth + 1, out)
        }
    }
    return out
}

private fun collectAllBackupFiles(root: File): List<Pair<File, String>> {
    val files = mutableListOf<Pair<File, String>>()
    fun walk(cur: File, prefix: String, depth: Int) {
        if (depth > 20 || !cur.isDirectory) return
        val list = cur.listFiles() ?: return
        for (f in list) {
            if (f.isDirectory) {
                if (isSkippableDirName(f.name)) continue
                walk(f, "$prefix${f.name}/", depth + 1)
            } else if (f.isFile) {
                if (isSkippableFileName(f.name)) continue
                files.add(f to "$prefix${f.name}")
            }
        }
    }
    walk(root, ARTWORKS_PREFIX, 0)
    return files
}

private fun writeFileToZip(
    zos: ZipOutputStream,
    file: File,
    entryName: String,
    buffer: ByteArray,
    cancelled: AtomicBoolean,
): Long {
    if (cancelled.get()) throw CancellationException("Cancelled")
    val ext = file.extension.lowercase(Locale.US)
    zos.setLevel(if (ext in ALREADY_COMPRESSED_EXT) Deflater.NO_COMPRESSION else Deflater.DEFAULT_COMPRESSION)
    val entry = ZipEntry(entryName).apply {
        time = file.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
    }
    zos.putNextEntry(entry)
    var written = 0L
    BufferedInputStream(file.inputStream(), buffer.size).use { input ->
        while (true) {
            if (cancelled.get()) throw CancellationException("Cancelled")
            val n = input.read(buffer)
            if (n <= 0) break
            zos.write(buffer, 0, n)
            written += n
        }
    }
    zos.closeEntry()
    return written
}

private fun performAllInOneBackup(
    context: Context,
    rootDir: File,
    destUri: Uri,
    tagsJson: JSONObject,
    cancelled: AtomicBoolean,
    onProgress: (Float, String) -> Unit,
): Pair<Int, Long> {
    val artworks = collectArtworksForBackup(rootDir)
    if (artworks.isEmpty()) throw IllegalStateException("No projects to back up.")
    val allFiles = collectAllBackupFiles(rootDir)
    val totalBytes = allFiles.sumOf { it.first.length() }.coerceAtLeast(1L)
    var doneBytes = 0L
    val buf = ByteArray(64 * 1024)

    val outStream = context.contentResolver.openOutputStream(destUri, "w")
        ?: throw IllegalStateException("Cannot open destination file.")

    ZipOutputStream(BufferedOutputStream(outStream, 64 * 1024)).use { zos ->
        // 1. Metadata & tags first
        val meta = JSONObject().apply {
            put("format", "procraft-all-in-one")
            put("version", 1)
            put("createdAt", System.currentTimeMillis())
            put("device", Build.MODEL ?: "Android")
            put("artworkCount", artworks.size)
            put("tags", tagsJson)
        }
        zos.setLevel(Deflater.DEFAULT_COMPRESSION)
        zos.putNextEntry(ZipEntry(BACKUP_META_ENTRY))
        zos.write(meta.toString(2).toByteArray(Charsets.UTF_8))
        zos.closeEntry()

        // 2. All artworks, nested stacks, stack.json, order.txt
        var lastEmit = 0L
        for ((index, pair) in allFiles.withIndex()) {
            val (file, entryName) = pair
            val n = writeFileToZip(zos, file, entryName, buf, cancelled)
            doneBytes += n
            val now = System.currentTimeMillis()
            if (now - lastEmit >= 90L || index == allFiles.lastIndex) {
                lastEmit = now
                onProgress(
                    (doneBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f),
                    "Packing ${index + 1}/${allFiles.size} files (${formatPro6Bytes(doneBytes)})",
                )
            }
        }
    }
    return artworks.size to doneBytes
}

private fun sanitizeFileName(raw: String): String {
    val cleaned = raw.trim().replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_").take(80).trim('.', ' ')
    return cleaned.ifEmpty { "Untitled Artwork" }
}

private fun findOrCreateChildDir(
    context: Context,
    treeUri: Uri,
    parentDocId: String,
    dirName: String,
    cache: MutableMap<String, String>,
): String {
    val cacheKey = "$parentDocId/$dirName"
    cache[cacheKey]?.let { return it }

    val cr = context.contentResolver
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
    val projection = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
    )
    runCatching {
        cr.query(childrenUri, projection, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val name = c.getString(1)
                val mime = c.getString(2)
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR && name.equals(dirName, ignoreCase = true)) {
                    cache[cacheKey] = id
                    return id
                }
            }
        }
    }
    val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
    val createdUri = DocumentsContract.createDocument(cr, parentUri, DocumentsContract.Document.MIME_TYPE_DIR, dirName)
        ?: throw IllegalStateException("Could not create folder '$dirName'.")
    val createdId = DocumentsContract.getDocumentId(createdUri)
    cache[cacheKey] = createdId
    return createdId
}

private fun performSeparateBackup(
    context: Context,
    artworks: List<BackupArtworkItem>,
    treeUri: Uri,
    tagsByFolder: Map<String, GalleryTag>,
    cancelled: AtomicBoolean,
    onProgress: (Float, String) -> Unit,
): Pair<Int, Long> {
    if (artworks.isEmpty()) throw IllegalStateException("No projects to back up.")
    val cr = context.contentResolver
    val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
    val dirCache = HashMap<String, String>()
    val usedNamesByDir = HashMap<String, MutableSet<String>>()
    val buf = ByteArray(64 * 1024)
    var totalWritten = 0L
    var exported = 0

    for ((idx, item) in artworks.withIndex()) {
        if (cancelled.get()) throw CancellationException("Cancelled")
        onProgress(idx.toFloat() / artworks.size.toFloat(), "Exporting ${idx + 1}/${artworks.size}: ${item.name}")

        var parentId = rootDocId
        for (stackSegment in item.stackPath) {
            parentId = findOrCreateChildDir(context, treeUri, parentId, sanitizeFileName(stackSegment), dirCache)
        }
        val used = usedNamesByDir.getOrPut(parentId) { HashSet() }
        val base = sanitizeFileName(item.name)
        var candidate = "$base.zip"
        var suffix = 2
        while (!used.add(candidate.lowercase(Locale.US))) {
            candidate = "$base ($suffix).zip"
            suffix++
        }

        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentId)
        val docUri = DocumentsContract.createDocument(cr, parentUri, "application/zip", candidate)
            ?: throw IllegalStateException("Could not create '$candidate'.")
        val outStream = cr.openOutputStream(docUri, "w")
            ?: throw IllegalStateException("Cannot write '$candidate'.")

        try {
            ZipOutputStream(BufferedOutputStream(outStream, 64 * 1024)).use { zos ->
                fun packDir(cur: File, rel: String) {
                    val entries = cur.listFiles() ?: return
                    for (f in entries) {
                        if (f.isDirectory) {
                            if (isSkippableDirName(f.name)) continue
                            packDir(f, "$rel${f.name}/")
                        } else if (f.isFile) {
                            if (isSkippableFileName(f.name)) continue
                            totalWritten += writeFileToZip(zos, f, "$rel${f.name}", buf, cancelled)
                        }
                    }
                }
                packDir(item.dir, "")
                tagsByFolder[item.dir.name]?.let { tag ->
                    val tagObj = JSONObject().apply {
                        put("id", tag.id)
                        put("label", tag.label)
                        put("color", tag.colorArgb)
                    }
                    zos.setLevel(Deflater.DEFAULT_COMPRESSION)
                    zos.putNextEntry(ZipEntry(SEPARATE_TAG_ENTRY))
                    zos.write(tagObj.toString().toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
            }
            exported++
        } catch (e: Throwable) {
            if (e is CancellationException || cancelled.get()) {
                runCatching { DocumentsContract.deleteDocument(cr, docUri) }
            }
            throw e
        }
    }
    onProgress(1f, "Done")
    return exported to totalWritten
}

private enum class BackupZipKind { ALL_IN_ONE, SEPARATE_ARTWORK, UNKNOWN }

private fun inspectBackupZip(context: Context, uri: Uri): BackupZipKind {
    val input = context.contentResolver.openInputStream(uri) ?: return BackupZipKind.UNKNOWN
    var hasMeta = false
    var hasArtworksPrefix = false
    var hasRootArtworkJson = false
    runCatching {
        ZipInputStream(BufferedInputStream(input, 32 * 1024)).use { zis ->
            var seen = 0
            while (seen < 400) {
                val e = zis.nextEntry ?: break
                val name = e.name.replace('\\', '/')
                if (name == BACKUP_META_ENTRY) {
                    hasMeta = true
                    break
                }
                if (name.startsWith(ARTWORKS_PREFIX)) hasArtworksPrefix = true
                if (name == "artwork.json") hasRootArtworkJson = true
                seen++
            }
        }
    }
    return when {
        hasMeta || hasArtworksPrefix -> BackupZipKind.ALL_IN_ONE
        hasRootArtworkJson -> BackupZipKind.SEPARATE_ARTWORK
        else -> BackupZipKind.UNKNOWN
    }
}

private fun mergeOrderFile(target: File, incomingBytes: ByteArray) {
    val incoming = incomingBytes.toString(Charsets.UTF_8).lines().map { it.trim() }.filter { it.isNotEmpty() }
    val existing = if (target.isFile) {
        runCatching { target.readLines().map { it.trim() }.filter { it.isNotEmpty() } }.getOrDefault(emptyList())
    } else {
        emptyList()
    }
    val merged = LinkedHashSet<String>()
    merged.addAll(incoming)
    merged.addAll(existing)
    target.parentFile?.mkdirs()
    target.writeText(merged.joinToString("\n", postfix = if (merged.isNotEmpty()) "\n" else ""))
}

private fun restoreAllInOneZip(
    context: Context,
    rootDir: File,
    uri: Uri,
    cancelled: AtomicBoolean,
    onProgress: (Float, String) -> Unit,
): Pair<Int, JSONObject?> {
    val rootCanon = rootDir.canonicalFile
    val buf = ByteArray(64 * 1024)
    var metaTags: JSONObject? = null
    var artworksRestored = 0
    var entriesDone = 0

    val input = context.contentResolver.openInputStream(uri)
        ?: throw IllegalStateException("Cannot open backup file.")

    ZipInputStream(BufferedInputStream(input, 64 * 1024)).use { zis ->
        var lastEmit = 0L
        while (true) {
            if (cancelled.get()) throw CancellationException("Cancelled")
            val entry = zis.nextEntry ?: break
            val rawName = entry.name.replace('\\', '/')
            if (entry.isDirectory || rawName.contains("..") || rawName.startsWith("__MACOSX/")) continue

            if (rawName == BACKUP_META_ENTRY) {
                val bytes = zis.readBytes()
                runCatching {
                    val obj = JSONObject(bytes.toString(Charsets.UTF_8))
                    metaTags = obj.optJSONObject("tags")
                }
                continue
            }

            if (!rawName.startsWith(ARTWORKS_PREFIX)) continue
            val rel = rawName.removePrefix(ARTWORKS_PREFIX)
            val fileName = rel.substringAfterLast('/')
            if (rel.isEmpty() || isSkippableFileName(fileName)) continue

            val target = File(rootCanon, rel).canonicalFile
            if (!target.path.startsWith(rootCanon.path + File.separator)) continue

            if (fileName == "order.txt") {
                mergeOrderFile(target, zis.readBytes())
            } else {
                target.parentFile?.mkdirs()
                BufferedOutputStream(target.outputStream(), buf.size).use { out ->
                    while (true) {
                        if (cancelled.get()) throw CancellationException("Cancelled")
                        val n = zis.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
                if (fileName == "artwork.json") {
                    artworksRestored++
                    File(target.parentFile, "unsaved.new").delete()
                }
            }
            entriesDone++
            val now = System.currentTimeMillis()
            if (now - lastEmit >= 100L) {
                lastEmit = now
                onProgress(0.5f, "Restored $artworksRestored project(s) ($entriesDone files)…")
            }
        }
    }
    return artworksRestored to metaTags
}

private fun restoreSeparateZipInto(
    context: Context,
    vm: CanvasViewModel,
    targetParentDir: File,
    uri: Uri,
    cancelled: AtomicBoolean,
): Pair<Boolean, RestoredSeparateTag?> {
    val destDir = vm.store.newFolder(targetParentDir)
    val destCanon = destDir.canonicalFile
    val buf = ByteArray(64 * 1024)
    var foundArtworkJson = false
    var tagFound: RestoredSeparateTag? = null

    val input = context.contentResolver.openInputStream(uri) ?: run {
        destDir.deleteRecursively()
        return false to null
    }

    try {
        ZipInputStream(BufferedInputStream(input, 64 * 1024)).use { zis ->
            while (true) {
                if (cancelled.get()) throw CancellationException("Cancelled")
                val entry = zis.nextEntry ?: break
                val name = entry.name.replace('\\', '/')
                if (entry.isDirectory || name.contains("..") || name.startsWith("__MACOSX/")) continue

                if (name == SEPARATE_TAG_ENTRY) {
                    runCatching {
                        val o = JSONObject(zis.readBytes().toString(Charsets.UTF_8))
                        val label = o.optString("label", "").trim()
                        val color = o.optLong("color", 0xFF0A84FFL)
                        val id = o.optString("id", "").ifBlank { null }
                        if (label.isNotEmpty()) {
                            tagFound = RestoredSeparateTag(destDir.name, id, label, color)
                        }
                    }
                    continue
                }

                val leafName = name.substringAfterLast('/')
                val allowed = name == "artwork.json" ||
                    name == "thumbnail.png" ||
                    name == "collection.json" ||
                    (name.startsWith("boards/") && !isSkippableFileName(leafName)) ||
                    (name.startsWith("layers/") && name.endsWith(".png")) ||
                    (name.startsWith("timelapse/") && (name.endsWith(".jpg") || name == "timelapse/off")) ||
                    name == "about/photo.jpg" ||
                    name == "about/signature.json" ||
                    name == "last_view.json"
                if (!allowed) continue

                val target = File(destCanon, name).canonicalFile
                if (!target.path.startsWith(destCanon.path + File.separator)) continue
                target.parentFile?.mkdirs()
                BufferedOutputStream(target.outputStream(), buf.size).use { out ->
                    while (true) {
                        if (cancelled.get()) throw CancellationException("Cancelled")
                        val n = zis.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
                if (name == "artwork.json") foundArtworkJson = true
            }
        }
    } catch (e: Throwable) {
        destDir.deleteRecursively()
        throw e
    }

    if (!foundArtworkJson) {
        destDir.deleteRecursively()
        return false to null
    }
    File(destDir, "unsaved.new").delete()
    return true to tagFound
}

private fun performRestoreFromUris(
    context: Context,
    rootDir: File,
    vm: CanvasViewModel,
    uris: List<Uri>,
    cancelled: AtomicBoolean,
    onProgress: (Float, String) -> Unit,
): RestoreResult {
    var totalRestored = 0
    var mergedMetaTags: JSONObject? = null
    val sepTags = mutableListOf<RestoredSeparateTag>()

    for ((idx, uri) in uris.withIndex()) {
        if (cancelled.get()) throw CancellationException("Cancelled")
        onProgress(idx.toFloat() / uris.size.coerceAtLeast(1).toFloat(), "Checking archive ${idx + 1}/${uris.size}…")
        when (inspectBackupZip(context, uri)) {
            BackupZipKind.ALL_IN_ONE -> {
                val (cnt, tags) = restoreAllInOneZip(context, rootDir, uri, cancelled, onProgress)
                totalRestored += cnt
                if (tags != null) mergedMetaTags = tags
            }
            BackupZipKind.SEPARATE_ARTWORK -> {
                val (ok, tag) = restoreSeparateZipInto(context, vm, rootDir, uri, cancelled)
                if (ok) totalRestored++
                if (tag != null) sepTags.add(tag)
            }
            BackupZipKind.UNKNOWN -> {}
        }
    }
    if (totalRestored == 0) {
        throw IllegalStateException("No valid ProCraft projects found in the selected file(s).")
    }
    onProgress(1f, "Done")
    return RestoreResult(
        restoredCount = totalRestored,
        allInOneMetaTags = mergedMetaTags,
        separateTags = sepTags,
        summary = "Restored $totalRestored project(s) into your gallery.",
    )
}

private data class FolderZipEntry(
    val uri: Uri,
    val displayName: String,
    val stackNames: List<String>,
)

private fun scanFolderBackupZips(
    context: Context,
    treeUri: Uri,
    parentDocId: String,
    stackNames: List<String>,
    depth: Int,
    out: MutableList<FolderZipEntry>,
) {
    if (depth > 12) return
    val cr = context.contentResolver
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
    val projection = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
    )
    runCatching {
        cr.query(childrenUri, projection, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                val mime = c.getString(2) ?: ""
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    scanFolderBackupZips(context, treeUri, id, stackNames + name, depth + 1, out)
                } else if (name.endsWith(".zip", ignoreCase = true) || mime == "application/zip") {
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
                    out.add(FolderZipEntry(docUri, name, stackNames))
                }
            }
        }
    }
}

private fun ensureRestoreStackChain(
    rootDir: File,
    stackNames: List<String>,
    stackCache: MutableMap<List<String>, File>,
): File {
    var cur = rootDir
    val prefix = mutableListOf<String>()
    for (name in stackNames) {
        prefix.add(name)
        val key = prefix.toList()
        cur = stackCache.getOrPut(key) {
            // Reuse existing stack of same name if present, else create a fresh stack folder
            val existing = cur.listFiles()?.firstOrNull { d ->
                d.isDirectory && File(d, "stack.json").isFile && readJsonName(File(d, "stack.json"), "").equals(name, ignoreCase = true)
            }
            if (existing != null) {
                existing
            } else {
                val created = File(cur, java.util.UUID.randomUUID().toString())
                created.mkdirs()
                File(created, "stack.json").writeText(JSONObject().put("name", name).toString())
                created
            }
        }
    }
    return cur
}

private fun performRestoreFromFolder(
    context: Context,
    rootDir: File,
    vm: CanvasViewModel,
    treeUri: Uri,
    cancelled: AtomicBoolean,
    onProgress: (Float, String) -> Unit,
): RestoreResult {
    val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
    val found = mutableListOf<FolderZipEntry>()
    scanFolderBackupZips(context, treeUri, rootDocId, emptyList(), 0, found)
    if (found.isEmpty()) {
        throw IllegalStateException("No .zip backup files found in this folder.")
    }

    var totalRestored = 0
    var mergedMetaTags: JSONObject? = null
    val sepTags = mutableListOf<RestoredSeparateTag>()
    val stackCache = HashMap<List<String>, File>()

    for ((idx, entry) in found.withIndex()) {
        if (cancelled.get()) throw CancellationException("Cancelled")
        onProgress(idx.toFloat() / found.size.toFloat(), "Restoring ${idx + 1}/${found.size}: ${entry.displayName}")
        when (inspectBackupZip(context, entry.uri)) {
            BackupZipKind.ALL_IN_ONE -> {
                val (cnt, tags) = restoreAllInOneZip(context, rootDir, entry.uri, cancelled, onProgress)
                totalRestored += cnt
                if (tags != null) mergedMetaTags = tags
            }
            BackupZipKind.SEPARATE_ARTWORK -> {
                val targetParent = ensureRestoreStackChain(rootDir, entry.stackNames, stackCache)
                val (ok, tag) = restoreSeparateZipInto(context, vm, targetParent, entry.uri, cancelled)
                if (ok) totalRestored++
                if (tag != null) sepTags.add(tag)
            }
            BackupZipKind.UNKNOWN -> {}
        }
    }

    if (totalRestored == 0) {
        throw IllegalStateException("No valid ProCraft project backups found in this folder.")
    }
    onProgress(1f, "Done")
    return RestoreResult(
        restoredCount = totalRestored,
        allInOneMetaTags = mergedMetaTags,
        separateTags = sepTags,
        summary = "Restored $totalRestored project(s) from folder.",
    )
}

// =========================================================================
// Shared Liquid Glass Sheet Primitives (matching NewCanvasPanel aesthetic)
// =========================================================================

@Composable
internal fun GlassSheetPopup(
    title: String,
    galleryLayer: GraphicsLayer,
    galleryOrigin: () -> Offset,
    scrollTick: () -> Int,
    width: Dp = 356.dp,
    dismissible: Boolean = true,
    onDismiss: () -> Unit,
    headerEnd: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(enabled = true) {
        if (dismissible) onDismiss()
    }
    val glassOn = !Pc.disableLiquidGlass
    val titleInk = if (glassOn) Pc.GalleryText else Pc.LightText
    val scrim = if (Pc.light) Color(0x16000000) else Color(0x30000000)

    Box(
        Modifier
            .fillMaxSize()
            .background(scrim)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { if (dismissible) onDismiss() },
            ),
        contentAlignment = Alignment.Center,
    ) {
        val body: @Composable ColumnScope.() -> Unit = {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 23.dp, end = 16.dp, top = 21.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    title,
                    color = titleInk,
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (headerEnd != null) {
                    headerEnd()
                } else if (dismissible) {
                    GlassSheetCloseButton(onClick = onDismiss)
                }
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 9.dp, end = 9.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content,
            )
        }

        if (glassOn) {
            GalleryLiquidGlassSurface(
                corner = 32.dp,
                galleryLayer = galleryLayer,
                galleryOrigin = galleryOrigin,
                scrollTick = scrollTick,
                modifier = Modifier
                    .width(width)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                Column(Modifier.fillMaxWidth().takingItsPresses(), content = body)
            }
        } else {
            Box(
                Modifier
                    .width(width)
                    .clip(SmoothRoundedCornerShape(32.dp))
                    .background(Pc.LightPanel)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                Column(Modifier.fillMaxWidth().takingItsPresses(), content = body)
            }
        }
    }
}

@Composable
internal fun GlassSheetCloseButton(onClick: () -> Unit) {
    val bg = if (Pc.disableLiquidGlass) Pc.LightChip else if (Pc.light) Color(0x1E000000) else Color(0x28FFFFFF)
    val ink = if (Pc.disableLiquidGlass) Pc.LightText else Pc.GalleryText
    Box(
        Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text("×", color = ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun GlassSheetSectionLabel(text: String) {
    Text(
        text,
        color = Pc.GallerySize,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 12.dp, top = 2.dp),
    )
}

@Composable
internal fun GlassSheetChip(
    text: String,
    accent: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val bg = when {
        accent -> Pc.Accent.copy(alpha = if (Pc.light) 0.16f else 0.28f)
        Pc.disableLiquidGlass -> Pc.LightChip
        Pc.light -> Color(0x1E000000)
        else -> Color(0x28FFFFFF)
    }
    val ink = when {
        accent -> Pc.Accent
        Pc.disableLiquidGlass -> Pc.LightText
        else -> Pc.GalleryText
    }
    Box(
        modifier
            .height(21.dp)
            .clip(CircleShape)
            .background(bg)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = ink, fontSize = 12.5.sp, fontWeight = if (accent) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
    }
}

@Composable
internal fun GlassSheetPillRow(
    label: String,
    chips: List<String> = emptyList(),
    accentChipIndex: Int = -1,
    inkOverride: Color? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val strongFill = if (Pc.disableLiquidGlass) {
        Pc.LightRowStrong
    } else if (Pc.light) {
        Color(0x62FFFFFF)
    } else {
        Color(0x38FFFFFF)
    }
    val ink = inkOverride ?: if (Pc.disableLiquidGlass) Pc.LightText else Pc.GalleryText
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(CircleShape)
            .background(strongFill)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(start = 17.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            color = if (enabled) ink else Pc.GallerySize,
            fontSize = 16.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        chips.forEachIndexed { idx, c ->
            GlassSheetChip(
                text = c,
                accent = idx == accentChipIndex,
                modifier = if (idx > 0) Modifier.padding(start = 5.dp) else Modifier,
            )
        }
    }
}

@Composable
internal fun GlassSheetGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val groupFill = if (Pc.disableLiquidGlass) {
        Pc.LightRow
    } else if (Pc.light) {
        Color(0x4EFFFFFF)
    } else {
        Color(0x28FFFFFF)
    }
    Column(
        modifier
            .fillMaxWidth()
            .clip(SmoothRoundedCornerShape(24.dp))
            .background(groupFill),
        content = content,
    )
}

@Composable
internal fun GlassSheetHairline() {
    val sep = if (Pc.disableLiquidGlass) {
        Pc.LightSeparator
    } else if (Pc.light) {
        Color(0x18000000)
    } else {
        Color(0x20FFFFFF)
    }
    Spacer(Modifier.height(2.dp))
}

@Composable
internal fun GlassSheetRow(
    label: String,
    chips: List<String> = emptyList(),
    accentChipIndex: Int = -1,
    inkOverride: Color? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val ink = inkOverride ?: if (Pc.disableLiquidGlass) Pc.LightText else Pc.GalleryText
    Row(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(start = 17.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            color = if (enabled) ink else Pc.GallerySize,
            fontSize = 16.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        chips.forEachIndexed { idx, c ->
            GlassSheetChip(
                text = c,
                accent = idx == accentChipIndex,
                modifier = if (idx > 0) Modifier.padding(start = 5.dp) else Modifier,
            )
        }
    }
}

// =========================================================================
// UI: Backup & Restore Row + Choice / Progress / Result Overlays
// =========================================================================

@Composable
internal fun BackupRestoreActionRow(
    controller: BackupRestoreController,
    hasProjects: Boolean,
) {
    val isLight = Pc.light
    val secondaryBg = if (isLight) Color(0x14000000) else Color(0x1EFFFFFF)
    val secondaryBorder = if (isLight) Color(0x20000000) else Color(0x28FFFFFF)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Backup & Restore", color = Pc.GalleryText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Export all projects as one ZIP or separately, and restore anytime.",
                color = Pc.GallerySize,
                fontSize = 12.sp,
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(CircleShape)
                    .background(if (hasProjects && !controller.isBusy) Pc.Accent else Pc.Accent.copy(alpha = 0.35f))
                    .clickable(enabled = hasProjects && !controller.isBusy) { controller.backupChoiceOpen = true },
                contentAlignment = Alignment.Center,
            ) {
                Text("Backup", color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
            }
            Box(
                Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(CircleShape)
                    .background(secondaryBg)
                    .border(0.8.dp, secondaryBorder, CircleShape)
                    .clickable(enabled = !controller.isBusy) { controller.restoreChoiceOpen = true },
                contentAlignment = Alignment.Center,
            ) {
                Text("Restore", color = Pc.GalleryText, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun BackupRestoreDialogsHost(
    controller: BackupRestoreController,
    galleryLayer: GraphicsLayer,
    galleryOrigin: () -> Offset,
    scrollTick: () -> Int,
) {
    val createAllInOneLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) controller.runAllInOneBackup(uri)
    }
    val pickSeparateDirLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) controller.runSeparateBackup(uri)
    }
    val pickRestoreZipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) controller.runRestoreFromUris(uris)
    }
    val pickRestoreDirLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) controller.runRestoreFromFolder(uri)
    }

    // 1. Backup Mode Choice (New canvas Liquid Glass style)
    if (controller.backupChoiceOpen) {
        GlassSheetPopup(
            title = "Backup",
            galleryLayer = galleryLayer,
            galleryOrigin = galleryOrigin,
            scrollTick = scrollTick,
            onDismiss = { controller.backupChoiceOpen = false },
        ) {
            GlassSheetSectionLabel("Single Archive")
            GlassSheetPillRow(
                label = "All in One",
                chips = listOf("ZIP", "1 File"),
                accentChipIndex = 0,
            ) {
                controller.backupChoiceOpen = false
                val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())
                createAllInOneLauncher.launch("ProCraft-Backup-$stamp.zip")
            }

            GlassSheetSectionLabel("Individual Files")
            GlassSheetGroup {
                GlassSheetRow(
                    label = "Separate",
                    chips = listOf("Per Project", "Folder"),
                ) {
                    controller.backupChoiceOpen = false
                    pickSeparateDirLauncher.launch(null)
                }
            }
        }
    }

    // 2. Restore Source Choice (New canvas Liquid Glass style)
    if (controller.restoreChoiceOpen) {
        GlassSheetPopup(
            title = "Restore",
            galleryLayer = galleryLayer,
            galleryOrigin = galleryOrigin,
            scrollTick = scrollTick,
            onDismiss = { controller.restoreChoiceOpen = false },
        ) {
            GlassSheetSectionLabel("Archive File")
            GlassSheetPillRow(
                label = "From Backup File(s)",
                chips = listOf("ZIP", "Auto"),
                accentChipIndex = 0,
            ) {
                controller.restoreChoiceOpen = false
                pickRestoreZipLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
            }

            GlassSheetSectionLabel("Separate Backup")
            GlassSheetGroup {
                GlassSheetRow(
                    label = "From Backup Folder",
                    chips = listOf("Stacks", "Folder"),
                ) {
                    controller.restoreChoiceOpen = false
                    pickRestoreDirLauncher.launch(null)
                }
            }
        }
    }

    // 3. Progress Overlay (Live Liquid Glass)
    controller.busyTitle?.let { title ->
        val trackBg = if (Pc.light) Color(0x1E000000) else Color(0x28FFFFFF)
        val pct = "${(controller.busyProgress.coerceIn(0f, 1f) * 100f).toInt()}%"
        GlassSheetPopup(
            title = title,
            galleryLayer = galleryLayer,
            galleryOrigin = galleryOrigin,
            scrollTick = scrollTick,
            dismissible = false,
            onDismiss = {},
            headerEnd = { GlassSheetChip(pct, accent = true) },
        ) {
            GlassSheetGroup {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        controller.busyDetail.ifBlank { "Working…" },
                        color = Pc.GalleryText,
                        fontSize = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(Modifier.fillMaxWidth().height(7.dp).clip(CircleShape).background(trackBg)) {
                        Box(
                            Modifier
                                .fillMaxWidth(controller.busyProgress.coerceIn(0.04f, 1f))
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(Pc.Accent),
                        )
                    }
                }
            }
            GlassSheetPillRow(
                label = tr("Cancel"),
                inkOverride = Color(0xFFFF453A),
            ) {
                controller.cancelActive()
            }
        }
    }

    // 4. Result Overlay (Live Liquid Glass)
    controller.resultTitle?.let { title ->
        GlassSheetPopup(
            title = title,
            galleryLayer = galleryLayer,
            galleryOrigin = galleryOrigin,
            scrollTick = scrollTick,
            onDismiss = { controller.resultTitle = null },
        ) {
            GlassSheetGroup {
                Text(
                    controller.resultMessage,
                    color = Pc.GalleryText,
                    fontSize = 15.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                )
            }
            GlassSheetPillRow(
                label = "Done",
                inkOverride = Pc.Accent,
            ) {
                controller.resultTitle = null
            }
        }
    }
}
