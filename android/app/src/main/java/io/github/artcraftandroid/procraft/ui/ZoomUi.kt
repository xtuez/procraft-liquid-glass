package io.github.artcraftandroid.procraft.ui

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.zIndex
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.Screen
import io.github.artcraftandroid.procraft.core.RustFlightBgSpring
import io.github.artcraftandroid.procraft.core.RustFlightEngine
import io.github.artcraftandroid.procraft.core.rustFlightBgDim
import io.github.artcraftandroid.procraft.core.rustFlightBgScale
import io.github.artcraftandroid.procraft.core.rustFlightCloseTiming
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.geometry.Size
import androidx.compose.runtime.mutableIntStateOf
import kotlin.math.roundToInt
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

private fun zLerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun zSmoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

// Unified background parameters shared 1:1 between GalleryHostForZoom & OpeningBackdropLayer
private const val BG_RECESSED_SCALE = 0.935f
// At 1/4 resolution, 3.0 dp radius visually matches ~12 dp blur at full resolution (1/16th pixels).
private const val BG_BAKED_BLUR_DP = 3.0f
private const val BG_EDGE_FEATHER_DP = 28f
private const val BG_DIM_LIGHT = 0.10f
private const val BG_DIM_DARK = 0.24f

private fun bgScaleFor(bgP: Float): Float = rustFlightBgScale(bgP)
private fun bgDimFor(bgP: Float, isLight: Boolean): Float = rustFlightBgDim(bgP, isLight)
private const val WIDE_CAMERA_DISTANCE = 4.5f

// Quantized cache for card corner shapes (avoids per-frame SmoothRoundedCornerShape allocations)
private object CornerShapeCache {
    private const val STEP = 2f
    private const val MAX_BUCKET = 256
    private val cache = arrayOfNulls<SmoothRoundedCornerShape>(MAX_BUCKET + 1)

    fun get(px: Float): SmoothRoundedCornerShape {
        val bucket = (px / STEP).roundToInt().coerceIn(0, MAX_BUCKET)
        return cache[bucket] ?: SmoothRoundedCornerShape(bucket * STEP).also { cache[bucket] = it }
    }
}

/**
 * Shared snapshot + pre-baked 1/4-res blur layers reused across GalleryHostForZoom & OpeningBackdropLayer.
 * Blur is baked once per snapshot version (fixed radius) and crossfaded via alpha & scale only.
 */
@Stable
class GalleryBackdropLayers(
    val snapLayer: GraphicsLayer,
    val blurredLayer: GraphicsLayer,
) {
    var bakedVersion: Int = -1
    var bakedSrcW: Int = 0
    var bakedSrcH: Int = 0
    var bakedW: Int = 1
    var bakedH: Int = 1
    var bakedBgArgb: Int = 0
    var snapStackPath: String? = null
    var snapUiKey: String = ""
    var snapScrollSig: Int = Int.MIN_VALUE
    var snapHasHoles: Boolean = true
    var pendingCleanSnap: Boolean = false
    private var fixedBlurEffect: androidx.compose.ui.graphics.RenderEffect? = null
    private var fixedBlurDensity: Float = -1f

    fun ensureBlurEffect(densityPx: Float): androidx.compose.ui.graphics.RenderEffect? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        if (fixedBlurEffect == null || fixedBlurDensity != densityPx) {
            val r = (BG_BAKED_BLUR_DP * densityPx).coerceAtLeast(1f)
            fixedBlurEffect = RenderEffect
                .createBlurEffect(r, r, Shader.TileMode.CLAMP)
                .asComposeRenderEffect()
            fixedBlurDensity = densityPx
        }
        return fixedBlurEffect
    }

    private var featherBgArgb: Int = 0
    private var featherW: Float = -1f
    private var featherH: Float = -1f
    private var featherPx: Float = -1f
    private var featherTop: Brush? = null
    private var featherBottom: Brush? = null
    private var featherLeft: Brush? = null
    private var featherRight: Brush? = null

    fun drawEdgeFeather(scope: DrawScope, bg: Color, bgP: Float, densityPx: Float) {
        val alpha = zSmoothstep(0f, 0.18f, bgP)
        if (alpha <= 0.004f) return
        val w = scope.size.width
        val h = scope.size.height
        if (w <= 1f || h <= 1f) return
        val fPx = (BG_EDGE_FEATHER_DP * densityPx).coerceIn(1f, minOf(w, h) * 0.25f)
        val bgArgb = bg.toArgb()
        if (featherTop == null || featherBgArgb != bgArgb || featherW != w || featherH != h || featherPx != fPx) {
            val clear = bg.copy(alpha = 0f)
            featherTop = Brush.verticalGradient(0f to bg, 1f to clear, startY = 0f, endY = fPx)
            featherBottom = Brush.verticalGradient(0f to clear, 1f to bg, startY = h - fPx, endY = h)
            featherLeft = Brush.horizontalGradient(0f to bg, 1f to clear, startX = 0f, endX = fPx)
            featherRight = Brush.horizontalGradient(0f to clear, 1f to bg, startX = w - fPx, endX = w)
            featherBgArgb = bgArgb
            featherW = w
            featherH = h
            featherPx = fPx
        }
        scope.drawRect(featherTop!!, topLeft = Offset.Zero, size = Size(w, fPx), alpha = alpha)
        scope.drawRect(featherBottom!!, topLeft = Offset(0f, h - fPx), size = Size(w, fPx), alpha = alpha)
        scope.drawRect(featherLeft!!, topLeft = Offset.Zero, size = Size(fPx, h), alpha = alpha)
        scope.drawRect(featherRight!!, topLeft = Offset(w - fPx, 0f), size = Size(fPx, h), alpha = alpha)
    }
}

@Composable
fun rememberGalleryBackdropLayers(): GalleryBackdropLayers {
    val snap = rememberGraphicsLayer()
    val blurred = rememberGraphicsLayer()
    return remember(snap, blurred) { GalleryBackdropLayers(snap, blurred) }
}

private fun DrawScope.bakeBlurIfNeeded(
    backdrop: GalleryBackdropLayers,
    snapVersion: Int,
    densityPx: Float,
    galleryBg: Color,
) {
    val sw = backdrop.snapLayer.size.width
    val sh = backdrop.snapLayer.size.height
    if (sw <= 0 || sh <= 0) return
    val bgArgb = galleryBg.toArgb()
    if (backdrop.bakedVersion == snapVersion &&
        backdrop.bakedSrcW == sw &&
        backdrop.bakedSrcH == sh &&
        backdrop.bakedBgArgb == bgArgb
    ) {
        return
    }
    val bw = (sw / 4).coerceAtLeast(1)
    val bh = (sh / 4).coerceAtLeast(1)
    backdrop.blurredLayer.record(size = IntSize(bw, bh)) {
        drawRect(galleryBg)
        scale(
            scaleX = bw.toFloat() / sw.toFloat(),
            scaleY = bh.toFloat() / sh.toFloat(),
            pivot = Offset.Zero,
        ) {
            drawLayer(backdrop.snapLayer)
        }
    }
    backdrop.blurredLayer.renderEffect = backdrop.ensureBlurEffect(densityPx)
    backdrop.bakedW = bw
    backdrop.bakedH = bh
    backdrop.bakedSrcW = sw
    backdrop.bakedSrcH = sh
    backdrop.bakedBgArgb = bgArgb
    backdrop.bakedVersion = snapVersion
}

// GPU 1-pass SDF feathered rounded-box wipe + wipe fade-in (API 33+ AGSL; never chained with blur)
private const val FEATHER_WIPE_AGSL = """
uniform shader content;
uniform float4 uRect;
uniform float uCorner;
uniform float uFeather;
uniform float uWipeStrength;

half4 main(float2 fragCoord) {
    half4 c = content.eval(fragCoord);
    float2 center = 0.5 * (uRect.xy + uRect.zw);
    float2 halfSize = max(0.5 * (uRect.zw - uRect.xy), float2(1.0, 1.0));
    float r = min(uCorner, min(halfSize.x, halfSize.y));
    float2 q = abs(fragCoord - center) - (halfSize - float2(r, r));
    float dist = length(max(q, float2(0.0, 0.0))) + min(max(q.x, q.y), 0.0) - r;
    float keep = smoothstep(-uFeather, uFeather, dist);
    float a = mix(1.0, keep, uWipeStrength);
    return c * half(a);
}
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object FeatherWipeEffect {
    fun createShader(): RuntimeShader = RuntimeShader(FEATHER_WIPE_AGSL)

    fun buildPlatformEffect(
        shaderObj: Any,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        corner: Float,
        feather: Float,
        wipeStrength: Float,
    ): RenderEffect {
        val s = shaderObj as RuntimeShader
        s.setFloatUniform("uRect", left, top, right, bottom)
        s.setFloatUniform("uCorner", corner)
        s.setFloatUniform("uFeather", feather.coerceAtLeast(1f))
        s.setFloatUniform("uWipeStrength", wipeStrength.coerceIn(0f, 1f))
        return RenderEffect.createRuntimeShaderEffect(s, "content")
    }
}

@Stable
private class OpenBackdropState {
    var ownerId by mutableStateOf(-1L)
    var rawT by mutableFloatStateOf(0f)
    var revealP by mutableFloatStateOf(0f)
    var backdropFade by mutableFloatStateOf(0f)
    var liveReady by mutableStateOf(false)

    fun resetFor(id: Long) {
        if (ownerId != id) {
            ownerId = id
            rawT = 0f
            revealP = 0f
            backdropFade = 0f
            liveReady = false
        }
    }

    fun clearIf(id: Long) {
        if (ownerId == id) {
            ownerId = -1L
            rawT = 0f
            revealP = 0f
            backdropFade = 0f
            liveReady = false
        }
    }
}

@Stable
private class FlightClock {
    var rawT by mutableFloatStateOf(0f)
    var cardHandoff by mutableFloatStateOf(0f)
    var dismissAlpha by mutableFloatStateOf(1f)
}

/** Compatibility wrapper if referenced externally. */
@Composable
fun ZoomingGallery(vm: CanvasViewModel, overlay: Boolean) {
    if (!overlay) GalleryScreen(vm)
}

/**
 * Permanently mounted (warm) host for [GalleryScreen]:
 * - Idle (`zoomBgProgress <= 0.004`): draws live gallery with zero extra overhead.
 * - On tap (`vm.gallerySnapReq`): captures 1 clean unscaled snapshot and pre-bakes 1/4-res blur once.
 * - Animating on GALLERY (open/close/interrupt/spam): crossfades cached snap + pre-baked 1/4-res blur
 *   via alpha & scale only — skipping live gallery draw & AGSL glass pills unless scrolling or stack changed.
 * - On CANVAS: skips drawing completely (`0 GPU cost`) while staying warm for Frame-0 close.
 */
@Composable
fun GalleryHostForZoom(vm: CanvasViewModel, backdrop: GalleryBackdropLayers) {
    val showLive = vm.screen == Screen.GALLERY
    val snapReq = vm.gallerySnapReq
    val bg = Pc.GalleryBackground
    val bgArgb = bg.toArgb()
    val isLight = Pc.light
    val snappedFor = remember { arrayOfNulls<Any>(1) }
    val hostOriginRef = remember { arrayOf(Offset.Zero) }
    var cleanSnapTick by remember { mutableIntStateOf(0) }
    var lastCleanKey by remember { mutableStateOf("") }

    // Capture 1 clean snapshot (ALL cards visible, zero holes, zero blur cost yet) 140ms after gallery settles idle.
    // Subsequent spam opens/closes reuse this clean snapshot with zero re-record and zero blur re-bake!
    LaunchedEffect(vm, bgArgb) {
        snapshotFlow {
            val idle = vm.screen == Screen.GALLERY &&
                !vm.hasGalleryFlights &&
                vm.zoomBgProgress <= 0.004f &&
                !vm.activeGalleryGrid.isScrollInProgress
            val scrollSig = (vm.activeGalleryGrid.firstVisibleItemIndex * 100_000) + vm.activeGalleryGrid.firstVisibleItemScrollOffset
            val keyStr = "${vm.gallerySnapUiKey}|$scrollSig|${vm.windowPx.width}x${vm.windowPx.height}|$bgArgb"
            Triple(idle, keyStr, backdrop.snapHasHoles)
        }.collectLatest { (idle, keyStr, hasHoles) ->
            if (!idle) return@collectLatest
            if (!hasHoles && keyStr == lastCleanKey && backdrop.snapLayer.size.width > 0 && backdrop.bakedBgArgb == bgArgb) {
                return@collectLatest
            }
            kotlinx.coroutines.delay(140L)
            if (vm.screen == Screen.GALLERY &&
                !vm.hasGalleryFlights &&
                vm.zoomBgProgress <= 0.004f &&
                !vm.activeGalleryGrid.isScrollInProgress
            ) {
                lastCleanKey = keyStr
                backdrop.pendingCleanSnap = true
                cleanSnapTick++
            }
        }
    }

    Box(Modifier.fillMaxSize().background(if (showLive) bg else Color.Transparent)) {
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned {
                    val o = it.positionInWindow()
                    hostOriginRef[0] = o
                    vm.galleryHostOrigin = o
                    updateGalleryHostOrigin(o)
                }
                .graphicsLayer {
                    if (!showLive) {
                        alpha = 0f
                        renderEffect = null
                        return@graphicsLayer
                    }
                    alpha = 1f
                    renderEffect = null
                    val bgP = vm.zoomBgProgress.coerceIn(0f, 1f)
                    val s = bgScaleFor(bgP)
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin.Center
                }
                .drawWithContent {
                    val _tick = cleanSnapTick
                    val curScrollSig = (vm.activeGalleryGrid.firstVisibleItemIndex * 100_000) + vm.activeGalleryGrid.firstVisibleItemScrollOffset
                    val sameOrientation = backdrop.snapLayer.size.width > 0 &&
                        backdrop.snapLayer.size.height > 0 &&
                        ((size.width > size.height) == (backdrop.snapLayer.size.width > backdrop.snapLayer.size.height))
                    val sameStack = backdrop.snapStackPath == vm.openStack?.dir?.path
                    val hasReusableClean = sameOrientation &&
                        sameStack &&
                        backdrop.bakedBgArgb == bgArgb &&
                        backdrop.snapUiKey == vm.gallerySnapUiKey &&
                        backdrop.snapScrollSig == curScrollSig &&
                        !backdrop.snapHasHoles
                    val hasMidSpamSnap = sameOrientation &&
                        sameStack &&
                        backdrop.bakedBgArgb == bgArgb &&
                        backdrop.snapScrollSig == curScrollSig &&
                        vm.galleryFlights.size > 1

                    var justSnapped = false
                    // 1. Idle clean snapshot (all cards visible + 1/4-res blur pre-baked)
                    if (showLive && backdrop.pendingCleanSnap && !vm.hasGalleryFlights && vm.zoomBgProgress <= 0.004f) {
                        val rw = size.width.roundToInt().coerceAtLeast(1)
                        val rh = size.height.roundToInt().coerceAtLeast(1)
                        backdrop.snapLayer.record(size = IntSize(rw, rh)) {
                            drawRect(bg)
                            this@drawWithContent.drawContent()
                        }
                        backdrop.snapStackPath = vm.openStack?.dir?.path
                        backdrop.snapUiKey = vm.gallerySnapUiKey
                        backdrop.snapScrollSig = curScrollSig
                        backdrop.bakedBgArgb = bgArgb
                        backdrop.snapHasHoles = false
                        backdrop.pendingCleanSnap = false
                        val nextVer = vm.gallerySnapVersion + 1
                        vm.gallerySnapVersion = nextVer
                        bakeBlurIfNeeded(backdrop, nextVer, density, bg)
                        drawLayer(backdrop.snapLayer)
                        return@drawWithContent
                    }

                    // 2. Tap snapshot request: reuse clean/mid-spam snapshot directly (0 re-record, 0 hitch!)
                    if (snapReq != null && snappedFor[0] !== snapReq) {
                        if (hasReusableClean || hasMidSpamSnap) {
                            bakeBlurIfNeeded(backdrop, vm.gallerySnapVersion, density, bg)
                        } else {
                            val rw = size.width.roundToInt().coerceAtLeast(1)
                            val rh = size.height.roundToInt().coerceAtLeast(1)
                            backdrop.snapLayer.record(size = IntSize(rw, rh)) {
                                drawRect(bg)
                                this@drawWithContent.drawContent()
                            }
                            backdrop.snapStackPath = vm.openStack?.dir?.path
                            backdrop.snapUiKey = vm.gallerySnapUiKey
                            backdrop.snapScrollSig = curScrollSig
                            backdrop.snapHasHoles = vm.hasGalleryFlights
                            val nextVer = vm.gallerySnapVersion + 1
                            vm.gallerySnapVersion = nextVer
                            bakeBlurIfNeeded(backdrop, nextVer, density, bg)
                            justSnapped = true
                        }
                        snappedFor[0] = snapReq
                        snapReq.complete(Unit)
                    }
                    if (!showLive) return@drawWithContent

                    val bgP = vm.zoomBgProgress.coerceIn(0f, 1f)
                    if (bgP <= 0.004f && !vm.hasGalleryFlights) {
                        drawContent()
                        return@drawWithContent
                    }

                    val isScrolling = vm.activeGalleryGrid.isScrollInProgress
                    var validSnap = sameOrientation &&
                        sameStack &&
                        backdrop.bakedBgArgb == bgArgb &&
                        backdrop.snapScrollSig == curScrollSig &&
                        backdrop.snapLayer.size.width > 0

                    // Handle widget cold-start or post-rotation close by capturing & baking once
                    if (!justSnapped && !validSnap && !isScrolling) {
                        val rw = size.width.roundToInt().coerceAtLeast(1)
                        val rh = size.height.roundToInt().coerceAtLeast(1)
                        backdrop.snapLayer.record(size = IntSize(rw, rh)) {
                            drawRect(bg)
                            this@drawWithContent.drawContent()
                        }
                        backdrop.snapStackPath = vm.openStack?.dir?.path
                        backdrop.snapUiKey = vm.gallerySnapUiKey
                        backdrop.snapScrollSig = curScrollSig
                        backdrop.snapHasHoles = vm.hasGalleryFlights
                        val nextVer = vm.gallerySnapVersion + 1
                        vm.gallerySnapVersion = nextVer
                        bakeBlurIfNeeded(backdrop, nextVer, density, bg)
                        validSnap = true
                    } else if (validSnap && bgP > 0.004f && backdrop.bakedVersion != vm.gallerySnapVersion) {
                        bakeBlurIfNeeded(backdrop, vm.gallerySnapVersion, density, bg)
                    }

                    if (!isScrolling && validSnap) {
                        val srcW = backdrop.snapLayer.size.width.coerceAtLeast(1).toFloat()
                        val srcH = backdrop.snapLayer.size.height.coerceAtLeast(1).toFloat()
                        if (bgP < 0.992f || backdrop.bakedVersion < 0) {
                            scale(scaleX = size.width / srcW, scaleY = size.height / srcH, pivot = Offset.Zero) {
                                drawLayer(backdrop.snapLayer)
                            }
                            // Mask only active in-flight slots on the sharp layer so lifting cards never show ghosts
                            if (!backdrop.snapHasHoles && vm.galleryFlights.isNotEmpty()) {
                                val orig = hostOriginRef[0]
                                val cr = CornerRadius(10f * density, 10f * density)
                                for (i in 0 until vm.galleryFlights.size) {
                                    val fl = vm.galleryFlights[i]
                                    if (fl.landed || fl.fromStackPath != vm.openStack?.dir?.path) continue
                                    val fc = fl.cell.translate(-orig).inflate(4f)
                                    drawRoundRect(
                                        color = bg,
                                        topLeft = Offset(fc.left, fc.top),
                                        size = Size(fc.width.coerceAtLeast(1f), fc.height.coerceAtLeast(1f)),
                                        cornerRadius = cr,
                                    )
                                }
                            }
                        }
                        if (bgP > 0.004f && backdrop.bakedVersion >= 0) {
                            backdrop.blurredLayer.alpha = bgP
                            scale(
                                scaleX = size.width / backdrop.bakedW.coerceAtLeast(1).toFloat(),
                                scaleY = size.height / backdrop.bakedH.coerceAtLeast(1).toFloat(),
                                pivot = Offset.Zero,
                            ) {
                                drawLayer(backdrop.blurredLayer)
                            }
                        }
                    } else {
                        drawContent()
                    }

                    backdrop.drawEdgeFeather(this, bg, bgP, density)
                },
        ) {
            GalleryScreen(vm)
        }
        if (showLive) {
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val dimAlpha = bgDimFor(vm.zoomBgProgress.coerceIn(0f, 1f), isLight)
                        if (dimAlpha > 0.004f) {
                            drawRect(Color.Black.copy(alpha = dimAlpha))
                        }
                    },
            )
        }
    }
}

/**
 * Parallel, interruptible multi-flight transition overlay:
 * - Single continuous critically-damped spring drives gallery scale, pre-baked blur alpha, and dim.
 * - No full-res live blur, no RenderEffect.createChainEffect(wipe, blur), no shadow clipping, cached shapes.
 */
@Composable
fun ZoomOverlay(vm: CanvasViewModel, backdrop: GalleryBackdropLayers) {
    BackHandler(enabled = vm.opening || vm.activeOpeningFlight != null) {
        vm.interruptOpening()
    }

    // Persistent pure-Rust critically-damped background spring (sleeps at 0% CPU when settled)
    LaunchedEffect(Unit) {
        val bgSpring = RustFlightBgSpring(if (vm.screen == Screen.CANVAS) 1f else 0f)
        vm.zoomBgProgress = bgSpring.value()

        while (true) {
            val targetNow = if (vm.activeOpeningFlight != null || vm.screen == Screen.CANVAS) 1f else 0f
            if (abs(targetNow - bgSpring.value()) < 0.001f) {
                vm.zoomBgProgress = bgSpring.snap(targetNow)
                snapshotFlow {
                    val t = if (vm.activeOpeningFlight != null || vm.screen == Screen.CANVAS) 1f else 0f
                    abs(t - bgSpring.value()) >= 0.001f
                }.first { it }
            }

            val pace = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
            if (pace <= 0.01f) {
                val t = if (vm.activeOpeningFlight != null || vm.screen == Screen.CANVAS) 1f else 0f
                vm.zoomBgProgress = bgSpring.snap(t)
                continue
            }

            val paceDiv = pace.coerceIn(0.25f, 4f)
            var lastNs = withFrameNanos { it }
            while (true) {
                val nowNs = withFrameNanos { it }
                val rawDt = (nowNs - lastNs) / 1_000_000_000f
                lastNs = nowNs
                val dt = (rawDt / paceDiv).coerceIn(0.001f, 0.033f)

                val target = if (vm.activeOpeningFlight != null || vm.screen == Screen.CANVAS) 1f else 0f
                val step = bgSpring.step(target, dt)
                vm.zoomBgProgress = step.pos
                if (step.settled) break
            }
        }
    }

    val density = LocalDensity.current
    val densityPx = density.density

    // Persistent GPU resources reused across every open/close spam cycle
    val wipeShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { FeatherWipeEffect.createShader() }.getOrNull()
        } else {
            null
        }
    }
    val fallbackPunchPaint = remember(densityPx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            maskFilter = BlurMaskFilter(56f * densityPx, BlurMaskFilter.Blur.NORMAL)
        }
    }
    val fallbackRectF = remember { RectF() }
    val openBackdrop = remember { OpenBackdropState() }
    val rootOriginRef = remember { arrayOf(Offset.Zero) }
    val rimBrush = remember {
        Brush.linearGradient(
            colors = listOf(
                Color.White,
                Color.White.copy(alpha = 0.14f),
                Color.White.copy(alpha = 0.30f),
            ),
        )
    }

    val flights = vm.galleryFlights
    if (flights.isEmpty()) {
        if (openBackdrop.ownerId != -1L) {
            openBackdrop.ownerId = -1L
            openBackdrop.backdropFade = 0f
            openBackdrop.revealP = 0f
            openBackdrop.liveReady = false
        }
        return
    }

    val openingFlight = vm.activeOpeningFlight
    if (openingFlight != null) {
        openBackdrop.resetFor(openingFlight.id)
    } else if (openBackdrop.ownerId != -1L) {
        openBackdrop.ownerId = -1L
        openBackdrop.backdropFade = 0f
        openBackdrop.revealP = 0f
        openBackdrop.liveReady = false
    }

    val blockTouches = openingFlight != null && !openBackdrop.liveReady

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { rootOriginRef[0] = it.positionInWindow() }
            .then(
                if (blockTouches) {
                    Modifier.pointerInput(openingFlight?.id) {
                        awaitEachGesture {
                            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                        }
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        val winW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val winH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

        val openEngine = remember(openingFlight?.id) {
            openingFlight?.let { oz ->
                RustFlightEngine(
                    opening = true,
                    startBgProgress = oz.startBgProgress,
                    hasStartPose = oz.startPose != null,
                    closeDurationSec = 0f,
                    closeRemFrac = 1f,
                    initialRawT = oz.lastRawT,
                    initialMinParallelFade = 1f,
                )
            }
        }

        // Layer 1: Keep cached gallery backdrop solidly mounted on CANVAS both during opening
        // and during mid-open interrupt reverse-close so the black SurfaceView can never flash through.
        val hasReverseClose = openingFlight == null && flights.any { !it.opening && it.startPose != null }
        if (vm.screen == Screen.CANVAS) {
            if (openingFlight != null && openEngine != null) {
                OpeningBackdropLayer(
                    vm = vm,
                    z = openingFlight,
                    engine = openEngine,
                    openBackdrop = openBackdrop,
                    backdrop = backdrop,
                    wipeShader = wipeShader,
                    fallbackPunchPaint = fallbackPunchPaint,
                    fallbackRectF = fallbackRectF,
                    rootOriginRef = rootOriginRef,
                    winW = winW,
                    winH = winH,
                    densityPx = densityPx,
                )
            } else if (hasReverseClose) {
                ReverseCloseBackdropLayer(vm = vm, backdrop = backdrop)
            }
        }

        // Layer 2: All concurrent closing flights.
        val closingFlights = flights.filter { !it.opening }
        for (i in 0 until closingFlights.size) {
            val f = closingFlights[i]
            key(f.id) {
                Box(Modifier.fillMaxSize().zIndex(1f + i * 0.01f)) {
                    ClosingFlightCard(
                        vm = vm,
                        z = f,
                        backdrop = backdrop,
                        openBackdrop = openBackdrop,
                        rootOriginRef = rootOriginRef,
                        rimBrush = rimBrush,
                        winW = winW,
                        winH = winH,
                        densityPx = densityPx,
                    )
                }
            }
        }

        // Layer 3: Active opening flight on top
        if (openingFlight != null && openEngine != null) {
            key(openingFlight.id) {
                Box(Modifier.fillMaxSize().zIndex(100f)) {
                    OpeningFlightCard(
                        vm = vm,
                        z = openingFlight,
                        engine = openEngine,
                        openBackdrop = openBackdrop,
                        rootOriginRef = rootOriginRef,
                        rimBrush = rimBrush,
                        winW = winW,
                        winH = winH,
                        densityPx = densityPx,
                    )
                }
            }
        }
    }
}

@Composable
private fun OpeningBackdropLayer(
    vm: CanvasViewModel,
    z: CanvasViewModel.GalleryZoom,
    engine: RustFlightEngine,
    openBackdrop: OpenBackdropState,
    backdrop: GalleryBackdropLayers,
    wipeShader: Any?,
    fallbackPunchPaint: Paint,
    fallbackRectF: RectF,
    rootOriginRef: Array<Offset>,
    winW: Float,
    winH: Float,
    densityPx: Float,
) {
    val isLight = Pc.light
    val galleryBg = Pc.GalleryBackground
    val odd = Math.floorMod(z.turns, 2) == 1
    val canvasPlace = z.canvas
    val startPose = z.startPose
    val useAgsl = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && wipeShader != null

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val fade = openBackdrop.backdropFade.coerceIn(0f, 1f)
                alpha = (1f - fade).coerceIn(0f, 1f)
                val rev = openBackdrop.revealP.coerceIn(0f, 1f)

                if (useAgsl) {
                    renderEffect = if (fade < 0.996f) {
                        val orig = rootOriginRef[0]
                        val cell = z.cell.translate(-orig)
                        val liveValid = vm.session != null && !vm.isLeaving && vm.activeOpeningFlight === z && vm.isArtworkOpen(z.folderName)
                        val wf = engine.evalOpenWipe(
                            rawT = openBackdrop.rawT,
                            revealP = rev,
                            liveValid = liveValid,
                            useAgsl = true,
                            winW = winW,
                            winH = winH,
                            density = densityPx,
                            cellL = cell.left,
                            cellT = cell.top,
                            cellR = cell.right,
                            cellB = cell.bottom,
                            canvasCx = canvasPlace.centre.x - orig.x,
                            canvasCy = canvasPlace.centre.y - orig.y,
                            canvasW = canvasPlace.size.width,
                            canvasH = canvasPlace.size.height,
                            oddTurns = odd,
                            picturePreTurned = z.picturePreTurned,
                            startBgProgress = z.startBgProgress,
                            hasStartPose = startPose != null,
                            spCx = startPose?.centerX ?: 0f,
                            spCy = startPose?.centerY ?: 0f,
                            spW = startPose?.width ?: 0f,
                            spH = startPose?.height ?: 0f,
                        )
                        FeatherWipeEffect.buildPlatformEffect(
                            shaderObj = wipeShader!!,
                            left = wf.left,
                            top = wf.top,
                            right = wf.right,
                            bottom = wf.bottom,
                            corner = wf.cornerPx,
                            feather = wf.featherPx,
                            wipeStrength = wf.wipeStrength,
                        ).asComposeRenderEffect()
                    } else {
                        null
                    }
                } else {
                    renderEffect = null
                    compositingStrategy = CompositingStrategy.Offscreen
                }
            }
            .drawBehind {
                if (openBackdrop.backdropFade >= 0.996f) return@drawBehind
                val bgP = vm.zoomBgProgress.coerceIn(0f, 1f)
                bakeBlurIfNeeded(backdrop, vm.gallerySnapVersion, density, galleryBg)
                val sw = backdrop.snapLayer.size.width
                val sh = backdrop.snapLayer.size.height
                if (sw <= 0 || sh <= 0) {
                    drawRect(galleryBg)
                    return@drawBehind
                }

                drawRect(galleryBg)
                val bgScale = bgScaleFor(bgP)
                val bgDimAlpha = bgDimFor(bgP, isLight)

                scale(bgScale, bgScale, pivot = center) {
                    if (bgP < 0.992f || backdrop.bakedVersion < 0) {
                        scale(
                            scaleX = size.width / sw.toFloat(),
                            scaleY = size.height / sh.toFloat(),
                            pivot = Offset.Zero,
                        ) {
                            drawLayer(backdrop.snapLayer)
                        }
                    }
                    if (bgP > 0.004f && backdrop.bakedVersion >= 0) {
                        backdrop.blurredLayer.alpha = bgP
                        scale(
                            scaleX = size.width / backdrop.bakedW.coerceAtLeast(1).toFloat(),
                            scaleY = size.height / backdrop.bakedH.coerceAtLeast(1).toFloat(),
                            pivot = Offset.Zero,
                        ) {
                            drawLayer(backdrop.blurredLayer)
                        }
                    }
                    backdrop.drawEdgeFeather(this, galleryBg, bgP, density)
                }
                if (bgDimAlpha > 0.004f) {
                    drawRect(Color.Black.copy(alpha = bgDimAlpha))
                }

                val rev = openBackdrop.revealP.coerceIn(0f, 1f)
                val liveValid = vm.session != null && !vm.isLeaving && vm.activeOpeningFlight === z && vm.isArtworkOpen(z.folderName)
                if (!useAgsl && liveValid && rev > 0.004f) {
                    val orig = rootOriginRef[0]
                    val cell = z.cell.translate(-orig)
                    val wf = engine.evalOpenWipe(
                        rawT = openBackdrop.rawT,
                        revealP = rev,
                        liveValid = liveValid,
                        useAgsl = false,
                        winW = size.width,
                        winH = size.height,
                        density = densityPx,
                        cellL = cell.left,
                        cellT = cell.top,
                        cellR = cell.right,
                        cellB = cell.bottom,
                        canvasCx = canvasPlace.centre.x - orig.x,
                        canvasCy = canvasPlace.centre.y - orig.y,
                        canvasW = canvasPlace.size.width,
                        canvasH = canvasPlace.size.height,
                        oddTurns = odd,
                        picturePreTurned = z.picturePreTurned,
                        startBgProgress = z.startBgProgress,
                        hasStartPose = startPose != null,
                        spCx = startPose?.centerX ?: 0f,
                        spCy = startPose?.centerY ?: 0f,
                        spW = startPose?.width ?: 0f,
                        spH = startPose?.height ?: 0f,
                    )
                    if (wf.active) {
                        val wipeAlpha = (wf.wipeStrength * 255f).roundToInt().coerceIn(0, 255)
                        fallbackPunchPaint.color = android.graphics.Color.argb(wipeAlpha, 255, 255, 255)
                        fallbackRectF.set(wf.left, wf.top, wf.right, wf.bottom)
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawRoundRect(fallbackRectF, wf.cornerPx, wf.cornerPx, fallbackPunchPaint)
                        }
                    }
                }
            },
    )
}

@Composable
private fun ReverseCloseBackdropLayer(
    vm: CanvasViewModel,
    backdrop: GalleryBackdropLayers,
) {
    val isLight = Pc.light
    val galleryBg = Pc.GalleryBackground
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val bgP = vm.zoomBgProgress.coerceIn(0f, 1f)
                val sw = backdrop.snapLayer.size.width
                val sh = backdrop.snapLayer.size.height
                drawRect(galleryBg)
                if (sw <= 0 || sh <= 0) return@drawBehind
                val bgScale = bgScaleFor(bgP)
                val bgDimAlpha = bgDimFor(bgP, isLight)
                scale(bgScale, bgScale, pivot = center) {
                    if (bgP < 0.992f || backdrop.bakedVersion < 0) {
                        scale(
                            scaleX = size.width / sw.toFloat(),
                            scaleY = size.height / sh.toFloat(),
                            pivot = Offset.Zero,
                        ) {
                            drawLayer(backdrop.snapLayer)
                        }
                    }
                    if (bgP > 0.004f && backdrop.bakedVersion >= 0) {
                        backdrop.blurredLayer.alpha = bgP
                        scale(
                            scaleX = size.width / backdrop.bakedW.coerceAtLeast(1).toFloat(),
                            scaleY = size.height / backdrop.bakedH.coerceAtLeast(1).toFloat(),
                            pivot = Offset.Zero,
                        ) {
                            drawLayer(backdrop.blurredLayer)
                        }
                    }
                    backdrop.drawEdgeFeather(this, galleryBg, bgP, density)
                }
                if (bgDimAlpha > 0.004f) {
                    drawRect(Color.Black.copy(alpha = bgDimAlpha))
                }
            },
    )
}

@Composable
private fun OpeningFlightCard(
    vm: CanvasViewModel,
    z: CanvasViewModel.GalleryZoom,
    engine: RustFlightEngine,
    openBackdrop: OpenBackdropState,
    rootOriginRef: Array<Offset>,
    rimBrush: Brush,
    winW: Float,
    winH: Float,
    densityPx: Float,
) {
    val clock = remember(z.id) { FlightClock().apply { rawT = z.lastRawT } }
    var drawn by remember(z.id) { mutableStateOf(false) }

    DisposableEffect(z.id) {
        onDispose {
            openBackdrop.clearIf(z.id)
            if (vm.activeOpeningFlight == null) {
                vm.canvasUiReveal = 1f
            }
        }
    }

    LaunchedEffect(z.id, engine) {
        val pace = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        openBackdrop.resetFor(z.id)
        vm.canvasUiReveal = 0f
        launch {
            snapshotFlow {
                vm.screen == Screen.CANVAS &&
                    vm.session != null &&
                    vm.isArtworkOpen(z.folderName)
            }.first { it }
            vm.awaitCanvasDrawn()
            drawn = true
        }

        if (pace <= 0.01f) {
            if (!drawn) snapshotFlow { drawn }.first { it }
            val snap = engine.snapOpen()
            clock.rawT = snap.rawT
            openBackdrop.rawT = snap.rawT
            openBackdrop.revealP = snap.revealP
            openBackdrop.liveReady = snap.liveReady
            openBackdrop.backdropFade = snap.backdropFade
            clock.cardHandoff = snap.cardHandoff
            vm.canvasUiReveal = snap.uiReveal
            vm.finishGalleryFlight(z)
            return@LaunchedEffect
        }

        val paceDiv = pace.coerceIn(0.25f, 4f)
        val firstNs = withFrameNanos { it }
        var lastTick = engine.stepOpen(
            nowNs = firstNs,
            paceDiv = paceDiv,
            drawn = drawn,
            canvasAlive = vm.session != null && !vm.isLeaving,
        )
        z.lastRawT = lastTick.rawT
        clock.rawT = lastTick.rawT
        openBackdrop.rawT = lastTick.rawT

        while (!lastTick.done) {
            val nowNs = withFrameNanos { it }
            val alive = vm.session != null && !vm.isLeaving
            val tick = engine.stepOpen(
                nowNs = nowNs,
                paceDiv = paceDiv,
                drawn = drawn,
                canvasAlive = alive,
            )
            lastTick = tick
            z.lastRawT = tick.rawT
            clock.rawT = tick.rawT
            openBackdrop.rawT = tick.rawT
            openBackdrop.revealP = tick.revealP
            openBackdrop.backdropFade = tick.backdropFade
            clock.cardHandoff = tick.cardHandoff
            if (alive && tick.revealP > 0f) {
                vm.canvasUiReveal = tick.uiReveal
                if (tick.liveReady && !openBackdrop.liveReady) {
                    openBackdrop.liveReady = true
                }
            }
        }

        if (lastTick.maxGapMs > 16L) {
            io.github.artcraftandroid.procraft.AppLog.w(
                "open_perf",
                "flight maxGap=${lastTick.maxGapMs}ms at t=${"%.2f".format(lastTick.maxGapT)} (shifted=${lastTick.shiftedMs}ms)",
            )
        }
        vm.canvasUiReveal = 1f
        vm.finishGalleryFlight(z)
    }

    val density = LocalDensity.current
    val odd = Math.floorMod(z.turns, 2) == 1
    val canvasPlace = z.canvas
    val startPose = z.startPose
    val aspectW = (if (z.picturePreTurned && odd) canvasPlace.size.height else canvasPlace.size.width).coerceAtLeast(1f)
    val aspectH = (if (z.picturePreTurned && odd) canvasPlace.size.width else canvasPlace.size.height).coerceAtLeast(1f)
    val fitK = minOf(winW / aspectW, winH / aspectH).coerceAtMost(1f)
    val layWdp = with(density) { (aspectW * fitK).coerceAtLeast(1f).toDp() }
    val layHdp = with(density) { (aspectH * fitK).coerceAtLeast(1f).toDp() }

    if (z.artboardItems.size > 1) {
        MultiArtboardOpeningFlight(
            vm = vm,
            z = z,
            engine = engine,
            clock = clock,
            rootOriginRef = rootOriginRef,
            winW = winW,
            winH = winH,
            densityPx = densityPx,
        )
        return
    }

    // Pure-Rust Opening 3D Artwork Card
    Box(
        Modifier
            .size(layWdp, layHdp)
            .graphicsLayer {
                val lw = size.width.coerceAtLeast(1f)
                val lh = size.height.coerceAtLeast(1f)
                val orig = rootOriginRef[0]
                val cell = z.cell.translate(-orig)
                val f = engine.evalOpenCard(
                    rawT = clock.rawT,
                    cardHandoff = clock.cardHandoff,
                    winW = winW,
                    winH = winH,
                    density = densityPx,
                    cellL = cell.left,
                    cellT = cell.top,
                    cellR = cell.right,
                    cellB = cell.bottom,
                    canvasCx = canvasPlace.centre.x - orig.x,
                    canvasCy = canvasPlace.centre.y - orig.y,
                    canvasW = canvasPlace.size.width,
                    canvasH = canvasPlace.size.height,
                    canvasAngleRad = canvasPlace.angle,
                    canvasMirrored = canvasPlace.mirrored,
                    turns = z.turns,
                    picturePreTurned = z.picturePreTurned,
                    startBgProgress = z.startBgProgress,
                    hasStartPose = startPose != null,
                    spCx = startPose?.centerX ?: 0f,
                    spCy = startPose?.centerY ?: 0f,
                    spW = startPose?.width ?: 0f,
                    spH = startPose?.height ?: 0f,
                    spRotX = startPose?.rotX ?: 0f,
                    spRotY = startPose?.rotY ?: 0f,
                    spRotZ = startPose?.rotZ ?: 0f,
                    spCornerPx = startPose?.cornerPx ?: 0f,
                    spMirrorX = startPose?.mirrorX ?: 1f,
                )

                alpha = f.alpha
                val lp = z.livePose
                lp.centerX = f.centerX
                lp.centerY = f.centerY
                lp.width = f.width
                lp.height = f.height
                lp.rotX = f.rotX
                lp.rotY = f.rotY
                lp.rotZ = f.rotZ
                lp.cornerPx = f.screenCornerPx
                lp.mirrorX = f.mirrorX
                lp.bgProgress = vm.zoomBgProgress
                lp.valid = true

                if (f.alpha <= 0.004f) {
                    renderEffect = null
                    return@graphicsLayer
                }

                val sx = (f.width / lw).coerceAtLeast(0.01f)
                val sy = (f.height / lh).coerceAtLeast(0.01f)
                val avgScale = (sx + sy) * 0.5f
                val localCornerPx = (f.screenCornerPx / avgScale).coerceIn(0f, minOf(lw, lh) * 0.48f)

                scaleX = sx * f.mirrorX
                scaleY = sy
                translationX = f.centerX - lw * 0.5f
                translationY = f.centerY - lh * 0.5f
                rotationX = f.rotX
                rotationY = f.rotY
                rotationZ = f.rotZ
                cameraDistance = WIDE_CAMERA_DISTANCE * this.density
                transformOrigin = TransformOrigin.Center
                renderEffect = null
                val shouldClip = localCornerPx > 1f
                clip = shouldClip
                if (shouldClip) {
                    shape = CornerShapeCache.get(localCornerPx)
                }
            }
            .background(Color.White),
    ) {
        val pic = z.picture
        if (pic != null) {
            val painter = remember(pic) { BitmapPainter(pic, filterQuality = FilterQuality.Medium) }
            Image(
                painter = painter,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun ClosingFlightCard(
    vm: CanvasViewModel,
    z: CanvasViewModel.GalleryZoom,
    backdrop: GalleryBackdropLayers,
    openBackdrop: OpenBackdropState,
    rootOriginRef: Array<Offset>,
    rimBrush: Brush,
    winW: Float,
    winH: Float,
    densityPx: Float,
) {
    val clock = remember(z.id) { FlightClock().apply { rawT = z.lastRawT } }
    val odd = Math.floorMod(z.turns, 2) == 1
    val startPose = z.startPose

    val engine = remember(z.id) {
        val cellLocal = z.cell.translate(-rootOriginRef[0])
        val timing = rustFlightCloseTiming(
            hasStartPose = startPose != null,
            startBgProgress = z.startBgProgress,
            spCx = startPose?.centerX ?: 0f,
            spCy = startPose?.centerY ?: 0f,
            spW = startPose?.width ?: 0f,
            spH = startPose?.height ?: 0f,
            cellL = cellLocal.left,
            cellT = cellLocal.top,
            cellR = cellLocal.right,
            cellB = cellLocal.bottom,
            winW = winW,
            winH = winH,
            oddTurns = odd,
            picturePreTurned = z.picturePreTurned,
        )
        RustFlightEngine(
            opening = false,
            startBgProgress = z.startBgProgress,
            hasStartPose = startPose != null,
            closeDurationSec = timing.durationSec,
            closeRemFrac = timing.remFrac,
            initialRawT = z.lastRawT,
            initialMinParallelFade = z.minParallelFade,
        )
    }

    DisposableEffect(z.id, engine) {
        onDispose {
            z.minParallelFade = engine.minParallelFade()
            z.closeCoverDrawn.complete(Unit)
            vm.clearWideColorIfGallery()
        }
    }

    LaunchedEffect(z.id, engine) {
        val pace = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f

        if (pace <= 0.01f) {
            z.closeCoverDrawn.complete(Unit)
            val snap = engine.snapClose()
            z.lastRawT = snap.rawT
            clock.rawT = snap.rawT
            z.landed = true
            if (z.startPose == null) {
                snapshotFlow { vm.screen == Screen.GALLERY || vm.activeOpeningFlight != null }.first { it }
            }
            vm.finishGalleryFlight(z)
            return@LaunchedEffect
        }

        if (z.startPose == null) {
            withFrameNanos { }
            z.closeCoverDrawn.complete(Unit)
            snapshotFlow { vm.screen == Screen.GALLERY || vm.activeOpeningFlight != null }.first { it }
        }

        val paceDiv = pace.coerceIn(0.25f, 4f)
        val firstNs = withFrameNanos { it }
        var forceDismiss = false
        var lastTick = engine.stepClose(firstNs, paceDiv, false)
        z.lastRawT = lastTick.rawT
        clock.rawT = lastTick.rawT

        while (!lastTick.done) {
            val nowNs = withFrameNanos { it }
            val stackChanged = vm.screen == Screen.GALLERY && vm.openStack?.dir?.path != z.fromStackPath
            if (stackChanged) forceDismiss = true
            val visKey = "${z.fromStackPath.orEmpty()}|${z.folderName.orEmpty()}"
            val offScreen = vm.screen == Screen.GALLERY &&
                !forceDismiss &&
                z.folderName != null &&
                lastTick.rawT > 0.05f &&
                visKey !in vm.visibleThumbKeys

            val tick = engine.stepClose(nowNs, paceDiv, forceDismiss || offScreen)
            lastTick = tick
            z.lastRawT = tick.rawT
            clock.rawT = tick.rawT
            clock.dismissAlpha = tick.dismissAlpha
        }

        z.landed = true
        if (clock.dismissAlpha > 0.01f && backdrop.snapHasHoles && vm.activeOpeningFlight != null && openBackdrop.backdropFade < 0.99f) {
            snapshotFlow { vm.activeOpeningFlight == null || openBackdrop.backdropFade >= 0.99f }.first { it }
        }

        vm.finishGalleryFlight(z)
    }

    val density = LocalDensity.current
    val canvasPlace = z.canvas
    val aspectW = (if (z.picturePreTurned && odd) canvasPlace.size.height else canvasPlace.size.width).coerceAtLeast(1f)
    val aspectH = (if (z.picturePreTurned && odd) canvasPlace.size.width else canvasPlace.size.height).coerceAtLeast(1f)
    val fitK = minOf(winW / aspectW, winH / aspectH).coerceAtMost(1f)
    val layWdp = with(density) { (aspectW * fitK).coerceAtLeast(1f).toDp() }
    val layHdp = with(density) { (aspectH * fitK).coerceAtLeast(1f).toDp() }
    val lastGoodCellRef = remember(z.id) { arrayOf(z.cell) }

    if (z.artboardItems.size > 1) {
        MultiArtboardClosingFlight(
            vm = vm,
            z = z,
            engine = engine,
            clock = clock,
            openBackdrop = openBackdrop,
            rootOriginRef = rootOriginRef,
            winW = winW,
            winH = winH,
            densityPx = densityPx,
        )
        return
    }

    // Pure-Rust Closing 3D Artwork Card
    Box(
        Modifier
            .size(layWdp, layHdp)
            .graphicsLayer {
                val lw = size.width.coerceAtLeast(1f)
                val lh = size.height.coerceAtLeast(1f)
                val orig = rootOriginRef[0]
                val sameStack = vm.openStack?.dir?.path == z.fromStackPath
                val visKey = "${z.fromStackPath.orEmpty()}|${z.folderName.orEmpty()}"
                val rawCell = if (vm.screen == Screen.GALLERY && sameStack && z.folderName != null && visKey in vm.visibleThumbKeys) {
                    val targetRatio = (z.cell.width / z.cell.height.coerceAtLeast(1f)).coerceAtLeast(0.01f)
                    val updated = vm.thumbBoxAt[z.folderName]?.let { fittedIn(it, targetRatio) }
                        ?: vm.thumbAt[z.folderName]
                        ?: lastGoodCellRef[0]
                    lastGoodCellRef[0] = updated
                    updated
                } else {
                    lastGoodCellRef[0]
                }
                val cell = rawCell.translate(-orig)
                val f = engine.evalCloseCard(
                    rawT = clock.rawT,
                    dismissAlpha = clock.dismissAlpha,
                    openOwnerActive = openBackdrop.ownerId != -1L,
                    openBackdropFade = openBackdrop.backdropFade,
                    liveBgProgress = vm.zoomBgProgress,
                    winW = winW,
                    winH = winH,
                    density = densityPx,
                    cellL = cell.left,
                    cellT = cell.top,
                    cellR = cell.right,
                    cellB = cell.bottom,
                    canvasCx = canvasPlace.centre.x - orig.x,
                    canvasCy = canvasPlace.centre.y - orig.y,
                    canvasW = canvasPlace.size.width,
                    canvasH = canvasPlace.size.height,
                    canvasAngleRad = canvasPlace.angle,
                    canvasMirrored = canvasPlace.mirrored,
                    turns = z.turns,
                    picturePreTurned = z.picturePreTurned,
                    hasStartPose = startPose != null,
                    spCx = startPose?.centerX ?: 0f,
                    spCy = startPose?.centerY ?: 0f,
                    spW = startPose?.width ?: 0f,
                    spH = startPose?.height ?: 0f,
                    spRotX = startPose?.rotX ?: 0f,
                    spRotY = startPose?.rotY ?: 0f,
                    spRotZ = startPose?.rotZ ?: 0f,
                    spCornerPx = startPose?.cornerPx ?: 0f,
                    spMirrorX = startPose?.mirrorX ?: 1f,
                )

                alpha = f.alpha
                val lp = z.livePose
                lp.centerX = f.centerX
                lp.centerY = f.centerY
                lp.width = f.width
                lp.height = f.height
                lp.rotX = f.rotX
                lp.rotY = f.rotY
                lp.rotZ = f.rotZ
                lp.cornerPx = f.screenCornerPx
                lp.mirrorX = f.mirrorX
                lp.bgProgress = vm.zoomBgProgress
                lp.valid = true

                if (f.alpha <= 0.004f) {
                    renderEffect = null
                    return@graphicsLayer
                }

                val sx = (f.width / lw).coerceAtLeast(0.01f)
                val sy = (f.height / lh).coerceAtLeast(0.01f)
                val avgScale = (sx + sy) * 0.5f
                val localCornerPx = (f.screenCornerPx / avgScale).coerceIn(0f, minOf(lw, lh) * 0.48f)

                scaleX = sx * f.mirrorX
                scaleY = sy
                translationX = f.centerX - lw * 0.5f
                translationY = f.centerY - lh * 0.5f
                rotationX = f.rotX
                rotationY = f.rotY
                rotationZ = f.rotZ
                cameraDistance = WIDE_CAMERA_DISTANCE * this.density
                transformOrigin = TransformOrigin.Center
                renderEffect = null
                val shouldClip = localCornerPx > 1f
                clip = shouldClip
                if (shouldClip) {
                    shape = CornerShapeCache.get(localCornerPx)
                }
            }
            .background(Color.White),
    ) {
        val pic = z.picture
        if (pic != null) {
            val painter = remember(pic) { BitmapPainter(pic, filterQuality = FilterQuality.Medium) }
            Image(
                painter = painter,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

// =========================================================================
// Multi-Artboard Per-Thumbnail Flights (HyperOS Folder <-> World-Space)
// =========================================================================

private class TileBlurCache {
    var lastRx: Float = -1f
    var lastRy: Float = -1f
    var effect: androidx.compose.ui.graphics.RenderEffect? = null

    fun get(rx: Float, ry: Float): androidx.compose.ui.graphics.RenderEffect? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        if (rx <= 0.45f && ry <= 0.45f) {
            lastRx = -1f
            lastRy = -1f
            effect = null
            return null
        }
        val crx = rx.coerceIn(0.5f, 96f)
        val cry = ry.coerceIn(0.5f, 96f)
        if (effect != null && abs(crx - lastRx) < 0.45f && abs(cry - lastRy) < 0.45f) {
            return effect
        }
        lastRx = crx
        lastRy = cry
        effect = RenderEffect.createBlurEffect(crx, cry, Shader.TileMode.DECAL).asComposeRenderEffect()
        return effect
    }
}

@Composable
private fun MultiArtboardOpeningFlight(
    vm: CanvasViewModel,
    z: CanvasViewModel.GalleryZoom,
    engine: RustFlightEngine,
    clock: FlightClock,
    rootOriginRef: Array<Offset>,
    winW: Float,
    winH: Float,
    densityPx: Float,
) {
    val items = z.artboardItems
    val totalCount = z.artboardTotalCount.coerceAtLeast(items.size)
    val activeItem = items.firstOrNull { it.isActive } ?: items.first()
    val cols = if (totalCount <= 4) 2 else 3
    val maxFolderSlots = cols * cols
    val density = LocalDensity.current
    val isLight = Pc.light
    val folderBg = if (isLight) Color(0xD6DFE2E8) else Color(0xD42E3038)
    val folderEdge = if (isLight) Color(0xAAFFFFFF) else Color(0x36FFFFFF)

    // 1. HyperOS folder shell smoothly expands & fades away
    val shellLayDp = with(density) { z.cell.width.coerceAtLeast(1f).toDp() }
    val shellLayHDp = with(density) { z.cell.height.coerceAtLeast(1f).toDp() }
    Box(
        Modifier
            .size(shellLayDp, shellLayHDp)
            .zIndex(0.5f)
            .graphicsLayer {
                val orig = rootOriginRef[0]
                val cell = z.cell.translate(-orig)
                val sf = engine.evalMultiOpenShell(
                    rawT = clock.rawT,
                    cardHandoff = clock.cardHandoff,
                    startBgProgress = z.startBgProgress,
                    winW = winW,
                    winH = winH,
                    cellL = cell.left,
                    cellT = cell.top,
                    cellR = cell.right,
                    cellB = cell.bottom,
                )
                alpha = sf.alpha
                if (sf.alpha <= 0.004f) return@graphicsLayer
                scaleX = sf.width / size.width.coerceAtLeast(1f)
                scaleY = sf.height / size.height.coerceAtLeast(1f)
                translationX = sf.centerX - size.width * 0.5f
                translationY = sf.centerY - size.height * 0.5f
                transformOrigin = TransformOrigin.Center
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(SmoothRoundedCornerShape(20.dp))
                .background(folderBg),
        )
    }

    // 2. Each artboard thumbnail evaluated once per frame in pure Rust (cached for inner clip + aspect-fill)
    val shownItems = remember(items, maxFolderSlots) {
        items.filterIndexed { idx, it -> idx < maxFolderSlots || it.isActive }
    }
    for (item in shownItems) {
        val ratio = (item.boardW.toFloat() / item.boardH.toFloat().coerceAtLeast(1f)).coerceIn(0.15f, 6f)
        val baseSide = minOf(winW, winH) * 0.55f
        val layW = (if (ratio >= 1f) baseSide else baseSide * ratio).coerceAtLeast(48f)
        val layH = (if (ratio >= 1f) baseSide / ratio else baseSide).coerceAtLeast(48f)
        val layWdp = with(density) { layW.toDp() }
        val layHdp = with(density) { layH.toDp() }
        val inFolderGrid = item.tileIndex < maxFolderSlots && items.indexOf(item) < maxFolderSlots
        val blurCache = remember(z.id, item.boardId) { TileBlurCache() }
        val frameCache = remember(z.id, item.boardId) { FloatArray(3) }

        Box(
            Modifier
                .size(layWdp, layHdp)
                .zIndex(if (item.isActive) 2f else 1f)
                .graphicsLayer {
                    val lw = size.width.coerceAtLeast(1f)
                    val lh = size.height.coerceAtLeast(1f)
                    val orig = rootOriginRef[0]
                    val folderLocal = z.cell.translate(-orig)
                    val cp = z.canvas
                    val f = engine.evalMultiOpenTile(
                        rawT = clock.rawT,
                        cardHandoff = clock.cardHandoff,
                        startBgProgress = z.startBgProgress,
                        winW = winW,
                        winH = winH,
                        density = densityPx,
                        origX = orig.x,
                        origY = orig.y,
                        folderL = folderLocal.left,
                        folderT = folderLocal.top,
                        folderR = folderLocal.right,
                        folderB = folderLocal.bottom,
                        totalCount = totalCount,
                        tileIndex = item.tileIndex,
                        inFolderGrid = inFolderGrid,
                        isActive = item.isActive,
                        itemX = item.boardX,
                        itemY = item.boardY,
                        itemW = item.boardW.toFloat(),
                        itemH = item.boardH.toFloat(),
                        activeX = activeItem.boardX,
                        activeY = activeItem.boardY,
                        activeW = activeItem.boardW.toFloat(),
                        activeH = activeItem.boardH.toFloat(),
                        canvasCx = cp.centre.x,
                        canvasCy = cp.centre.y,
                        canvasW = cp.size.width,
                        canvasH = cp.size.height,
                        canvasAngleRad = cp.angle,
                        canvasMirrored = cp.mirrored,
                    )
                    frameCache[0] = f.width
                    frameCache[1] = f.height
                    frameCache[2] = f.screenCornerPx
                    alpha = f.alpha

                    if (item.isActive) {
                        val lp = z.livePose
                        lp.centerX = f.centerX
                        lp.centerY = f.centerY
                        lp.width = f.width
                        lp.height = f.height
                        lp.rotX = f.rotX
                        lp.rotY = f.rotY
                        lp.rotZ = f.rotZ
                        lp.cornerPx = f.screenCornerPx
                        lp.mirrorX = f.mirrorX
                        lp.bgProgress = vm.zoomBgProgress
                        lp.valid = true
                    }

                    if (f.alpha <= 0.004f) {
                        renderEffect = null
                        return@graphicsLayer
                    }

                    val sx = (f.width / lw).coerceAtLeast(0.01f)
                    val sy = (f.height / lh).coerceAtLeast(0.01f)
                    scaleX = sx * f.mirrorX
                    scaleY = sy
                    translationX = f.centerX - lw * 0.5f
                    translationY = f.centerY - lh * 0.5f
                    rotationX = f.rotX
                    rotationY = f.rotY
                    rotationZ = f.rotZ
                    cameraDistance = WIDE_CAMERA_DISTANCE * this.density
                    transformOrigin = TransformOrigin.Center
                    renderEffect = if (f.blurPx > 0.4f) {
                        blurCache.get(f.blurPx / sx, f.blurPx / sy)
                    } else {
                        null
                    }
                    clip = false
                },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val _t = clock.rawT
                        val cardW = frameCache[0]
                        val cardH = frameCache[1]
                        if (cardW <= 0f || cardH <= 0f || _t < 0f) return@graphicsLayer
                        val lw = size.width.coerceAtLeast(1f)
                        val lh = size.height.coerceAtLeast(1f)
                        val avgScale = ((cardW / lw) + (cardH / lh)) * 0.5f
                        val localCornerPx = (frameCache[2] / avgScale.coerceAtLeast(0.01f)).coerceIn(0f, minOf(lw, lh) * 0.48f)
                        val shouldClip = localCornerPx > 0.8f
                        clip = shouldClip
                        if (shouldClip) shape = CornerShapeCache.get(localCornerPx)
                    }
                    .background(Color.White),
            ) {
                val pic = item.picture
                if (pic != null) {
                    val painter = remember(pic) { BitmapPainter(pic, filterQuality = FilterQuality.Medium) }
                    Image(
                        painter = painter,
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val _t = clock.rawT
                                val cardW = frameCache[0]
                                val cardH = frameCache[1]
                                if (cardW <= 0f || cardH <= 0f || _t < 0f) return@graphicsLayer
                                val lw = size.width.coerceAtLeast(1f)
                                val lh = size.height.coerceAtLeast(1f)
                                val sx = (cardW / lw).coerceAtLeast(0.01f)
                                val sy = (cardH / lh).coerceAtLeast(0.01f)
                                val u = maxOf(sx, sy)
                                scaleX = u / sx
                                scaleY = u / sy
                                transformOrigin = TransformOrigin.Center
                            },
                    )
                }
            }
        }
    }
}

@Composable
private fun MultiArtboardClosingFlight(
    vm: CanvasViewModel,
    z: CanvasViewModel.GalleryZoom,
    engine: RustFlightEngine,
    clock: FlightClock,
    openBackdrop: OpenBackdropState,
    rootOriginRef: Array<Offset>,
    winW: Float,
    winH: Float,
    densityPx: Float,
) {
    val items = z.artboardItems
    val totalCount = z.artboardTotalCount.coerceAtLeast(items.size)
    val activeItem = items.firstOrNull { it.isActive } ?: items.first()
    val cols = if (totalCount <= 4) 2 else 3
    val maxFolderSlots = cols * cols
    val density = LocalDensity.current
    val isLight = Pc.light
    val folderBg = if (isLight) Color(0xD6DFE2E8) else Color(0xD42E3038)
    val folderEdge = if (isLight) Color(0xAAFFFFFF) else Color(0x36FFFFFF)
    val lastGoodCellRef = remember(z.id) { arrayOf(z.cell) }
    val interruptedT = z.interruptFromOpenT

    fun liveFolderRect(orig: Offset): androidx.compose.ui.geometry.Rect {
        val sameStack = vm.openStack?.dir?.path == z.fromStackPath
        val visKey = "${z.fromStackPath.orEmpty()}|${z.folderName.orEmpty()}"
        val rawCell = if (vm.screen == Screen.GALLERY && sameStack && z.folderName != null && visKey in vm.visibleThumbKeys) {
            val updated = vm.thumbAt[z.folderName]
                ?: vm.thumbBoxAt[z.folderName]?.let { fittedIn(it, 1f) }
                ?: lastGoodCellRef[0]
            lastGoodCellRef[0] = updated
            updated
        } else {
            lastGoodCellRef[0]
        }
        return rawCell.translate(-orig)
    }

    // 1. HyperOS folder shell fades in smoothly behind the landing artboard tiles
    val shellLayDp = with(density) { z.cell.width.coerceAtLeast(1f).toDp() }
    val shellLayHDp = with(density) { z.cell.height.coerceAtLeast(1f).toDp() }
    Box(
        Modifier
            .size(shellLayDp, shellLayHDp)
            .zIndex(0.5f)
            .graphicsLayer {
                val orig = rootOriginRef[0]
                val folderLocal = liveFolderRect(orig)
                val sf = engine.evalMultiCloseShell(
                    rawT = clock.rawT,
                    dismissAlpha = clock.dismissAlpha,
                    openOwnerActive = openBackdrop.ownerId != -1L,
                    openBackdropFade = openBackdrop.backdropFade,
                    liveBgProgress = vm.zoomBgProgress,
                    interrupted = interruptedT >= 0f,
                    winW = winW,
                    winH = winH,
                    folderL = folderLocal.left,
                    folderT = folderLocal.top,
                    folderR = folderLocal.right,
                    folderB = folderLocal.bottom,
                )
                alpha = sf.alpha
                if (sf.alpha <= 0.004f) return@graphicsLayer
                scaleX = sf.width / size.width.coerceAtLeast(1f)
                scaleY = sf.height / size.height.coerceAtLeast(1f)
                translationX = sf.centerX - size.width * 0.5f
                translationY = sf.centerY - size.height * 0.5f
                transformOrigin = TransformOrigin.Center
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(SmoothRoundedCornerShape(20.dp))
                .background(folderBg),
        )
    }

    // 2. Each artboard tile evaluated once per frame in pure Rust (cached for inner clip + aspect-fill)
    val shownItems = remember(items, maxFolderSlots) {
        items.filterIndexed { idx, it -> idx < maxFolderSlots || it.isActive }
    }
    for (item in shownItems) {
        val ratio = (item.boardW.toFloat() / item.boardH.toFloat().coerceAtLeast(1f)).coerceIn(0.15f, 6f)
        val baseSide = minOf(winW, winH) * 0.55f
        val layW = (if (ratio >= 1f) baseSide else baseSide * ratio).coerceAtLeast(48f)
        val layH = (if (ratio >= 1f) baseSide / ratio else baseSide).coerceAtLeast(48f)
        val layWdp = with(density) { layW.toDp() }
        val layHdp = with(density) { layH.toDp() }
        val inFolderGrid = item.tileIndex < maxFolderSlots && items.indexOf(item) < maxFolderSlots
        val blurCache = remember(z.id, item.boardId) { TileBlurCache() }
        val frameCache = remember(z.id, item.boardId) { FloatArray(3) }

        Box(
            Modifier
                .size(layWdp, layHdp)
                .zIndex(if (item.isActive) 2f else 1f)
                .graphicsLayer {
                    val lw = size.width.coerceAtLeast(1f)
                    val lh = size.height.coerceAtLeast(1f)
                    val orig = rootOriginRef[0]
                    val folderLocal = liveFolderRect(orig)
                    val initFolderLocal = z.cell.translate(-orig)
                    val cp = z.canvas
                    val f = engine.evalMultiCloseTile(
                        rawT = clock.rawT,
                        dismissAlpha = clock.dismissAlpha,
                        openOwnerActive = openBackdrop.ownerId != -1L,
                        openBackdropFade = openBackdrop.backdropFade,
                        liveBgProgress = vm.zoomBgProgress,
                        startBgProgress = z.startBgProgress,
                        interruptedT = interruptedT,
                        winW = winW,
                        winH = winH,
                        density = densityPx,
                        origX = orig.x,
                        origY = orig.y,
                        folderL = folderLocal.left,
                        folderT = folderLocal.top,
                        folderR = folderLocal.right,
                        folderB = folderLocal.bottom,
                        initFolderL = initFolderLocal.left,
                        initFolderT = initFolderLocal.top,
                        initFolderR = initFolderLocal.right,
                        initFolderB = initFolderLocal.bottom,
                        totalCount = totalCount,
                        tileIndex = item.tileIndex,
                        inFolderGrid = inFolderGrid,
                        isActive = item.isActive,
                        itemX = item.boardX,
                        itemY = item.boardY,
                        itemW = item.boardW.toFloat(),
                        itemH = item.boardH.toFloat(),
                        activeX = activeItem.boardX,
                        activeY = activeItem.boardY,
                        activeW = activeItem.boardW.toFloat(),
                        activeH = activeItem.boardH.toFloat(),
                        canvasCx = cp.centre.x,
                        canvasCy = cp.centre.y,
                        canvasW = cp.size.width,
                        canvasH = cp.size.height,
                        canvasAngleRad = cp.angle,
                        canvasMirrored = cp.mirrored,
                    )
                    frameCache[0] = f.width
                    frameCache[1] = f.height
                    frameCache[2] = f.screenCornerPx
                    alpha = f.alpha

                    if (item.isActive) {
                        val lp = z.livePose
                        lp.centerX = f.centerX
                        lp.centerY = f.centerY
                        lp.width = f.width
                        lp.height = f.height
                        lp.rotX = f.rotX
                        lp.rotY = f.rotY
                        lp.rotZ = f.rotZ
                        lp.cornerPx = f.screenCornerPx
                        lp.mirrorX = f.mirrorX
                        lp.bgProgress = vm.zoomBgProgress
                        lp.valid = true
                    }

                    if (f.alpha <= 0.004f) {
                        renderEffect = null
                        return@graphicsLayer
                    }

                    val sx = (f.width / lw).coerceAtLeast(0.01f)
                    val sy = (f.height / lh).coerceAtLeast(0.01f)
                    scaleX = sx * f.mirrorX
                    scaleY = sy
                    translationX = f.centerX - lw * 0.5f
                    translationY = f.centerY - lh * 0.5f
                    rotationX = f.rotX
                    rotationY = f.rotY
                    rotationZ = f.rotZ
                    cameraDistance = WIDE_CAMERA_DISTANCE * this.density
                    transformOrigin = TransformOrigin.Center
                    renderEffect = if (f.blurPx > 0.4f) {
                        blurCache.get(f.blurPx / sx, f.blurPx / sy)
                    } else {
                        null
                    }
                    clip = false
                },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val _t = clock.rawT
                        val _bg = vm.zoomBgProgress
                        val cardW = frameCache[0]
                        val cardH = frameCache[1]
                        if (cardW <= 0f || cardH <= 0f || _t < 0f || _bg < -1f) return@graphicsLayer
                        val lw = size.width.coerceAtLeast(1f)
                        val lh = size.height.coerceAtLeast(1f)
                        val avgScale = ((cardW / lw) + (cardH / lh)) * 0.5f
                        val localCornerPx = (frameCache[2] / avgScale.coerceAtLeast(0.01f)).coerceIn(0f, minOf(lw, lh) * 0.48f)
                        val shouldClip = localCornerPx > 0.8f
                        clip = shouldClip
                        if (shouldClip) shape = CornerShapeCache.get(localCornerPx)
                    }
                    .background(Color.White),
            ) {
                val pic = item.picture
                if (pic != null) {
                    val painter = remember(pic) { BitmapPainter(pic, filterQuality = FilterQuality.Medium) }
                    Image(
                        painter = painter,
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val _t = clock.rawT
                                val _bg = vm.zoomBgProgress
                                val cardW = frameCache[0]
                                val cardH = frameCache[1]
                                if (cardW <= 0f || cardH <= 0f || _t < 0f || _bg < -1f) return@graphicsLayer
                                val lw = size.width.coerceAtLeast(1f)
                                val lh = size.height.coerceAtLeast(1f)
                                val sx = (cardW / lw).coerceAtLeast(0.01f)
                                val sy = (cardH / lh).coerceAtLeast(0.01f)
                                val u = maxOf(sx, sy)
                                scaleX = u / sx
                                scaleY = u / sy
                                transformOrigin = TransformOrigin.Center
                            },
                    )
                }
            }
        }
    }
}
