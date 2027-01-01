package io.github.artcraftandroid.procraft.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.tr
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val PictureFill get() = if (Pc.light) Color(0xFFF0F0F0) else Color(0xFF333333)
private val GrabLine get() = if (Pc.light) Color(0x99606060) else Color(0x99DFDFDF)
private val TitleInk get() = if (Pc.light) Color(0xFF222222) else Color.White
private val CloseFill get() = if (Pc.light) Color(0xFFFAFAFA) else Color(0xCC242424)
private val CloseEdge get() = if (Pc.light) Color(0xFFE0E0E0) else Color(0x80515151)
private val CloseInk get() = if (Pc.light) Color(0xFF222222) else Color.White
private val SegmentTrack get() = if (Pc.light) Color(0xFFD7D7D7) else Color(0xCC242424)
private val ImportFill get() = if (Pc.light) Color(0xFFD7D7D7) else Color(0xFF4D4D4D)
private val Muted get() = if (Pc.light) Color(0xFF222222) else Color.White
private val TopBarHeight = 56.dp
private val BottomBarHeight = 48.dp
private val ReferenceCorner = 24.dp
private val HandleSide = 60.dp
/** How far down from the window's top a drag moves it. */
private val GrabHeight = 16.dp

/** Fallback downscaled blur side for Android < 13. */
private const val GlassSide = 28

/** Max side for the AGSL liquid-glass source bitmap (prevents aliasing on 4K photos while staying crisp). */
private const val ShaderSourceMaxSide = 640

private const val LIQUID_GLASS_AGSL = """
uniform shader img;
uniform float2 uSize;
uniform float uRadius;
uniform float uDensity;
uniform float uIsLight;
uniform float2 uImgSize;
uniform float2 uRectCenter;
uniform float2 uRectHalf;
uniform float2 uRotCS;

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

float2 toImgUv(float2 q) {
    float2 d = q - uRectCenter;
    float2 local = float2(
        d.x * uRotCS.x - d.y * uRotCS.y,
        d.x * uRotCS.y + d.y * uRotCS.x
    );
    return (local + uRectHalf) / max(uRectHalf * 2.0, float2(1.0));
}

half4 sampleAt(float2 q) {
    float2 uv = clamp(toImgUv(q), float2(0.0), float2(1.0));
    return img.eval(uv * uImgSize);
}

half4 main(float2 fragCoord) {
    float2 halfSize = max(uSize * 0.5, float2(1.0));
    float minHalf = max(min(halfSize.x, halfSize.y), 1.0);
    float radius = clamp(uRadius, 0.0, minHalf);
    float2 p = fragCoord - halfSize;
    float d = sdRoundedBox(p, halfSize, radius);

    float coverage = 1.0 - smoothstep(-0.75, 0.75, d);
    if (coverage <= 0.001) {
        return half4(0.0);
    }

    float2 baseUv = toImgUv(fragCoord);
    float2 edgeDist = min(baseUv, float2(1.0) - baseUv) * (uRectHalf * 2.0);
    float inImg = smoothstep(-0.75, 0.75, min(edgeDist.x, edgeDist.y));
    if (inImg <= 0.001) {
        return half4(0.0);
    }

    float2 n2d = liquidNormal(p, halfSize, radius);

    // Frosted Liquid Glass v3: wider 15.5 dp stretched edge refraction
    float bezel = max(min(15.5 * uDensity, minHalf * 0.72), 4.5 * uDensity);
    float t = clamp(-d / bezel, 0.0, 1.0);
    float uEdge = 1.0 - t;
    float uCurve = uEdge * sqrt(max(uEdge, 0.0));
    float bend = (uCurve * 1.15) / sqrt(max(1.0 - uEdge * uEdge * 0.94, 0.06));
    float refractAmp = min(22.5 * uDensity, minHalf * 0.92);
    float refractPx = refractAmp * clamp(bend, 0.0, 3.4);
    float2 warpedPos = fragCoord - n2d * refractPx;

    // 13-tap frosted Gaussian (~4.2 dp) for richer frost with stretched edge refraction
    float s = max(4.2 * uDensity, 2.8);
    float r1 = 0.62 * s;
    float r2 = 1.45 * s;
    float r2d = 1.025 * s;

    half4 acc = sampleAt(warpedPos) * 0.16;
    acc += sampleAt(warpedPos + float2( r1,  r1)) * 0.10;
    acc += sampleAt(warpedPos + float2(-r1,  r1)) * 0.10;
    acc += sampleAt(warpedPos + float2( r1, -r1)) * 0.10;
    acc += sampleAt(warpedPos + float2(-r1, -r1)) * 0.10;
    acc += sampleAt(warpedPos + float2( r2,  0.0)) * 0.055;
    acc += sampleAt(warpedPos + float2(-r2,  0.0)) * 0.055;
    acc += sampleAt(warpedPos + float2(0.0,  r2)) * 0.055;
    acc += sampleAt(warpedPos + float2(0.0, -r2)) * 0.055;
    acc += sampleAt(warpedPos + float2( r2d,  r2d)) * 0.055;
    acc += sampleAt(warpedPos + float2(-r2d,  r2d)) * 0.055;
    acc += sampleAt(warpedPos + float2( r2d, -r2d)) * 0.055;
    acc += sampleAt(warpedPos + float2(-r2d, -r2d)) * 0.055;

    float imgAlpha = clamp(float(acc.a), 0.0, 1.0);
    float finalAlpha = coverage * inImg * imgAlpha;
    if (finalAlpha <= 0.001) {
        return half4(0.0);
    }

    float3 rgb = float3(acc.rgb) / max(imgAlpha, 0.001);

    // Keep underlying colors vibrant as they diffuse through the frosted glass
    float luma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
    float satBoost = mix(1.22, 1.16, uIsLight);
    rgb = clamp(mix(float3(luma), rgb, satBoost), float3(0.0), float3(1.0));

    // Frosted slate-dark tint (dark) / richer frosted milky-white tint (light)
    float3 tintRgb = mix(float3(0.085, 0.085, 0.085), float3(0.96, 0.96, 0.96), uIsLight);
    float tintAmt = mix(0.34, 0.44, uIsLight);
    rgb = mix(rgb, tintRgb, tintAmt);

    // Readability & frost diffusion guard on high-contrast backgrounds
    float postLuma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
    if (uIsLight < 0.5) {
        float glare = smoothstep(0.62, 0.95, postLuma);
        rgb = mix(rgb, float3(0.085, 0.085, 0.085), glare * 0.22);
    } else {
        float deep = 1.0 - smoothstep(0.08, 0.34, postLuma);
        rgb = mix(rgb, float3(0.96, 0.97, 0.985), deep * 0.22);
    }

    // Crisp frosted bevel catchlight + wider luminous meniscus glow
    float rimW = max(2.4 * uDensity, 2.2);
    float rimT = 1.0 - clamp(-d / rimW, 0.0, 1.0);
    float crispRim = (rimT * rimT) * smoothstep(0.0, max(0.85 * uDensity, 0.8), -d);
    float wideSheen = (uEdge > 0.0 ? uEdge * uEdge * uEdge : 0.0) * smoothstep(0.0, max(1.2 * uDensity, 1.0), -d);

    float2 keyDir = normalize(float2(-0.55, -0.83));
    float2 bounceDir = normalize(float2(0.55, 0.83));
    float dKey = max(dot(n2d, keyDir), 0.0);
    float dBounce = max(dot(n2d, bounceDir), 0.0);
    float dirSpec = dKey * dKey * mix(0.46, 0.44, uIsLight)
        + dBounce * dBounce * sqrt(max(dBounce, 0.0)) * mix(0.22, 0.22, uIsLight);
    float fresnelRing = mix(0.15, 0.24, uIsLight);
    float highlight = (dirSpec + fresnelRing) * crispRim + (dirSpec * 0.26 + mix(0.032, 0.062, uIsLight)) * wideSheen;

    rgb = clamp(rgb + float3(highlight), float3(0.0), float3(1.0));
    return half4(half3(rgb * finalAlpha), half(finalAlpha));
}
"""

private data class RefShaderSource(val bitmap: Bitmap, val shader: BitmapShader)

private fun shaderSourceOf(picture: ImageBitmap): RefShaderSource {
    val src = picture.asAndroidBitmap()
    val maxDim = maxOf(src.width, src.height)
    val bmp = if (maxDim > ShaderSourceMaxSide) {
        val scale = ShaderSourceMaxSide.toFloat() / maxDim
        val w = (src.width * scale).roundToInt().coerceAtLeast(1)
        val h = (src.height * scale).roundToInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        android.graphics.Canvas(out).drawBitmap(src, null, android.graphics.Rect(0, 0, w, h), paint)
        out
    } else {
        src
    }
    val shader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        shader.filterMode = BitmapShader.FILTER_MODE_LINEAR
    }
    return RefShaderSource(bmp, shader)
}

/**
 * The reference windows: each the whole canvas as it is, or a picture to work from, floating over
 * the canvas. Liquid Glass backdrop with always-visible floating Liquid Glass controls.
 */
@Composable
fun BoxScope.ReferenceWindow(vm: CanvasViewModel) {
    for (w in vm.referenceWindows) {
        androidx.compose.runtime.key(w) {
            androidx.compose.animation.AnimatedVisibility(
                w.on && vm.cropRect == null,
                Modifier.matchParentSize(),
                enter = androidx.compose.animation.fadeIn(Motion.referenceFade()),
                exit = androidx.compose.animation.fadeOut(Motion.referenceFade()),
            ) {
                ReferenceWindowContent(vm, w)
                androidx.compose.runtime.DisposableEffect(w) { onDispose { w.gone() } }
            }
        }
    }
}

/** Touches here go no further: not to the picture under a control. */
private fun Modifier.ownTouches(): Modifier = pointerInput(Unit) {
    awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() }
}

/** Fallback blurred image for Android < 13. */
private fun glassOf(picture: ImageBitmap): ImageBitmap {
    val scale = GlassSide.toFloat() / maxOf(picture.width, picture.height)
    val (w, h) = (picture.width * scale).roundToInt().coerceAtLeast(1) to (picture.height * scale).roundToInt().coerceAtLeast(1)
    val out = Bitmap.createBitmap(w + 2, h + 2, Bitmap.Config.ARGB_8888)
    val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
    android.graphics.Canvas(out).drawBitmap(picture.asAndroidBitmap(), null, android.graphics.Rect(1, 1, w + 1, h + 1), paint)
    return out.asImageBitmap()
}

@Composable
private fun ReferenceWindowContent(vm: CanvasViewModel, w: CanvasViewModel.ReferenceWindow) {
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(12)) { uris -> if (uris.isNotEmpty()) w.importPictures(uris) }
    val picture = w.shown
    val tall = TopBarHeight + picture.height + BottomBarHeight
    SideEffect {
        with(density) { w.place(config.screenWidthDp.dp.toPx(), config.screenHeightDp.dp.toPx(), (TopBarHeight + BottomBarHeight).toPx()) }
    }
    val at = w.offset.takeIf { it != Offset.Unspecified } ?: Offset.Zero
    if (w.index == 0) {
        val rect = io.github.artcraftandroid.procraft.core.LayoutRect(at.x / density.density, at.y / density.density, picture.width.value, tall.value)
        SideEffect { vm.tellReference(rect) }
        androidx.compose.runtime.DisposableEffect(Unit) { onDispose { vm.tellReference(null) } }
    }
    val margin = HandleSide / 2 - 12.dp
    val below = HandleSide / 2 - 15.dp
    val windowShape = SmoothRoundedCornerShape(ReferenceCorner)
    var winOrigin by remember { mutableStateOf(Offset.Zero) }
    var winSize by remember { mutableStateOf(IntSize.Zero) }

    Box(Modifier.offset { IntOffset(at.x.roundToInt() - margin.roundToPx(), at.y.roundToInt()) }) {
        val windowMod = if (Pc.disableLiquidGlass) {
            Modifier.padding(start = margin, end = margin, bottom = below).size(picture.width, tall)
                .clip(windowShape).background(PictureFill)
        } else {
            Modifier.padding(start = margin, end = margin, bottom = below).size(picture.width, tall)
                .then(rememberFrost(ReferenceCorner)).clip(windowShape)
        }
        Box(windowMod.onGloballyPositioned {
            winOrigin = it.positionInWindow()
            winSize = it.size
        }) {
            val shown = when (w.mode) {
                CanvasViewModel.ReferenceMode.CANVAS, CanvasViewModel.ReferenceMode.MODEL -> w.canvas
                CanvasViewModel.ReferenceMode.IMAGE -> w.image
            }
            val view = if (w.mode == CanvasViewModel.ReferenceMode.IMAGE) w.imageView else w.canvasView
            val shaderSrc = remember(shown) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) shown?.let(::shaderSourceOf) else null
            }
            val fallbackGlass = remember(shown) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) shown?.let(::glassOf) else null
            }
            val area = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
            val corner = LocalClearance.current.corner
            val toScreen = { p: Offset -> area[0]?.takeIf { it.isAttached }?.localToRoot(p)?.minus(corner) ?: p }

            // True Liquid Glass control: AGSL RuntimeShader refracts the reference image over it,
            // and seamlessly falls through to Rust WGSL rememberFrost outside the image area.
            @Composable
            fun GlassControl(
                pillCorner: Dp,
                modifier: Modifier = Modifier,
                solidFill: Color = CloseFill,
                solidBorder: Boolean = false,
                contentAlignment: Alignment = Alignment.Center,
                content: @Composable BoxScope.() -> Unit,
            ) {
                val shape = SmoothRoundedCornerShape(pillCorner)
                var chipOrigin by remember { mutableStateOf(Offset.Zero) }
                val runtimeShader = remember {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RuntimeShader(LIQUID_GLASS_AGSL) else null
                }
                val shaderPaint = remember {
                    android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
                }
                val isLight = Pc.light
                val surfaceMod = if (Pc.disableLiquidGlass) {
                    Modifier.clip(shape).background(solidFill)
                        .then(if (solidBorder) Modifier.border(1.dp, CloseEdge, shape) else Modifier)
                } else {
                    Modifier
                        .then(rememberFrost(pillCorner))
                        .clip(shape)
                        .onGloballyPositioned { chipOrigin = it.positionInWindow() }
                        .drawBehind {
                            if (shown != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && runtimeShader != null && shaderSrc != null) {
                                val winW = if (winSize.width > 0) winSize.width.toFloat() else picture.width.toPx()
                                val winH = if (winSize.height > 0) winSize.height.toFloat() else tall.toPx()
                                val r = io.github.artcraftandroid.procraft.core.referencePictureRect(view, pictureSizes(winW, winH, shown))
                                val relX = chipOrigin.x - winOrigin.x
                                val relY = chipOrigin.y - winOrigin.y
                                val rectHalfX = r[2] * 0.5f
                                val rectHalfY = r[3] * 0.5f
                                val rectCenterX = r[0] + rectHalfX - relX
                                val rectCenterY = r[1] + rectHalfY - relY
                                val invRad = -view.rotation.toDouble()

                                runtimeShader.setInputShader("img", shaderSrc.shader)
                                runtimeShader.setFloatUniform("uSize", size.width, size.height)
                                runtimeShader.setFloatUniform("uRadius", pillCorner.toPx())
                                runtimeShader.setFloatUniform("uDensity", this.density)
                                runtimeShader.setFloatUniform("uIsLight", if (isLight) 1f else 0f)
                                runtimeShader.setFloatUniform("uImgSize", shaderSrc.bitmap.width.toFloat(), shaderSrc.bitmap.height.toFloat())
                                runtimeShader.setFloatUniform("uRectCenter", rectCenterX, rectCenterY)
                                runtimeShader.setFloatUniform("uRectHalf", rectHalfX, rectHalfY)
                                runtimeShader.setFloatUniform("uRotCS", cos(invRad).toFloat(), sin(invRad).toFloat())
                                shaderPaint.shader = runtimeShader
                                drawIntoCanvas { canvas ->
                                    canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, shaderPaint)
                                }
                            } else if (shown != null && fallbackGlass != null) {
                                val winW = if (winSize.width > 0) winSize.width.toFloat() else picture.width.toPx()
                                val winH = if (winSize.height > 0) winSize.height.toFloat() else tall.toPx()
                                val r = io.github.artcraftandroid.procraft.core.referencePictureRect(view, pictureSizes(winW, winH, shown))
                                val (px, py) = r[2] / (fallbackGlass.width - 2) to r[3] / (fallbackGlass.height - 2)
                                val relX = chipOrigin.x - winOrigin.x
                                val relY = chipOrigin.y - winOrigin.y
                                val deg = Math.toDegrees(view.rotation.toDouble()).toFloat()
                                val cx = r[0] + r[2] / 2f - relX
                                val cy = r[1] + r[3] / 2f - relY
                                withTransform({ rotate(degrees = deg, pivot = Offset(cx, cy)) }) {
                                    drawImage(
                                        fallbackGlass,
                                        dstOffset = IntOffset((r[0] - px - relX).roundToInt(), (r[1] - py - relY).roundToInt()),
                                        dstSize = IntSize((r[2] + px * 2).roundToInt(), (r[3] + py * 2).roundToInt()),
                                        filterQuality = androidx.compose.ui.graphics.FilterQuality.Low,
                                    )
                                }
                                drawRect(if (isLight) Color(0x28808080) else Color(0x2A808080))
                                drawRect(
                                    Brush.verticalGradient(
                                        listOf(
                                            Color.White.copy(alpha = if (isLight) 0.22f else 0.14f),
                                            Color.Transparent,
                                            Color.White.copy(alpha = if (isLight) 0.08f else 0.05f),
                                        ),
                                    ),
                                )
                            }
                        }
                }
                Box(modifier.then(surfaceMod), contentAlignment = contentAlignment, content = content)
            }

            // Picture area (always full-size under floating Liquid Glass controls)
            Box(
                Modifier.fillMaxSize().clipToBounds()
                    .onGloballyPositioned { area[0] = it }
                    .pointerInput(shown) { pictureGestures(vm, w, shown, toScreen) },
                contentAlignment = Alignment.Center,
            ) {
                if (shown != null) {
                    Canvas(Modifier.fillMaxSize()) {
                        val r = io.github.artcraftandroid.procraft.core.referencePictureRect(view, pictureSizes(size.width, size.height, shown))
                        val crisp = w.mode == CanvasViewModel.ReferenceMode.CANVAS && w.canvasWhole && r[2] >= shown.width * this.density * 0.999f
                        val deg = Math.toDegrees(view.rotation.toDouble()).toFloat()
                        val cx = r[0] + r[2] / 2f
                        val cy = r[1] + r[3] / 2f
                        withTransform({ rotate(degrees = deg, pivot = Offset(cx, cy)) }) {
                            drawImage(
                                shown,
                                dstOffset = IntOffset(r[0].roundToInt(), r[1].roundToInt()),
                                dstSize = IntSize(r[2].roundToInt(), r[3].roundToInt()),
                                filterQuality = if (crisp) androidx.compose.ui.graphics.FilterQuality.None else androidx.compose.ui.graphics.FilterQuality.Low,
                            )
                        }
                    }
                }
                if (w.mode == CanvasViewModel.ReferenceMode.IMAGE && w.image == null && !w.readingPicture) {
                    GlassControl(
                        pillCorner = 26.dp,
                        modifier = Modifier.width(180.dp).height(52.dp).clickable {
                            pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        solidFill = ImportFill,
                    ) {
                        Text(tr("Import Image"), color = Muted, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }

            // Always-visible floating Liquid Glass top controls (without "Reference" title pill)
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, top = 14.dp)
                    .ownTouches(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (w.mode == CanvasViewModel.ReferenceMode.IMAGE && w.image != null) {
                        GlassControl(
                            pillCorner = 16.dp,
                            modifier = Modifier.height(32.dp).clickable { w.clear() },
                        ) {
                            Text(
                                tr("Clear"),
                                color = Pc.Accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 10.dp),
                            )
                        }
                        GlassControl(
                            pillCorner = 16.dp,
                            modifier = Modifier.height(32.dp).clickable {
                                pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                        ) {
                            Text(
                                tr("Import"),
                                color = Pc.Accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 10.dp),
                            )
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (vm.referenceWindows.size < vm.referenceWindowsAllowed) {
                        GlassControl(
                            pillCorner = 16.dp,
                            modifier = Modifier.size(32.dp).clickable { vm.addReferenceWindow(w) },
                            solidBorder = true,
                        ) {
                            Icon(PcIcons.Add, contentDescription = tr("Another reference window"), tint = CloseInk, modifier = Modifier.size(20.dp))
                        }
                    }
                    GlassControl(
                        pillCorner = 16.dp,
                        modifier = Modifier.size(32.dp).clickable { vm.closeReferenceWindow(w) },
                        solidBorder = true,
                    ) {
                        Icon(PcIcons.Cross, contentDescription = tr("Close"), tint = CloseInk, modifier = Modifier.size(16.dp))
                    }
                }
            }

            // Responsive small Liquid Glass left/right arrows when multiple reference images are loaded
            if (w.mode == CanvasViewModel.ReferenceMode.IMAGE && w.imageCount > 1) {
                val minSideDp = minOf(picture.width.value, tall.value)
                val arrowBtnSize = (minSideDp * 0.135f).coerceIn(26f, 36f).dp
                val arrowIconSize = (arrowBtnSize.value * 0.52f).dp
                val arrowEdgePad = (minSideDp * 0.032f).coerceIn(6f, 12f).dp

                if (w.canPrevImage) {
                    GlassControl(
                        pillCorner = arrowBtnSize / 2,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = arrowEdgePad)
                            .size(arrowBtnSize)
                            .ownTouches()
                            .clickable { w.prevImage() },
                        solidBorder = true,
                    ) {
                        Icon(
                            PcIcons.ChevronLeft,
                            contentDescription = tr("Previous"),
                            tint = CloseInk,
                            modifier = Modifier.size(arrowIconSize),
                        )
                    }
                }
                if (w.canNextImage) {
                    GlassControl(
                        pillCorner = arrowBtnSize / 2,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = arrowEdgePad)
                            .size(arrowBtnSize)
                            .ownTouches()
                            .clickable { w.nextImage() },
                        solidBorder = true,
                    ) {
                        Icon(
                            PcIcons.ChevronRight,
                            contentDescription = tr("Next"),
                            tint = CloseInk,
                            modifier = Modifier.size(arrowIconSize),
                        )
                    }
                }
                GlassControl(
                    pillCorner = 10.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 52.dp)
                        .height(21.dp)
                        .ownTouches(),
                ) {
                    Text(
                        text = "${w.currentImageIndex + 1} / ${w.imageCount}",
                        color = TitleInk,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }

            // Always-visible floating Liquid Glass bottom dockbar (Canvas / Image / 3D)
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
                    .ownTouches(),
                contentAlignment = Alignment.Center,
            ) {
                GlassControl(
                    pillCorner = 18.dp,
                    modifier = Modifier.widthIn(max = 260.dp).fillMaxWidth().height(36.dp),
                    solidFill = SegmentTrack,
                ) {
                    Row(
                        Modifier.fillMaxSize().padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val kinds = listOf(CanvasViewModel.ReferenceMode.CANVAS to tr("Canvas"), CanvasViewModel.ReferenceMode.IMAGE to tr("Image")) +
                            listOfNotNull((CanvasViewModel.ReferenceMode.MODEL to "3D").takeIf { vm.modelOpen && w.index == 0 })
                        for ((mode, label) in kinds) {
                            val on = w.mode == mode
                            Box(
                                Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                                    .background(if (on) Pc.Accent.copy(alpha = 0.88f) else Color.Transparent)
                                    .clickable { w.changeMode(mode) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(label, color = if (on) Color.White else TitleInk, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Grab line at top edge to drag the window
            Box(
                Modifier.fillMaxWidth().height(GrabHeight)
                    .pointerInput(Unit) {
                        var total = Offset.Zero
                        detectDragGestures(
                            onDragStart = {
                                total = Offset.Zero
                                w.hold()
                            },
                            onDragEnd = { w.letGo() },
                            onDragCancel = { w.letGo() },
                        ) { change, amount ->
                            change.consume()
                            total += amount
                            w.drag(total, amount)
                        }
                    },
            ) {
                Box(Modifier.align(Alignment.TopCenter).padding(top = 4.dp).size(40.dp, 4.dp).clip(CircleShape).background(GrabLine))
            }
        }

        // Resize handles at bottom corners
        for (left in listOf(true, false)) {
            val x = if (left) 0.dp else picture.width + margin * 2 - HandleSide
            Box(
                Modifier.offset(x = x, y = tall - 15.dp - HandleSide / 2).size(HandleSide)
                    .pointerInput(left) {
                        detectDragGestures { change, amount ->
                            change.consume()
                            w.resize(with(density) { amount.x.toDp() }, with(density) { amount.y.toDp() }, fromLeft = left)
                        }
                    },
            )
        }
    }
}

/** The window's picture area ([width] ? [height] pixels) and [picture]'s size, for the core's view of it. */
private fun pictureSizes(width: Float, height: Float, picture: ImageBitmap) =
    io.github.artcraftandroid.procraft.core.ReferenceSizes(width, height, picture.width.toFloat(), picture.height.toFloat())

/**
 * Touches on the window's [picture]: double-tap fits the picture; hold picks a colour; drag moves;
 * two fingers zoom & rotate. Controls stay visible (single-tap no longer hides bars).
 */
private suspend fun PointerInputScope.pictureGestures(vm: CanvasViewModel, w: CanvasViewModel.ReferenceWindow, picture: ImageBitmap?, toScreen: (Offset) -> Offset) {
    awaitEachGesture {
        val first = awaitFirstDown(requireUnconsumed = false)
        first.consume()
        val sizes = picture?.let { pictureSizes(size.width.toFloat(), size.height.toFloat(), it) }
        val hold = if (picture == null) Long.MAX_VALUE else (vm.gestures.delay(io.github.artcraftandroid.procraft.core.GesturePurpose.EYEDROPPER) * 1000f).toLong().coerceAtLeast(1L)
        val slop = viewConfiguration.touchSlop
        var fingers = 1
        var moved = false
        val ended = withTimeoutOrNull(hold) {
            while (true) {
                val e = awaitPointerEvent()
                e.changes.forEach { it.consume() }
                val down = e.changes.filter { it.pressed }
                fingers = down.size
                moved = down.size > 1 || down.any { (it.position - first.position).getDistance() > slop }
                if (down.size != 1 || moved) break
            }
            true
        }
        if (ended == null && picture != null && sizes != null) {
            fun pickAt(p: Offset) {
                val view = if (w.mode == CanvasViewModel.ReferenceMode.IMAGE) w.imageView else w.canvasView
                val at = io.github.artcraftandroid.procraft.core.referencePicturePoint(view, sizes, p.x, p.y) ?: return
                vm.pickReference(picture, at[0], at[1], at[2], toScreen(p), pen = first.type == androidx.compose.ui.input.pointer.PointerType.Stylus, rotationRad = view.rotation)
            }
            pickAt(first.position)
            while (true) {
                val e = awaitPointerEvent()
                e.changes.forEach { it.consume() }
                val finger = e.changes.firstOrNull { it.id == first.id }
                if (finger == null || !finger.pressed) break
                pickAt(finger.position)
            }
            if (vm.picking != null) vm.finishPick()
            return@awaitEachGesture
        }
        if (!moved) {
            val second = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) { awaitFirstDown(requireUnconsumed = false) }
            second?.consume()
            if (second != null) w.fit()
            return@awaitEachGesture
        }
        while (fingers > 0) {
            val e = awaitPointerEvent()
            e.changes.forEach { it.consume() }
            val down = e.changes.filter { it.pressed }
            fingers = down.size
            val both = down.filter { it.previousPressed }
            if (both.isEmpty() || sizes == null) continue
            val before = both.fold(Offset.Zero) { a, c -> a + c.previousPosition } / both.size.toFloat()
            val after = both.fold(Offset.Zero) { a, c -> a + c.position } / both.size.toFloat()
            val apartBefore = both.sumOf { (it.previousPosition - before).getDistance().toDouble() }.toFloat()
            val apartAfter = both.sumOf { (it.position - after).getDistance().toDouble() }.toFloat()
            var turn = 0f
            if (both.size >= 2) {
                val a0 = kotlin.math.atan2(
                    both[1].previousPosition.y - both[0].previousPosition.y,
                    both[1].previousPosition.x - both[0].previousPosition.x,
                )
                val a1 = kotlin.math.atan2(
                    both[1].position.y - both[0].position.y,
                    both[1].position.x - both[0].position.x,
                )
                turn = a1 - a0
                if (turn > Math.PI) turn -= (2.0 * Math.PI).toFloat()
                if (turn < -Math.PI) turn += (2.0 * Math.PI).toFloat()
            }
            w.pinch(sizes, before, after, if (apartBefore > 0f) apartAfter / apartBefore else 1f, turn)
        }
    }
}
