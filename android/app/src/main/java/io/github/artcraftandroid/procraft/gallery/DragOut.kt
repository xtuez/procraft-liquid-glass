package io.github.artcraftandroid.procraft.gallery

import android.content.ClipData
import android.content.ClipDescription
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Point
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.view.View
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.core.CanvasSession
import java.io.File

/**
 * Artworks dragged out of the gallery into other apps. Each is offered in the formats the
 * settings prefer, as a file made only when the other app opens it.
 *
 * Its addresses are `content://<package>.drag/<format>/<the artwork's folder under the gallery>/<file name>`.
 */
class DragProvider : ContentProvider() {
    override fun onCreate() = true

    override fun getType(uri: Uri): String? = uri.pathSegments.firstOrNull()?.let(::mime)

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val name = uri.lastPathSegment?.let { File(it).name } ?: ""
        val made = context?.let { made(it, uri) }?.takeIf { it.exists() }
        return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf<Any?>(name, made?.length())) }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: return null
        val segments = uri.pathSegments
        if (segments.size != 3 || mode != "r") return null
        val root = File(ctx.filesDir, "artworks").canonicalFile
        val dir = File(root, segments[1]).canonicalFile
        if (!dir.path.startsWith(root.path + File.separator) || !File(dir, "artwork.json").exists()) return null
        val out = made(ctx, uri) ?: return null
        // made again only if the artwork changed since
        if (out.lastModified() < File(dir, "artwork.json").lastModified() || !out.exists()) {
            // (why not said in the log)
            if (exportArtwork(dir, segments[0], out) != null) return null
        }
        return ParcelFileDescriptor.open(out, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        private val Extensions = mapOf(CanvasViewModel.OWN_LABEL to CanvasViewModel.OWN_EXTENSION, "PSD" to "psd", "JPEG" to "jpg", "PNG" to "png", "TIFF" to "tif")

        fun mime(format: String): String = when (format) {
            "PSD" -> "image/vnd.adobe.photoshop"
            "JPEG" -> "image/jpeg"
            "PNG" -> "image/png"
            "TIFF" -> "image/tiff"
            else -> "application/octet-stream"
        }

        /** Where the file for [uri] is made: one folder per format and artwork. */
        private fun made(ctx: Context, uri: Uri): File? {
            val segments = uri.pathSegments
            if (segments.size != 3) return null
            val folder = (segments[0] + "-" + segments[1]).map { if (it.isLetterOrDigit()) it else '_' }.joinToString("")
            return File(File(ctx.cacheDir, "drags/$folder").apply { mkdirs() }, File(segments[2]).name)
        }

        /** The address of artwork [a] (in the gallery at [root]) as [format]. */
        fun uri(ctx: Context, format: String, a: Artwork, root: File): Uri {
            val base = io.github.artcraftandroid.procraft.core.exportFileName(a.name, false)
            return Uri.Builder().scheme("content").authority(ctx.packageName + ".drag")
                .appendPath(format).appendPath(a.dir.relativeTo(root).path).appendPath("$base.${Extensions[format] ?: "bin"}").build()
        }
    }
}

/**
 * Writes the artwork saved in [dir] to [out] as [format] (one of [CanvasViewModel.DRAG_FORMATS], or
 * of the gallery's still [CanvasViewModel.SHARE_FORMATS]): null once written, else why not. Each
 * way it ends is said in the log, with the step it got to and how long it took (an artwork that
 * couldn't be written was left out of a share without a word). [opened] hears the artwork as it is
 * opened just for this, so a Cancel reaches it, and null as it is closed; [going] stops it by
 * saying false; [videos] follows its time-lapse's videos being made (a package's).
 */
fun exportArtwork(
    dir: File,
    format: String,
    out: File,
    pdfQuality: Int = 100,
    opened: (CanvasSession?) -> Unit = {},
    going: () -> Boolean = { true },
    videos: io.github.artcraftandroid.procraft.canvas.VideosMade = io.github.artcraftandroid.procraft.canvas.VideosMade(),
): String? {
    val started = android.os.SystemClock.uptimeMillis()
    var step = "opening it"
    val why: String? = try {
        CanvasSession.open(dir.path).use { s ->
            // (made ready first: a Cancel from here stops it)
            s.resetExportProgress()
            opened(s)
            try {
                step = "making its canvas"
                if (!going()) return@use STOPPED
                if (!s.prepareOffscreen()) return@use "its canvas couldn't be made (the line before says why)"
                step = "writing it"
                when (format) {
                    // ours and the other app's are the same package
                    CanvasViewModel.OWN_LABEL, CanvasViewModel.PACKAGE_LABEL -> {
                        step = "making its time-lapse's videos"
                        val lapse = videos.made(io.github.artcraftandroid.procraft.canvas.TimeLapse(dir), going) ?: return@use STOPPED
                        step = "writing it"
                        s.exportPackage(out.path, System.nanoTime().toULong(), lapse)
                        if (format == CanvasViewModel.OWN_LABEL && File(dir, "collection.json").isFile) {
                            step = "packing artboards"
                            appendArtboardsToZip(dir, out)
                        }
                    }
                    "PDF" -> s.exportPdf(out.path, false, pdfQuality.toUByte())
                    "PSD" -> s.exportPsd(out.path)
                    "TIFF" -> s.exportTiff(out.path)
                    "PNG" -> s.exportPng(out.path)
                    "JPEG" -> s.exportJpeg(out.path)
                    else -> return@use "$format isn't a format an artwork is written in"
                }
                null
            } finally {
                opened(null)
            }
        }
    } catch (e: Exception) {
        e.message ?: e.toString()
    }
    val ms = android.os.SystemClock.uptimeMillis() - started
    when (why) {
        null -> io.github.artcraftandroid.procraft.AppLog.i("ProCraft", "an artwork written as $format from the gallery in $ms ms (${out.length()} bytes)")
        STOPPED -> io.github.artcraftandroid.procraft.AppLog.i("ProCraft", "an artwork being written as $format from the gallery stopped by Cancel after $ms ms, $step")
        else -> io.github.artcraftandroid.procraft.AppLog.w("ProCraft", "an artwork couldn't be written as $format from the gallery (after $ms ms, $step): $why")
    }
    return why
}

/**
 * Appends `collection.json` and `boards/` from [artworkDir] into the exported `.procraft` ZIP [zipFile]
 * while preserving all existing package entries untouched.
 */
private fun appendArtboardsToZip(artworkDir: File, zipFile: File) {
    val manifest = File(artworkDir, "collection.json")
    if (!manifest.isFile || !zipFile.isFile) return
    val tmp = File(zipFile.parentFile, "${zipFile.name}.boards.tmp")
    val buf = ByteArray(64 * 1024)
    val skipFiles = setOf("unsaved.new", "making.run", "import.run", "unreadable.txt")
    val already = HashSet<String>()
    try {
        java.util.zip.ZipOutputStream(java.io.BufferedOutputStream(tmp.outputStream(), 64 * 1024)).use { zos ->
            java.util.zip.ZipInputStream(java.io.BufferedInputStream(zipFile.inputStream(), 64 * 1024)).use { zis ->
                while (true) {
                    val e = zis.nextEntry ?: break
                    val norm = e.name.replace('\\', '/')
                    if (norm == "collection.json" || norm.startsWith("boards/")) continue
                    if (!already.add(norm)) continue
                    val copy = java.util.zip.ZipEntry(e.name).apply {
                        if (e.time > 0L) time = e.time
                    }
                    zos.putNextEntry(copy)
                    if (!e.isDirectory) {
                        while (true) {
                            val n = zis.read(buf)
                            if (n <= 0) break
                            zos.write(buf, 0, n)
                        }
                    }
                    zos.closeEntry()
                }
            }
            fun writeEntry(file: File, entryName: String) {
                if (!file.isFile || !already.add(entryName)) return
                val ext = file.extension.lowercase(java.util.Locale.US)
                val noComp = ext in setOf("png", "jpg", "jpeg", "webp", "mp4", "m4v", "mov", "zip", "gz")
                zos.setLevel(if (noComp) java.util.zip.Deflater.NO_COMPRESSION else java.util.zip.Deflater.DEFAULT_COMPRESSION)
                val ze = java.util.zip.ZipEntry(entryName).apply {
                    time = file.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
                }
                zos.putNextEntry(ze)
                java.io.BufferedInputStream(file.inputStream(), buf.size).use { input ->
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        zos.write(buf, 0, n)
                    }
                }
                zos.closeEntry()
            }
            writeEntry(manifest, "collection.json")
            val boardsDir = File(artworkDir, "boards")
            if (boardsDir.isDirectory) {
                fun walk(cur: File, rel: String) {
                    val items = cur.listFiles() ?: return
                    for (f in items) {
                        if (f.isDirectory) {
                            if (f.name.startsWith(".") || f.name.endsWith(".gone")) continue
                            walk(f, "$rel${f.name}/")
                        } else if (f.isFile) {
                            if (f.name in skipFiles || f.name.endsWith(".tmp") || f.name.endsWith(".copying")) continue
                            writeEntry(f, "$rel${f.name}")
                        }
                    }
                }
                walk(boardsDir, "boards/")
            }
        }
        if (!tmp.renameTo(zipFile)) {
            zipFile.delete()
            if (!tmp.renameTo(zipFile)) {
                tmp.copyTo(zipFile, overwrite = true)
                tmp.delete()
            }
        }
    } catch (t: Throwable) {
        tmp.delete()
        throw t
    }
}

/** What [exportArtwork] says when Cancel stopped it. */
private const val STOPPED = "stopped by Cancel"

/** What the gallery's own drags carry, so it can tell them from another app's (one or many picked entries). */
class GalleryDrag(val entries: List<GalleryEntry>) {
    constructor(entry: GalleryEntry) : this(listOf(entry))
    val entry: GalleryEntry get() = entries.first()
}

/** How opaque a dragged artwork's (or stack's) picture is. */
private const val DRAG_PICTURE_ALPHA = 204

/**
 * Starts dragging artwork [a] (in the gallery at [root]) from [view]: out to other apps in the
 * preferred file format (and the preferred picture format too when that file isn't a picture),
 * and within the gallery. Its picture is the thumbnail at [width] x [height] pixels, a little
 * see-through, held at [touch] (from its top left).
 */
fun startArtworkDrag(view: View, a: Artwork, root: File, width: Int, height: Int, touch: Point): Boolean {
    val ctx = view.context
    val prefs = ctx.getSharedPreferences("interface", Context.MODE_PRIVATE)
    val file = CanvasViewModel.DRAG_FORMATS.getOrElse(prefs.getInt(CanvasViewModel.DRAG_FORMAT, 0)) { "ProCraft" }
    val image = CanvasViewModel.DRAG_IMAGE_FORMATS.getOrElse(prefs.getInt(CanvasViewModel.DRAG_IMAGE_FORMAT, 0)) { "JPEG" }
    val formats = if (file in CanvasViewModel.DRAG_IMAGE_FORMATS) listOf(file) else listOf(file, image)
    val clip = ClipData(ClipDescription(a.name, formats.map(DragProvider::mime).toTypedArray()), ClipData.Item(DragProvider.uri(ctx, formats[0], a, root)))
    formats.drop(1).forEach { clip.addItem(ClipData.Item(DragProvider.uri(ctx, it, a, root))) }
    // opaque, so the picture keeps its own alpha rather than the system's
    val flags = View.DRAG_FLAG_GLOBAL or View.DRAG_FLAG_GLOBAL_URI_READ or View.DRAG_FLAG_OPAQUE
    return view.startDragAndDrop(clip, dragPicture(view, a.thumbnail, width, height, touch), GalleryDrag(a), flags)
}

/** Starts dragging stack [s] from [view], within the gallery only; its picture as an artwork's is, its top artwork's. */
fun startStackDrag(view: View, s: Stack, width: Int, height: Int, touch: Point): Boolean {
    val top = s.artworks.firstOrNull() ?: return false
    return view.startDragAndDrop(null, dragPicture(view, top.thumbnail, width, height, touch), GalleryDrag(s), View.DRAG_FLAG_OPAQUE)
}

/** Starts dragging multiple selected gallery entries together with a stacked card shadow & count badge. */
fun startMultiDrag(view: View, entries: List<GalleryEntry>, root: File, width: Int, height: Int, touch: Point): Boolean {
    if (entries.isEmpty()) return false
    if (entries.size == 1) {
        return when (val one = entries[0]) {
            is Artwork -> startArtworkDrag(view, one, root, width, height, touch)
            is Stack -> startStackDrag(view, one, width, height, touch)
        }
    }
    val thumbs = entries.mapNotNull { e ->
        when (e) {
            is Artwork -> e.thumbnail
            is Stack -> e.artworks.firstOrNull()?.thumbnail
        }
    }.take(3)
    if (thumbs.isEmpty()) return false
    val shadow = multiDragPicture(view, thumbs, entries.size, width, height, touch)
    return view.startDragAndDrop(null, shadow, GalleryDrag(entries), View.DRAG_FLAG_OPAQUE)
}

private fun multiDragPicture(view: View, thumbs: List<File>, count: Int, width: Int, height: Int, touch: Point): View.DragShadowBuilder {
    val bitmaps = thumbs.mapNotNull { BitmapFactory.decodeFile(it.path) }
    val density = view.resources.displayMetrics.density
    val pad = (16f * density).toInt()
    val w = width.coerceAtLeast(1)
    val h = height.coerceAtLeast(1)
    val fullW = w + pad * 2
    val fullH = h + pad * 2
    val r = 8f * density
    return object : View.DragShadowBuilder(view) {
        override fun onProvideShadowMetrics(size: Point, at: Point) {
            size.set(fullW, fullH)
            at.set((touch.x + pad).coerceIn(0, fullW - 1), (touch.y + pad).coerceIn(0, fullH - 1))
        }

        override fun onDrawShadow(canvas: android.graphics.Canvas) {
            val frame = android.graphics.RectF(pad.toFloat(), pad.toFloat(), (pad + w).toFloat(), (pad + h).toFloat())
            val bmpPaint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
            val angles = when (bitmaps.size) {
                1 -> listOf(0f)
                2 -> listOf(-6f, 0f)
                else -> listOf(7f, -5f, 0f)
            }
            val drawOrder = bitmaps.reversed()
            for ((idx, bmp) in drawOrder.withIndex()) {
                val angle = angles.getOrElse(idx) { 0f }
                canvas.save()
                canvas.rotate(angle, frame.centerX(), frame.centerY())
                val layer = canvas.saveLayerAlpha(frame, DRAG_PICTURE_ALPHA)
                canvas.clipPath(android.graphics.Path().apply { addRoundRect(frame, r, r, android.graphics.Path.Direction.CW) })
                canvas.drawColor(android.graphics.Color.WHITE)
                canvas.drawBitmap(bmp, null, frame, bmpPaint)
                canvas.restoreToCount(layer)
                canvas.restore()
            }
            // Blue count badge at top-right corner
            val badgeR = 13f * density
            val cx = frame.right - 2f * density
            val cy = frame.top + 2f * density
            val bgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.parseColor("#0A84FF")
            }
            val borderPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = 1.6f * density
            }
            val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = 12f * density
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                textAlign = android.graphics.Paint.Align.CENTER
            }
            canvas.drawCircle(cx, cy, badgeR, bgPaint)
            canvas.drawCircle(cx, cy, badgeR, borderPaint)
            val fm = textPaint.fontMetrics
            val ty = cy - (fm.ascent + fm.descent) / 2f
            canvas.drawText(count.toString(), cx, ty, textPaint)
        }
    }
}

/** A dragged thing's picture: [thumbnail] at [width] x [height] pixels on white with rounded corners, a little see-through, held at [touch]. */
private fun dragPicture(view: View, thumbnail: File, width: Int, height: Int, touch: Point): View.DragShadowBuilder {
    val thumb = BitmapFactory.decodeFile(thumbnail.path)
    val w = width.coerceAtLeast(1)
    val h = height.coerceAtLeast(1)
    val r = 8f * view.resources.displayMetrics.density
    return object : View.DragShadowBuilder(view) {
        override fun onProvideShadowMetrics(size: Point, at: Point) {
            size.set(w, h)
            at.set(touch.x.coerceIn(0, w - 1), touch.y.coerceIn(0, h - 1))
        }

        override fun onDrawShadow(canvas: android.graphics.Canvas) {
            val frame = android.graphics.RectF(0f, 0f, w.toFloat(), h.toFloat())
            val layer = canvas.saveLayerAlpha(frame, DRAG_PICTURE_ALPHA)
            canvas.clipPath(android.graphics.Path().apply { addRoundRect(frame, r, r, android.graphics.Path.Direction.CW) })
            canvas.drawColor(android.graphics.Color.WHITE)
            thumb?.let { canvas.drawBitmap(it, null, frame, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)) }
            canvas.restoreToCount(layer)
        }
    }
}
