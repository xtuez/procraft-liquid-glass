package io.github.artcraftandroid.procraft.ui
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.LaunchedEffect

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.CollectionAffine
import io.github.artcraftandroid.procraft.canvas.CollectionBoard
import io.github.artcraftandroid.procraft.tr
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewModelScope
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import kotlinx.coroutines.launch

private const val SIBLING_ARTBOARD_GLASS_AGSL = """
uniform shader content;
uniform float2 uRectSize;
uniform float2 uNodeSize;
uniform float uPad;
uniform float uRadius;
uniform float uDensity;
uniform float uIsLight;
uniform float uAlpha;

float sdRoundedBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}

float2 liquidNormal(float2 p, float2 b, float r) {
    float eps = 1.25;
    float dx = sdRoundedBox(p + float2(eps, 0.0), b, r) - sdRoundedBox(p - float2(eps, 0.0), b, r);
    float dy = sdRoundedBox(p + float2(0.0, eps), b, r) - sdRoundedBox(p - float2(0.0, eps), b, r);
    float2 g = float2(dx, dy);
    float len = length(g);
    return len > 1e-4 ? (g / len) : float2(0.0);
}

half4 main(float2 fragCoord) {
    float2 localPos = fragCoord - float2(uPad, uPad);
    float2 halfSize = max(uRectSize * 0.5, float2(1.0));
    float minHalf = max(min(halfSize.x, halfSize.y), 1.0);
    float radius = clamp(uRadius, 0.0, minHalf);
    float2 p = localPos - halfSize;
    float d = sdRoundedBox(p, halfSize, radius);

    float coverage = (1.0 - smoothstep(-0.75, 0.75, d)) * uAlpha;
    if (coverage <= 0.001) {
        return half4(0.0);
    }

    // Identical v3 Frosted Liquid Glass optics to backdrop.wgsl
    float bezel = max(min(15.5 * uDensity, minHalf * 0.72), 4.5 * uDensity);
    float t = clamp(-d / bezel, 0.0, 1.0);
    float uEdge = 1.0 - t;

    float2 samplePos = fragCoord;
    float highlight = 0.0;
    if (uEdge > 0.001) {
        float2 n2d = liquidNormal(p, halfSize, radius);
        float u2 = uEdge * uEdge;
        float uCurve = uEdge * sqrt(max(uEdge, 0.0));
        float bend = (uCurve * 1.15) / sqrt(max(1.0 - u2 * 0.94, 0.06));
        float refractAmp = min(22.5 * uDensity, minHalf * 0.92);
        float refractPx = refractAmp * clamp(bend, 0.0, 3.4);
        samplePos = clamp(fragCoord - n2d * refractPx, float2(0.5), max(uNodeSize - float2(0.5), float2(0.5)));

        float rimW = max(2.4 * uDensity, 2.2);
        float rimT = 1.0 - clamp(-d / rimW, 0.0, 1.0);
        float crispRim = (rimT * rimT) * smoothstep(0.0, max(0.85 * uDensity, 0.8), -d);
        float wideSheen = (u2 * uEdge) * smoothstep(0.0, max(1.2 * uDensity, 1.0), -d);

        float2 keyDir = normalize(float2(-0.55, -0.83));
        float2 bounceDir = normalize(float2(0.55, 0.83));
        float dKey = max(dot(n2d, keyDir), 0.0);
        float dBounce = max(dot(n2d, bounceDir), 0.0);
        float dirSpec = dKey * dKey * mix(0.46, 0.44, uIsLight)
            + dBounce * dBounce * sqrt(max(dBounce, 0.0)) * mix(0.22, 0.22, uIsLight);
        float fresnelRing = mix(0.15, 0.24, uIsLight);
        highlight = (dirSpec + fresnelRing) * crispRim + (dirSpec * 0.26 + mix(0.032, 0.062, uIsLight)) * wideSheen;
    }

    half4 acc = content.eval(samplePos);
    float imgAlpha = clamp(float(acc.a), 0.0, 1.0);
    float finalAlpha = coverage * imgAlpha;
    if (finalAlpha <= 0.002) {
        return half4(0.0);
    }

    float3 rgb = float3(acc.rgb) / max(imgAlpha, 0.001);
    float luma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
    float satBoost = mix(1.22, 1.16, uIsLight);
    rgb = clamp(mix(float3(luma), rgb, satBoost), float3(0.0), float3(1.0));

    float3 tintRgb = mix(float3(0.08, 0.085, 0.105), float3(0.965, 0.972, 0.985), uIsLight);
    float tintAmt = mix(0.34, 0.44, uIsLight);
    rgb = mix(rgb, tintRgb, tintAmt);

    float postLuma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
    if (uIsLight < 0.5) {
        float glare = smoothstep(0.62, 0.95, postLuma);
        rgb = mix(rgb, float3(0.08, 0.085, 0.105), glare * 0.22);
    } else {
        float deep = 1.0 - smoothstep(0.08, 0.34, postLuma);
        rgb = mix(rgb, float3(0.96, 0.97, 0.985), deep * 0.22);
    }

    rgb = clamp(rgb + float3(highlight), float3(0.0), float3(1.0));
    return half4(half3(rgb * finalAlpha), half(finalAlpha));
}
"""

/**
 * Clips out every active Liquid Glass bar/panel rect (`vm.backdrops`) so sibling artboards
 * and focus frames NEVER cover the Rust-rendered glass behind bars, sliders, or popovers.
 */
private fun Modifier.behindLiquidGlass(vm: CanvasViewModel): Modifier = drawWithContent {
    if (Pc.disableLiquidGlass) {
        drawContent()
        return@drawWithContent
    }
    // Reading version inside draw scope invalidates draw-only (zero recompositions)
    val _ver = vm.backdrops.version
    val glassRects = vm.backdrops.allGlassRects()
    if (glassRects.isEmpty() || _ver < 0) {
        drawContent()
    } else {
        val holes = Path().apply {
            for (r in glassRects) {
                val cr = r[4].coerceAtLeast(0f)
                addRoundRect(RoundRect(r[0], r[1], r[2], r[3], CornerRadius(cr, cr)))
            }
        }
        clipPath(holes, ClipOp.Difference) {
            this@drawWithContent.drawContent()
        }
    }
}

/**
 * Procreate 6-style Canvas Collections world-space overlay:
 * - Works from 1 artboard (zoom out reveals the ~1.55x translucent frame & rotated `•••` handle with Add Artboard).
 * - World stays 100% locked when switching artboards while the ~1.55x frame & `•••` glide smoothly to the tapped artboard.
 * - Sibling artboards and frames stay strictly behind all Liquid Glass bars/panels via `behindLiquidGlass(vm)`.
 * - Keeps the live SurfaceView surround & Liquid Glass uninterrupted during in-place switches (zero brightness shift).
 */
@Composable
fun CanvasCollectionOverlay(vm: CanvasViewModel) {
    val boards = vm.collectionBoards
    if (boards.isEmpty()) return
    val activeBoard = boards.firstOrNull { it.id == vm.activeBoardId } ?: boards.first()
    val focusBoard = boards.firstOrNull { it.id == (vm.visualFocusBoardId ?: vm.activeBoardId) } ?: activeBoard
    val affine = CollectionAffine.from(vm.viewMatrix)
    val density = LocalDensity.current

    var draggingBoard by remember { mutableStateOf(false) }
    var renamingBoard by remember { mutableStateOf<CollectionBoard?>(null) }

    val winW = vm.windowSize.x.takeIf { it > 1f } ?: vm.windowPx.width.toFloat().coerceAtLeast(1f)
    val winH = vm.windowSize.y.takeIf { it > 1f } ?: vm.windowPx.height.toFloat().coerceAtLeast(1f)
    val activeW = activeBoard.width.toFloat().coerceAtLeast(1f)
    val activeH = activeBoard.height.toFloat().coerceAtLeast(1f)
    val focusW = focusBoard.width.toFloat().coerceAtLeast(1f)
    val focusH = focusBoard.height.toFloat().coerceAtLeast(1f)
    val screenW = focusW * affine.zoom
    val screenH = focusH * affine.zoom

    val absCos = kotlin.math.abs(kotlin.math.cos(affine.rotationRad.toDouble())).toFloat()
    val absSin = kotlin.math.abs(kotlin.math.sin(affine.rotationRad.toDouble())).toFloat()
    val screenBoxW = screenW * absCos + screenH * absSin
    val screenBoxH = screenW * absSin + screenH * absCos
    val fillRatio = maxOf(screenBoxW / winW, screenBoxH / winH)
    val zoomedOut = fillRatio < 0.72f
    val showFrameTarget = (zoomedOut || draggingBoard || vm.collectionMenuOpen || vm.visualFocusBoardId != null) &&
        !vm.barsHidden &&
        !vm.transforming &&
        !vm.selecting &&
        !vm.guideEditing &&
        vm.cropRect == null &&
        vm.textInfo == null
    val frameAlpha by animateFloatAsState(
        targetValue = if (showFrameTarget) 1f else 0f,
        animationSpec = tween(durationMillis = 160),
        label = "collectionFrameAlpha",
    )

    // Refresh off-canvas layer preview only when the artboard indicator is visible
    LaunchedEffect(vm.activeBoardId, vm.sessionEpoch, vm.offCanvasRevision, showFrameTarget, vm.collectionSwitching) {
        if (showFrameTarget && !vm.collectionSwitching) {
            vm.refreshOffCanvasPreview()
        }
    }

    // Smooth world-space glide/morph of the active ~1.55x frame & ••• pill immediately on tap
    val glideSpec = remember { spring<Float>(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow) }
    val animWX by animateFloatAsState(targetValue = focusBoard.x, animationSpec = glideSpec, label = "frameWX")
    val animWY by animateFloatAsState(targetValue = focusBoard.y, animationSpec = glideSpec, label = "frameWY")
    val animWW by animateFloatAsState(targetValue = focusW, animationSpec = glideSpec, label = "frameWW")
    val animWH by animateFloatAsState(targetValue = focusH, animationSpec = glideSpec, label = "frameWH")

    val frameWX = if (draggingBoard) activeBoard.x else animWX
    val frameWY = if (draggingBoard) activeBoard.y else animWY
    val frameWW = if (draggingBoard) activeW else animWW.coerceAtLeast(1f)
    val frameWH = if (draggingBoard) activeH else animWH.coerceAtLeast(1f)

    // Softly blur neighboring artboards when focused/fitted (e.g. fast-pinch or Fit Canvas)
    val focusBlurTarget = if (boards.size > 1 && !draggingBoard) {
        ((fillRatio - 0.58f) / 0.16f).coerceIn(0f, 1f)
    } else {
        0f
    }
    val focusBlurFactor by animateFloatAsState(
        targetValue = focusBlurTarget,
        animationSpec = tween(durationMillis = 200),
        label = "neighborFocusBlur",
    )

    val uniformPad = (minOf(frameWW, frameWH) * 0.24f).coerceAtLeast(maxOf(frameWW, frameWH) * 0.14f)
    val padX = uniformPad
    val padY = uniformPad
    val frameLocalX = frameWX - activeBoard.x
    val frameLocalY = frameWY - activeBoard.y
    val rotDeg = Math.toDegrees(affine.rotationRad.toDouble()).toFloat()
    val flipX = if (affine.isFlippedX) -1f else 1f
    val isLight = Pc.light
    // Never paint an opaque screen cover during live in-place rebind; only fallback if SurfaceView actually unmounted
    val surfaceGone = !vm.collectionSurfaceActive
    val drawActiveSnap = vm.collectionHandoffCover || surfaceGone
    val drawSurroundCover = surfaceGone || vm.collectionHandoffMoved

    Box(Modifier.fillMaxSize()) {
        // 0. Surround cover when SurfaceView is unmounted OR user actively pans/zooms during the ~20ms handoff
        if (drawSurroundCover) {
            Canvas(Modifier.fillMaxSize().behindLiquidGlass(vm)) {
                drawRect(if (isLight) Color(0xFFC2C4C8) else Color(0xFF141518))
                val step = 16.dp.toPx()
                val lineCol = if (isLight) Color(0x12000000) else Color(0x14FFFFFF)
                val gOrig = vm.gridOrigin ?: Offset.Zero
                val ox = ((gOrig.x % step) + step) % step
                val oy = ((gOrig.y % step) + step) % step
                var gx = ox
                while (gx < size.width) {
                    drawLine(lineCol, Offset(gx, 0f), Offset(gx, size.height), strokeWidth = 1f)
                    gx += step
                }
                var gy = oy
                while (gy < size.height) {
                    drawLine(lineCol, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
                    gy += step
                }
            }
        }

        // 1. Sibling artboards layer (clipped strictly behind Liquid Glass AFTER blur so blur never bleeds over bars)
        if (boards.size > 1 || drawActiveSnap) {
            val blurDp = (focusBlurFactor * 12f).dp
            val siblingAlpha = 1f - 0.75f * focusBlurFactor
            Box(Modifier.fillMaxSize().behindLiquidGlass(vm)) {
                Canvas(
                    Modifier
                        .fillMaxSize()
                        .then(if (blurDp.value > 0.35f) Modifier.blur(blurDp, BlurredEdgeTreatment.Unbounded) else Modifier),
                ) {
                    for (board in boards) {
                        val isActive = board.id == activeBoard.id
                        if (isActive && !drawActiveSnap) continue
                        val lx = board.x - activeBoard.x
                        val ly = board.y - activeBoard.y
                        val tl = affine.toScreen(lx, ly)
                        val bw = board.width * affine.zoom
                        val bh = board.height * affine.zoom
                        if (bw < 1.5f || bh < 1.5f) continue

                        val alphaMul = if (isActive) 1f else siblingAlpha
                        val thumb = vm.collectionThumbs[board.id]
                        withTransform({
                            translate(left = tl.x, top = tl.y)
                            rotate(degrees = rotDeg, pivot = Offset.Zero)
                            if (flipX < 0f) scale(scaleX = -1f, scaleY = 1f, pivot = Offset.Zero)
                        }) {
                            drawRect(
                                color = Color(0x38000000).copy(alpha = 0.22f * alphaMul),
                                topLeft = Offset(0f, 3.dp.toPx()),
                                size = Size(bw, bh),
                            )
                            drawRect(
                                color = Color(0xFFF5F5F7).copy(alpha = alphaMul),
                                topLeft = Offset.Zero,
                                size = Size(bw, bh),
                            )
                            if (thumb != null) {
                                drawImage(
                                    image = thumb,
                                    dstOffset = IntOffset.Zero,
                                    dstSize = IntSize(bw.roundToInt().coerceAtLeast(1), bh.roundToInt().coerceAtLeast(1)),
                                    alpha = alphaMul,
                                    filterQuality = FilterQuality.Medium,
                                )
                            }
                            drawRect(
                                color = (if (isLight) Color(0x28000000) else Color(0x2EFFFFFF)).copy(alpha = 0.20f * alphaMul),
                                topLeft = Offset.Zero,
                                size = Size(bw, bh),
                                style = Stroke(width = 1.dp.toPx()),
                            )
                        }
                    }
                }
            }
        }

        // 1b. Live Liquid Glass pass over unfocused sibling artboards so floating panels/bars refract & frost them too!
        if (!Pc.disableLiquidGlass && boards.size > 1) {
            val glassNodePool = remember { ArrayList<RenderNode>() }
            val glassShaderPool = remember { ArrayList<RuntimeShader>() }
            val bgPaint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
            val bmpPaint = remember { android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG) }
            val borderPaint = remember {
                android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    style = android.graphics.Paint.Style.STROKE
                }
            }
            Canvas(Modifier.fillMaxSize()) {
                val _ver = vm.backdrops.version
                val glassRects = vm.backdrops.allGlassRects()
                if (_ver < 0 || glassRects.isEmpty()) return@Canvas

                // Precompute screen bounding boxes for unfocused artboards
                class SiblingBox(
                    val board: CollectionBoard,
                    val tl: Offset,
                    val bw: Float,
                    val bh: Float,
                    val minX: Float,
                    val minY: Float,
                    val maxX: Float,
                    val maxY: Float,
                )
                val sibs = ArrayList<SiblingBox>(boards.size)
                for (board in boards) {
                    if (board.id == activeBoard.id) continue
                    val lx = board.x - activeBoard.x
                    val ly = board.y - activeBoard.y
                    val tl = affine.toScreen(lx, ly)
                    val tr = affine.toScreen(lx + board.width, ly)
                    val bl = affine.toScreen(lx, ly + board.height)
                    val br = affine.toScreen(lx + board.width, ly + board.height)
                    val bw = board.width * affine.zoom
                    val bh = board.height * affine.zoom
                    if (bw < 1.5f || bh < 1.5f) continue
                    sibs.add(
                        SiblingBox(
                            board = board,
                            tl = tl,
                            bw = bw,
                            bh = bh,
                            minX = minOf(tl.x, tr.x, bl.x, br.x),
                            minY = minOf(tl.y, tr.y, bl.y, br.y),
                            maxX = maxOf(tl.x, tr.x, bl.x, br.x),
                            maxY = maxOf(tl.y, tr.y, bl.y, br.y),
                        ),
                    )
                }
                if (sibs.isEmpty()) return@Canvas

                val sibAlpha = (1f - 0.75f * focusBlurFactor).coerceIn(0f, 1f)
                if (sibAlpha <= 0.01f) return@Canvas
                val padPx = (20f * this.density).roundToInt().coerceAtLeast(8)
                val blurPx = (6.8f * this.density).coerceAtLeast(1f)
                val blurFx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                } else {
                    null
                }

                drawIntoCanvas { composeCanvas ->
                    val nc = composeCanvas.nativeCanvas
                    val canHardwareAgsl = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        blurFx != null && nc.isHardwareAccelerated
                    var poolIdx = 0
                    for (r in glassRects) {
                        if (r.size < 6) continue
                        val rx0 = r[0]; val ry0 = r[1]; val rx1 = r[2]; val ry1 = r[3]
                        val cornerPx = r[4].coerceAtLeast(0f)
                        val gAlpha = r[5].coerceIn(0f, 1f)
                        val rw = rx1 - rx0
                        val rh = ry1 - ry0
                        if (rw < 2f || rh < 2f || gAlpha <= 0.02f) continue

                        // Skip glass rects that do not overlap any unfocused artboard (padded for blur/refraction reach)
                        var hitsAny = false
                        for (sb in sibs) {
                            if (sb.maxX >= rx0 - padPx && sb.minX <= rx1 + padPx &&
                                sb.maxY >= ry0 - padPx && sb.minY <= ry1 + padPx
                            ) {
                                hitsAny = true
                                break
                            }
                        }
                        if (!hitsAny) continue

                        if (canHardwareAgsl && poolIdx < 16) {
                            while (glassNodePool.size <= poolIdx) {
                                glassNodePool.add(RenderNode("sibling_glass_$poolIdx"))
                                glassShaderPool.add(RuntimeShader(SIBLING_ARTBOARD_GLASS_AGSL))
                            }
                            val node = glassNodePool[poolIdx]
                            val shader = glassShaderPool[poolIdx]
                            poolIdx++

                            val nw = (rw.roundToInt() + padPx * 2).coerceAtLeast(2)
                            val nh = (rh.roundToInt() + padPx * 2).coerceAtLeast(2)
                            node.setPosition(0, 0, nw, nh)
                            val rec = node.beginRecording(nw, nh)
                            rec.translate(-(rx0 - padPx), -(ry0 - padPx))
                            for (sb in sibs) {
                                if (sb.maxX < rx0 - padPx || sb.minX > rx1 + padPx ||
                                    sb.maxY < ry0 - padPx || sb.minY > ry1 + padPx
                                ) continue
                                rec.save()
                                rec.translate(sb.tl.x, sb.tl.y)
                                rec.rotate(rotDeg)
                                if (flipX < 0f) rec.scale(-1f, 1f)
                                val alphaInt = (255f * sibAlpha).roundToInt().coerceIn(0, 255)
                                bgPaint.color = android.graphics.Color.argb(alphaInt, 245, 245, 247)
                                rec.drawRect(0f, 0f, sb.bw, sb.bh, bgPaint)
                                val thumb = vm.collectionThumbs[sb.board.id]
                                if (thumb != null) {
                                    bmpPaint.alpha = alphaInt
                                    rec.drawBitmap(
                                        thumb.asAndroidBitmap(),
                                        null,
                                        android.graphics.RectF(0f, 0f, sb.bw, sb.bh),
                                        bmpPaint,
                                    )
                                }
                                borderPaint.strokeWidth = 1f * this.density
                                borderPaint.color = if (isLight) {
                                    android.graphics.Color.argb((52f * sibAlpha).roundToInt(), 0, 0, 0)
                                } else {
                                    android.graphics.Color.argb((60f * sibAlpha).roundToInt(), 255, 255, 255)
                                }
                                rec.drawRect(0f, 0f, sb.bw, sb.bh, borderPaint)
                                rec.restore()
                            }
                            node.endRecording()

                            shader.setFloatUniform("uRectSize", rw, rh)
                            shader.setFloatUniform("uNodeSize", nw.toFloat(), nh.toFloat())
                            shader.setFloatUniform("uPad", padPx.toFloat())
                            shader.setFloatUniform("uRadius", cornerPx)
                            shader.setFloatUniform("uDensity", this.density)
                            shader.setFloatUniform("uIsLight", if (isLight) 1f else 0f)
                            shader.setFloatUniform("uAlpha", gAlpha)
                            val glassFx = RenderEffect.createRuntimeShaderEffect(shader, "content")
                            node.setRenderEffect(RenderEffect.createChainEffect(glassFx, blurFx))

                            nc.save()
                            nc.translate(rx0 - padPx, ry0 - padPx)
                            nc.drawRenderNode(node)
                            nc.restore()
                        }
                    }
                }
            }
        }

        // 1c. Figma-style Flow starting-point tags (▶ Flow 1) above artboard corners when zoomed out
        if (frameAlpha > 0.05f && vm.collectionFlows.isNotEmpty()) {
            Box(Modifier.fillMaxSize().behindLiquidGlass(vm)) {
                for (fl in vm.collectionFlows) {
                    val b = boards.firstOrNull { it.id == fl.boardId } ?: continue
                    val lx = b.x - activeBoard.x
                    val ly = b.y - activeBoard.y
                    val tl = affine.toScreen(lx, ly)
                    val tagY = (tl.y - with(density) { 26.dp.toPx() }).roundToInt()
                    val tagX = tl.x.roundToInt()
                    Row(
                        Modifier
                            .offset { IntOffset(tagX, tagY) }
                            .graphicsLayer { alpha = frameAlpha }
                            .clip(SmoothRoundedCornerShape(8.dp))
                            .background(if (fl.name == "Flow 1") Pc.Accent else if (isLight) Color(0xD8282B33) else Color(0xD8383C48))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("▶", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        Text(fl.name, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }

        // 2. Smoothly gliding ~1.55x translucent rounded frame behind the active artboard & behind Liquid Glass bars
        if (frameAlpha > 0.01f) {
            Canvas(Modifier.fillMaxSize().behindLiquidGlass(vm)) {
                val frameTl = affine.toScreen(frameLocalX - padX, frameLocalY - padY)
                val fw = (frameWW + padX * 2f) * affine.zoom
                val fh = (frameWH + padY * 2f) * affine.zoom
                val crPx = (16.dp.toPx() * (affine.zoom * 2.5f).coerceIn(0.65f, 1.35f)).coerceIn(8.dp.toPx(), 24.dp.toPx())

                val boardHoles = Path().apply {
                    for (b in boards) {
                        val bRelX = (b.x - (frameWX - padX)) * affine.zoom
                        val bRelY = (b.y - (frameWY - padY)) * affine.zoom
                        addRect(Rect(bRelX, bRelY, bRelX + b.width * affine.zoom, bRelY + b.height * affine.zoom))
                    }
                }

                withTransform({
                    translate(left = frameTl.x, top = frameTl.y)
                    rotate(degrees = rotDeg, pivot = Offset.Zero)
                    if (flipX < 0f) scale(scaleX = -1f, scaleY = 1f, pivot = Offset.Zero)
                }) {
                    val frameFill = if (isLight) {
                        Color.Black.copy(alpha = (if (draggingBoard) 0.085f else 0.055f) * frameAlpha)
                    } else {
                        Color.White.copy(alpha = (if (draggingBoard) 0.11f else 0.065f) * frameAlpha)
                    }
                    val frameStroke = if (isLight) {
                        Color.Black.copy(alpha = (if (draggingBoard) 0.28f else 0.18f) * frameAlpha)
                    } else {
                        Color.White.copy(alpha = (if (draggingBoard) 0.42f else 0.24f) * frameAlpha)
                    }
                    clipPath(boardHoles, ClipOp.Difference) {
                        // Semi-transparent preview of off-canvas layer content (visible strictly with indicator box)
                        val off = vm.offCanvasPreview
                        if (off != null && off.boardId == activeBoard.id && (vm.visualFocusBoardId == null || vm.visualFocusBoardId == activeBoard.id)) {
                            val actRelX = (activeBoard.x - (frameWX - padX)) * affine.zoom
                            val actRelY = (activeBoard.y - (frameWY - padY)) * affine.zoom
                            val ox = (actRelX + off.x * affine.zoom).roundToInt()
                            val oy = (actRelY + off.y * affine.zoom).roundToInt()
                            val ow = (off.width * affine.zoom).roundToInt().coerceAtLeast(1)
                            val oh = (off.height * affine.zoom).roundToInt().coerceAtLeast(1)
                            drawImage(
                                image = off.bitmap,
                                dstOffset = IntOffset(ox, oy),
                                dstSize = IntSize(ow, oh),
                                alpha = 0.44f * frameAlpha,
                                filterQuality = FilterQuality.Medium,
                            )
                        }
                        drawRoundRect(
                            color = frameFill,
                            topLeft = Offset.Zero,
                            size = Size(fw, fh),
                            cornerRadius = CornerRadius(crPx, crPx),
                        )
                    }
                    drawRoundRect(
                        color = frameStroke,
                        topLeft = Offset.Zero,
                        size = Size(fw, fh),
                        cornerRadius = CornerRadius(crPx, crPx),
                        style = Stroke(width = (if (draggingBoard) 1.4.dp else 1.dp).toPx()),
                    )
                }
            }
        }

        // 2b. Crisp magnetic snapping alignment lines while dragging an artboard via `•••`
        val snapGuide = vm.collectionSnapGuide
        if (draggingBoard && snapGuide != null) {
            Canvas(Modifier.fillMaxSize().behindLiquidGlass(vm)) {
                val accent = Pc.Accent
                snapGuide.verticalWorldX?.let { wx ->
                    val p1 = affine.toScreen(wx - activeBoard.x, snapGuide.vMinY - activeBoard.y)
                    val p2 = affine.toScreen(wx - activeBoard.x, snapGuide.vMaxY - activeBoard.y)
                    drawLine(accent.copy(alpha = 0.24f), p1, p2, strokeWidth = 4.dp.toPx())
                    drawLine(accent, p1, p2, strokeWidth = 1.35.dp.toPx())
                }
                snapGuide.horizontalWorldY?.let { wy ->
                    val p1 = affine.toScreen(snapGuide.hMinX - activeBoard.x, wy - activeBoard.y)
                    val p2 = affine.toScreen(snapGuide.hMaxX - activeBoard.x, wy - activeBoard.y)
                    drawLine(accent.copy(alpha = 0.24f), p1, p2, strokeWidth = 4.dp.toPx())
                    drawLine(accent, p1, p2, strokeWidth = 1.35.dp.toPx())
                }
            }
        }

                // 3. Rotated `•••` Handle centered above the gliding frame (drag = move freeform, tap = menu)
        if (frameAlpha > 0.05f) {
            val topLeftPt = affine.toScreen(frameLocalX, frameLocalY - padY)
            val topRightPt = affine.toScreen(frameLocalX + frameWW, frameLocalY - padY)
            val edgeDx = topRightPt.x - topLeftPt.x
            val edgeDy = topRightPt.y - topLeftPt.y
            val handleRotDeg = Math.toDegrees(atan2(edgeDy.toDouble(), edgeDx.toDouble())).toFloat()
            val topMid = Offset((topLeftPt.x + topRightPt.x) * 0.5f, (topLeftPt.y + topRightPt.y) * 0.5f)
            val centerPt = affine.toScreen(frameLocalX + frameWW * 0.5f, frameLocalY + frameWH * 0.5f)
            val outVec = topMid - centerPt
            val outLen = hypot(outVec.x, outVec.y).coerceAtLeast(1f)
            val liftPx = with(density) { 18.dp.toPx() }
            val handleCenter = Offset(
                x = topMid.x + (outVec.x / outLen) * liftPx,
                y = topMid.y + (outVec.y / outLen) * liftPx,
            )
            val pillW = 46.dp
            val pillH = 26.dp
            val pillWPx = with(density) { pillW.toPx() }
            val pillHPx = with(density) { pillH.toPx() }
            val hx = (handleCenter.x - pillWPx * 0.5f).coerceIn(8f, (winW - pillWPx - 8f).coerceAtLeast(8f))
            val hy = (handleCenter.y - pillHPx * 0.5f).coerceIn(8f, (winH - pillHPx - 8f).coerceAtLeast(8f))
            val handleCoordsRef = remember(activeBoard.id) { arrayOfNulls<LayoutCoordinates>(1) }

            Box(
                Modifier
                    .offset { IntOffset(hx.roundToInt(), hy.roundToInt()) }
                    .size(pillW, pillH)
                    .registerMorphAnchor("artboard_more", 13.dp)
                    .maskMorphAnchorContent("artboard_more")
                    .graphicsLayer {
                        alpha = frameAlpha
                        rotationZ = handleRotDeg
                    }
                    .onGloballyPositioned { handleCoordsRef[0] = it }
                    .clip(CircleShape)
                    .background(
                        when {
                            draggingBoard || vm.collectionMenuOpen -> Pc.Accent.copy(alpha = 0.85f)
                            isLight -> Color(0x99FFFFFF)
                            else -> Color(0x6622242A)
                        },
                    )
                    .border(
                        0.85.dp,
                        if (isLight) Color(0x30000000) else Color(0x40FFFFFF),
                        CircleShape,
                    )
                    .pointerInput(activeBoard.id) {
                        val slop = viewConfiguration.touchSlop
                        fun toWin(local: Offset): Offset =
                            handleCoordsRef[0]?.takeIf { it.isAttached }?.localToWindow(local) ?: local
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            down.consume()
                            var totalDx = 0f
                            var totalDy = 0f
                            var dragged = false
                            var lastWin = toWin(down.position)
                            while (true) {
                                val ev = awaitPointerEvent()
                                val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed) {
                                    c.consume()
                                    break
                                }
                                val curWin = toWin(c.position)
                                val step = curWin - lastWin
                                lastWin = curWin
                                totalDx += step.x
                                totalDy += step.y
                                if (!dragged && hypot(totalDx, totalDy) > slop) {
                                    dragged = true
                                    draggingBoard = true
                                    vm.collectionMenuOpen = false
                                    vm.beginMoveActiveBoard()
                                }
                                if (dragged && (abs(step.x) > 0.01f || abs(step.y) > 0.01f)) {
                                    vm.moveActiveBoardByScreenDelta(step.x, step.y)
                                }
                                c.consume()
                            }
                            if (dragged) {
                                draggingBoard = false
                                vm.commitBoardLayout()
                            } else {
                                vm.collectionMenuOpen = !vm.collectionMenuOpen
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val dotColor = if (draggingBoard || vm.collectionMenuOpen) Color.White else if (isLight) Color(0xFF2B2D33) else Color(0xE6FFFFFF)
                    repeat(3) {
                        Box(Modifier.size(4.dp).clip(CircleShape).background(dotColor))
                    }
                }
            }

            // Context menu attached to the `•••` handle (with Share > flyout matching Actions -> Share)
            val shareContext = LocalContext.current
            var shareFlyout by remember(vm.collectionMenuOpen) { mutableStateOf(false) }
            var pdfShareTarget by remember { mutableStateOf<String?>(null) }

            fun runShareFormat(target: String, pdfQuality: Int = 100) {
                vm.viewModelScope.launch {
                    when (target) {
                        "IMG_OWN" -> vm.exportPackageFile(CanvasViewModel.OWN_EXTENSION)?.let { offerToShare(vm, shareContext, listOf(it), "application/octet-stream") }
                        "IMG_PKG" -> vm.exportPackageFile(CanvasViewModel.PACKAGE_EXTENSION)?.let { offerToShare(vm, shareContext, listOf(it), "application/octet-stream") }
                        "IMG_PSD" -> vm.export(CanvasViewModel.Export.PSD).takeIf { it.isNotEmpty() }?.let { offerToShare(vm, shareContext, it, CanvasViewModel.Export.PSD.mime) }
                        "IMG_PDF" -> vm.export(CanvasViewModel.Export.PDF, pdfQuality).takeIf { it.isNotEmpty() }?.let { offerToShare(vm, shareContext, it, CanvasViewModel.Export.PDF.mime) }
                        "IMG_JPEG" -> vm.exportImage(jpeg = true)?.let { offerToShare(vm, shareContext, listOf(it), "image/jpeg") }
                        "IMG_PNG" -> vm.exportImage(jpeg = false)?.let { offerToShare(vm, shareContext, listOf(it), "image/png") }
                        "IMG_TIFF" -> vm.export(CanvasViewModel.Export.TIFF).takeIf { it.isNotEmpty() }?.let { offerToShare(vm, shareContext, it, CanvasViewModel.Export.TIFF.mime) }
                        "IMG_SVG" -> vm.export(CanvasViewModel.Export.SVG).takeIf { it.isNotEmpty() }?.let { offerToShare(vm, shareContext, it, CanvasViewModel.Export.SVG.mime) }
                        "LAY_PDF" -> vm.export(CanvasViewModel.Export.LAYERS_PDF, pdfQuality).takeIf { it.isNotEmpty() }?.let { offerToShare(vm, shareContext, it, CanvasViewModel.Export.LAYERS_PDF.mime) }
                        "LAY_PNGS" -> vm.export(CanvasViewModel.Export.LAYER_PNGS).takeIf { it.isNotEmpty() }?.let { offerToShare(vm, shareContext, it, CanvasViewModel.Export.LAYER_PNGS.mime) }
                        "ANIM_GIF" -> vm.animatedExport = CanvasViewModel.Animated.GIF
                        "ANIM_PNG" -> vm.animatedExport = CanvasViewModel.Animated.PNG
                        "ANIM_MP4" -> vm.animatedExport = CanvasViewModel.Animated.MP4
                        "ANIM_HEVC" -> vm.animatedExport = CanvasViewModel.Animated.HEVC
                        "AB_PNG" -> vm.exportAllArtboardsSeparate("PNG")?.let { (f, m) -> offerToShare(vm, shareContext, f, m) }
                        "AB_JPEG" -> vm.exportAllArtboardsSeparate("JPEG")?.let { (f, m) -> offerToShare(vm, shareContext, f, m) }
                        "AB_PSD" -> vm.exportAllArtboardsSeparate("PSD")?.let { (f, m) -> offerToShare(vm, shareContext, f, m) }
                        "AB_PDF" -> vm.exportAllArtboardsSeparate("PDF", pdfQuality)?.let { (f, m) -> offerToShare(vm, shareContext, f, m) }
                        "AB_TIFF" -> vm.exportAllArtboardsSeparate("TIFF")?.let { (f, m) -> offerToShare(vm, shareContext, f, m) }
                        "AB_OWN" -> vm.exportAllArtboardsSeparate(CanvasViewModel.OWN_LABEL)?.let { (f, m) -> offerToShare(vm, shareContext, f, m) }
                        "AB_PKG" -> vm.exportAllArtboardsSeparate(CanvasViewModel.PACKAGE_LABEL)?.let { (f, m) -> offerToShare(vm, shareContext, f, m) }
                        "ALL_PDF" -> vm.exportAllArtboardsCombined("PDF", pdfQuality)?.let { (f, m) -> offerToShare(vm, shareContext, listOf(f), m) }
                        "ALL_PSD" -> vm.exportAllArtboardsCombined("PSD")?.let { (f, m) -> offerToShare(vm, shareContext, listOf(f), m) }
                        "ALL_OWN" -> vm.exportAllArtboardsCombined(CanvasViewModel.OWN_LABEL)?.let { (f, m) -> offerToShare(vm, shareContext, listOf(f), m) }
                        "ALL_PKG" -> vm.exportAllArtboardsCombined(CanvasViewModel.PACKAGE_LABEL)?.let { (f, m) -> offerToShare(vm, shareContext, listOf(f), m) }
                    }
                }
            }

            PdfQualityAlert(pdfShareTarget != null, onCancel = { pdfShareTarget = null }) { quality ->
                val t = pdfShareTarget
                pdfShareTarget = null
                if (t != null) runShareFormat(t, quality.jpeg)
            }

            MenuPresence(
                open = vm.collectionMenuOpen,
                origin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f),
                anchorId = "artboard_more",
                corner = 20.dp,
                clampToTarget = false,
            ) { menuLook ->
                val mainW = 232.dp
                val flyW = 216.dp
                val gapDp = 8.dp
                val mainWPx = with(density) { mainW.roundToPx() }
                val flyWPx = with(density) { flyW.roundToPx() }
                val gapPx = with(density) { gapDp.roundToPx() }
                val anchorX = (hx + pillWPx * 0.5f).roundToInt()
                val anchorY = (hy + pillHPx + with(density) { 8.dp.toPx() }).roundToInt()
                val flyOnLeft = anchorX + mainWPx / 2 + gapPx + flyWPx > winW - 12f
                val dismissMenu = {
                    shareFlyout = false
                    vm.collectionMenuOpen = false
                }
                val provider = remember(anchorX, anchorY, flyOnLeft) {
                    object : PopupPositionProvider {
                        override fun calculatePosition(
                            anchorBounds: IntRect,
                            windowSize: IntSize,
                            layoutDirection: LayoutDirection,
                            popupContentSize: IntSize,
                        ): IntOffset {
                            val mainLeft = (anchorX - mainWPx / 2).coerceIn(12, (windowSize.width - mainWPx - 12).coerceAtLeast(12))
                            val x = if (flyOnLeft) {
                                (mainLeft - flyWPx - gapPx).coerceAtLeast(12)
                            } else {
                                mainLeft.coerceAtMost((windowSize.width - popupContentSize.width - 12).coerceAtLeast(12))
                            }
                            val y = if (anchorY + popupContentSize.height <= windowSize.height - 12) {
                                anchorY
                            } else {
                                (hy.roundToInt() - popupContentSize.height - 10).coerceAtLeast(12)
                            }
                            return IntOffset(x, y)
                        }
                    }
                }
                PcPopup(
                    popupPositionProvider = provider,
                    onDismissRequest = dismissMenu,
                    properties = PopupProperties(focusable = true, clippingEnabled = false),
                ) {
                    val shape = SmoothRoundedCornerShape(20.dp)
                    val menuInk = if (isLight) Color(0xFF181A1F) else Color(0xFFF3F4F7)
                    val subInk = if (isLight) Color(0xFF646872) else Color(0xFF9EA3AE)
                    val sep = if (isLight) Color(0x1A000000) else Color(0x20FFFFFF)
                    val totalW = mainW + gapDp + flyW

                    Box(
                        Modifier
                            .width(totalW)
                            .heightIn(max = 460.dp)
                            .then(if (vm.collectionMenuOpen) Modifier.pointerInput(Unit) { detectTapGestures { dismissMenu() } } else Modifier),
                    ) {
                        val mainAlign = if (flyOnLeft) Alignment.TopEnd else Alignment.TopStart
                        val flyAlign = if (flyOnLeft) Alignment.TopStart else Alignment.TopEnd

                        // Main `•••` menu morphing directly out of the `•••` handle pill
                        Column(
                            Modifier
                                .align(mainAlign)
                                .width(mainW)
                                .then(menuLook)
                                .outerGlassShadow(20.dp)
                                .liquidGlassMenu(corner = 20.dp, overPanel = false)
                                .clickable(interactionSource = null, indication = null) {}
                                .padding(vertical = 8.dp),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                                Text(
                                    activeBoard.name,
                                    color = menuInk,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${activeBoard.width} × ${activeBoard.height} px",
                                    color = subInk,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                )
                            }
                            Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(sep))

                            CollectionMenuRow(tr("Add Artboard"), menuInk) {
                                dismissMenu()
                                vm.addCollectionArtboard()
                            }
                            CollectionMenuRow(tr("Duplicate Artboard"), menuInk) {
                                dismissMenu()
                                vm.duplicateActiveArtboard()
                            }
                            CollectionMenuRow(tr("Rename Artboard"), menuInk) {
                                dismissMenu()
                                renamingBoard = activeBoard
                            }
                            val activeFlow = vm.flowForBoard(activeBoard.id)
                            CollectionMenuRow(
                                if (activeFlow?.name == "Flow 1") tr("Remove Flow 1 (Home)") else tr("Set as Flow 1 (Home)"),
                                if (activeFlow?.name == "Flow 1") Pc.Accent else menuInk,
                            ) {
                                dismissMenu()
                                if (activeFlow?.name == "Flow 1") {
                                    vm.removeCollectionFlow(activeFlow.id)
                                } else {
                                    vm.setBoardAsHomeFlow(activeBoard.id)
                                }
                            }
                            Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(sep))
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .height(40.dp)
                                    .background(if (shareFlyout) (if (isLight) Color(0x16000000) else Color(0x22FFFFFF)) else Color.Transparent)
                                    .clickable { shareFlyout = !shareFlyout }
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    tr("Share"),
                                    color = menuInk,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    PcIcons.MenuChevron,
                                    contentDescription = null,
                                    tint = menuInk.copy(alpha = 0.72f),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(sep))
                            CollectionMenuRow(tr("Fit Artboard"), menuInk) {
                                dismissMenu()
                                vm.settleToFit()
                            }
                            if (boards.size > 1) {
                                CollectionMenuRow(tr("Fit All Artboards"), menuInk) {
                                    dismissMenu()
                                    vm.fitAllCollectionBoards()
                                }
                                Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(sep))
                                CollectionMenuRow(tr("Delete Artboard"), Color(0xFFFF453A)) {
                                    dismissMenu()
                                    vm.deleteCollectionBoard(activeBoard.id)
                                }
                            }
                        }

                        // Share > Flyout Panel (identical categories to Actions -> Share + Share Artboards)
                        Box(Modifier.align(flyAlign)) {
                            MenuPresence(
                                vm.collectionMenuOpen && shareFlyout,
                                androidx.compose.ui.graphics.TransformOrigin(if (flyOnLeft) 1f else 0f, 0.25f),
                            ) { flyLook ->
                                val flyScroll = rememberScrollState()
                                Column(
                                    flyLook
                                        .width(flyW)
                                        .heightIn(max = 446.dp)
                                        .outerGlassShadow(20.dp)
                                        .liquidGlassMenu(corner = 20.dp, overPanel = false)
                                        .clickable(interactionSource = null, indication = null) {}
                                        .verticalScroll(flyScroll)
                                        .padding(vertical = 8.dp),
                                ) {
                                    fun pickShare(code: String) {
                                        dismissMenu()
                                        if (code == "IMG_PDF" || code == "LAY_PDF" || code == "AB_PDF" || code == "ALL_PDF") {
                                            pdfShareTarget = code
                                        } else {
                                            runShareFormat(code)
                                        }
                                    }

                                    Text(tr("Share Image"), color = subInk, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                                    CollectionMenuRow(CanvasViewModel.OWN_LABEL, menuInk) { pickShare("IMG_OWN") }
                                    CollectionMenuRow(CanvasViewModel.PACKAGE_LABEL, menuInk) { pickShare("IMG_PKG") }
                                    CollectionMenuRow(tr("PSD"), menuInk) { pickShare("IMG_PSD") }
                                    CollectionMenuRow(tr("PDF"), menuInk) { pickShare("IMG_PDF") }
                                    CollectionMenuRow(tr("JPEG"), menuInk) { pickShare("IMG_JPEG") }
                                    CollectionMenuRow(tr("PNG"), menuInk) { pickShare("IMG_PNG") }
                                    CollectionMenuRow(tr("TIFF"), menuInk) { pickShare("IMG_TIFF") }
                                    if (vm.session?.exportsSvg() == true) {
                                        CollectionMenuRow(tr("SVG"), menuInk) { pickShare("IMG_SVG") }
                                    }

                                    Box(Modifier.fillMaxWidth().padding(vertical = 5.dp).height(1.dp).background(sep))
                                    Text(tr("Share Layers"), color = subInk, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                                    CollectionMenuRow(tr("PDF"), menuInk) { pickShare("LAY_PDF") }
                                    CollectionMenuRow(tr("PNG Files"), menuInk) { pickShare("LAY_PNGS") }
                                    CollectionMenuRow(tr("Animated GIF"), menuInk) { pickShare("ANIM_GIF") }
                                    CollectionMenuRow(tr("Animated PNG"), menuInk) { pickShare("ANIM_PNG") }
                                    CollectionMenuRow(tr("Animated MP4"), menuInk) { pickShare("ANIM_MP4") }
                                    CollectionMenuRow(tr("Animated HEVC"), menuInk) { pickShare("ANIM_HEVC") }

                                    Box(Modifier.fillMaxWidth().padding(vertical = 5.dp).height(1.dp).background(sep))
                                    Text(tr("Share All"), color = subInk, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                                    CollectionMenuRow(CanvasViewModel.OWN_LABEL, menuInk) { pickShare("ALL_OWN") }
                                    CollectionMenuRow(CanvasViewModel.PACKAGE_LABEL, menuInk) { pickShare("ALL_PKG") }
                                    CollectionMenuRow(tr("PSD"), menuInk) { pickShare("ALL_PSD") }
                                    CollectionMenuRow(tr("PDF"), menuInk) { pickShare("ALL_PDF") }

                                    Box(Modifier.fillMaxWidth().padding(vertical = 5.dp).height(1.dp).background(sep))
                                    Text(tr("Share Artboards"), color = subInk, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                                    CollectionMenuRow(tr("PNG Files"), menuInk) { pickShare("AB_PNG") }
                                    CollectionMenuRow(tr("JPEG Files"), menuInk) { pickShare("AB_JPEG") }
                                    CollectionMenuRow(tr("PSD Files"), menuInk) { pickShare("AB_PSD") }
                                    CollectionMenuRow(tr("PDF Files"), menuInk) { pickShare("AB_PDF") }
                                    CollectionMenuRow(tr("TIFF Files"), menuInk) { pickShare("AB_TIFF") }
                                    CollectionMenuRow("${CanvasViewModel.OWN_LABEL} Files", menuInk) { pickShare("AB_OWN") }
                                    CollectionMenuRow("${CanvasViewModel.PACKAGE_LABEL} Files", menuInk) { pickShare("AB_PKG") }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Rename Artboard Liquid Glass Dialog
        renamingBoard?.let { board ->
            var text by remember(board.id) { mutableStateOf(board.name) }
            val atOrigin = remember {
                object : PopupPositionProvider {
                    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) = IntOffset.Zero
                }
            }
            PcPopup(atOrigin, onDismissRequest = { renamingBoard = null }, properties = PopupProperties(focusable = true, clippingEnabled = false)) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color(0x52000000))
                        .pointerInput(Unit) { detectTapGestures { renamingBoard = null } },
                    contentAlignment = Alignment.Center,
                ) {
                    val dialogShape = SmoothRoundedCornerShape(24.dp)
                    val ink = if (isLight) Color(0xFF16181D) else Color(0xFFF2F3F6)
                    val fieldBg = if (isLight) Color(0x99FFFFFF) else Color(0x38FFFFFF)
                    Column(
                        Modifier
                            .width(310.dp)
                            .outerGlassShadow(24.dp)
                            .liquidGlassMenu(24.dp, overPanel = false)
                            .pointerInput(Unit) { detectTapGestures { } }
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(tr("Rename Artboard"), color = ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .clip(SmoothRoundedCornerShape(12.dp))
                                .background(fieldBg)
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            BasicTextField(
                                value = text,
                                onValueChange = { if (it.length <= 36) text = it },
                                singleLine = true,
                                textStyle = TextStyle(color = ink, fontSize = 15.5.sp),
                                cursorBrush = SolidColor(Pc.Accent),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Box(
                                Modifier
                                    .height(36.dp)
                                    .clip(CircleShape)
                                    .background(fieldBg)
                                    .clickable { renamingBoard = null }
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(tr("Cancel"), color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            }
                            Spacer(Modifier.width(8.dp))
                            Box(
                                Modifier
                                    .height(36.dp)
                                    .clip(CircleShape)
                                    .background(Pc.Accent)
                                    .clickable {
                                        val clean = text.trim()
                                        if (clean.isNotEmpty()) vm.renameCollectionBoard(board.id, clean)
                                        renamingBoard = null
                                    }
                                    .padding(horizontal = 16.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(tr("Save"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CollectionMenuRow(
    label: String,
    ink: Color,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            color = ink,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun Modifier.outerGlassShadow(corner: Dp): Modifier = drawBehind {
    val rPx = corner.toPx()
    val outline = Path().apply {
        addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(rPx, rPx)))
    }
    drawIntoCanvas { canvas ->
        val shadowPaint = androidx.compose.ui.graphics.Paint().apply {
            color = Pc.PopoverShadow
            asFrameworkPaint().maskFilter = android.graphics.BlurMaskFilter(
                (18.dp).toPx(),
                android.graphics.BlurMaskFilter.Blur.NORMAL,
            )
        }
        canvas.save()
        canvas.clipPath(outline, ClipOp.Difference)
        canvas.drawPath(outline, shadowPaint)
        canvas.restore()
    }
}
