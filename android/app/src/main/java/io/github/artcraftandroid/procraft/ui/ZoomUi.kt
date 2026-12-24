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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.Screen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.roundToInt

private fun zLerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun zSmoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

// Simple unified Bezier graphs: Size & Position flow smoothly alongside the 3-keyframe tilt
private val OpenSizeGraph = CubicBezierEasing(0.38f, 0.00f, 0.42f, 1.00f)
private val OpenPosGraph = CubicBezierEasing(0.38f, 0.00f, 0.42f, 1.00f)
private val CloseSizeGraph = CubicBezierEasing(0.38f, 0.00f, 0.42f, 1.00f)
private val ClosePosGraph = CubicBezierEasing(0.38f, 0.00f, 0.42f, 1.00f)
private val RevealMaskGraph = CubicBezierEasing(0.42f, 0.00f, 0.58f, 1.00f)
private val UiEmergeGraph = CubicBezierEasing(0.35f, 0.00f, 0.25f, 1.00f)

// Value Graph 3-keyframe: KF1 (0.0 -> 0) -> KF2 (0.5 -> peak) -> KF3 (1.0 -> 0)
// Segmen naik: keluar cepat lalu ease-in panjang ke puncak (~61% influence)
// Segmen turun: S-curve mulus (~41% keluar puncak, ~39% masuk flat)
private val TiltRiseGraph = CubicBezierEasing(0.02f, 0.00f, 0.39f, 1.00f)
private val TiltFallGraph = CubicBezierEasing(0.41f, 0.00f, 0.61f, 1.00f)

private fun smoothThreeKeyBell(t: Float, peakT: Float = 0.50f): Float {
    val c = t.coerceIn(0f, 1f)
    return if (c <= 0.5f) {
        TiltRiseGraph.transform(c * 2f)
    } else {
        1f - TiltFallGraph.transform((c - 0.5f) * 2f)
    }
}

private const val OPEN_DURATION_SEC = 0.48f
private const val CLOSE_DURATION_SEC = 0.48f
private const val REVEAL_START_T = 0.35f
private const val REVEAL_DURATION_SEC = 0.31f
private const val WIDE_CAMERA_DISTANCE = 10.5f

// GPU 1-pass SDF feathered rounded-box wipe + wipe fade-in (API 33+ AGSL)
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

    fun buildEffect(
        shaderObj: Any,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        corner: Float,
        feather: Float,
        wipeStrength: Float,
    ): androidx.compose.ui.graphics.RenderEffect {
        val s = shaderObj as RuntimeShader
        s.setFloatUniform("uRect", left, top, right, bottom)
        s.setFloatUniform("uCorner", corner)
        s.setFloatUniform("uFeather", feather.coerceAtLeast(1f))
        s.setFloatUniform("uWipeStrength", wipeStrength.coerceIn(0f, 1f))
        return RenderEffect.createRuntimeShaderEffect(s, "content").asComposeRenderEffect()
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
}

/** Compatibility wrapper if referenced externally. */
@Composable
fun ZoomingGallery(vm: CanvasViewModel, overlay: Boolean) {
    if (!overlay) GalleryScreen(vm)
}

/**
 * Hosts [GalleryScreen] when `vm.screen == Screen.GALLERY`:
 * - Idle: zero overhead.
 * - On tap (`vm.gallerySnapReq`): captures 1 clean unscaled GPU snapshot on the exact same frame.
 * - Closing: recesses & dims smoothly in layer/draw phase (0 recompositions) driven by `vm.zoomBgProgress`.
 */
@Composable
fun GalleryHostForZoom(vm: CanvasViewModel, snapLayer: GraphicsLayer) {
    val snapReq = vm.gallerySnapReq
    val bg = Pc.GalleryBackground
    val isLight = Pc.light
    val snappedFor = remember { arrayOfNulls<Any>(1) }

    Box(Modifier.fillMaxSize().background(bg)) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val bgP = vm.zoomBgProgress.coerceIn(0f, 1f)
                    val s = zLerp(1f, 0.945f, bgP)
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin.Center
                }
                .drawWithContent {
                    if (snapReq != null && snappedFor[0] !== snapReq) {
                        snapLayer.record {
                            drawRect(bg)
                            this@drawWithContent.drawContent()
                        }
                        snappedFor[0] = snapReq
                        vm.gallerySnapVersion++
                        snapReq.complete(Unit)
                    }
                    drawContent()
                    val bgP = vm.zoomBgProgress.coerceIn(0f, 1f)
                    if (bgP > 0.004f) {
                        val dimAlpha = (if (isLight) 0.12f else 0.36f) * bgP
                        if (dimAlpha > 0.004f) {
                            drawRect(Color.Black.copy(alpha = dimAlpha))
                        }
                    }
                },
        ) {
            GalleryScreen(vm)
        }
    }
}

/**
 * Parallel, interruptible multi-flight 120fps transition overlay:
 * - Pre-allocates & reuses AGSL shader + blur GraphicsLayer across all rapid spam switches (0 main-thread compiles).
 * - Multiple closing flights glide concurrently while the gallery stays 100% interactive.
 * - 3-keyframe smooth 3D tilt flows cleanly from 0° -> peak -> flat 0° at the very end of the flight.
 */
@Composable
fun ZoomOverlay(vm: CanvasViewModel, gallerySnapLayer: GraphicsLayer) {
    // Always intercept Back during IO opening or mid-flight opening so the user can cancel & switch immediately
    BackHandler(enabled = vm.opening || vm.activeOpeningFlight != null) {
        vm.interruptOpening()
    }

    val density = LocalDensity.current
    val densityPx = density.density

    // Persistent GPU resources reused across every open/close spam cycle (0 shader recompiles!)
    val blurredSnapLayer = rememberGraphicsLayer()
    val blurBakedKey = remember { arrayOfNulls<Any>(1) }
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

    // Only block touches while an opening card is actively covering the canvas;
    // closing flights NEVER block touches so the user can immediately tap another project in parallel!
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

        // Layer 1: Persistent blurred recessed gallery backdrop with AGSL feathered wipe (no key unmount!)
        if (openingFlight != null) {
            OpeningBackdropLayer(
                vm = vm,
                z = openingFlight,
                openBackdrop = openBackdrop,
                gallerySnapLayer = gallerySnapLayer,
                blurredSnapLayer = blurredSnapLayer,
                blurBakedKey = blurBakedKey,
                wipeShader = wipeShader,
                fallbackPunchPaint = fallbackPunchPaint,
                fallbackRectF = fallbackRectF,
                rootOriginRef = rootOriginRef,
                winW = winW,
                winH = winH,
                densityPx = densityPx,
            )
        }

        // Layer 2: All concurrent closing flights (glide cleanly beneath any new opening flight)
        for (i in 0 until flights.size) {
            val f = flights[i]
            if (!f.opening) {
                key(f.id) {
                    ClosingFlightCard(
                        vm = vm,
                        z = f,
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

        // Layer 3: Active opening flight on top of everything
        if (openingFlight != null) {
            key(openingFlight.id) {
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

@Composable
private fun OpeningBackdropLayer(
    vm: CanvasViewModel,
    z: CanvasViewModel.GalleryZoom,
    openBackdrop: OpenBackdropState,
    gallerySnapLayer: GraphicsLayer,
    blurredSnapLayer: GraphicsLayer,
    blurBakedKey: Array<Any?>,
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
                    if (rev > 0.004f && fade < 0.996f) {
                        val t = openBackdrop.rawT.coerceIn(0f, 1f)
                        val uSize = OpenSizeGraph.transform(t)
                        val uPos = OpenPosGraph.transform(t)
                        val orig = rootOriginRef[0]
                        val cell = z.cell.translate(-orig)
                        val startW = (startPose?.width ?: (if (!z.picturePreTurned && odd) cell.height else cell.width)).coerceAtLeast(1f)
                        val startH = (startPose?.height ?: (if (!z.picturePreTurned && odd) cell.width else cell.height)).coerceAtLeast(1f)
                        val endW = (if (z.picturePreTurned && odd) canvasPlace.size.height else canvasPlace.size.width).coerceAtLeast(1f)
                        val endH = (if (z.picturePreTurned && odd) canvasPlace.size.width else canvasPlace.size.height).coerceAtLeast(1f)
                        val cardW = zLerp(startW, endW, uSize).coerceAtLeast(1f)
                        val cardH = zLerp(startH, endH, uSize).coerceAtLeast(1f)
                        val startCenter = if (startPose != null) Offset(startPose.centerX, startPose.centerY) else cell.center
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
                        val wipeStrength = zSmoothstep(0.0f, 0.45f, rev)

                        renderEffect = FeatherWipeEffect.buildEffect(
                            shaderObj = wipeShader!!,
                            left = mLeft,
                            top = mTop,
                            right = mRight,
                            bottom = mBottom,
                            corner = mCorner,
                            feather = featherPx,
                            wipeStrength = wipeStrength,
                        )
                    } else {
                        renderEffect = null
                    }
                } else {
                    compositingStrategy = if (rev > 0.004f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                }
            }
            .drawBehind {
                if (openBackdrop.backdropFade >= 0.996f) return@drawBehind
                val t = openBackdrop.rawT.coerceIn(0f, 1f)
                val uSize = OpenSizeGraph.transform(t)
                val orig = rootOriginRef[0]
                val cell = z.cell.translate(-orig)

                val bgProgress = zLerp(z.startBgProgress.coerceIn(0f, 1f), 1f, zSmoothstep(0.0f, 0.65f, uSize))
                z.livePose.bgProgress = bgProgress * (1f - openBackdrop.backdropFade.coerceIn(0f, 1f))
                val sw = gallerySnapLayer.size.width
                val sh = gallerySnapLayer.size.height
                if (sw <= 0 || sh <= 0) {
                    if (vm.screen != Screen.GALLERY) drawRect(galleryBg)
                    return@drawBehind
                }

                drawRect(galleryBg)
                val bgScale = zLerp(1f, 0.945f, bgProgress)
                val bgDimAlpha = (if (isLight) 0.08f else 0.16f) * bgProgress

                scale(bgScale, bgScale, pivot = center) {
                    val bakeTag = "${vm.gallerySnapVersion}:${z.folderName}:${sw}x${sh}"
                    if (blurBakedKey[0] != bakeTag) {
                        val bw = (sw / 4).coerceAtLeast(1)
                        val bh = (sh / 4).coerceAtLeast(1)
                        blurredSnapLayer.record(size = IntSize(bw, bh)) {
                            scale(0.25f, 0.25f, pivot = Offset.Zero) {
                                drawLayer(gallerySnapLayer)
                                drawRect(
                                    color = galleryBg,
                                    topLeft = Offset(cell.left - 4f, cell.top - 4f),
                                    size = Size(cell.width + 8f, cell.height + 10f),
                                )
                            }
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            blurredSnapLayer.renderEffect = RenderEffect
                                .createBlurEffect(3.8f * densityPx, 3.8f * densityPx, Shader.TileMode.CLAMP)
                                .asComposeRenderEffect()
                        }
                        blurBakedKey[0] = bakeTag
                    }
                    drawLayer(gallerySnapLayer)
                    drawRect(
                        color = galleryBg,
                        topLeft = Offset(cell.left - 4f, cell.top - 4f),
                        size = Size(cell.width + 8f, cell.height + 10f),
                    )
                    if (bgProgress > 0.01f) {
                        blurredSnapLayer.alpha = bgProgress
                        scale(
                            scaleX = size.width / (sw / 4f).coerceAtLeast(1f),
                            scaleY = size.height / (sh / 4f).coerceAtLeast(1f),
                            pivot = Offset.Zero,
                        ) {
                            drawLayer(blurredSnapLayer)
                        }
                    }
                    if (bgDimAlpha > 0.004f) {
                        drawRect(Color.Black.copy(alpha = bgDimAlpha))
                    }
                }

                // API < 33 fallback: feathered DST_OUT punch with fade-in
                val rev = openBackdrop.revealP.coerceIn(0f, 1f)
                if (!useAgsl && rev > 0.004f) {
                    val uPos = OpenPosGraph.transform(t)
                    val startW = (startPose?.width ?: (if (!z.picturePreTurned && odd) cell.height else cell.width)).coerceAtLeast(1f)
                    val startH = (startPose?.height ?: (if (!z.picturePreTurned && odd) cell.width else cell.height)).coerceAtLeast(1f)
                    val endW = (if (z.picturePreTurned && odd) canvasPlace.size.height else canvasPlace.size.width).coerceAtLeast(1f)
                    val endH = (if (z.picturePreTurned && odd) canvasPlace.size.width else canvasPlace.size.height).coerceAtLeast(1f)
                    val cardW = zLerp(startW, endW, uSize).coerceAtLeast(1f)
                    val cardH = zLerp(startH, endH, uSize).coerceAtLeast(1f)
                    val startCenter = if (startPose != null) Offset(startPose.centerX, startPose.centerY) else cell.center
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
    val clock = remember(z.id) { FlightClock() }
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
        val totalSec = if (z.startPose != null) zLerp(0.42f, OPEN_DURATION_SEC, 1f - z.startBgProgress.coerceIn(0f, 0.7f)) else OPEN_DURATION_SEC
        var elapsed = 0f
        var revealElapsed = 0f
        var lastNs = withFrameNanos { it }

        while (true) {
            val nowNs = withFrameNanos { it }
            val rawDt = (nowNs - lastNs) / 1_000_000_000f
            lastNs = nowNs
            val dt = (rawDt / paceDiv).coerceIn(0.001f, 0.033f)

            elapsed += dt
            val t = (elapsed / totalSec).coerceIn(0f, 1f)
            clock.rawT = t
            openBackdrop.rawT = t

            if (drawn && t >= REVEAL_START_T) {
                revealElapsed += dt
                val rev = (revealElapsed / REVEAL_DURATION_SEC).coerceIn(0f, 1f)
                openBackdrop.revealP = rev
                openBackdrop.backdropFade = zSmoothstep(0.10f, 0.92f, rev)
                // Crossfade artwork card cleanly only once 3D tilt is finishing its smooth ease-out to flat
                clock.cardHandoff = zSmoothstep(0.75f, 1.00f, rev) * zSmoothstep(0.88f, 1.00f, t)
                vm.canvasUiReveal = UiEmergeGraph.transform(rev)
                if (rev >= 0.78f && !openBackdrop.liveReady) {
                    openBackdrop.liveReady = true
                }
            }
            if (t >= 1f && openBackdrop.revealP >= 0.999f) break
        }

        vm.canvasUiReveal = 1f
        vm.finishGalleryFlight(z)
    }

    val density = LocalDensity.current
    val odd = Math.floorMod(z.turns, 2) == 1
    val canvasPlace = z.canvas
    val startPose = z.startPose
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

    // Shadow behind opening card
    Box(
        Modifier
            .size(layWdp, layHdp)
            .graphicsLayer {
                val lw = size.width.coerceAtLeast(1f)
                val lh = size.height.coerceAtLeast(1f)
                val t = clock.rawT.coerceIn(0f, 1f)
                val uSize = OpenSizeGraph.transform(t)
                val uPos = OpenPosGraph.transform(t)
                val roundEnv = smoothThreeKeyBell(t, peakT = 0.42f)
                val cardAlpha = (1f - clock.cardHandoff).coerceIn(0f, 1f)
                val shadowAlpha = 0.28f * roundEnv * cardAlpha
                alpha = shadowAlpha
                if (shadowAlpha <= 0.004f) return@graphicsLayer

                val orig = rootOriginRef[0]
                val cell = z.cell.translate(-orig)
                val startW = (startPose?.width ?: (if (!z.picturePreTurned && odd) cell.height else cell.width)).coerceAtLeast(1f)
                val startH = (startPose?.height ?: (if (!z.picturePreTurned && odd) cell.width else cell.height)).coerceAtLeast(1f)
                val endW = (if (z.picturePreTurned && odd) canvasPlace.size.height else canvasPlace.size.width).coerceAtLeast(1f)
                val endH = (if (z.picturePreTurned && odd) canvasPlace.size.width else canvasPlace.size.height).coerceAtLeast(1f)
                val cardW = zLerp(startW, endW, uSize).coerceAtLeast(1f)
                val cardH = zLerp(startH, endH, uSize).coerceAtLeast(1f)
                val startCenter = if (startPose != null) Offset(startPose.centerX, startPose.centerY) else cell.center
                val curCenter = lerp(startCenter, canvasPlace.centre - orig, uPos)

                val nx = ((cell.center.x - winW * 0.5f) / (winW * 0.5f)).coerceIn(-1f, 1f)
                val tiltBell = smoothThreeKeyBell(t, peakT = 0.44f)
                val rotX: Float
                val rotY: Float
                val drawAngleDeg: Float
                val screenCornerPx: Float
                if (startPose != null) {
                    val decay = 1f - TiltFallGraph.transform(t)
                    rotX = startPose.rotX * decay + 6.5f * tiltBell
                    rotY = startPose.rotY * decay - nx * 3.4f * tiltBell
                    drawAngleDeg = zLerp(startPose.rotZ, targetCanvasAngleDeg, uSize)
                    screenCornerPx = zLerp(startPose.cornerPx, 0f, TiltFallGraph.transform(t))
                } else {
                    rotX = 8.5f * tiltBell
                    rotY = -nx * 3.2f * tiltBell
                    drawAngleDeg = zLerp(startCellAngleDeg, targetCanvasAngleDeg, uSize)
                    val baseCornerDp = zLerp(8f, 0f, zSmoothstep(0.55f, 1.0f, t))
                    val maxCornerDp = (minOf(cardW, cardH) * 0.44f / densityPx).coerceAtLeast(0f)
                    screenCornerPx = (baseCornerDp + 26f * roundEnv).coerceIn(0f, maxCornerDp) * densityPx
                }

                val sx = (cardW / lw).coerceAtLeast(0.01f) * 1.022f
                val sy = (cardH / lh).coerceAtLeast(0.01f) * 1.022f
                val avgScale = (sx + sy) * 0.5f
                val localCornerPx = (screenCornerPx / avgScale).coerceIn(0f, minOf(lw, lh) * 0.48f)

                scaleX = sx
                scaleY = sy
                translationX = curCenter.x - lw * 0.5f
                translationY = curCenter.y - lh * 0.5f + 10f * densityPx * roundEnv
                rotationX = rotX
                rotationY = rotY
                rotationZ = drawAngleDeg
                cameraDistance = WIDE_CAMERA_DISTANCE * this.density
                transformOrigin = TransformOrigin.Center
                clip = true
                shape = RoundedCornerShape(localCornerPx)
            }
            .background(Color.Black),
    )

    // Opening 3D Artwork Card
    Box(
        Modifier
            .size(layWdp, layHdp)
            .graphicsLayer {
                val lw = size.width.coerceAtLeast(1f)
                val lh = size.height.coerceAtLeast(1f)
                val t = clock.rawT.coerceIn(0f, 1f)
                val uSize = OpenSizeGraph.transform(t)
                val uPos = OpenPosGraph.transform(t)
                val cardAlpha = (1f - clock.cardHandoff).coerceIn(0f, 1f)
                alpha = cardAlpha

                val orig = rootOriginRef[0]
                val cell = z.cell.translate(-orig)
                val startW = (startPose?.width ?: (if (!z.picturePreTurned && odd) cell.height else cell.width)).coerceAtLeast(1f)
                val startH = (startPose?.height ?: (if (!z.picturePreTurned && odd) cell.width else cell.height)).coerceAtLeast(1f)
                val endW = (if (z.picturePreTurned && odd) canvasPlace.size.height else canvasPlace.size.width).coerceAtLeast(1f)
                val endH = (if (z.picturePreTurned && odd) canvasPlace.size.width else canvasPlace.size.height).coerceAtLeast(1f)
                val cardW = zLerp(startW, endW, uSize).coerceAtLeast(1f)
                val cardH = zLerp(startH, endH, uSize).coerceAtLeast(1f)
                val startCenter = if (startPose != null) Offset(startPose.centerX, startPose.centerY) else cell.center
                val curCenter = lerp(startCenter, canvasPlace.centre - orig, uPos)

                val nx = ((cell.center.x - winW * 0.5f) / (winW * 0.5f)).coerceIn(-1f, 1f)
                val tiltBell = smoothThreeKeyBell(t, peakT = 0.44f)
                val roundEnv = smoothThreeKeyBell(t, peakT = 0.42f)
                val rotX: Float
                val rotY: Float
                val drawAngleDeg: Float
                val screenCornerPx: Float
                val mirrorScaleX: Float
                if (startPose != null) {
                    val decay = 1f - TiltFallGraph.transform(t)
                    rotX = startPose.rotX * decay + 6.5f * tiltBell
                    rotY = startPose.rotY * decay - nx * 3.4f * tiltBell
                    drawAngleDeg = zLerp(startPose.rotZ, targetCanvasAngleDeg, uSize)
                    screenCornerPx = zLerp(startPose.cornerPx, 0f, TiltFallGraph.transform(t))
                    mirrorScaleX = zLerp(startPose.mirrorX, targetMirrorX, uSize)
                } else {
                    rotX = 8.5f * tiltBell
                    rotY = -nx * 3.2f * tiltBell
                    drawAngleDeg = zLerp(startCellAngleDeg, targetCanvasAngleDeg, uSize)
                    val baseCornerDp = zLerp(8f, 0f, zSmoothstep(0.55f, 1.0f, t))
                    val maxCornerDp = (minOf(cardW, cardH) * 0.44f / densityPx).coerceAtLeast(0f)
                    screenCornerPx = (baseCornerDp + 26f * roundEnv).coerceIn(0f, maxCornerDp) * densityPx
                    mirrorScaleX = if (canvasPlace.mirrored) (1f - 2f * uSize) else 1f
                }

                // Publish exact live pose (0 allocations) so mid-flight Back reverses seamlessly from this frame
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
                lp.valid = true

                if (cardAlpha <= 0.004f) return@graphicsLayer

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
                clip = localCornerPx > 0.25f
                if (localCornerPx > 0.25f) {
                    shape = RoundedCornerShape(localCornerPx)
                }
            }
            .background(Color.White)
            .drawWithContent {
                drawContent()
                val t = clock.rawT.coerceIn(0f, 1f)
                val roundEnv = smoothThreeKeyBell(t, peakT = 0.42f)
                val cardAlpha = (1f - clock.cardHandoff).coerceIn(0f, 1f)
                val rimAlpha = 0.28f * roundEnv * cardAlpha
                if (rimAlpha > 0.008f) {
                    val lw = size.width.coerceAtLeast(1f)
                    val lh = size.height.coerceAtLeast(1f)
                    val lp = z.livePose
                    val avgScale = ((lp.width / lw) + (lp.height / lh)) * 0.5f
                    val safeScale = avgScale.coerceAtLeast(0.05f)
                    val localCornerPx = (lp.cornerPx / safeScale).coerceIn(0f, minOf(lw, lh) * 0.48f)
                    drawRoundRect(
                        brush = rimBrush,
                        alpha = rimAlpha,
                        cornerRadius = CornerRadius(localCornerPx, localCornerPx),
                        style = Stroke(width = (1.15f * densityPx / safeScale).coerceAtLeast(0.5f)),
                    )
                }
            },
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
    openBackdrop: OpenBackdropState,
    rootOriginRef: Array<Offset>,
    rimBrush: Brush,
    winW: Float,
    winH: Float,
    densityPx: Float,
) {
    val clock = remember(z.id) { FlightClock() }

    DisposableEffect(z.id) {
        onDispose {
            z.closeCoverDrawn.complete(Unit)
            z.livePose.bgProgress = 0f
            vm.updateClosingBgProgress()
            vm.clearWideColorIfGallery()
        }
    }

    LaunchedEffect(z.id) {
        val pace = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        val startBg = z.startBgProgress.coerceIn(0f, 1f)
        z.livePose.bgProgress = startBg
        vm.updateClosingBgProgress()

        if (pace <= 0.01f) {
            z.closeCoverDrawn.complete(Unit)
            clock.rawT = 1f
            if (z.startPose == null) {
                snapshotFlow { vm.screen == Screen.GALLERY || vm.activeOpeningFlight != null }.first { it }
            }
            z.livePose.bgProgress = 0f
            vm.finishGalleryFlight(z)
            return@LaunchedEffect
        }

        // Normal close: paint 1 cover frame over live canvas -> swap to GALLERY -> start gliding immediately
        // Reversed close (from mid-open Back): already on GALLERY & covered -> starts moving on next frame (0ms)
        if (z.startPose == null) {
            withFrameNanos { }
            z.closeCoverDrawn.complete(Unit)
            snapshotFlow { vm.screen == Screen.GALLERY || vm.activeOpeningFlight != null }.first { it }
        }

        val paceDiv = pace.coerceIn(0.25f, 4f)
        val totalSec = if (z.startPose != null) zLerp(0.36f, CLOSE_DURATION_SEC, startBg.coerceIn(0.2f, 1f)) else CLOSE_DURATION_SEC
        var elapsed = 0f
        var lastNs = withFrameNanos { it }

        while (true) {
            val nowNs = withFrameNanos { it }
            val rawDt = (nowNs - lastNs) / 1_000_000_000f
            lastNs = nowNs
            val dt = (rawDt / paceDiv).coerceIn(0.001f, 0.033f)

            elapsed += dt
            val t = (elapsed / totalSec).coerceIn(0f, 1f)
            clock.rawT = t

            val closeE = CloseSizeGraph.transform(t)
            z.livePose.bgProgress = (startBg * (1f - closeE)).coerceIn(0f, 1f)
            vm.updateClosingBgProgress()
            if (t >= 1f) break
        }

        z.livePose.bgProgress = 0f
        vm.updateClosingBgProgress()

        // If another artwork is currently opening on top, rest seamlessly in the thumbnail slot
        // until the opening backdrop finishes fading away (avoids an empty-slot flash in the snapshot).
        if (vm.activeOpeningFlight != null && openBackdrop.backdropFade < 0.99f) {
            snapshotFlow { vm.activeOpeningFlight == null || openBackdrop.backdropFade >= 0.99f }.first { it }
        }

        vm.finishGalleryFlight(z)
    }

    val density = LocalDensity.current
    val odd = Math.floorMod(z.turns, 2) == 1
    val canvasPlace = z.canvas
    val startPose = z.startPose
    val baseTurn = Math.floorMod(z.turns, 4) * (PI / 2.0).toFloat()
    var deltaAngle = canvasPlace.angle - baseTurn
    while (deltaAngle > PI) deltaAngle -= (2.0 * PI).toFloat()
    while (deltaAngle < -PI) deltaAngle += (2.0 * PI).toFloat()
    val targetCellAngleDeg = Math.toDegrees((if (z.picturePreTurned) 0.0 else baseTurn.toDouble())).toFloat()
    val startCanvasAngleDeg = Math.toDegrees((if (z.picturePreTurned) deltaAngle.toDouble() else (baseTurn + deltaAngle).toDouble())).toFloat()

    // Safe viewport-clamped layout size so zoomed-in closes never get clamped/offset
    val aspectW = (if (z.picturePreTurned && odd) canvasPlace.size.height else canvasPlace.size.width).coerceAtLeast(1f)
    val aspectH = (if (z.picturePreTurned && odd) canvasPlace.size.width else canvasPlace.size.height).coerceAtLeast(1f)
    val fitK = minOf(winW / aspectW, winH / aspectH).coerceAtMost(1f)
    val layWdp = with(density) { (aspectW * fitK).coerceAtLeast(1f).toDp() }
    val layHdp = with(density) { (aspectH * fitK).coerceAtLeast(1f).toDp() }

    // Shadow behind closing card
    Box(
        Modifier
            .size(layWdp, layHdp)
            .graphicsLayer {
                val lw = size.width.coerceAtLeast(1f)
                val lh = size.height.coerceAtLeast(1f)
                val t = clock.rawT.coerceIn(0f, 1f)
                val e = CloseSizeGraph.transform(t)
                val uSize = 1f - e
                val orig = rootOriginRef[0]
                val cell = z.cell.translate(-orig)
                val cellW = (if (!z.picturePreTurned && odd) cell.height else cell.width).coerceAtLeast(1f)
                val cellH = (if (!z.picturePreTurned && odd) cell.width else cell.height).coerceAtLeast(1f)
                val fullW = (if (z.picturePreTurned && odd) canvasPlace.size.height else canvasPlace.size.width).coerceAtLeast(1f)
                val fullH = (if (z.picturePreTurned && odd) canvasPlace.size.width else canvasPlace.size.height).coerceAtLeast(1f)

                val cardW = if (startPose != null) zLerp(startPose.width, cellW, e).coerceAtLeast(1f) else zLerp(cellW, fullW, uSize).coerceAtLeast(1f)
                val cardH = if (startPose != null) zLerp(startPose.height, cellH, e).coerceAtLeast(1f) else zLerp(cellH, fullH, uSize).coerceAtLeast(1f)

                val visRatio = maxOf(cardW / winW, cardH / winH)
                val roundGate = 1f - zSmoothstep(0.85f, 1.12f, visRatio)
                val roundBell = smoothThreeKeyBell(t, peakT = 0.44f)
                val roundEnv = if (startPose != null) {
                    (1f - TiltFallGraph.transform(t)) * roundGate
                } else {
                    (roundBell * roundGate).coerceIn(0f, 1f)
                }
                val parallelFade = if (openBackdrop.ownerId != -1L) (1f - openBackdrop.backdropFade).coerceIn(0f, 1f) else 1f
                val shadowAlpha = 0.28f * roundEnv * parallelFade
                alpha = shadowAlpha
                if (shadowAlpha <= 0.004f) return@graphicsLayer

                val isZoomedClose = startPose == null && (fullW > winW * 1.02f || fullH > winH * 1.02f)
                val ePos = if (isZoomedClose) e else ClosePosGraph.transform(t)
                val curCenter = if (startPose != null) {
                    lerp(Offset(startPose.centerX, startPose.centerY), cell.center, ePos)
                } else {
                    lerp(cell.center, canvasPlace.centre - orig, 1f - ePos)
                }

                val nx = ((cell.center.x - winW * 0.5f) / (winW * 0.5f)).coerceIn(-1f, 1f)
                val tiltBell = smoothThreeKeyBell(t, peakT = 0.44f)
                val rotX: Float
                val rotY: Float
                val drawAngleDeg: Float
                val screenCornerPx: Float
                if (startPose != null) {
                    val decay = 1f - TiltFallGraph.transform(t)
                    rotX = startPose.rotX * decay - 5.2f * tiltBell
                    rotY = startPose.rotY * decay + nx * 2.8f * tiltBell
                    drawAngleDeg = zLerp(startPose.rotZ, targetCellAngleDeg, e)
                    screenCornerPx = zLerp(startPose.cornerPx, 8f * densityPx, TiltFallGraph.transform(t))
                } else {
                    val tiltGate = 1f - zSmoothstep(1.25f, 1.85f, visRatio)
                    val tiltEnv = (tiltBell * tiltGate).coerceIn(0f, 1f)
                    rotX = -7.5f * tiltEnv
                    rotY = nx * 3.0f * tiltEnv
                    drawAngleDeg = zLerp(targetCellAngleDeg, startCanvasAngleDeg, uSize)
                    val baseCornerDp = zLerp(0f, 8f, zSmoothstep(0.0f, 0.45f, t)) * roundGate
                    val maxCornerDp = (minOf(cardW, cardH) * 0.44f / densityPx).coerceAtLeast(0f)
                    screenCornerPx = (baseCornerDp + 26f * roundEnv).coerceIn(0f, maxCornerDp) * densityPx
                }

                val sx = (cardW / lw).coerceAtLeast(0.01f) * 1.022f
                val sy = (cardH / lh).coerceAtLeast(0.01f) * 1.022f
                val avgScale = (sx + sy) * 0.5f
                val localCornerPx = (screenCornerPx / avgScale).coerceIn(0f, minOf(lw, lh) * 0.48f)

                scaleX = sx
                scaleY = sy
                translationX = curCenter.x - lw * 0.5f
                translationY = curCenter.y - lh * 0.5f + 10f * densityPx * roundEnv
                rotationX = rotX
                rotationY = rotY
                rotationZ = drawAngleDeg
                cameraDistance = WIDE_CAMERA_DISTANCE * this.density
                transformOrigin = TransformOrigin.Center
                clip = true
                shape = RoundedCornerShape(localCornerPx)
            }
            .background(Color.Black),
    )

    // Closing 3D Artwork Card
    Box(
        Modifier
            .size(layWdp, layHdp)
            .graphicsLayer {
                val lw = size.width.coerceAtLeast(1f)
                val lh = size.height.coerceAtLeast(1f)
                val t = clock.rawT.coerceIn(0f, 1f)
                val e = CloseSizeGraph.transform(t)
                val uSize = 1f - e
                val parallelFade = if (openBackdrop.ownerId != -1L) (1f - openBackdrop.backdropFade).coerceIn(0f, 1f) else 1f
                alpha = parallelFade

                val orig = rootOriginRef[0]
                val cell = z.cell.translate(-orig)
                val cellW = (if (!z.picturePreTurned && odd) cell.height else cell.width).coerceAtLeast(1f)
                val cellH = (if (!z.picturePreTurned && odd) cell.width else cell.height).coerceAtLeast(1f)
                val fullW = (if (z.picturePreTurned && odd) canvasPlace.size.height else canvasPlace.size.width).coerceAtLeast(1f)
                val fullH = (if (z.picturePreTurned && odd) canvasPlace.size.width else canvasPlace.size.height).coerceAtLeast(1f)

                val cardW = if (startPose != null) zLerp(startPose.width, cellW, e).coerceAtLeast(1f) else zLerp(cellW, fullW, uSize).coerceAtLeast(1f)
                val cardH = if (startPose != null) zLerp(startPose.height, cellH, e).coerceAtLeast(1f) else zLerp(cellH, fullH, uSize).coerceAtLeast(1f)

                val isZoomedClose = startPose == null && (fullW > winW * 1.02f || fullH > winH * 1.02f)
                val ePos = if (isZoomedClose) e else ClosePosGraph.transform(t)
                val curCenter = if (startPose != null) {
                    lerp(Offset(startPose.centerX, startPose.centerY), cell.center, ePos)
                } else {
                    lerp(cell.center, canvasPlace.centre - orig, 1f - ePos)
                }

                val visRatio = maxOf(cardW / winW, cardH / winH)
                val roundGate = 1f - zSmoothstep(0.85f, 1.12f, visRatio)
                val nx = ((cell.center.x - winW * 0.5f) / (winW * 0.5f)).coerceIn(-1f, 1f)
                val tiltBell = smoothThreeKeyBell(t, peakT = 0.44f)

                val rotX: Float
                val rotY: Float
                val drawAngleDeg: Float
                val screenCornerPx: Float
                val mirrorScaleX: Float
                if (startPose != null) {
                    val decay = 1f - TiltFallGraph.transform(t)
                    rotX = startPose.rotX * decay - 5.2f * tiltBell
                    rotY = startPose.rotY * decay + nx * 2.8f * tiltBell
                    drawAngleDeg = zLerp(startPose.rotZ, targetCellAngleDeg, e)
                    screenCornerPx = zLerp(startPose.cornerPx, 8f * densityPx, TiltFallGraph.transform(t))
                    mirrorScaleX = zLerp(startPose.mirrorX, 1f, e)
                } else {
                    val tiltGate = 1f - zSmoothstep(1.25f, 1.85f, visRatio)
                    val tiltEnv = (tiltBell * tiltGate).coerceIn(0f, 1f)
                    val roundEnv = (tiltBell * roundGate).coerceIn(0f, 1f)
                    rotX = -7.5f * tiltEnv
                    rotY = nx * 3.0f * tiltEnv
                    drawAngleDeg = zLerp(targetCellAngleDeg, startCanvasAngleDeg, uSize)
                    val baseCornerDp = zLerp(0f, 8f, zSmoothstep(0.0f, 0.45f, t)) * roundGate
                    val maxCornerDp = (minOf(cardW, cardH) * 0.44f / densityPx).coerceAtLeast(0f)
                    screenCornerPx = (baseCornerDp + 26f * roundEnv).coerceIn(0f, maxCornerDp) * densityPx
                    mirrorScaleX = if (canvasPlace.mirrored) (1f - 2f * uSize) else 1f
                }

                // Publish exact live pose so re-tapping this same artwork mid-close catches it cleanly in mid-air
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
                lp.valid = true

                if (parallelFade <= 0.004f) return@graphicsLayer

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
                clip = localCornerPx > 0.25f
                if (localCornerPx > 0.25f) {
                    shape = RoundedCornerShape(localCornerPx)
                }
            }
            .background(Color.White)
            .drawWithContent {
                drawContent()
                val t = clock.rawT.coerceIn(0f, 1f)
                val lp = z.livePose
                val visRatio = maxOf(lp.width / winW, lp.height / winH)
                val roundGate = 1f - zSmoothstep(0.85f, 1.12f, visRatio)
                val roundBell = smoothThreeKeyBell(t, peakT = 0.44f)
                val roundEnv = if (startPose != null) {
                    (1f - TiltFallGraph.transform(t)) * roundGate
                } else {
                    (roundBell * roundGate).coerceIn(0f, 1f)
                }
                val parallelFade = if (openBackdrop.ownerId != -1L) (1f - openBackdrop.backdropFade).coerceIn(0f, 1f) else 1f
                val rimAlpha = 0.28f * roundEnv * parallelFade
                if (rimAlpha > 0.008f) {
                    val lw = size.width.coerceAtLeast(1f)
                    val lh = size.height.coerceAtLeast(1f)
                    val avgScale = ((lp.width / lw) + (lp.height / lh)) * 0.5f
                    val safeScale = avgScale.coerceAtLeast(0.05f)
                    val localCornerPx = (lp.cornerPx / safeScale).coerceIn(0f, minOf(lw, lh) * 0.48f)
                    drawRoundRect(
                        brush = rimBrush,
                        alpha = rimAlpha,
                        cornerRadius = CornerRadius(localCornerPx, localCornerPx),
                        style = Stroke(width = (1.15f * densityPx / safeScale).coerceAtLeast(0.5f)),
                    )
                }
            },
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
