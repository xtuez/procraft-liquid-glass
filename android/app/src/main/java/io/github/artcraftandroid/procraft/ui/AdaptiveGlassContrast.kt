package io.github.artcraftandroid.procraft.ui

import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.Screen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.pow

enum class GlassZone {
    TOP_LEFT,
    TOP_RIGHT,
    SIDE_TOP,
    SIDE_MID,
    SIDE_BOTTOM,
    SIDE_UNDO,
    SIDE_REDO,
    SLIDER_PANEL,
    NOTICE,
    SHOW_BARS_BTN,
}

@Stable
data class GlassInk(
    val isLightBg: Boolean,
    val glyph: Color,
    val glyphDisabled: Color,
    val text: Color,
    val colorRing: Color,
)

val LocalAdaptiveGlass = compositionLocalOf<AdaptiveGlassController?> { null }
val LocalGlassInk = compositionLocalOf<GlassInk?> { null }

private const val SAMPLE_W = 80
private const val SAMPLE_H = 50
private const val LIGHT_ENTER_LUM = 0.34f
private const val LIGHT_EXIT_LUM = 0.22f
private const val CONTRAST_ANIM_MS = 160

private val DarkInk = Color(0xE6141414)
private val DarkInkDisabled = Color(0x4D141414)
private val DarkRing = Color(0xFF4A4A4A)
private val LightInk = Color(0xFFFFFFFF)
private val LightInkDisabled = Color(0x4DFFFFFF)
private val LightRing = Color(0xFFFFFFFF)

private val SRGB_LIN_LUT = FloatArray(256) { i ->
    val c = i / 255f
    if (c <= 0.04045f) c / 12.92f else ((c + 0.055) / 1.055).pow(2.4).toFloat()
}

@Stable
class AdaptiveGlassController(defaultLightBg: Boolean) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val bgThread = HandlerThread("procraft-contrast", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
    private val bgHandler = Handler(bgThread.looper)

    private val zones = ConcurrentHashMap<GlassZone, Rect>()
    private val lightBgMap = mutableStateMapOf<GlassZone, Boolean>()
    // Touched exclusively on bgHandler
    private val currentLightBg = HashMap<GlassZone, Boolean>()
    private val pixelBuf = IntArray(SAMPLE_W * SAMPLE_H)

    private val bmpLock = Any()
    private var sampleBmp: Bitmap? = null
    private var surfaceRef: WeakReference<SurfaceView> = WeakReference(null)
    private val inFlight = AtomicBoolean(false)
    private val trailingPending = AtomicBoolean(false)
    @Volatile private var released = false
    @Volatile private var lastSampleMs = 0L
    @Volatile var defaultLightBg: Boolean = defaultLightBg

    fun attachSurface(view: SurfaceView) {
        surfaceRef = WeakReference(view)
        requestSample(minIntervalMs = 0L)
    }

    fun updateZone(zone: GlassZone, rect: Rect) {
        if (rect.width < 2f || rect.height < 2f) return
        val prev = zones.put(zone, rect)
        if (prev == null) {
            requestSample(minIntervalMs = 0L)
        }
    }

    fun isLightBg(zone: GlassZone): Boolean = lightBgMap[zone] ?: defaultLightBg

    fun requestSample(minIntervalMs: Long = 80L) {
        // Adaptive contrast disabled: follow theme directly (always white in dark mode)
        if (minIntervalMs != Long.MIN_VALUE) return
        val now = SystemClock.uptimeMillis()
        val elapsed = now - lastSampleMs
        if (elapsed < minIntervalMs) {
            if (trailingPending.compareAndSet(false, true)) {
                val wait = (minIntervalMs - elapsed).coerceAtLeast(16L)
                mainHandler.postDelayed(
                    {
                        trailingPending.set(false)
                        requestSample(minIntervalMs = 0L)
                    },
                    wait,
                )
            }
            return
        }
        val sv = surfaceRef.get() ?: return
        if (!sv.isAttachedToWindow || sv.width <= 0 || sv.height <= 0 || !sv.holder.surface.isValid) return
        if (zones.isEmpty()) return
        if (!inFlight.compareAndSet(false, true)) return
        lastSampleMs = now

        val loc = IntArray(2)
        sv.getLocationInWindow(loc)
        val svLeft = loc[0].toFloat()
        val svTop = loc[1].toFloat()
        val svW = sv.width.toFloat()
        val svH = sv.height.toFloat()
        val zoneSnapshot = HashMap(zones)

        val bmp: Bitmap
        synchronized(bmpLock) {
            if (released) {
                inFlight.set(false)
                return
            }
            val cur = sampleBmp
            bmp = if (cur != null && !cur.isRecycled) {
                cur
            } else {
                Bitmap.createBitmap(SAMPLE_W, SAMPLE_H, Bitmap.Config.ARGB_8888).also { sampleBmp = it }
            }
        }

        val started = runCatching {
            PixelCopy.request(
                sv,
                bmp,
                { result ->
                    try {
                        if (result == PixelCopy.SUCCESS) {
                            val updates = HashMap<GlassZone, Boolean>()
                            synchronized(bmpLock) {
                                if (!released && !bmp.isRecycled) {
                                    bmp.getPixels(pixelBuf, 0, SAMPLE_W, 0, 0, SAMPLE_W, SAMPLE_H)
                                    for ((zone, rect) in zoneSnapshot) {
                                        val lum = meanLuminance(rect, svLeft, svTop, svW, svH) ?: continue
                                        val had = currentLightBg.containsKey(zone)
                                        val prev = currentLightBg[zone] ?: defaultLightBg
                                        val next = when {
                                            !prev && lum >= LIGHT_ENTER_LUM -> true
                                            prev && lum <= LIGHT_EXIT_LUM -> false
                                            else -> prev
                                        }
                                        if (!had || next != prev) {
                                            currentLightBg[zone] = next
                                            updates[zone] = next
                                        }
                                    }
                                }
                            }
                            if (updates.isNotEmpty()) {
                                mainHandler.post {
                                    if (!released) {
                                        for ((zone, lightBg) in updates) {
                                            lightBgMap[zone] = lightBg
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        synchronized(bmpLock) {
                            if (released) {
                                sampleBmp?.takeIf { !it.isRecycled }?.recycle()
                                sampleBmp = null
                            }
                        }
                        inFlight.set(false)
                    }
                },
                bgHandler,
            )
        }.isSuccess

        if (!started) {
            inFlight.set(false)
        }
    }

    private fun meanLuminance(rect: Rect, svLeft: Float, svTop: Float, svW: Float, svH: Float): Float? {
        if (rect.right <= svLeft || rect.left >= svLeft + svW || rect.bottom <= svTop || rect.top >= svTop + svH) {
            return null
        }
        val x0 = (((rect.left - svLeft) / svW) * SAMPLE_W).toInt().coerceIn(0, SAMPLE_W - 1)
        val x1 = (((rect.right - svLeft) / svW) * SAMPLE_W).toInt().coerceIn(x0, SAMPLE_W - 1)
        val y0 = (((rect.top - svTop) / svH) * SAMPLE_H).toInt().coerceIn(0, SAMPLE_H - 1)
        val y1 = (((rect.bottom - svTop) / svH) * SAMPLE_H).toInt().coerceIn(y0, SAMPLE_H - 1)
        var sum = 0f
        var count = 0
        for (y in y0..y1) {
            val row = y * SAMPLE_W
            for (x in x0..x1) {
                val px = pixelBuf[row + x]
                sum += 0.2126f * SRGB_LIN_LUT[(px ushr 16) and 0xFF] +
                    0.7152f * SRGB_LIN_LUT[(px ushr 8) and 0xFF] +
                    0.0722f * SRGB_LIN_LUT[px and 0xFF]
                count++
            }
        }
        return if (count > 0) sum / count else null
    }

    fun release() {
        released = true
        mainHandler.removeCallbacksAndMessages(null)
        synchronized(bmpLock) {
            if (!inFlight.get()) {
                sampleBmp?.takeIf { !it.isRecycled }?.recycle()
                sampleBmp = null
            }
        }
        bgThread.quitSafely()
    }
}

@Composable
fun rememberAdaptiveGlassController(vm: CanvasViewModel): AdaptiveGlassController {
    val controller = remember { AdaptiveGlassController(defaultLightBg = Pc.light) }
    val lightPref = Pc.light
    DisposableEffect(controller) {
        onDispose { controller.release() }
    }
    LaunchedEffect(controller, lightPref) {
        controller.defaultLightBg = lightPref
        controller.requestSample(minIntervalMs = 0L)
    }
    val active = false
    LaunchedEffect(controller, active) {
        if (!active) return@LaunchedEffect
        launch {
            snapshotFlow {
                arrayOf(vm.viewMatrix, vm.background, vm.barsHidden, vm.sliderPanel, vm.notice)
            }.collect {
                controller.requestSample(minIntervalMs = 80L)
            }
        }
        launch {
            delay(120L)
            controller.requestSample(minIntervalMs = 0L)
            while (true) {
                delay(320L)
                controller.requestSample(minIntervalMs = 280L)
            }
        }
    }
    return controller
}

@Composable
fun Modifier.trackGlassZone(zone: GlassZone, enabled: Boolean = true): Modifier {
    val controller = LocalAdaptiveGlass.current ?: return this
    if (!enabled || Pc.disableLiquidGlass) return this
    return this.onGloballyPositioned { coords ->
        controller.updateZone(zone, coords.boundsInWindow())
    }
}

@Composable
fun rememberAdaptiveGlassInk(
    zone: GlassZone,
    fallbackGlyph: Color = Pc.BarGlyph,
    fallbackDisabled: Color = Pc.SideGlyphDisabled,
    fallbackText: Color = fallbackGlyph,
    fallbackRing: Color = Pc.ColorRing,
): GlassInk {
    // Adaptive contrast disabled: follow theme (always pure white in dark mode, dark in light mode)
    if (Pc.disableLiquidGlass) {
        return GlassInk(
            isLightBg = Pc.light,
            glyph = fallbackGlyph,
            glyphDisabled = fallbackDisabled,
            text = fallbackText,
            colorRing = fallbackRing,
        )
    }
    return if (Pc.light) {
        GlassInk(
            isLightBg = true,
            glyph = DarkInk,
            glyphDisabled = DarkInkDisabled,
            text = DarkInk,
            colorRing = DarkRing,
        )
    } else {
        GlassInk(
            isLightBg = false,
            glyph = LightInk,
            glyphDisabled = LightInkDisabled,
            text = LightInk,
            colorRing = LightRing,
        )
    }
}

@Composable
fun ProvideGlassInk(
    zone: GlassZone,
    fallbackGlyph: Color = Pc.BarGlyph,
    fallbackDisabled: Color = Pc.SideGlyphDisabled,
    fallbackText: Color = fallbackGlyph,
    fallbackRing: Color = Pc.ColorRing,
    content: @Composable () -> Unit,
) {
    val ink = rememberAdaptiveGlassInk(zone, fallbackGlyph, fallbackDisabled, fallbackText, fallbackRing)
    CompositionLocalProvider(LocalGlassInk provides ink, content = content)
}
