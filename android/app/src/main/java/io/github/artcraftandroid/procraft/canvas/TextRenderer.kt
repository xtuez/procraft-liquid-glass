package io.github.artcraftandroid.procraft.canvas

import android.content.res.AssetManager
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.roundToInt
import io.github.artcraftandroid.procraft.core.TextInfo
import io.github.artcraftandroid.procraft.core.TextPicture
import java.io.File
import java.util.concurrent.CountDownLatch

/**
 * Text is laid out and drawn by the shared core (as on every platform, so text draws alike
 * everywhere); here are the fonts it is given (the bundled Inter, the system's, the imported ones
 * kept in the app's files), and the typefaces the text tool lists, each shown in its own face.
 */
object TextRenderer {
    /** A typeface the text tool offers: the name shown, and the family it is made from. */
    class Family(val name: String, val family: String)

    /** Every typeface on offer, as the core lists them (the imported ones last, by name). */
    val families = androidx.compose.runtime.mutableStateListOf<Family>()

    /** The styles a family offers: a name, its weight and whether it slants (for its picture). */
    class Style(val name: String, val weight: Int, val italic: Boolean)

    /** The core's styles, with the weights and slants it gives them (the names are its own). */
    val styles: List<Style> = io.github.artcraftandroid.procraft.core.textStyleFaces().map { Style(it.name, it.weight.toInt(), it.italic) }

    /** The upright style of the usual weight: each family's name in the font list is drawn in it. */
    val regular: Style get() = uprightStyle(styles, 400)

    /** The upright medium style: new text's. */
    val medium: Style get() = uprightStyle(styles, 500)

    /** Where the bundled Inter comes from (set once the app starts), for the lists' pictures. */
    var assets: AssetManager? = null

    private val ready = CountDownLatch(1)
    private val prepared = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Gives the core its fonts off the main thread: Inter's faces, the system's (the generic
     * families pointed at them), and the imported ones kept in [fontDir]; then lists them. Once
     * a process (an activity made again, as on turning, gives them no second time).
     */
    fun prepare(assets: AssetManager, fontDir: File) {
        this.assets = assets
        if (!prepared.compareAndSet(false, true)) return
        Thread {
            for (face in INTER_FACES) {
                runCatching { assets.open(face).use { io.github.artcraftandroid.procraft.core.addTextFont(it.readBytes()) } }
            }
            io.github.artcraftandroid.procraft.core.addSystemTextFonts()
            io.github.artcraftandroid.procraft.core.setTextFontFolder(fontDir.path)
            ready.countDown()
            refreshFamilies()
        }.start()
    }

    /** Waits until the core has its fonts (text laid out before would show nothing). */
    private fun fonts() = ready.await()

    /** The typefaces listed again (after a font is imported), on the main thread. */
    fun refreshFamilies() {
        val listed = io.github.artcraftandroid.procraft.core.textTypefaces().map { Family(it.name, it.family) }
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            families.clear()
            families.addAll(listed)
        }
    }

    /** Keeps the font file the user chose ([bytes], called [name]) and offers it: its family, or null. */
    fun importFont(bytes: ByteArray, name: String): String? {
        fonts()
        val typeface = io.github.artcraftandroid.procraft.core.importTextFont(bytes, name) ?: return null
        typefaceCache.clear()
        refreshFamilies()
        return typeface.family
    }

    private val typefaceCache = java.util.concurrent.ConcurrentHashMap<String, Typeface>()

    /** [font] in [style] as Android draws it, cached in memory so dragging text never hits disk/assets. */
    fun typeface(font: String, style: String): Typeface {
        val key = "$font\u0000$style"
        typefaceCache[key]?.let { return it }
        val built = buildTypeface(font, style)
        typefaceCache.putIfAbsent(key, built)
        return built
    }

    private fun buildTypeface(font: String, style: String): Typeface {
        val s = styleNamed(styles, style)
        val base = if (font == INTER) {
            val file = when {
                s.weight >= 700 -> "fonts/Inter-Bold.ttf"
                s.weight >= 600 -> "fonts/Inter-SemiBold.ttf"
                s.weight >= 500 -> "fonts/Inter-Medium.ttf"
                else -> "fonts/Inter-Regular.ttf"
            }
            assets?.let { runCatching { Typeface.createFromAsset(it, file) }.getOrNull() } ?: Typeface.SANS_SERIF
        } else if (font.startsWith(FILE)) {
            val path = font.removePrefix(FILE)
            // a collection's later families say where in the file they start
            val start = path.substringAfterLast('#', "").toIntOrNull()
            runCatching {
                if (start != null) Typeface.Builder(path.substringBeforeLast('#')).setTtcIndex(start).build()
                else Typeface.createFromFile(path)
            }.getOrNull() ?: Typeface.SANS_SERIF
        } else {
            Typeface.create(font.ifEmpty { "sans-serif" }, Typeface.NORMAL)
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) return Typeface.create(base, s.weight, s.italic)
        // before Android 9 a typeface is only bold or not (Inter's file has its weight already)
        val bold = font != INTER && s.weight >= 600
        val faceStyle = when {
            bold && s.italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            s.italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        return Typeface.create(base, faceStyle)
    }

    private val cacheLock = Any()
    @Volatile
    private var cachedLayoutEntry: Pair<Any, Triple<android.text.StaticLayout, android.text.TextPaint, Int>>? = null
    private var cachedKey: Any? = null
    private var cachedBitmap: android.graphics.Bitmap? = null
    private var cachedRgba: ByteArray? = null
    private var cachedBmpW: Int = 0
    private var cachedBmpH: Int = 0
    @Volatile
    private var cachedPreviewBitmap: android.graphics.Bitmap? = null
    private var lastDirtyRect: android.graphics.Rect? = null

    private fun styleCacheKey(info: TextInfo): List<Any> = listOf(
        info.text, info.font, info.style, info.size, info.kerning, info.tracking, info.leading,
        info.baseline, info.opacity, info.align, info.underline, info.outline, info.vertical,
        info.allCaps, info.r, info.g, info.b, info.width, info.fillEnabled, info.fillWeightPt,
        info.strokeEnabled, info.strokeWidthPt, info.strokeR, info.strokeG, info.strokeB, info.runs,
    )

    fun resetCache() {
        synchronized(cacheLock) {
            cachedLayoutEntry = null
            cachedKey = null
            cachedBitmap = null
            cachedRgba = null
            cachedBmpW = 0
            cachedBmpH = 0
            cachedPreviewBitmap = null
            lastDirtyRect = null
        }
    }

    private fun buildStaticLayout(info: TextInfo): Triple<android.text.StaticLayout, android.text.TextPaint, Int> {
        val lKey = listOf(
            info.text, info.font, info.style, info.size, info.kerning, info.tracking, info.leading,
            info.align, info.underline, info.outline, info.vertical, info.allCaps,
            info.r, info.g, info.b, info.width, info.runs,
        )
        cachedLayoutEntry?.let { (k, v) -> if (k == lKey) return v }
        val built = buildStaticLayoutUncached(info)
        cachedLayoutEntry = lKey to built
        return built
    }

    private fun buildStaticLayoutUncached(info: TextInfo): Triple<android.text.StaticLayout, android.text.TextPaint, Int> {
        val paint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            typeface = typeface(info.font, info.style)
            textSize = info.size.coerceAtLeast(1f)
            letterSpacing = info.tracking + info.kerning
            isUnderlineText = info.underline
            fontFeatureSettings = if (info.font == "sans-serif-smallcaps") "smcp" else null
            color = android.graphics.Color.rgb(
                (info.r.coerceIn(0f, 1f) * 255f).roundToInt(),
                (info.g.coerceIn(0f, 1f) * 255f).roundToInt(),
                (info.b.coerceIn(0f, 1f) * 255f).roundToInt(),
            )
        }
        val rawText = if (info.allCaps) info.text.uppercase() else info.text
        val displayText = if (info.vertical) {
            buildString(rawText.length * 2) {
                var i = 0
                while (i < rawText.length) {
                    val ch = rawText[i]
                    append(ch)
                    if (ch != '\n' && i + 1 < rawText.length && rawText[i + 1] != '\n') {
                        append('\n')
                    }
                    i++
                }
            }
        } else {
            rawText
        }
        
        val styledText: CharSequence = if (info.runs.isEmpty()) {
            displayText
        } else {
            android.text.SpannableStringBuilder(displayText).apply {
                var corePos = 0u
                for (run in info.runs) {
                    val nextCorePos = corePos + run.len
                    val utf16Start = io.github.artcraftandroid.procraft.core.textIndexToUtf16(info.text, corePos).toInt()
                    val utf16End = io.github.artcraftandroid.procraft.core.textIndexToUtf16(info.text, nextCorePos).toInt()
                    val spanStart = mapTextOffset(info.text, utf16Start, info.vertical).coerceIn(0, length)
                    val spanEnd = mapTextOffset(info.text, utf16End, info.vertical).coerceIn(spanStart, length)
                    if (spanEnd > spanStart) {
                        val runFace = typeface(run.font, run.style)
                        val runSize = run.size.coerceAtLeast(1f)
                        val runSpacing = run.tracking + run.kerning
                        val runBaselinePx = (run.baseline * runSize).roundToInt()
                        val runAlpha = (run.opacity.coerceIn(0f, 1f) * 255f).roundToInt()
                        val runColor = android.graphics.Color.rgb(
                            (run.r.coerceIn(0f, 1f) * 255f).roundToInt(),
                            (run.g.coerceIn(0f, 1f) * 255f).roundToInt(),
                            (run.b.coerceIn(0f, 1f) * 255f).roundToInt(),
                        )
                        setSpan(
                            object : android.text.style.MetricAffectingSpan() {
                                private fun applyRun(tp: android.text.TextPaint) {
                                    tp.typeface = runFace
                                    tp.textSize = runSize
                                    tp.letterSpacing = runSpacing
                                    tp.isUnderlineText = run.underline
                                    tp.fontFeatureSettings = if (run.font == "sans-serif-smallcaps") "smcp" else null
                                    tp.baselineShift = -runBaselinePx
                                    tp.color = runColor
                                    tp.alpha = runAlpha
                                    if (run.outline) {
                                        tp.style = android.graphics.Paint.Style.STROKE
                                        tp.strokeWidth = maxOf(runSize * 0.04f, 1.5f)
                                    }
                                }
                                override fun updateDrawState(tp: android.text.TextPaint) = applyRun(tp)
                                override fun updateMeasureState(tp: android.text.TextPaint) = applyRun(tp)
                            },
                            spanStart,
                            spanEnd,
                            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                        )
                    }
                    corePos = nextCorePos
                }
            }
        }

        val layoutWidth = if (info.width > 0f && !info.vertical) {
            info.width.roundToInt().coerceAtLeast(1)
        } else {
            kotlin.math.ceil(android.text.StaticLayout.getDesiredWidth(styledText, paint)).toInt().coerceAtLeast(1)
        }

        val layout = if (android.os.Build.VERSION.SDK_INT >= 23) {
            android.text.StaticLayout.Builder.obtain(styledText, 0, styledText.length, paint, layoutWidth)
                .setAlignment(when (info.align) {
                    io.github.artcraftandroid.procraft.core.TextAlignment.CENTER -> android.text.Layout.Alignment.ALIGN_CENTER
                    io.github.artcraftandroid.procraft.core.TextAlignment.RIGHT -> android.text.Layout.Alignment.ALIGN_OPPOSITE
                    else -> android.text.Layout.Alignment.ALIGN_NORMAL
                })
                .setIncludePad(true)
                .setLineSpacing(info.leading * info.size.coerceAtLeast(1f), 1f)
                .build()
        } else {
            @Suppress("DEPRECATION")
            android.text.StaticLayout(styledText, paint, layoutWidth, when (info.align) {
                io.github.artcraftandroid.procraft.core.TextAlignment.CENTER -> android.text.Layout.Alignment.ALIGN_CENTER
                io.github.artcraftandroid.procraft.core.TextAlignment.RIGHT -> android.text.Layout.Alignment.ALIGN_OPPOSITE
                else -> android.text.Layout.Alignment.ALIGN_NORMAL
            }, 1f, info.leading * info.size.coerceAtLeast(1f), true)
        }
        
        val fm = paint.fontMetrics
        val descenderPad = kotlin.math.ceil(maxOf(fm.bottom - fm.descent, info.size * 0.18f)).toInt()
        
        return Triple(layout, paint, descenderPad)
    }

    /** The text's box on the canvas, pixels. */
    /** The letters from [start] to [end] (UTF-16 places) ringed in [ring] (ARGB), as a picture of the canvas. */
    fun chosen(t: TextInfo, start: Int, end: Int, ring: Int): TextPicture? {
        fonts()
        val from = io.github.artcraftandroid.procraft.core.textIndexFromUtf16(t.text, start.coerceAtLeast(0).toUInt())
        val to = io.github.artcraftandroid.procraft.core.textIndexFromUtf16(t.text, end.coerceAtLeast(0).toUInt())
        return io.github.artcraftandroid.procraft.core.drawChosenText(t, from, to, ring.toUInt())
    }

    private fun mapTextOffset(text: String, offset: Int, vertical: Boolean): Int {
        val clamped = offset.coerceIn(0, text.length)
        if (!vertical) return clamped
        var mapped = 0
        var i = 0
        while (i < clamped) {
            val ch = text[i]
            mapped++
            if (ch != '\n' && i + 1 < text.length && text[i + 1] != '\n') {
                mapped++
            }
            i++
        }
        return mapped
    }
    /** Caret (x, top, bottom) in canvas coordinates, pixel-aligned with StaticLayout. */
    fun caretAligned(info: TextInfo, offset: Int): FloatArray {
        fonts()
        val (layout, _, _) = buildStaticLayout(info)
        val topOffset = info.y - info.baseline * info.size
        val mapped = mapTextOffset(info.text, offset, info.vertical).coerceIn(0, layout.text.length)
        val line = layout.getLineForOffset(mapped)
        val x = info.x + layout.getPrimaryHorizontal(mapped)
        val top = topOffset + layout.getLineTop(line).toFloat()
        val bottom = topOffset + layout.getLineBottom(line).toFloat()
        return floatArrayOf(x, top, bottom)
    }
    /** Character index in info.text nearest to canvas coordinates (canvasX, canvasY). */
    fun offsetAt(info: TextInfo, canvasX: Float, canvasY: Float): Int {
        fonts()
        if (info.text.isEmpty()) return 0
        val (layout, _, _) = buildStaticLayout(info)
        val topOffset = info.y - info.baseline * info.size
        val localY = (canvasY - topOffset).roundToInt().coerceIn(0, (layout.height - 1).coerceAtLeast(0))
        val line = layout.getLineForVertical(localY)
        val localX = (canvasX - info.x)
        val mappedOffset = layout.getOffsetForHorizontal(line, localX).coerceIn(0, layout.text.length)
        if (!info.vertical) return mappedOffset.coerceIn(0, info.text.length)
        // Map back from vertical displayText (with inserted newlines) to info.text index
        var origIdx = 0
        var dispIdx = 0
        while (origIdx < info.text.length && dispIdx < mappedOffset) {
            val ch = info.text[origIdx]
            dispIdx++
            if (ch != '\n' && origIdx + 1 < info.text.length && info.text[origIdx + 1] != '\n') {
                dispIdx++
            }
            origIdx++
        }
        return origIdx.coerceIn(0, info.text.length)
    }

    fun bounds(info: TextInfo): RectF {
        fonts()
        val (layout, paint, descenderPad) = buildStaticLayout(info)
        val dpi = android.content.res.Resources.getSystem().displayMetrics.density * 160f
        val pxPerPt = maxOf(dpi, 72f) / 72f
        val extraPadPx = kotlin.math.ceil(
            maxOf(info.fillWeightPt, 0f) * pxPerPt +
            (if (info.strokeEnabled) info.strokeWidthPt * pxPerPt else 0f) + 6f
        )
        val topOffset = info.y - info.baseline * info.size
        val w = layout.width.toFloat()
        val h = layout.height.toFloat() + descenderPad
        return RectF(
            info.x - extraPadPx,
            topOffset - extraPadPx,
            info.x + w + extraPadPx,
            topOffset + h + extraPadPx,
        )
    }

    /** The text [s] is editing drawn into its layer (only where it was and now reaches); here, slow. */
    private fun ensureRasterizedLocked(info: TextInfo): Triple<ByteArray, Int, Int> {
        val dpi = android.content.res.Resources.getSystem().displayMetrics.density * 160f
        val pxPerPt = maxOf(dpi, 72f) / 72f
        val extraPadPx = kotlin.math.ceil(
            maxOf(info.fillWeightPt, 0f) * pxPerPt +
                (if (info.strokeEnabled) info.strokeWidthPt * pxPerPt else 0f) + 6f,
        ).toInt()
        val key = styleCacheKey(info)
        val existing = cachedRgba
        if (key == cachedKey && existing != null && cachedBmpW > 0 && cachedBmpH > 0) {
            return Triple(existing, cachedBmpW, cachedBmpH)
        }
        val b = bounds(info)
        val boxW = b.width().toInt().coerceAtLeast(1)
        val boxH = b.height().toInt().coerceAtLeast(1)
        val maskBitmap = android.graphics.Bitmap.createBitmap(boxW, boxH, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(maskBitmap)
        val (layout, _, _) = buildStaticLayout(info)
        canvas.translate(extraPadPx.toFloat(), extraPadPx.toFloat())
        layout.draw(canvas)

        val outBmp = applyFillAndStrokeEffect(maskBitmap, info, dpi)
        maskBitmap.recycle()

        val bmpW = outBmp.width
        val bmpH = outBmp.height
        val bmpPixels = IntArray(bmpW * bmpH)
        outBmp.getPixels(bmpPixels, 0, bmpW, 0, 0, bmpW, bmpH)
        val rgba = ByteArray(bmpW * bmpH * 4)
        var j = 0
        for (i in bmpPixels.indices) {
            val px = bmpPixels[i]
            rgba[j++] = ((px ushr 16) and 0xFF).toByte()
            rgba[j++] = ((px ushr 8) and 0xFF).toByte()
            rgba[j++] = (px and 0xFF).toByte()
            rgba[j++] = ((px ushr 24) and 0xFF).toByte()
        }
        val preview = android.graphics.Bitmap.createBitmap(bmpW, bmpH, android.graphics.Bitmap.Config.ARGB_8888)
        preview.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(rgba))

        cachedBitmap = outBmp
        cachedRgba = rgba
        cachedBmpW = bmpW
        cachedBmpH = bmpH
        cachedPreviewBitmap = preview
        cachedKey = key
        return Triple(rgba, bmpW, bmpH)
    }

    /** Returns the GPU-ready premultiplied preview bitmap & exact canvas bounds for 120Hz live drag. */
    fun previewBitmapFor(info: TextInfo): Pair<android.graphics.Bitmap, RectF>? {
        fonts()
        val key = styleCacheKey(info)
        val fast = cachedPreviewBitmap
        if (fast != null && !fast.isRecycled && key == cachedKey) {
            return fast to bounds(info)
        }
        return synchronized(cacheLock) {
            ensureRasterizedLocked(info)
            val bmp = cachedPreviewBitmap ?: return@synchronized null
            bmp to bounds(info)
        }
    }

    /** Clears only the previously drawn dirty rect on the Rust layer once when a live drag begins. */
    fun clearInSession(
        s: io.github.artcraftandroid.procraft.core.CanvasSession,
        canvasWidth: Int,
        canvasHeight: Int,
        fallbackInfo: TextInfo?,
    ) {
        val clearRect = synchronized(cacheLock) {
            val prev = lastDirtyRect ?: fallbackInfo?.let { info ->
                val b = bounds(info)
                android.graphics.Rect(
                    b.left.toInt(),
                    b.top.toInt(),
                    (b.left.toInt() + b.width().toInt().coerceAtLeast(1)),
                    (b.top.toInt() + b.height().toInt().coerceAtLeast(1)),
                )
            }
            lastDirtyRect = null
            prev?.let { android.graphics.Rect(it) }
        } ?: return
        clearRect.intersect(0, 0, canvasWidth, canvasHeight)
        if (clearRect.isEmpty) return
        val cw = clearRect.width()
        val ch = clearRect.height()
        s.putTextRegion(clearRect.left, clearRect.top, cw.toUInt(), ch.toUInt(), ByteArray(cw * ch * 4))
    }

    /** The text [s] is editing drawn into its layer using cached RGBA rows + System.arraycopy. */
    fun drawInto(s: io.github.artcraftandroid.procraft.core.CanvasSession, canvasWidth: Int, canvasHeight: Int): Boolean {
        fonts()
        val id = s.editingText() ?: return false
        val info = s.layerText(id) ?: return false

        val b = bounds(info)
        val boxX = b.left.toInt()
        val boxY = b.top.toInt()
        val boxW = b.width().toInt().coerceAtLeast(1)
        val boxH = b.height().toInt().coerceAtLeast(1)

        val (rgba, bmpW, bmpH, dirtyRect, newRect) = synchronized(cacheLock) {
            val (buf, w, h) = ensureRasterizedLocked(info)
            val nr = android.graphics.Rect(boxX, boxY, boxX + boxW, boxY + boxH)
            val dr = if (lastDirtyRect != null) {
                android.graphics.Rect(lastDirtyRect).apply { union(nr) }
            } else {
                android.graphics.Rect(nr)
            }
            listOf(buf, w, h, dr, nr)
        }.let {
            @Suppress("UNCHECKED_CAST")
            DrawPacket(it[0] as ByteArray, it[1] as Int, it[2] as Int, it[3] as android.graphics.Rect, it[4] as android.graphics.Rect)
        }

        dirtyRect.intersect(0, 0, canvasWidth, canvasHeight)
        if (dirtyRect.isEmpty) {
            synchronized(cacheLock) { lastDirtyRect = newRect }
            return true
        }

        val copyW = dirtyRect.width()
        val copyH = dirtyRect.height()
        val fullRgba = ByteArray(copyW * copyH * 4)

        val interL = maxOf(dirtyRect.left, boxX)
        val interT = maxOf(dirtyRect.top, boxY)
        val interR = minOf(dirtyRect.right, boxX + bmpW)
        val interB = minOf(dirtyRect.bottom, boxY + bmpH)
        if (interR > interL && interB > interT) {
            val rowBytes = (interR - interL) * 4
            val srcColOff = (interL - boxX) * 4
            val dstColOff = (interL - dirtyRect.left) * 4
            val srcStride = bmpW * 4
            val dstStride = copyW * 4
            for (cy in interT until interB) {
                val srcOff = (cy - boxY) * srcStride + srcColOff
                val dstOff = (cy - dirtyRect.top) * dstStride + dstColOff
                System.arraycopy(rgba, srcOff, fullRgba, dstOff, rowBytes)
            }
        }

        val result = s.putTextRegion(dirtyRect.left, dirtyRect.top, copyW.toUInt(), copyH.toUInt(), fullRgba)
        synchronized(cacheLock) { lastDirtyRect = newRect }
        return result
    }

    private data class DrawPacket(
        val rgba: ByteArray,
        val bmpW: Int,
        val bmpH: Int,
        val dirtyRect: android.graphics.Rect,
        val newRect: android.graphics.Rect,
    )

    private fun applyFillAndStrokeEffect(
        glyphMaskBitmap: android.graphics.Bitmap,
        info: TextInfo,
        dpi: Float,
    ): android.graphics.Bitmap {
        val w = glyphMaskBitmap.width
        val h = glyphMaskBitmap.height
        val outBitmap = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val count = w * h
        if (count == 0) return outBitmap

        val pxPerPt = dpi.coerceAtLeast(72f) / 72f
        val fillWeightPx = info.fillWeightPt.coerceIn(-12f, 24f) * pxPerPt
        val strokeWidthPx = if (info.strokeEnabled) info.strokeWidthPt.coerceIn(0.5f, 64f) * pxPerPt else 0f

        val rawPixels = IntArray(count)
        glyphMaskBitmap.getPixels(rawPixels, 0, w, 0, 0, w, h)

        val alpha = FloatArray(count) { i -> ((rawPixels[i] ushr 24) and 0xFF) / 255f }

        if (!info.strokeEnabled && kotlin.math.abs(fillWeightPx) < 0.05f) {
            if (!info.fillEnabled) return outBitmap
            val aMult = info.opacity.coerceIn(0f, 1f)
            for (i in 0 until count) {
                val fa = alpha[i] * aMult
                if (fa > 1e-4f) {
                    val src = rawPixels[i]
                    val fr = ((src ushr 16) and 0xFF) / 255f
                    val fg = ((src ushr 8) and 0xFF) / 255f
                    val fb = (src and 0xFF) / 255f
                    val pa = (fa * 255f).roundToInt().coerceIn(0, 255)
                    val pr = (fr * fa * 255f).roundToInt().coerceIn(0, 255)
                    val pg = (fg * fa * 255f).roundToInt().coerceIn(0, 255)
                    val pb = (fb * fa * 255f).roundToInt().coerceIn(0, 255)
                    rawPixels[i] = (pa shl 24) or (pr shl 16) or (pg shl 8) or pb
                } else {
                    rawPixels[i] = 0
                }
            }
            outBitmap.setPixels(rawPixels, 0, w, 0, 0, w, h)
            return outBitmap
        }

        val distOutside = computeEuclideanDistance(alpha, w, h, inside = false)
        val distInside = if (fillWeightPx < -0.05f) {
            computeEuclideanDistance(alpha, w, h, inside = true)
        } else {
            null
        }

        val opacity = info.opacity.coerceIn(0f, 1f)
        val fr = info.r.coerceIn(0f, 1f)
        val fg = info.g.coerceIn(0f, 1f)
        val fb = info.b.coerceIn(0f, 1f)

        val sr = info.strokeR.coerceIn(0f, 1f)
        val sg = info.strokeG.coerceIn(0f, 1f)
        val sb = info.strokeB.coerceIn(0f, 1f)

        val fillEdgeOffset = fillWeightPx

        for (i in 0 until count) {
            val baseFillCov = when {
                fillWeightPx > 0.05f -> (fillWeightPx + 0.5f - distOutside[i]).coerceIn(0f, 1f)
                fillWeightPx < -0.05f -> {
                    val dIn = distInside!![i]
                    (dIn - (-fillWeightPx) + 0.5f).coerceIn(0f, 1f)
                }
                else -> alpha[i]
            }

            val fillA = if (info.fillEnabled) baseFillCov * opacity else 0f

            val strokeA = if (info.strokeEnabled && strokeWidthPx > 0f) {
                val outerBoundary = (fillEdgeOffset + strokeWidthPx + 0.5f - distOutside[i]).coerceIn(0f, 1f)
                val ringCov = (outerBoundary * (1f - baseFillCov)).coerceIn(0f, 1f)
                ringCov * opacity
            } else {
                0f
            }

            val outA = fillA + strokeA * (1f - fillA)
            if (outA > 1e-4f) {
                val outR = fr * fillA + sr * strokeA * (1f - fillA)
                val outG = fg * fillA + sg * strokeA * (1f - fillA)
                val outB = fb * fillA + sb * strokeA * (1f - fillA)

                val pa = (outA.coerceIn(0f, 1f) * 255f).roundToInt()
                val pr = (outR.coerceIn(0f, 1f) * 255f).roundToInt()
                val pg = (outG.coerceIn(0f, 1f) * 255f).roundToInt()
                val pb = (outB.coerceIn(0f, 1f) * 255f).roundToInt()
                rawPixels[i] = (pa shl 24) or (pr shl 16) or (pg shl 8) or pb
            } else {
                rawPixels[i] = 0
            }
        }

        outBitmap.setPixels(rawPixels, 0, w, 0, 0, w, h)
        return outBitmap
    }

    private fun computeEuclideanDistance(alpha: FloatArray, width: Int, height: Int, inside: Boolean): FloatArray {
        val inf = 1e6f
        val grid = FloatArray(width * height) { i ->
            val a = if (inside) 1f - alpha[i] else alpha[i]
            when {
                a >= 0.5f -> 0f
                a > 0.01f -> {
                    val sub = 0.5f - a
                    sub * sub
                }
                else -> inf
            }
        }

        val maxDim = maxOf(width, height)
        val f = FloatArray(maxDim)
        val d = FloatArray(maxDim)
        val v = IntArray(maxDim)
        val z = FloatArray(maxDim + 1)

        for (x in 0 until width) {
            for (y in 0 until height) f[y] = grid[y * width + x]
            edt1d(f, d, v, z, height)
            for (y in 0 until height) grid[y * width + x] = d[y]
        }

        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) f[x] = grid[row + x]
            edt1d(f, d, v, z, width)
            for (x in 0 until width) grid[row + x] = kotlin.math.sqrt(d[x].coerceAtLeast(0f))
        }

        return grid
    }

    private fun edt1d(f: FloatArray, d: FloatArray, v: IntArray, z: FloatArray, n: Int) {
        if (n == 0) return
        var k = 0
        v[0] = 0
        z[0] = Float.NEGATIVE_INFINITY
        z[1] = Float.POSITIVE_INFINITY

        for (q in 1 until n) {
            val fq = f[q]
            val q2 = (q * q).toFloat()
            var s = ((fq + q2) - (f[v[k]] + (v[k] * v[k]).toFloat())) / (2f * (q - v[k]).toFloat())
            while (k > 0 && s <= z[k]) {
                k--
                s = ((fq + q2) - (f[v[k]] + (v[k] * v[k]).toFloat())) / (2f * (q - v[k]).toFloat())
            }
            k++
            v[k] = q
            z[k] = s
            z[k + 1] = Float.POSITIVE_INFINITY
        }

        k = 0
        for (q in 0 until n) {
            while (z[k + 1] < q.toFloat()) k++
            val dx = q.toFloat() - v[k].toFloat()
            d[q] = (dx * dx + f[v[k]]).coerceAtLeast(0f)
        }
    }

    /**
     * Where the caret before [index] (a place in the text as Android counts it, in UTF-16 units)
     * stands on the canvas: x, its top and bottom; null for vertical text.
     */
    fun caret(info: TextInfo, index: Int): FloatArray? {
        fonts()
        if (info.vertical) return null
        val (layout, _, _) = buildStaticLayout(info)
        val safeIdx = index.coerceIn(0, layout.text.length)
        val line = layout.getLineForOffset(safeIdx)
        val x = info.x + layout.getPrimaryHorizontal(safeIdx)
        val topOffset = info.y - info.baseline * info.size
        val top = topOffset + layout.getLineTop(line).toFloat()
        val bottom = topOffset + layout.getLineBottom(line).toFloat()
        return floatArrayOf(x, top, bottom)
    }

    fun selectionRects(info: TextInfo, start: Int, end: Int): List<RectF> {
        fonts()
        if (info.vertical || start == end) return emptyList()
        val (layout, _, _) = buildStaticLayout(info)
        val len = layout.text.length
        val s = minOf(start, end).coerceIn(0, len)
        val e = maxOf(start, end).coerceIn(0, len)
        if (s == e) return emptyList()
        val topOffset = info.y - info.baseline * info.size
        val firstLine = layout.getLineForOffset(s)
        val lastLine = layout.getLineForOffset(e)
        val rects = mutableListOf<RectF>()
        for (line in firstLine..lastLine) {
            val lineStart = layout.getLineStart(line)
            val lineEnd = layout.getLineEnd(line)
            val segStart = maxOf(s, lineStart)
            val segEnd = minOf(e, lineEnd)
            if (segStart >= segEnd && firstLine != lastLine) continue
            val x1 = info.x + layout.getPrimaryHorizontal(segStart)
            val x2 = info.x + layout.getPrimaryHorizontal(segEnd)
            val left = minOf(x1, x2)
            val right = maxOf(x1, x2).coerceAtLeast(left + 2f)
            val top = topOffset + layout.getLineTop(line).toFloat()
            val bottom = topOffset + layout.getLineBottom(line).toFloat()
            rects.add(RectF(left, top, right, bottom))
        }
        return rects
    }

    const val INTER = "inter"
    /** An imported font's family: this, then the file's path. */
    const val FILE = "file:"
    private val INTER_FACES = listOf("fonts/Inter-Regular.ttf", "fonts/Inter-Medium.ttf", "fonts/Inter-SemiBold.ttf", "fonts/Inter-Bold.ttf")
}

/**
 * The style called [name] among [styles]; one they don't have (a text's from elsewhere, or a name
 * the app's own build changed) is the upright regular one. Never none: the style sheet drew every
 * family in a "Regular" looked up by name and stopped the app when the list had no such name (#491).
 */
internal fun styleNamed(styles: List<TextRenderer.Style>, name: String): TextRenderer.Style =
    styles.firstOrNull { it.name == name } ?: uprightStyle(styles, 400)

/** The upright style among [styles] nearest [weight] (any, if none is upright); one of that weight when there are none. */
internal fun uprightStyle(styles: List<TextRenderer.Style>, weight: Int): TextRenderer.Style =
    (styles.filter { !it.italic }.ifEmpty { styles }).minByOrNull { kotlin.math.abs(it.weight - weight) }
        ?: TextRenderer.Style("Regular", weight, false)
