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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.geometry.Size
import androidx.compose.runtime.mutableIntStateOf
import kotlin.math.roundToInt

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

private fun bgScaleFor(bgP: Float): Float = zLerp(1f, BG_RECESSED_SCALE, bgP.coerceIn(0f, 1f))
private fun bgDimFor(bgP: Float, isLight: Boolean): Float = (if (isLight) BG_DIM_LIGHT else BG_DIM_DARK) * bgP.coerceIn(0f, 1f)

// Simple unified Bezier graphs: Size & Position flow smoothly alongside the 3-keyframe tilt
private val OpenSizeGraph = CubicBezierEasing(0.38f, 0.00f, 0.42f, 1.00f)
private val OpenPosGraph = CubicBezierEasing(0.38f, 0.00f, 0.42f, 1.00f)
private val CloseSizeGraph = CubicBezierEasing(0.38f, 0.00f, 0.42f, 1.00f)
private val ClosePosGraph = CubicBezierEasing(0.38f, 0.00f, 0.42f, 1.00f)
private val RevealMaskGraph = CubicBezierEasing(0.42f, 0.00f, 0.58f, 1.00f)
private val UiEmergeGraph = CubicBezierEasing(0.35f, 0.00f, 0.25f, 1.00f)

// Value Graph 3-keyframe: KF1 (0.0 -> 0) -> KF2 (0.24 -> peak) -> KF3 (1.0 -> 0)
private const val TILT_PEAK_T = 0.24f
private val TiltRiseGraph = CubicBezierEasing(0.02f, 0.00f, 0.23f, 1.00f)
private val TiltFallGraph = CubicBezierEasing(0.32f, 0.00f, 0.72f, 1.00f)

private fun closeElasticProgress(t: Float): Float {
    val c = (t / CLOSE_MOVE_END_T).coerceIn(0f, 1f)
    val inv = 1f - c
    return 1f - inv * inv * inv // easeOutCubic: arrives at thumbnail slot by t=CLOSE_MOVE_END_T
}

private fun closeElasticDipWave(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    val inv = 1f - c
    // C1-smooth asymmetric bell (peak 1.0 at t=0.40, long gentle recovery tail from 0.40 -> 1.00, zero bounce > 1.0)
    return (c * c * inv * inv * inv) / 0.03456f
}

private fun closeElasticDepth(fromW: Float, fromH: Float, cellW: Float, cellH: Float, isInterrupt: Boolean): Float {
    val ref = minOf(cellW, cellH).coerceAtLeast(1f)
    val excess = maxOf(fromW - cellW, fromH - cellH)
    if (excess <= 0f) return 0f
    val span = if (isInterrupt) ref * 2.5f else ref
    return (excess / span).coerceIn(0f, 1f)
}

private fun closeElasticSize(
    t: Float,
    fromW: Float,
    fromH: Float,
    cellW: Float,
    cellH: Float,
    depth: Float,
): Pair<Float, Float> {
    val c = t.coerceIn(0f, 1f)
    val e = closeElasticProgress(c)
    val w = closeElasticDipWave(c) * CLOSE_ELASTIC_DIP * depth
    val minW = minOf(fromW, cellW * 0.60f).coerceAtLeast(1f)
    val minH = minOf(fromH, cellH * 0.60f).coerceAtLeast(1f)
    val curW = (zLerp(fromW, cellW, e) - cellW * w).coerceAtLeast(minW)
    val curH = (zLerp(fromH, cellH, e) - cellH * w).coerceAtLeast(minH)
    return curW to curH
}

private fun smoothThreeKeyBell(t: Float, peakT: Float = TILT_PEAK_T): Float {
    val c = t.coerceIn(0f, 1f)
    val p = peakT.coerceIn(0.05f, 0.95f)
    return if (c <= p) {
        TiltRiseGraph.transform(c / p)
    } else {
        1f - TiltFallGraph.transform((c - p) / (1f - p))
    }
}

private const val OPEN_DURATION_SEC = 0.48f
private const val CLOSE_DURATION_SEC = 0.72f
// Simple single-dip elastic close (slow calm recovery from ~0.83x -> 1.00x over ~360 ms; 0f = non-elastic)
private const val CLOSE_ELASTIC_DIP = 0.20f
private const val CLOSE_MOVE_END_T = 0.55f
private const val REVEAL_START_T = 0.35f
private const val REVEAL_DURATION_SEC = 0.31f
private const val WIDE_CAMERA_DISTANCE = 4.5f

// 3D tilt intensity (mudah di-tweak; nilai lebih besar = perspektif lebih tegas)
private const val OPEN_TILT_X_DEG = 30.0f
private const val OPEN_TILT_Y_DEG = 12.0f
private const val OPEN_INTERRUPT_TILT_X_DEG = 22.0f
private const val OPEN_INTERRUPT_TILT_Y_DEG = 11.0f
private const val CLOSE_TILT_X_DEG = 26.0f
private const val CLOSE_TILT_Y_DEG = 11.0f
private const val CLOSE_INTERRUPT_TILT_X_DEG = 18.0f
private const val CLOSE_INTERRUPT_TILT_Y_DEG = 10.0f
private const val TILT_SHADOW_ALPHA = 0.30f
private const val TILT_SHADOW_OFFSET_DP = 12f

// Quantized cache for card corner shapes (avoids per-frame RoundedCornerShape allocations)
private object CornerShapeCache {
    private const val STEP = 2f
    private const val MAX_BUCKET = 256
    private val cache = arrayOfNulls<RoundedCornerShape>(MAX_BUCKET + 1)

    fun get(px: Float): RoundedCornerShape {
        val bucket = (px / STEP).roundToInt().coerceIn(0, MAX_BUCKET)
        return cache[bucket] ?: RoundedCornerShape(bucket * STEP).also { cache[bucket] = it }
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

    // Persistent unified spring controller: stays alive across all spam cycles, sleeps at 0% CPU when settled.
    LaunchedEffect(Unit) {
        var pos = if (vm.screen == Screen.CANVAS) 1f else 0f
        var vel = 0f
        vm.zoomBgProgress = pos

        while (true) {
            val targetNow = if (vm.activeOpeningFlight != null || vm.screen == Screen.CANVAS) 1f else 0f
            if (abs(targetNow - pos) < 0.001f && abs(vel) < 0.006f) {
                if (pos != targetNow) {
                    pos = targetNow
                    vm.zoomBgProgress = pos
                }
                vel = 0f
                snapshotFlow {
                    val t = if (vm.activeOpeningFlight != null || vm.screen == Screen.CANVAS) 1f else 0f
                    abs(t - pos) >= 0.001f
                }.first { it }
            }

            val pace = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
            if (pace <= 0.01f) {
                val t = if (vm.activeOpeningFlight != null || vm.screen == Screen.CANVAS) 1f else 0f
                pos = t
                vel = 0f
                vm.zoomBgProgress = pos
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
                val omega = if (target > pos) 13.5f else 11.5f
                val accel = omega * omega * (target - pos) - 2f * omega * vel
                vel += accel * dt
                val next = pos + vel * dt
                pos = when {
                    next <= 0f -> {
                        if (vel < 0f) vel = 0f
                        0f
                    }
                    next >= 1f -> {
                        if (vel > 0f) vel = 0f
                        1f
                    }
                    else -> next
                }
                vm.zoomBgProgress = pos

                if (abs(target - pos) < 0.001f && abs(vel) < 0.008f) {
                    pos = target
                    vel = 0f
                    vm.zoomBgProgress = pos
                    break
                }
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

        // Layer 1: Keep cached gallery backdrop solidly mounted on CANVAS both during opening
        // and during mid-open interrupt reverse-close so the black SurfaceView can never flash through.
        val hasReverseClose = openingFlight == null && flights.any { !it.opening && it.startPose != null }
        if (vm.screen == Screen.CANVAS) {
            if (openingFlight != null) {
                OpeningBackdropLayer(
                    vm = vm,
                    z = openingFlight,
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
        // Filter sebelum loop supaya key(f.id) menjadi panggilan terluar (tanpa if pembungkus),
        // sehingga Compose tidak pernah dispose/reset kartu lain ke t=0f saat flight lebih awal selesai.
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
        if (openingFlight != null) {
            key(openingFlight.id) {
                Box(Modifier.fillMaxSize().zIndex(100f)) {
                    OpeningFlightCard(
                        vm = vm,
                        z = openingFlight,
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
                    // Wipe-only RenderEffect (never chained with blur — blur is pre-baked at 1/4 res)
                    renderEffect = if (fade < 0.996f) {
                        val t = openBackdrop.rawT.coerceIn(0f, 1f)
                        val uSize = OpenSizeGraph.transform(t)
                        val orig = rootOriginRef[0]
                        val cell = z.cell.translate(-orig)
                        val startScale = bgScaleFor(z.startBgProgress)
                        val winCenter = Offset(winW * 0.5f, winH * 0.5f)
                        val baseStartW = (if (!z.picturePreTurned && odd) cell.height else cell.width).coerceAtLeast(1f) * startScale
                        val baseStartH = (if (!z.picturePreTurned && odd) cell.width else cell.height).coerceAtLeast(1f) * startScale
                        val startW = (startPose?.width ?: baseStartW).coerceAtLeast(1f)
                        val startH = (startPose?.height ?: baseStartH).coerceAtLeast(1f)
                        val endW = (if (z.picturePreTurned && odd) canvasPlace.size.height else canvasPlace.size.width).coerceAtLeast(1f)
                        val endH = (if (z.picturePreTurned && odd) canvasPlace.size.width else canvasPlace.size.height).coerceAtLeast(1f)
                        val isZoomedOpen = startPose == null && (endW > winW * 1.02f || endH > winH * 1.02f)
                        val uPos = if (isZoomedOpen) uSize else OpenPosGraph.transform(t)
                        val cardW = zLerp(startW, endW, uSize).coerceAtLeast(1f)
                        val cardH = zLerp(startH, endH, uSize).coerceAtLeast(1f)
                        val baseStartCenter = winCenter + (cell.center - winCenter) * startScale
                        val startCenter = if (startPose != null) Offset(startPose.centerX, startPose.centerY) else baseStartCenter
                        val curCenter = lerp(startCenter, canvasPlace.centre - orig, uPos)

                        val maskE = RevealMaskGraph.transform(rev)
                        val featherPx = zLerp(76f, 118f, maskE) * densityPx
                        val inset = minOf(cardW, cardH) * 0.10f
                        val cLeft = curCenter.x - cardW * 0.5f + inset
                        val cTop = curCenter.y - cardH * 0.5f + inset
                        val cRight = curCenter.x + cardW * 0.5f - inset
                        val cBottom = curCenter.y + cardH * 0.5f - inset

                        val mLeft = zLerp(cLeft, -featherPx, maskE)
                        val mTop = zLerp(cTop, -featherPx, maskE)
                        val mRight = zLerp(cRight, winW + featherPx, maskE)
                        val mBottom = zLerp(cBottom, winH + featherPx, maskE)
                        val mCorner = zLerp(44f, 16f, maskE) * densityPx
                        val liveValid = vm.session != null && !vm.isLeaving && vm.activeOpeningFlight === z && vm.isArtworkOpen(z.folderName)
                        val wipeStrength = if (!liveValid || rev <= 0.004f) 0f else zSmoothstep(0.0f, 0.45f, rev)

                        FeatherWipeEffect.buildPlatformEffect(
                            shaderObj = wipeShader!!,
                            left = mLeft,
                            top = mTop,
                            right = mRight,
                            bottom = mBottom,
                            corner = mCorner,
                            feather = featherPx,
                            wipeStrength = wipeStrength,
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

                // API < 33 fallback: feathered DST_OUT punch with fade-in
                val rev = openBackdrop.revealP.coerceIn(0f, 1f)
                val liveValid = vm.session != null && !vm.isLeaving && vm.activeOpeningFlight === z && vm.isArtworkOpen(z.folderName)
                if (!useAgsl && liveValid && rev > 0.004f) {
                    val t = openBackdrop.rawT.coerceIn(0f, 1f)
                    val uSize = OpenSizeGraph.transform(t)
                    val orig = rootOriginRef[0]
                    val cell = z.cell.translate(-orig)
                    val startScale = bgScaleFor(z.startBgProgress)
                    val winCenter = Offset(winW * 0.5f, winH * 0.5f)
                    val baseStartW = (if (!z.picturePreTurned && odd) cell.height else cell.width).coerceAtLeast(1f) * startScale
                    val baseStartH = (if (!z.picturePreTurned && odd) cell.width else cell.height).coerceAtLeast(1f) * startScale
                    val startW = (startPose?.width ?: baseStartW).coerceAtLeast(1f)
                    val startH = (startPose?.height ?: baseStartH).coerceAtLeast(1f)
                    val endW = (if (z.picturePreTurned && odd) canvasPlace.size.height else canvasPlace.size.width).coerceAtLeast(1f)
                    val endH = (if (z.picturePreTurned && odd) canvasPlace.size.width else canvasPlace.size.height).coerceAtLeast(1f)
                    val isZoomedOpen = startPose == null && (endW > winW * 1.02f || endH > winH * 1.02f)
                    val uPos = if (isZoomedOpen) uSize else OpenPosGraph.transform(t)
                    val cardW = zLerp(startW, endW, uSize).coerceAtLeast(1f)
                    val cardH = zLerp(startH, endH, uSize).coerceAtLeast(1f)
                    val baseStartCenter = winCenter + (cell.center - winCenter) * startScale
                    val startCenter = if (startPose != null) Offset(startPose.centerX, startPose.centerY) else baseStartCenter
                    val curCenter = lerp(startCenter, canvasPlace.centre - orig, uPos)

                    val maskE = RevealMaskGraph.transform(rev)
                    val pad = 72f * densityPx
                    val mLeft = zLerp(curCenter.x - cardW * 0.45f, -pad, maskE)
                    val mTop = zLerp(curCenter.y - cardH * 0.45f, -pad, maskE)
                    val mRight = zLerp(curCenter.x + cardW * 0.45f, size.width + pad, maskE)
                    val mBottom = zLerp(curCenter.y + cardH * 0.45f, size.height + pad, maskE)
                    val mCorner = zLerp(40f, 16f, maskE) * densityPx
                    val wipeAlpha = (zSmoothstep(0.0f, 0.45f, rev) * 255f).roundToInt().coerceIn(0, 255)

                    fallbackPunchPaint.color = android.graphics.Color.argb(wipeAlpha, 255, 255, 255)
                    fallbackRectF.set(mLeft, mTop, mRight, mBottom)
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawRoundRect(fallbackRectF, mCorner, mCorner, fallbackPunchPaint)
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

    LaunchedEffect(z.id) {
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
            clock.rawT = 1f
            openBackdrop.rawT = 1f
            if (!drawn) snapshotFlow { drawn }.first { it }
            openBackdrop.revealP = 1f
            openBackdrop.liveReady = true
            openBackdrop.backdropFade = 1f
            clock.cardHandoff = 1f
            vm.canvasUiReveal = 1f
            vm.finishGalleryFlight(z)
            return@LaunchedEffect
        }

        val paceDiv = pace.coerceIn(0.25f, 4f)
        if (z.durationSec <= 0f) {
            z.durationSec = if (z.startPose != null) zLerp(0.38f, OPEN_DURATION_SEC, 1f - z.startBgProgress.coerceIn(0f, 0.7f)) else OPEN_DURATION_SEC
        }
        var revealStartNs = 0L
        val firstNs = withFrameNanos { it }
        if (z.startNs == 0L) z.startNs = firstNs
        var prevFrameNs = firstNs
        var prevT = 0f
        var shiftedNs = 0L
        var maxGapNs = 0L
        var maxGapT = 0f

        while (true) {
            val nowNs = withFrameNanos { it }
            val gapNs = (nowNs - prevFrameNs).coerceAtLeast(0L)
            prevFrameNs = nowNs
            if (gapNs > maxGapNs) {
                maxGapNs = gapNs
                maxGapT = prevT
            }
            // Cegah kartu langsung melompat ke ujung jika ada hitch CPU/GPU selama penerbangan (120 Hz)
            if (gapNs > 22_000_000L && prevT < 0.90f && shiftedNs < 600_000_000L) {
                val shift = (gapNs - 8_333_333L).coerceAtMost(600_000_000L - shiftedNs)
                z.startNs += shift
                shiftedNs += shift
            }
            val elapsed = ((nowNs - z.startNs).coerceAtLeast(0L) / 1_000_000_000f) / paceDiv
            val t = (elapsed / z.durationSec).coerceIn(0f, 1f)
            prevT = t
            z.lastRawT = t
            clock.rawT = t
            openBackdrop.rawT = t

            if (vm.session == null || vm.isLeaving) {
                openBackdrop.revealP = 0f
                openBackdrop.backdropFade = 0f
            } else if (drawn && t >= REVEAL_START_T) {
                if (revealStartNs == 0L) revealStartNs = nowNs
                val revElapsed = ((nowNs - revealStartNs).coerceAtLeast(0L) / 1_000_000_000f) / paceDiv
                val rev = (revElapsed / REVEAL_DURATION_SEC).coerceIn(0f, 1f)
                openBackdrop.revealP = rev
                openBackdrop.backdropFade = zSmoothstep(0.10f, 0.92f, rev)
                clock.cardHandoff = zSmoothstep(0.75f, 1.00f, rev) * zSmoothstep(0.88f, 1.00f, t)
                vm.canvasUiReveal = UiEmergeGraph.transform(rev)
                if (rev >= 0.78f && !openBackdrop.liveReady) {
                    openBackdrop.liveReady = true
                }
            }
            if (t >= 1f && openBackdrop.revealP >= 0.999f) break
        }

        if (maxGapNs > 16_000_000L) {
            io.github.artcraftandroid.procraft.AppLog.w(
                "open_perf",
                "flight maxGap=${maxGapNs / 1_000_000L}ms at t=${"%.2f".format(maxGapT)} (shifted=${shiftedNs / 1_000_000L}ms)",
            )
        }
        vm.canvasUiReveal = 1f
        vm.finishGalleryFlight(z)
    }

    val density = LocalDensity.current
    val odd = Math.floorMod(z.turns, 2) == 1
    val canvasPlace = z.canvas
    val startPose = z.startPose
    val startBgScale = bgScaleFor(z.startBgProgress)
    val baseTurn = Math.floorMod(z.turns, 4) * (PI / 2.0).toFloat()
    var deltaAngle = canvasPlace.angle - baseTurn
    while (deltaAngle > PI) deltaAngle -= (2.0 * PI).toFloat()
    while (deltaAngle < -PI) deltaAngle += (2.0 * PI).toFloat()
    val targetCanvasAngleDeg = Math.toDegrees((if (z.picturePreTurned) deltaAngle.toDouble() else (baseTurn + deltaAngle).toDouble())).toFloat()
    val startCellAngleDeg = Math.toDegrees((if (z.picturePreTurned) 0.0 else baseTurn.toDouble())).toFloat()
    val targetMirrorX = if (canvasPlace.mirrored) -1f else 1f

    val aspectW = (if (z.picturePreTurned && odd) canvasPlace.size.height else canvasPlace.size.width).coerceAtLeast(1f)
    val aspectH = (if (z.picturePreTurned && odd) canvasPlace.size.width else canvasPlace.size.height).coerceAtLeast(1f)
    val fitK = minOf(winW / aspectW, winH / aspectH).coerceAtMost(1f)
    val layWdp = with(density) { (aspectW * fitK).coerceAtLeast(1f).toDp() }
    val layHdp = with(density) { (aspectH * fitK).coerceAtLeast(1f).toDp() }
    val winCenter = Offset(winW * 0.5f, winH * 0.5f)

    // Opening 3D Artwork Card (pure tilt, cached quantized RoundedCornerShape, zero peel)
    Box(
        Modifier
            .size(layWdp, layHdp)
            .graphicsLayer {
                val lw = size.width.coerceAtLeast(1f)
                val lh = size.height.coerceAtLeast(1f)
                val t = clock.rawT.coerceIn(0f, 1f)
                val uSize = OpenSizeGraph.transform(t)
                val cardAlpha = (1f - clock.cardHandoff).coerceIn(0f, 1f)
                alpha = cardAlpha

                val orig = rootOriginRef[0]
                val cell = z.cell.translate(-orig)
                val baseStartW = (if (!z.picturePreTurned && odd) cell.height else cell.width).coerceAtLeast(1f) * startBgScale
                val baseStartH = (if (!z.picturePreTurned && odd) cell.width else cell.height).coerceAtLeast(1f) * startBgScale
                val startW = (startPose?.width ?: baseStartW).coerceAtLeast(1f)
                val startH = (startPose?.height ?: baseStartH).coerceAtLeast(1f)
                val endW = (if (z.picturePreTurned && odd) canvasPlace.size.height else canvasPlace.size.width).coerceAtLeast(1f)
                val endH = (if (z.picturePreTurned && odd) canvasPlace.size.width else canvasPlace.size.height).coerceAtLeast(1f)
                val cardW = zLerp(startW, endW, uSize).coerceAtLeast(1f)
                val cardH = zLerp(startH, endH, uSize).coerceAtLeast(1f)

                val isZoomedOpen = startPose == null && (endW > winW * 1.02f || endH > winH * 1.02f)
                val uPos = if (isZoomedOpen) uSize else OpenPosGraph.transform(t)
                val baseStartCenter = winCenter + (cell.center - winCenter) * startBgScale
                val startCenter = if (startPose != null) Offset(startPose.centerX, startPose.centerY) else baseStartCenter
                val curCenter = lerp(startCenter, canvasPlace.centre - orig, uPos)

                val visRatio = maxOf(cardW / winW, cardH / winH)
                val roundGate = 1f - zSmoothstep(0.85f, 1.12f, visRatio)
                val nx = ((cell.center.x - winW * 0.5f) / (winW * 0.5f)).coerceIn(-1f, 1f)
                val ny = ((cell.center.y - winH * 0.5f) / (winH * 0.5f)).coerceIn(-1f, 1f)
                val tiltBell = smoothThreeKeyBell(t, peakT = TILT_PEAK_T)
                val roundEnv = (smoothThreeKeyBell(t, peakT = TILT_PEAK_T) * roundGate).coerceIn(0f, 1f)
                val rotX: Float
                val rotY: Float
                val drawAngleDeg: Float
                val screenCornerPx: Float
                val mirrorScaleX: Float
                if (startPose != null) {
                    val decay = 1f - TiltFallGraph.transform(t)
                    rotX = startPose.rotX * decay + ny * OPEN_INTERRUPT_TILT_X_DEG * tiltBell
                    rotY = startPose.rotY * decay - nx * OPEN_INTERRUPT_TILT_Y_DEG * tiltBell
                    drawAngleDeg = zLerp(startPose.rotZ, targetCanvasAngleDeg, uSize)
                    screenCornerPx = zLerp(startPose.cornerPx, 0f, TiltFallGraph.transform(t))
                    mirrorScaleX = zLerp(startPose.mirrorX, targetMirrorX, uSize)
                } else {
                    val tiltGate = 1f - zSmoothstep(1.25f, 1.85f, visRatio)
                    val tiltEnv = (tiltBell * tiltGate).coerceIn(0f, 1f)
                    rotX = ny * OPEN_TILT_X_DEG * tiltEnv
                    rotY = -nx * OPEN_TILT_Y_DEG * tiltEnv
                    drawAngleDeg = zLerp(startCellAngleDeg, targetCanvasAngleDeg, uSize)
                    val baseCornerDp = zLerp(8f * startBgScale, 0f, zSmoothstep(0.55f, 1.0f, t)) * roundGate
                    val maxCornerDp = (minOf(cardW, cardH) * 0.44f / densityPx).coerceAtLeast(0f)
                    screenCornerPx = (baseCornerDp + 26f * roundEnv).coerceIn(0f, maxCornerDp) * densityPx
                    mirrorScaleX = if (canvasPlace.mirrored) (1f - 2f * uSize) else 1f
                }

                // Publish exact live pose (0 allocations) so mid-flight Back reverses seamlessly
                val lp = z.livePose
                lp.centerX = curCenter.x
                lp.centerY = curCenter.y
                lp.width = cardW
                lp.height = cardH
                lp.rotX = rotX
                lp.rotY = rotY
                lp.rotZ = drawAngleDeg
                lp.cornerPx = screenCornerPx
                lp.mirrorX = mirrorScaleX
                lp.bgProgress = vm.zoomBgProgress
                lp.valid = true

                if (cardAlpha <= 0.004f) {
                    renderEffect = null
                    return@graphicsLayer
                }

                val sx = (cardW / lw).coerceAtLeast(0.01f)
                val sy = (cardH / lh).coerceAtLeast(0.01f)
                val avgScale = (sx + sy) * 0.5f
                val localCornerPx = (screenCornerPx / avgScale).coerceIn(0f, minOf(lw, lh) * 0.48f)

                scaleX = sx * mirrorScaleX
                scaleY = sy
                translationX = curCenter.x - lw * 0.5f
                translationY = curCenter.y - lh * 0.5f
                rotationX = rotX
                rotationY = rotY
                rotationZ = drawAngleDeg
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
    val winCenter = Offset(winW * 0.5f, winH * 0.5f)

    // Distance-scaled duration & wobble so short mid-open cancels snap cleanly home instead of lingering
    val (closeTotalSec, closeRemFrac) = remember(z.id) {
        if (startPose == null) {
            CLOSE_DURATION_SEC to 1f
        } else {
            val startBg = z.startBgProgress.coerceIn(0f, 1f)
            val cellLocal = z.cell.translate(-rootOriginRef[0])
            val sScale = bgScaleFor(startBg)
            val cellW0 = (if (!z.picturePreTurned && odd) cellLocal.height else cellLocal.width).coerceAtLeast(1f) * sScale
            val cellH0 = (if (!z.picturePreTurned && odd) cellLocal.width else cellLocal.height).coerceAtLeast(1f) * sScale
            val cellC0 = winCenter + (cellLocal.center - winCenter) * sScale
            val sizeDiff = maxOf(abs(startPose.width - cellW0) / winW, abs(startPose.height - cellH0) / winH)
            val winDiag = hypot(winW, winH).coerceAtLeast(1f)
            val posDiff = hypot(startPose.centerX - cellC0.x, startPose.centerY - cellC0.y) / winDiag
            val remFrac = (maxOf(sizeDiff, posDiff * 1.4f) / 0.65f).coerceIn(0.18f, 1f)
            zLerp(0.46f, 0.64f, remFrac) to remFrac
        }
    }

    DisposableEffect(z.id) {
        onDispose {
            z.closeCoverDrawn.complete(Unit)
            vm.clearWideColorIfGallery()
        }
    }

    LaunchedEffect(z.id) {
        val pace = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f

        if (pace <= 0.01f) {
            z.closeCoverDrawn.complete(Unit)
            z.lastRawT = 1f
            clock.rawT = 1f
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
        if (z.durationSec <= 0f) z.durationSec = closeTotalSec
        val firstNs = withFrameNanos { it }
        if (z.startNs == 0L) z.startNs = firstNs
        var prevFrameNs = firstNs
        var prevT = z.lastRawT
        var shiftedNs = 0L
        var dismissStartNs = 0L
        var forceDismiss = false

        while (true) {
            val nowNs = withFrameNanos { it }
            val gapNs = (nowNs - prevFrameNs).coerceAtLeast(0L)
            prevFrameNs = nowNs
            // Cegah kartu penutup loncat langsung ke akhir saat ada frame hitch (120 Hz)
            if (gapNs > 22_000_000L && prevT < 0.90f && shiftedNs < 600_000_000L) {
                val shift = (gapNs - 8_333_333L).coerceAtMost(600_000_000L - shiftedNs)
                z.startNs += shift
                shiftedNs += shift
            }
            val elapsed = ((nowNs - z.startNs).coerceAtLeast(0L) / 1_000_000_000f) / paceDiv
            val t = (elapsed / z.durationSec).coerceIn(0f, 1f)
            prevT = t
            z.lastRawT = t
            clock.rawT = t

            val stackChanged = vm.screen == Screen.GALLERY && vm.openStack?.dir?.path != z.fromStackPath
            if (stackChanged) forceDismiss = true
            val visKey = "${z.fromStackPath.orEmpty()}|${z.folderName.orEmpty()}"
            val offScreen = vm.screen == Screen.GALLERY &&
                !forceDismiss &&
                z.folderName != null &&
                t > 0.05f &&
                visKey !in vm.visibleThumbKeys

            if (forceDismiss || offScreen) {
                if (dismissStartNs == 0L) dismissStartNs = nowNs
            } else if (dismissStartNs != 0L) {
                dismissStartNs = 0L
                clock.dismissAlpha = 1f
            }

            if (dismissStartNs != 0L) {
                val dElapsed = ((nowNs - dismissStartNs).coerceAtLeast(0L) / 1_000_000_000f) / paceDiv
                clock.dismissAlpha = (1f - dElapsed / 0.16f).coerceIn(0f, 1f)
                if (clock.dismissAlpha <= 0.004f) {
                    clock.dismissAlpha = 0f
                    break
                }
            }

            if (t >= 1f) break
        }

        z.landed = true
        // Only hold motionless in its own slot if the snapshot itself has holes; clean snapshots already have intact thumbnails
        if (clock.dismissAlpha > 0.01f && backdrop.snapHasHoles && vm.activeOpeningFlight != null && openBackdrop.backdropFade < 0.99f) {
            snapshotFlow { vm.activeOpeningFlight == null || openBackdrop.backdropFade >= 0.99f }.first { it }
        }

        vm.finishGalleryFlight(z)
    }

    val density = LocalDensity.current
    val canvasPlace = z.canvas
    val baseTurn = Math.floorMod(z.turns, 4) * (PI / 2.0).toFloat()
    var deltaAngle = canvasPlace.angle - baseTurn
    while (deltaAngle > PI) deltaAngle -= (2.0 * PI).toFloat()
    while (deltaAngle < -PI) deltaAngle += (2.0 * PI).toFloat()
    val targetCellAngleDeg = Math.toDegrees((if (z.picturePreTurned) 0.0 else baseTurn.toDouble())).toFloat()
    val startCanvasAngleDeg = Math.toDegrees((if (z.picturePreTurned) deltaAngle.toDouble() else (baseTurn + deltaAngle).toDouble())).toFloat()

    val aspectW = (if (z.picturePreTurned && odd) canvasPlace.size.height else canvasPlace.size.width).coerceAtLeast(1f)
    val aspectH = (if (z.picturePreTurned && odd) canvasPlace.size.width else canvasPlace.size.height).coerceAtLeast(1f)
    val fitK = minOf(winW / aspectW, winH / aspectH).coerceAtMost(1f)
    val layWdp = with(density) { (aspectW * fitK).coerceAtLeast(1f).toDp() }
    val layHdp = with(density) { (aspectH * fitK).coerceAtLeast(1f).toDp() }
    val minParallelFade = remember(z.id) { floatArrayOf(z.minParallelFade) }
    val lastGoodCellRef = remember(z.id) { arrayOf(z.cell) }

    // Closing 3D Artwork Card (pure tilt + elastic zoom-out 1.0 -> 0.5 -> 1.04 -> 1.0)
    Box(
        Modifier
            .size(layWdp, layHdp)
            .graphicsLayer {
                val lw = size.width.coerceAtLeast(1f)
                val lh = size.height.coerceAtLeast(1f)
                val t = clock.rawT.coerceIn(0f, 1f)
                val ePhase = closeElasticProgress(t)
                val uSize = 1f - ePhase
                val rawParallelFade = if (openBackdrop.ownerId != -1L) (1f - zSmoothstep(0.28f, 0.98f, openBackdrop.backdropFade)).coerceIn(0f, 1f) else minParallelFade[0]
                val parallelFade = minOf(minParallelFade[0], rawParallelFade)
                minParallelFade[0] = parallelFade
                z.minParallelFade = parallelFade
                val alphaNow = parallelFade * clock.dismissAlpha
                alpha = alphaNow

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
                val liveBgScale = bgScaleFor(vm.zoomBgProgress)
                val cellW = (if (!z.picturePreTurned && odd) cell.height else cell.width).coerceAtLeast(1f) * liveBgScale
                val cellH = (if (!z.picturePreTurned && odd) cell.width else cell.height).coerceAtLeast(1f) * liveBgScale
                val cellCenter = winCenter + (cell.center - winCenter) * liveBgScale
                val fullW = (if (z.picturePreTurned && odd) canvasPlace.size.height else canvasPlace.size.width).coerceAtLeast(1f)
                val fullH = (if (z.picturePreTurned && odd) canvasPlace.size.width else canvasPlace.size.height).coerceAtLeast(1f)
                val fromW = startPose?.width ?: fullW
                val fromH = startPose?.height ?: fullH
                val (cardW, cardH) = closeElasticSize(t, fromW, fromH, cellW, cellH, closeElasticDepth(fromW, fromH, cellW, cellH, startPose != null))
                val sizeRatio = (cardW / cellW.coerceAtLeast(1f)).coerceIn(0.40f, 1f)

                val isZoomedClose = startPose == null && (fullW > winW * 1.02f || fullH > winH * 1.02f)
                val ePos = ePhase
                val curCenter = if (startPose != null) {
                    lerp(Offset(startPose.centerX, startPose.centerY), cellCenter, ePos)
                } else {
                    lerp(cellCenter, canvasPlace.centre - orig, 1f - ePos)
                }

                val visRatio = maxOf(cardW / winW, cardH / winH)
                val roundGate = 1f - zSmoothstep(0.85f, 1.12f, visRatio)
                val nx = ((cell.center.x - winW * 0.5f) / (winW * 0.5f)).coerceIn(-1f, 1f)
                val ny = ((cell.center.y - winH * 0.5f) / (winH * 0.5f)).coerceIn(-1f, 1f)
                val tiltBell = smoothThreeKeyBell(t, peakT = TILT_PEAK_T)

                val rotX: Float
                val rotY: Float
                val drawAngleDeg: Float
                val screenCornerPx: Float
                val mirrorScaleX: Float
                if (startPose != null) {
                    val decay = 1f - TiltFallGraph.transform(t)
                    val extraTilt = closeRemFrac
                    rotX = startPose.rotX * decay - ny * CLOSE_INTERRUPT_TILT_X_DEG * extraTilt * tiltBell
                    rotY = startPose.rotY * decay + nx * CLOSE_INTERRUPT_TILT_Y_DEG * extraTilt * tiltBell
                    drawAngleDeg = zLerp(startPose.rotZ, targetCellAngleDeg, ePhase)
                    screenCornerPx = zLerp(startPose.cornerPx, 8f * densityPx * liveBgScale, TiltFallGraph.transform(t)) * sizeRatio
                    mirrorScaleX = zLerp(startPose.mirrorX, 1f, ePhase)
                } else {
                    val tiltGate = 1f - zSmoothstep(1.25f, 1.85f, visRatio)
                    val tiltEnv = (tiltBell * tiltGate).coerceIn(0f, 1f)
                    val roundEnv = (tiltBell * roundGate).coerceIn(0f, 1f)
                    rotX = -ny * CLOSE_TILT_X_DEG * tiltEnv
                    rotY = nx * CLOSE_TILT_Y_DEG * tiltEnv
                    drawAngleDeg = zLerp(targetCellAngleDeg, startCanvasAngleDeg, uSize)
                    val baseCornerDp = zLerp(0f, 8f * liveBgScale, zSmoothstep(0.0f, 0.45f, t)) * roundGate * sizeRatio
                    val maxCornerDp = (minOf(cardW, cardH) * 0.44f / densityPx).coerceAtLeast(0f)
                    screenCornerPx = (baseCornerDp + 26f * roundEnv * sizeRatio).coerceIn(0f, maxCornerDp) * densityPx
                    mirrorScaleX = if (canvasPlace.mirrored) (1f - 2f * uSize) else 1f
                }

                val lp = z.livePose
                lp.centerX = curCenter.x
                lp.centerY = curCenter.y
                lp.width = cardW
                lp.height = cardH
                lp.rotX = rotX
                lp.rotY = rotY
                lp.rotZ = drawAngleDeg
                lp.cornerPx = screenCornerPx
                lp.mirrorX = mirrorScaleX
                lp.bgProgress = vm.zoomBgProgress
                lp.valid = true

                if (alphaNow <= 0.004f) {
                    renderEffect = null
                    return@graphicsLayer
                }

                val sx = (cardW / lw).coerceAtLeast(0.01f)
                val sy = (cardH / lh).coerceAtLeast(0.01f)
                val avgScale = (sx + sy) * 0.5f
                val localCornerPx = (screenCornerPx / avgScale).coerceIn(0f, minOf(lw, lh) * 0.48f)

                scaleX = sx * mirrorScaleX
                scaleY = sy
                translationX = curCenter.x - lw * 0.5f
                translationY = curCenter.y - lh * 0.5f
                rotationX = rotX
                rotationY = rotY
                rotationZ = drawAngleDeg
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
