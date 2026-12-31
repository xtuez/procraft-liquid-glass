package io.github.artcraftandroid.procraft.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OnnxValue
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.media.FaceDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.FloatBuffer
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class AiModelSpec(
    val fileName: String,
    val url: String,
    val sizeMbLabel: String,
    val minBytes: Long,
) {
    RMBG_20(
        fileName = "rmbg_1_4_quantized.onnx",
        url = "https://huggingface.co/briaai/RMBG-1.4/resolve/main/onnx/model_quantized.onnx?download=true",
        sizeMbLabel = "44MB",
        minBytes = 10_000_000L,
    ),
    ENHANCE_REALISTIC(
        fileName = "realesr_general_x4v3.onnx",
        url = "https://huggingface.co/julienkay/Real-ESRGAN-onnx/resolve/main/onnx/realesr-general-x4v3.onnx?download=true",
        sizeMbLabel = "2.3MB",
        minBytes = 1_000_000L,
    ),
    ENHANCE_ANIME(
        fileName = "realesrgan_x4plus_anime_6B.onnx",
        url = "https://huggingface.co/julienkay/Real-ESRGAN-onnx/resolve/main/onnx/RealESRGAN_x4plus_anime_6B.onnx?download=true",
        sizeMbLabel = "8.6MB",
        minBytes = 4_000_000L,
    ),
}

enum class EnhanceStyle { REALISTIC, ANIME }
enum class EnhanceMode { UPSCALE_2X, UPSCALE_4X, SHARPEN_DETAIL, SHARPEN_FACES }

data class BgRefineDot(
    val x: Float,
    val y: Float,
    /** true = Positive (Keep / Pastel Blue), false = Negative (Remove / Pastel Red). */
    val keep: Boolean,
)

object LocalAiEngine {
    private const val ASSET_DIR = "ai_models"
    private const val MAX_OUTPUT_PIXELS = 25_000_000L
    private const val MAX_OUTPUT_SIDE = 6144

    @Volatile
    private var bundledAssetsCache: Set<String>? = null
    private val onnxLock = Any()
    private var activeSessionKey: String? = null
    private var activeSession: OrtSession? = null

    private fun modelDir(context: Context): File = File(context.filesDir, ASSET_DIR).apply { mkdirs() }
    fun modelFile(context: Context, spec: AiModelSpec): File = File(modelDir(context), spec.fileName)

    private fun hasBundledAsset(context: Context, spec: AiModelSpec): Boolean {
        val cached = bundledAssetsCache ?: runCatching {
            context.assets.list(ASSET_DIR)?.toSet().orEmpty()
        }.getOrDefault(emptySet()).also { bundledAssetsCache = it }
        return spec.fileName in cached
    }

    fun isDownloaded(context: Context, spec: AiModelSpec): Boolean {
        val f = modelFile(context, spec)
        return (f.isFile && f.length() >= spec.minBytes) || hasBundledAsset(context, spec)
    }

    private fun getOrCreateSessionLocked(modelFile: File, useXnnpack: Boolean): OrtSession {
        val key = "${modelFile.absolutePath}|xnn=$useXnnpack"
        val cur = activeSession
        if (activeSessionKey == key && cur != null) return cur

        // Close previous model session before loading a new one so native memory stays lean
        activeSession?.let { runCatching { it.close() } }
        activeSession = null
        activeSessionKey = null

        val env = OrtEnvironment.getEnvironment()
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(4, 6)
        val created = OrtSession.SessionOptions().use { opts ->
            opts.setIntraOpNumThreads(threads)
            opts.setInterOpNumThreads(1)
            opts.setCPUArenaAllocator(false)
            if (useXnnpack) {
                opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                runCatching {
                    opts.addXnnpack(mapOf("intra_op_num_threads" to threads.toString()))
                }
            } else {
                // Quantized RMBG-1.4 uses MLAS ARM64 NEON directly (avoids XNNPACK createSession SIGABRT)
                opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
            }
            env.createSession(modelFile.absolutePath, opts)
        }
        activeSessionKey = key
        activeSession = created
        return created
    }

    private fun readTensorFloats(value: OnnxValue, count: Int): FloatArray {
        if (value is OnnxTensor) {
            val fb = value.floatBuffer
            if (fb != null) {
                val out = FloatArray(count)
                val dup = fb.duplicate()
                dup.rewind()
                val n = min(dup.remaining(), count)
                dup.get(out, 0, n)
                return out
            }
        }
        return extractFloat2D(value.value, count)
    }

    suspend fun ensureModel(
        context: Context,
        spec: AiModelSpec,
        onProgress: (Float, String) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val dst = modelFile(context, spec)
        if (dst.isFile && dst.length() >= spec.minBytes) return@withContext dst
        val part = File(dst.parentFile, "${spec.fileName}.part")
        part.delete()

        if (hasBundledAsset(context, spec)) {
            onProgress(0.15f, "Preparing bundled AI model...")
            try {
                val buf = ByteArray(128 * 1024)
                context.assets.open("$ASSET_DIR/${spec.fileName}").use { inp ->
                    FileOutputStream(part).use { out ->
                        while (true) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                    }
                }
                if (part.length() >= spec.minBytes) {
                    if (!part.renameTo(dst)) {
                        part.copyTo(dst, overwrite = true)
                        part.delete()
                    }
                    onProgress(1f, "Model ready")
                    return@withContext dst
                }
                part.delete()
            } catch (_: Throwable) {
                part.delete()
            }
        }

        onProgress(0f, "Downloading model (${spec.sizeMbLabel})...")
        var conn: HttpURLConnection? = null
        try {
            var currentUrl = spec.url
            var redirects = 0
            while (true) {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 20_000
                    readTimeout = 60_000
                    setRequestProperty("User-Agent", "ProCraft-Android/1.0")
                }
                val code = conn.responseCode
                if (code in 300..399 && redirects < 6) {
                    val loc = conn.getHeaderField("Location") ?: break
                    conn.disconnect()
                    currentUrl = loc
                    redirects++
                } else {
                    break
                }
            }
            val c = conn ?: error("Connection failed")
            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
            val total = c.contentLengthLong
            var read = 0L
            val buf = ByteArray(64 * 1024)
            c.inputStream.use { inp ->
                FileOutputStream(part).use { out ->
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        read += n
                        val frac = if (total > 0) (read.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0.5f
                        val mb = read / (1024f * 1024f)
                        onProgress(frac, String.format("Downloading %.1f MB...", mb))
                    }
                }
            }
            if (part.length() < spec.minBytes) error("Incomplete model file")
            if (!part.renameTo(dst)) {
                part.copyTo(dst, overwrite = true)
                part.delete()
            }
            dst
        } catch (t: Throwable) {
            part.delete()
            throw t
        } finally {
            conn?.disconnect()
        }
    }

    /** Computes base foreground alpha mask (0f..1f) once for realtime preview & full-res cutout. */
    suspend fun computeBaseMask(
        context: Context,
        src: Bitmap,
        useAi20: Boolean,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): FloatArray = withContext(Dispatchers.Default) {
        if (useAi20) {
            val model = ensureModel(context, AiModelSpec.RMBG_20) { p, msg ->
                onProgress(p * 0.45f, msg)
            }
            onProgress(0.55f, "Detecting subject (AI 2.0)...")
            runRmbgOnnx(model, src)
        } else {
            onProgress(0.35f, "Detecting subject (Standard)...")
            runStandardBgMask(src)
        }
    }

    /** Bilinearly resizes a mask array between preview and full-resolution dimensions. */
    fun resizeMask(srcMask: FloatArray, sw: Int, sh: Int, dw: Int, dh: Int): FloatArray {
        if (sw == dw && sh == dh) return srcMask.copyOf()
        val dst = FloatArray(dw * dh)
        for (y in 0 until dh) {
            val fy = (y + 0.5f) * sh / dh - 0.5f
            val y0 = fy.toInt().coerceIn(0, sh - 1)
            val y1 = (y0 + 1).coerceIn(0, sh - 1)
            val wy = (fy - y0).coerceIn(0f, 1f)
            val row0 = y0 * sw
            val row1 = y1 * sw
            val dstRow = y * dw
            for (x in 0 until dw) {
                val fx = (x + 0.5f) * sw / dw - 0.5f
                val x0 = fx.toInt().coerceIn(0, sw - 1)
                val x1 = (x0 + 1).coerceIn(0, sw - 1)
                val wx = (fx - x0).coerceIn(0f, 1f)
                val v00 = srcMask[row0 + x0]
                val v10 = srcMask[row0 + x1]
                val v01 = srcMask[row1 + x0]
                val v11 = srcMask[row1 + x1]
                val top = v00 + (v10 - v00) * wx
                val bot = v01 + (v11 - v01) * wx
                dst[dstRow + x] = top + (bot - top) * wy
            }
        }
        return dst
    }

    /**
     * Realtime positive (+ Keep) & negative (- Remove) color-aware mask refinement.
     * Runs in < 10 ms on preview bitmaps so tapping shows erased areas dimmed gray instantly.
     */
    fun applyRefineDots(
        baseMask: FloatArray,
        srcPixels: IntArray,
        w: Int,
        h: Int,
        dots: List<BgRefineDot>,
    ): FloatArray {
        val out = baseMask.copyOf()
        if (dots.isEmpty()) return out

        val n = w * h
        val visited = IntArray(n)
        val queue = IntArray(n)
        val touched = BooleanArray(n)
        var stamp = 0
        val seedRad = max(4, min(w, h) / 72)
        val maxDist = max(w, h) * 0.44f
        val maxDistSq = maxDist * maxDist

        for (dot in dots) {
            stamp++
            val cx = (dot.x * w).roundToInt().coerceIn(0, w - 1)
            val cy = (dot.y * h).roundToInt().coerceIn(0, h - 1)

            // Sample mean RGB around tap point
            var sr = 0f; var sg = 0f; var sb = 0f; var cnt = 0
            for (dy in -2..2) {
                val yy = (cy + dy).coerceIn(0, h - 1)
                for (dx in -2..2) {
                    val xx = (cx + dx).coerceIn(0, w - 1)
                    val c = srcPixels[yy * w + xx]
                    if (((c ushr 24) and 0xFF) > 16) {
                        sr += (c ushr 16) and 0xFF
                        sg += (c ushr 8) and 0xFF
                        sb += c and 0xFF
                        cnt++
                    }
                }
            }
            if (cnt > 0) { sr /= cnt; sg /= cnt; sb /= cnt }

            var head = 0
            var tail = 0
            val targetVal = if (dot.keep) 1f else 0f

            // Seed small disc right under tap
            for (dy in -seedRad..seedRad) {
                val yy = (cy + dy).coerceIn(0, h - 1)
                for (dx in -seedRad..seedRad) {
                    if (dx * dx + dy * dy > seedRad * seedRad) continue
                    val xx = (cx + dx).coerceIn(0, w - 1)
                    val idx = yy * w + xx
                    if (visited[idx] != stamp) {
                        visited[idx] = stamp
                        out[idx] = targetVal
                        touched[idx] = true
                        queue[tail++] = idx
                    }
                }
            }

            // Color-similarity & edge-aware flood fill
            val globalColorTolSq = 56f * 56f
            val stepColorTolSq = 28f * 28f
            while (head < tail) {
                val cur = queue[head++]
                val px = cur % w
                val py = cur / w
                val cc = srcPixels[cur]
                val cr = (cc ushr 16) and 0xFF
                val cg = (cc ushr 8) and 0xFF
                val cb = cc and 0xFF

                val nbs = intArrayOf(
                    if (px > 0) cur - 1 else -1,
                    if (px + 1 < w) cur + 1 else -1,
                    if (py > 0) cur - w else -1,
                    if (py + 1 < h) cur + w else -1,
                )
                for (nb in nbs) {
                    if (nb < 0 || visited[nb] == stamp) continue
                    val nx = nb % w
                    val ny = nb / w
                    val ddx = (nx - cx).toFloat()
                    val ddy = (ny - cy).toFloat()
                    if (ddx * ddx + ddy * ddy > maxDistSq) continue

                    val nc = srcPixels[nb]
                    val na = (nc ushr 24) and 0xFF
                    if (na < 16) continue
                    val nr = (nc ushr 16) and 0xFF
                    val ng = (nc ushr 8) and 0xFF
                    val nbb = nc and 0xFF

                    val dr0 = nr - sr; val dg0 = ng - sg; val db0 = nbb - sb
                    if (dr0 * dr0 + dg0 * dg0 + db0 * db0 > globalColorTolSq) continue

                    val dr1 = (nr - cr).toFloat(); val dg1 = (ng - cg).toFloat(); val db1 = (nbb - cb).toFloat()
                    if (dr1 * dr1 + dg1 * dg1 + db1 * db1 > stepColorTolSq) continue

                    visited[nb] = stamp
                    out[nb] = targetVal
                    touched[nb] = true
                    queue[tail++] = nb
                }
            }
        }

        // Subtle 3x3 edge feather around modified boundaries
        val smoothed = out.copyOf()
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val i = row + x
                if (!touched[i] && !touched[i - 1] && !touched[i + 1] && !touched[i - w] && !touched[i + w]) continue
                smoothed[i] = (
                    out[i - w - 1] + out[i - w] * 2f + out[i - w + 1] +
                        out[i - 1] * 2f + out[i] * 4f + out[i + 1] * 2f +
                        out[i + w - 1] + out[i + w] * 2f + out[i + w + 1]
                    ) * (1f / 16f)
            }
        }
        return smoothed
    }

    /**
     * Renders realtime preview where kept subject stays full color and removed areas turn clear dimmed gray.
     */
    fun renderGrayMaskPreview(srcPixels: IntArray, mask: FloatArray, w: Int, h: Int): Bitmap {
        val outPx = IntArray(w * h)
        for (i in outPx.indices) {
            val c = srcPixels[i]
            val a = (c ushr 24) and 0xFF
            if (a < 8) {
                outPx[i] = 0
                continue
            }
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            val m = mask[i].coerceIn(0f, 1f)
            if (m >= 0.96f) {
                outPx[i] = c
            } else {
                // Desaturated neutral gray veil on erased regions so selection reads unmistakably
                val lum = (0.299f * r + 0.587f * g + 0.114f * b)
                val gray = (lum * 0.44f + 98f).roundToInt().coerceIn(0, 255)
                val inv = 1f - m
                val nr = (r * m + gray * inv).roundToInt().coerceIn(0, 255)
                val ng = (g * m + gray * inv).roundToInt().coerceIn(0, 255)
                val nb = (b * m + gray * inv).roundToInt().coerceIn(0, 255)
                outPx[i] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(outPx, 0, w, 0, 0, w, h)
        }
    }

    /** Applies a computed + refined mask onto full-resolution source bitmap to produce final cutout. */
    fun buildCutoutBitmap(src: Bitmap, finalMask: FloatArray): Bitmap {
        val w = src.width.coerceAtLeast(1)
        val h = src.height.coerceAtLeast(1)
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        for (i in px.indices) {
            val origA = (px[i] ushr 24) and 0xFF
            val m = finalMask[i].coerceIn(0f, 1f)
            val na = (origA * m).roundToInt().coerceIn(0, 255)
            px[i] = (na shl 24) or (px[i] and 0x00FFFFFF)
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(px, 0, w, 0, 0, w, h)
        }
    }

    private fun runRmbgOnnx(modelFile: File, src: Bitmap): FloatArray {
        val size = 1024
        val scaled = Bitmap.createScaledBitmap(src, size, size, true)
        val pixels = IntArray(size * size)
        scaled.getPixels(pixels, 0, size, 0, 0, size, size)
        if (scaled !== src) scaled.recycle()

        val plane = size * size
        val input = FloatArray(3 * plane)
        val inv255 = 1f / 255f
        for (i in 0 until plane) {
            val c = pixels[i]
            val a = ((c ushr 24) and 0xFF) * inv255
            val invA = 1f - a
            input[i] = (((c ushr 16) and 0xFF) * inv255) * a + invA - 0.5f
            input[plane + i] = (((c ushr 8) and 0xFF) * inv255) * a + invA - 0.5f
            input[2 * plane + i] = ((c and 0xFF) * inv255) * a + invA - 0.5f
        }

        val env = OrtEnvironment.getEnvironment()
        val maskSmall = synchronized(onnxLock) {
            val session = getOrCreateSessionLocked(modelFile, useXnnpack = false)
            val inName = session.inputNames.first()
            OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, 3, size.toLong(), size.toLong())).use { tensor ->
                session.run(mapOf(inName to tensor)).use { results ->
                    readTensorFloats(results[0], size * size)
                }
            }
        }

        var mn = Float.POSITIVE_INFINITY
        var mx = Float.NEGATIVE_INFINITY
        for (v in maskSmall) {
            if (v < mn) mn = v
            if (v > mx) mx = v
        }
        val span = (mx - mn).coerceAtLeast(1e-6f)
        val invSpan = 1f / span
        for (i in maskSmall.indices) {
            maskSmall[i] = ((maskSmall[i] - mn) * invSpan).coerceIn(0f, 1f)
        }
        return resizeMask(maskSmall, size, size, src.width, src.height)
    }

    /** Fast border-seeded color-distance matting untuk mode Standard. */
    private fun runStandardBgMask(src: Bitmap): FloatArray {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        var br = 0f; var bg = 0f; var bb = 0f; var cnt = 0
        for (x in 0 until w step max(1, w / 32)) {
            for (y in intArrayOf(0, h - 1)) {
                val c = px[y * w + x]
                if (((c ushr 24) and 0xFF) > 128) {
                    br += (c ushr 16) and 0xFF; bg += (c ushr 8) and 0xFF; bb += c and 0xFF; cnt++
                }
            }
        }
        for (y in 0 until h step max(1, h / 32)) {
            for (x in intArrayOf(0, w - 1)) {
                val c = px[y * w + x]
                if (((c ushr 24) and 0xFF) > 128) {
                    br += (c ushr 16) and 0xFF; bg += (c ushr 8) and 0xFF; bb += c and 0xFF; cnt++
                }
            }
        }
        if (cnt > 0) { br /= cnt; bg /= cnt; bb /= cnt } else { br = 255f; bg = 255f; bb = 255f }

        val bgVisited = BooleanArray(w * h)
        val q = IntArray(w * h)
        var head = 0; var tail = 0
        fun isBg(idx: Int): Boolean {
            val c = px[idx]
            val a = (c ushr 24) and 0xFF
            if (a < 24) return true
            val dr = ((c ushr 16) and 0xFF) - br
            val dg = ((c ushr 8) and 0xFF) - bg
            val db = (c and 0xFF) - bb
            return dr * dr + dg * dg + db * db < 52f * 52f
        }
        fun push(x: Int, y: Int) {
            val idx = y * w + x
            if (!bgVisited[idx] && isBg(idx)) {
                bgVisited[idx] = true
                q[tail++] = idx
            }
        }
        for (x in 0 until w) { push(x, 0); push(x, h - 1) }
        for (y in 0 until h) { push(0, y); push(w - 1, y) }
        while (head < tail) {
            val cur = q[head++]
            val cx = cur % w; val cy = cur / w
            if (cx > 0) push(cx - 1, cy)
            if (cx + 1 < w) push(cx + 1, cy)
            if (cy > 0) push(cx, cy - 1)
            if (cy + 1 < h) push(cx, cy + 1)
        }
        return FloatArray(w * h) { idx -> if (bgVisited[idx]) 0f else 1f }
    }

    fun computeSafeOutputSize(
        w: Int,
        h: Int,
        scale: Int,
        maxSideLimit: Int = MAX_OUTPUT_SIDE,
        maxPixelsLimit: Long = MAX_OUTPUT_PIXELS,
    ): Pair<Int, Int> {
        var tw = (w * scale).coerceAtLeast(16)
        var th = (h * scale).coerceAtLeast(16)
        val maxSide = max(tw, th)
        if (maxSide > maxSideLimit) {
            val f = maxSideLimit.toDouble() / maxSide.toDouble()
            tw = (tw * f).roundToInt().coerceAtLeast(16)
            th = (th * f).roundToInt().coerceAtLeast(16)
        }
        val pixels = tw.toLong() * th.toLong()
        if (pixels > maxPixelsLimit) {
            val f = sqrt(maxPixelsLimit.toDouble() / pixels.toDouble())
            tw = (tw * f).roundToInt().coerceAtLeast(16)
            th = (th * f).roundToInt().coerceAtLeast(16)
        }
        return tw to th
    }

    private fun hasAnyTransparency(bmp: Bitmap): Boolean {
        if (!bmp.hasAlpha()) return false
        val w = bmp.width
        val h = bmp.height
        val row = IntArray(w)
        val stepY = max(1, h / 64)
        val stepX = max(1, w / 64)
        var y = 0
        while (y < h) {
            bmp.getPixels(row, 0, w, 0, y, w, 1)
            var x = 0
            while (x < w) {
                if (((row[x] ushr 24) and 0xFF) < 250) return true
                x += stepX
            }
            y += stepY
        }
        return false
    }

    /** High-speed Local AI Enhance (XNNPACK + 256px tiles + cached OrtSession + direct FloatBuffer). */
    suspend fun enhanceImage(
        context: Context,
        src: Bitmap,
        style: EnhanceStyle,
        mode: EnhanceMode,
        keepFilmGrain: Boolean,
        maxSideLimit: Int = MAX_OUTPUT_SIDE,
        maxPixelsLimit: Long = MAX_OUTPUT_PIXELS,
        onProgress: (Float, String) -> Unit,
    ): Bitmap = withContext(Dispatchers.Default) {
        val spec = if (style == EnhanceStyle.ANIME) AiModelSpec.ENHANCE_ANIME else AiModelSpec.ENHANCE_REALISTIC
        val model = ensureModel(context, spec) { p, msg ->
            onProgress(p * 0.15f, msg)
        }

        val result = when (mode) {
            EnhanceMode.UPSCALE_4X, EnhanceMode.UPSCALE_2X -> {
                val factor = if (mode == EnhanceMode.UPSCALE_4X) 4 else 2
                val (dstW, dstH) = computeSafeOutputSize(src.width, src.height, factor, maxSideLimit, maxPixelsLimit)
                val workW = min(src.width, ((dstW + 3) / 4).coerceAtLeast(32))
                val workH = min(src.height, ((dstH + 3) / 4).coerceAtLeast(32))
                val work = if (workW != src.width || workH != src.height) {
                    Bitmap.createScaledBitmap(src, workW, workH, true)
                } else {
                    src
                }
                val up4 = runEsrganTiled(model, work, targetScale = 4) { p, msg ->
                    onProgress(0.15f + p * 0.72f, msg)
                }
                if (work !== src) work.recycle()
                if (up4.width != dstW || up4.height != dstH) {
                    onProgress(0.89f, "Resampling ${dstW}×${dstH}...")
                    val out = Bitmap.createScaledBitmap(up4, dstW, dstH, true)
                    if (out !== up4) up4.recycle()
                    out
                } else {
                    up4
                }
            }
            EnhanceMode.SHARPEN_DETAIL -> {
                val maxSide = 1024
                val work = if (max(src.width, src.height) > maxSide) {
                    val s = maxSide.toFloat() / max(src.width, src.height)
                    Bitmap.createScaledBitmap(src, (src.width * s).roundToInt().coerceAtLeast(16), (src.height * s).roundToInt().coerceAtLeast(16), true)
                } else {
                    src
                }
                val up4 = runEsrganTiled(model, work, targetScale = 4) { p, msg ->
                    onProgress(0.15f + p * 0.72f, msg)
                }
                if (work !== src) work.recycle()
                onProgress(0.89f, "Refining detail...")
                val out = Bitmap.createScaledBitmap(up4, src.width, src.height, true)
                if (out !== up4) up4.recycle()
                out
            }
            EnhanceMode.SHARPEN_FACES -> {
                enhanceFacesOnly(model, src) { p, msg -> onProgress(0.15f + p * 0.74f, msg) }
            }
        }

        if (keepFilmGrain) {
            onProgress(0.91f, "Preserving film grain...")
            applyFilmGrainFromSource(src, result)
        }
        onProgress(0.94f, "Finishing...")
        result
    }

    private fun enhanceFacesOnly(
        modelFile: File,
        src: Bitmap,
        onProgress: (Float, String) -> Unit,
    ): Bitmap {
        onProgress(0.05f, "Detecting faces...")
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        val evenW = (src.width and 1.inv()).coerceAtLeast(2)
        val rgb565 = Bitmap.createBitmap(evenW, src.height, Bitmap.Config.RGB_565)
        Canvas(rgb565).drawBitmap(src, 0f, 0f, null)
        val faces = arrayOfNulls<FaceDetector.Face>(8)
        val found = FaceDetector(evenW, src.height, faces.size).findFaces(rgb565, faces)
        rgb565.recycle()
        if (found <= 0) {
            val up = runEsrganTiled(modelFile, src, 4, onProgress)
            val res = Bitmap.createScaledBitmap(up, src.width, src.height, true)
            if (res !== up) up.recycle()
            out.recycle()
            return res
        }
        val canvas = Canvas(out)
        val mid = android.graphics.PointF()
        for (i in 0 until found) {
            val f = faces[i] ?: continue
            f.getMidPoint(mid)
            val rad = (f.eyesDistance() * 1.9f).roundToInt().coerceAtLeast(32)
            val x0 = (mid.x.roundToInt() - rad).coerceIn(0, src.width - 1)
            val y0 = (mid.y.roundToInt() - rad).coerceIn(0, src.height - 1)
            val x1 = (mid.x.roundToInt() + rad).coerceIn(x0 + 8, src.width)
            val y1 = (mid.y.roundToInt() + rad).coerceIn(y0 + 8, src.height)
            val cw = x1 - x0; val ch = y1 - y0
            val crop = Bitmap.createBitmap(src, x0, y0, cw, ch)
            val up = runEsrganTiled(modelFile, crop, 4) { p, _ ->
                onProgress((i + p) / found.toFloat(), "Enhancing face ${i + 1}/$found...")
            }
            crop.recycle()
            val sharp = Bitmap.createScaledBitmap(up, cw, ch, true)
            up.recycle()
            val spx = IntArray(cw * ch)
            sharp.getPixels(spx, 0, cw, 0, 0, cw, ch)
            val cx = cw / 2f; val cy = ch / 2f; val mr = min(cx, cy).coerceAtLeast(1f)
            for (py in 0 until ch) {
                for (px in 0 until cw) {
                    val d = sqrt(((px - cx) * (px - cx) + (py - cy) * (py - cy))) / mr
                    val wgt = (1f - ((d - 0.65f) / 0.35f).coerceIn(0f, 1f))
                    val idx = py * cw + px
                    val a = (((spx[idx] ushr 24) and 0xFF) * wgt).roundToInt().coerceIn(0, 255)
                    spx[idx] = (a shl 24) or (spx[idx] and 0x00FFFFFF)
                }
            }
            sharp.setPixels(spx, 0, cw, 0, 0, cw, ch)
            canvas.drawBitmap(sharp, x0.toFloat(), y0.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG))
            sharp.recycle()
        }
        return out
    }

    private fun runEsrganTiled(
        modelFile: File,
        src: Bitmap,
        targetScale: Int,
        onProgress: (Float, String) -> Unit,
    ): Bitmap {
        val w = src.width
        val h = src.height
        val outW = w * targetScale
        val outH = h * targetScale
        // 256px tiles cut tile count by >3.5x vs 128px and maximize XNNPACK SIMD throughput
        val tile = if (max(w, h) <= 320) max(w, h) else 256
        val pad = 12

        val env = OrtEnvironment.getEnvironment()
        val outBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val cols = (w + tile - 1) / tile
        val rows = (h + tile - 1) / tile
        val totalTiles = (cols * rows).coerceAtLeast(1)
        var doneTiles = 0
        val inv255 = 1f / 255f

        for (ty in 0 until rows) {
            for (tx in 0 until cols) {
                val x0 = tx * tile
                val y0 = ty * tile
                val x1 = min(w, x0 + tile)
                val y1 = min(h, y0 + tile)

                val px0 = max(0, x0 - pad)
                val py0 = max(0, y0 - pad)
                val px1 = min(w, x1 + pad)
                val py1 = min(h, y1 + pad)
                val tw = px1 - px0
                val th = py1 - py0

                val patch = IntArray(tw * th)
                src.getPixels(patch, 0, tw, px0, py0, tw, th)
                val plane = tw * th
                val input = FloatArray(3 * plane)
                for (i in 0 until plane) {
                    val c = patch[i]
                    input[i] = ((c ushr 16) and 0xFF) * inv255
                    input[plane + i] = ((c ushr 8) and 0xFF) * inv255
                    input[2 * plane + i] = (c and 0xFF) * inv255
                }

                val otw = tw * targetScale
                val oth = th * targetScale
                val oPlane = otw * oth
                val outFloats = synchronized(onnxLock) {
                    val session = getOrCreateSessionLocked(modelFile, useXnnpack = true)
                    val inName = session.inputNames.first()
                    OnnxTensor.createTensor(
                        env,
                        FloatBuffer.wrap(input),
                        longArrayOf(1, 3, th.toLong(), tw.toLong()),
                    ).use { tensor ->
                        session.run(mapOf(inName to tensor)).use { res ->
                            readTensorFloats(res[0], 3 * oPlane)
                        }
                    }
                }

                val cropX = (x0 - px0) * targetScale
                val cropY = (y0 - py0) * targetScale
                val cw = (x1 - x0) * targetScale
                val ch = (y1 - y0) * targetScale
                val tilePx = IntArray(cw * ch)
                val oPlane2 = 2 * oPlane
                for (cy in 0 until ch) {
                    val syOff = (cropY + cy) * otw + cropX
                    val dstRow = cy * cw
                    for (cx in 0 until cw) {
                        val si = syOff + cx
                        val r = (outFloats[si].coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                        val g = (outFloats[oPlane + si].coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                        val b = (outFloats[oPlane2 + si].coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                        tilePx[dstRow + cx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
                outBmp.setPixels(tilePx, 0, cw, x0 * targetScale, y0 * targetScale, cw, ch)

                doneTiles++
                onProgress(doneTiles.toFloat() / totalTiles.toFloat(), "Enhancing tile $doneTiles/$totalTiles...")
            }
        }

        if (hasAnyTransparency(src)) {
            val alphaScaled = Bitmap.createScaledBitmap(src, outW, outH, true)
            val rowOut = IntArray(outW)
            val rowAlp = IntArray(outW)
            for (y in 0 until outH) {
                outBmp.getPixels(rowOut, 0, outW, 0, y, outW, 1)
                alphaScaled.getPixels(rowAlp, 0, outW, 0, y, outW, 1)
                for (x in 0 until outW) {
                    rowOut[x] = (rowAlp[x] and 0xFF000000.toInt()) or (rowOut[x] and 0x00FFFFFF)
                }
                outBmp.setPixels(rowOut, 0, outW, 0, y, outW, 1)
            }
            alphaScaled.recycle()
        }
        return outBmp
    }

    private fun applyFilmGrainFromSource(src: Bitmap, target: Bitmap) {
        val w = target.width
        val h = target.height
        val row = IntArray(w)
        var seed = (src.width * 73856093) xor (src.height * 19349663)
        for (y in 0 until h) {
            target.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val c = row[x]
                val a = (c ushr 24) and 0xFF
                if (a < 8) continue
                seed = seed * 1664525 + 1013904223
                val n = (((seed ushr 24) and 0xFF) - 128) / 128f * 7f
                val r = (((c ushr 16) and 0xFF) + n).roundToInt().coerceIn(0, 255)
                val g = (((c ushr 8) and 0xFF) + n).roundToInt().coerceIn(0, 255)
                val b = ((c and 0xFF) + n).roundToInt().coerceIn(0, 255)
                row[x] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
            target.setPixels(row, 0, w, 0, y, w, 1)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun extractFloat2D(value: Any, count: Int): FloatArray {
        val out = FloatArray(count)
        var idx = 0
        when (value) {
            is Array<*> -> {
                fun walk(a: Any?) {
                    when (a) {
                        is FloatArray -> {
                            val n = min(a.size, count - idx)
                            System.arraycopy(a, 0, out, idx, n)
                            idx += n
                        }
                        is Array<*> -> for (el in a) if (idx < count) walk(el)
                    }
                }
                walk(value)
            }
            is FloatArray -> System.arraycopy(value, 0, out, 0, min(value.size, count))
        }
        return out
    }
}
