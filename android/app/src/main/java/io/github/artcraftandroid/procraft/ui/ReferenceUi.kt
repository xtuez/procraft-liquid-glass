package io.github.artcraftandroid.procraft.ui

import androidx.core.graphics.createBitmap

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import android.os.Build
import androidx.compose.runtime.remember
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import kotlin.math.roundToInt
import kotlinx.coroutines.withTimeoutOrNull

// the dark bars are glass, like the panels: what the picture has under them shows through, blurred
private val PictureFill get() = if (Pc.light) Color(0xFFF0F0F0) else Color(0xFF333333)
private val Muted get() = if (Pc.light) Color(0xFF3B3B3B) else Color(0xFFAAAAAA)
private val ImportFill get() = if (Pc.light) Color(0xFFD7D7D7) else Color(0xFF4D4D4D)
private val ReferenceCorner = 26.dp

/**
 * The reference window: the whole canvas as it is, or a picture to work from, floating over the
 * canvas. Its grab line drags it; the round button closes it (Reference off); handles over its
 * bottom corners size it. Its bars lie over the picture, and a tap on it slides them away and back.
 */
@Composable
fun BoxScope.ReferenceWindow(vm: CanvasViewModel) {
    // it fades in where it is, and out when closed; over the whole screen, since the fade draws
    // into a buffer its own size and the window sits away from the corner
    androidx.compose.animation.AnimatedVisibility(
        vm.referenceOn,
        Modifier.matchParentSize(),
        enter = androidx.compose.animation.fadeIn(Motion.referenceFade()),
        exit = androidx.compose.animation.fadeOut(Motion.referenceFade()),
    ) { ReferenceWindowContent(vm) }
}

/** Touches here go no further: not to the picture under a bar. */
private fun Modifier.ownTouches(): Modifier = pointerInput(Unit) {
    awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() }
}

@org.intellij.lang.annotations.Language("AGSL")
private const val LIQUID_GLASS_PILL_AGSL = """
    uniform shader src;
    uniform float2 uSize;
    uniform float uCorner;
    uniform float uIsLight;
    uniform float2 uImgCenter;
    uniform float2 uImgHalf;
    uniform float2 uImgInvRot; // (cos(-rot), sin(-rot))

    float sd_rounded_box(float2 p, float2 b, float r) {
        float2 q = abs(p) - b + float2(r);
        return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
    }

    float2 smooth_liquid_normal(float2 p, float2 b, float r) {
        float2 q = abs(p) - b + float2(r);
        float m = max(q.x, q.y);
        float softness = max(min(r * 0.45, 8.0), 2.5);
        float2 w = float2(
            exp(clamp((q.x - m) / softness, -20.0, 0.0)),
            exp(clamp((q.y - m) / softness, -20.0, 0.0))
        );
        float2 ap = min(abs(p) / 5.0, float2(10.0));
        float2 e2 = exp(-2.0 * ap);
        float2 center_damp = (1.0 - e2) / (1.0 + e2);
        float2 dir = sign(p) * w * center_damp;
        float len = length(dir);
        return len > 1e-4 ? (dir / len) : float2(0.0);
    }

    half4 main(float2 fragCoord) {
        float2 half_size = max(0.5 * uSize, float2(1.0));
        float min_half = max(min(half_size.x, half_size.y), 1.0);
        float radius = clamp(uCorner, 0.0, min_half);
        float2 p = fragCoord - half_size;
        float d = sd_rounded_box(p, half_size, radius);

        float coverage = 1.0 - smoothstep(-0.75, 0.75, d);
        if (coverage <= 0.001) {
            return half4(0.0);
        }

        float2 n2d = smooth_liquid_normal(p, half_size, radius);
        float lens_reach = clamp(min_half, 14.0, 44.0);
        float t = clamp(-d / lens_reach, 0.0, 1.0);
        float one_minus_t = 1.0 - t;
        float arc_slope = one_minus_t / sqrt(max(1.0 - one_minus_t * one_minus_t, 0.06));
        float lens_bend = clamp(arc_slope * 0.42, 0.0, 1.85);

        float refract_px = 54.0 * lens_bend;
        float2 dome_zoom = (p / half_size) * (-0.095 * (1.0 - t * t)) * min_half;
        float2 warped = fragCoord - (n2d * refract_px - dome_zoom);

        bool hasImg = uImgHalf.x > 0.0 && uImgHalf.y > 0.0;
        float2 db = fragCoord - uImgCenter;
        float2 locBase = float2(db.x * uImgInvRot.x - db.y * uImgInvRot.y, db.x * uImgInvRot.y + db.y * uImgInvRot.x);
        bool baseInImg = hasImg && abs(locBase.x) <= uImgHalf.x && abs(locBase.y) <= uImgHalf.y;

        float2 dw = warped - uImgCenter;
        float2 locWarp = float2(dw.x * uImgInvRot.x - dw.y * uImgInvRot.y, dw.x * uImgInvRot.y + dw.y * uImgInvRot.x);
        bool warpedInImg = hasImg && abs(locWarp.x) <= uImgHalf.x && abs(locWarp.y) <= uImgHalf.y;

        // Outside the reference image (letterboxed glass area): let wgpu's real rememberFrost() show through
        if (!baseInImg && !warpedInImg) {
            return half4(0.0);
        }

        float3 glass_rgb;
        if (warpedInImg) {
            float2 locWp = clamp(locWarp, -uImgHalf + float2(0.5), uImgHalf - float2(0.5));
            float2 wp = uImgCenter + float2(locWp.x * uImgInvRot.x + locWp.y * uImgInvRot.y, -locWp.x * uImgInvRot.y + locWp.y * uImgInvRot.x);
            
            float3 s0 = src.eval(wp).rgb;
            float3 s1 = src.eval(wp + float2( 1.2,  1.2)).rgb;
            float3 s2 = src.eval(wp + float2(-1.2,  1.2)).rgb;
            float3 s3 = src.eval(wp + float2( 1.2, -1.2)).rgb;
            float3 s4 = src.eval(wp + float2(-1.2, -1.2)).rgb;
            glass_rgb = s0 * 0.28 + (s1 + s2 + s3 + s4) * 0.18;
        } else {
            // Base is over the image, but strong edge refraction bent past the image edge into the glass frame
            glass_rgb = uIsLight > 0.5 ? float3(0.86) : float3(0.14);
        }

        float3 tint_color = uIsLight > 0.5 ? float3(1.0) : float3(0.0);
        float tint_alpha = uIsLight > 0.5 ? 0.24 : 0.36;
        glass_rgb = mix(glass_rgb, tint_color, tint_alpha);

        float d_in = min(d, 0.0);
        float rim = exp(d_in / 1.6);
        float2 key_dir = normalize(float2(-0.6, -0.8));
        float spec = pow(max(dot(n2d, key_dir), 0.0), 2.4) * 0.48 + 0.14;
        float rim_glint = spec * rim * (uIsLight > 0.5 ? 1.0 : 0.85);
        glass_rgb = clamp(glass_rgb + float3(rim_glint), float3(0.0), float3(1.0));

        return half4(glass_rgb * coverage, coverage);
    }
"""

@Composable
private fun ReferenceWindowContent(vm: CanvasViewModel) {
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(vm::importReference) }

    val pictureSize = vm.referenceShown
    val wide = pictureSize.width
    val tall = pictureSize.height

    // the first time in the middle near the bottom of the screen; then kept on it, and no bigger
    SideEffect {
        with(density) { vm.placeReference(config.screenWidthDp.dp.toPx(), config.screenHeightDp.dp.toPx(), 0f) }
    }

    val at = vm.referenceOffset.takeIf { it != Offset.Unspecified } ?: Offset.Zero

    val topMargin = 20.dp
    val endMargin = 14.dp
    val bottomMargin = 14.dp

    val shown = when (vm.referenceMode) {
        CanvasViewModel.ReferenceMode.CANVAS, CanvasViewModel.ReferenceMode.MODEL -> vm.referenceCanvas
        CanvasViewModel.ReferenceMode.IMAGE -> vm.referenceImage
        CanvasViewModel.ReferenceMode.FACE -> null
    }
    val view = if (vm.referenceMode == CanvasViewModel.ReferenceMode.IMAGE) vm.referenceImageView else vm.referenceCanvasView
    val area = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val toScreen = { p: Offset -> area[0]?.takeIf { it.isAttached }?.localToRoot(p) ?: p }

    @Composable
    fun Modifier.referenceGlassPill(corner: Dp): Modifier {
        var pillOffset by remember { mutableStateOf(Offset.Zero) }

        val frost = if (!Pc.disableLiquidGlass) this.rememberFrost(corner) else this
        val base = frost.clip(RoundedCornerShape(corner))

        val withGlass = if (!Pc.disableLiquidGlass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val runtimeShader = remember { android.graphics.RuntimeShader(LIQUID_GLASS_PILL_AGSL) }
            val paint = remember { android.graphics.Paint().apply { isAntiAlias = true } }
            val bitmapShader = remember(shown) { shown?.let { android.graphics.BitmapShader(it.asAndroidBitmap(), android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP) } }
            val matrix = remember { android.graphics.Matrix() }
            
            base.onGloballyPositioned { coords ->
                area[0]?.takeIf { it.isAttached && coords.isAttached }?.let { card ->
                    pillOffset = card.localPositionOf(coords, Offset.Zero)
                }
            }.drawBehind {
                if (shown != null && bitmapShader != null) {
                    val window = with(density) { Offset(wide.toPx(), tall.toPx()) }
                    val r = io.github.artcraftandroid.procraft.core.referencePictureRect(view, pictureSizes(window.x, window.y, shown))
                    
                    val deg = Math.toDegrees(view.rotation.toDouble()).toFloat()
                    matrix.reset()
                    matrix.setScale(r[2] / shown.width.toFloat(), r[3] / shown.height.toFloat())
                    matrix.postTranslate(r[0] - pillOffset.x, r[1] - pillOffset.y)
                    matrix.postRotate(deg, (r[0] + r[2] / 2f) - pillOffset.x, (r[1] + r[3] / 2f) - pillOffset.y)
                    bitmapShader.setLocalMatrix(matrix)
                    
                    runtimeShader.setInputShader("src", bitmapShader)
                    runtimeShader.setFloatUniform("uSize", size.width, size.height)
                    runtimeShader.setFloatUniform("uCorner", corner.toPx())
                    runtimeShader.setFloatUniform("uIsLight", if (Pc.light) 1f else 0f)
                    
                    val cx = r[0] + r[2] / 2f - pillOffset.x
                    val cy = r[1] + r[3] / 2f - pillOffset.y
                    runtimeShader.setFloatUniform("uImgCenter", cx, cy)
                    runtimeShader.setFloatUniform("uImgHalf", r[2] / 2f, r[3] / 2f)
                    runtimeShader.setFloatUniform("uImgInvRot", kotlin.math.cos(-view.rotation).toFloat(), kotlin.math.sin(-view.rotation).toFloat())
                    
                    drawIntoCanvas { 
                        paint.shader = runtimeShader
                        it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint) 
                    }
                }
            }
        } else {
            val fill = if (!Pc.disableLiquidGlass) {
                if (Pc.light) Color.White.copy(alpha = 0.32f) else Color(0xFF141414).copy(alpha = 0.42f)
            } else {
                if (Pc.light) Color(0xFFEBEBEB) else Color(0xFF262626)
            }
            base.background(fill)
        }

        val rimBrush = if (!Pc.disableLiquidGlass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            androidx.compose.ui.graphics.SolidColor(Color.White.copy(alpha = if (Pc.light) 0.45f else 0.18f))
        } else {
            val rimColors = if (Pc.light) {
                listOf(Color.White.copy(alpha = 0.85f), Color.Black.copy(alpha = 0.10f), Color.Black.copy(alpha = 0.16f))
            } else {
                listOf(Color.White.copy(alpha = 0.42f), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.22f))
            }
            androidx.compose.ui.graphics.Brush.verticalGradient(rimColors)
        }
        return withGlass.border(1.dp, rimBrush, RoundedCornerShape(corner))
    }

    Box(Modifier.offset { IntOffset(at.x.roundToInt(), (at.y - topMargin.toPx()).roundToInt()) }.size(wide + endMargin, tall + topMargin + bottomMargin)) {
        // Top drag handle
        val handleColor = if (!Pc.light) Color.White.copy(alpha = 0.72f) else Color.Black.copy(alpha = 0.65f)
        val handleBorder = if (!Pc.light) Color.White.copy(alpha = 0.45f) else Color.Black.copy(alpha = 0.25f)
        
        Box(
            Modifier
                .align(Alignment.TopStart)
                .offset(x = (wide - 88.dp) / 2, y = 0.dp)
                .size(88.dp, topMargin)
                .pointerInput(Unit) { detectDragGestures { change, amount -> change.consume(); vm.moveReference(amount) } },
            contentAlignment = Alignment.TopCenter
        ) {
            Box(Modifier.padding(top = 6.dp).size(56.dp, 6.dp).clip(CircleShape).background(handleColor).border(1.dp, handleBorder, CircleShape))
        }

        Box(Modifier.offset(x = 0.dp, y = topMargin).size(wide, tall)) {

            // 1. The Card
            val cardModifier = if (!Pc.disableLiquidGlass) {
                Modifier
                    .clip(RoundedCornerShape(ReferenceCorner))
                    .rememberFrost(ReferenceCorner)
                    .background(Color.White.copy(alpha = 0.03f))
            } else {
                Modifier
                    .shadow(14.dp, RoundedCornerShape(ReferenceCorner))
                    .clip(RoundedCornerShape(ReferenceCorner))
                    .background(if (Pc.light) Color(0xFFF0F0F0) else Color(0xFF1E1E1E))
            }

            Box(Modifier.fillMaxSize().then(cardModifier).drawWithContent {
                drawContent()
                val rim = if (Pc.light) Color.Black.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.18f)
                drawRoundRect(rim, cornerRadius = androidx.compose.ui.geometry.CornerRadius(ReferenceCorner.toPx()), style = Stroke(1.dp.toPx()))
            }) {
                Box(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(ReferenceCorner))
                        .onGloballyPositioned { area[0] = it }
                        .pointerInput(shown) { pictureGestures(vm, shown, toScreen) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (shown != null) {
                        Canvas(Modifier.fillMaxSize()) {
                            val r = io.github.artcraftandroid.procraft.core.referencePictureRect(view, pictureSizes(size.width, size.height, shown))
                            val crisp = vm.referenceMode == CanvasViewModel.ReferenceMode.CANVAS && vm.referenceCanvasWhole && r[2] >= shown.width * this.density * 0.999f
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
                    when (vm.referenceMode) {
                        CanvasViewModel.ReferenceMode.CANVAS, CanvasViewModel.ReferenceMode.MODEL -> Unit
                        CanvasViewModel.ReferenceMode.IMAGE -> {
                            if (vm.referenceImage == null) {
                                Box(
                                    Modifier.width(180.dp).height(60.dp).clip(RoundedCornerShape(30.dp)).background(ImportFill)
                                        .clickable { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("Import Image", color = Muted, fontSize = 16.sp)
                                }
                            }
                        }
                        CanvasViewModel.ReferenceMode.FACE -> Text("Not available on this device", color = Muted, fontSize = 14.sp)
                    }
                }

                // Controls inside card
                Row(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (vm.referenceMode == CanvasViewModel.ReferenceMode.IMAGE && vm.referenceImage != null) {
                        Row(
                            Modifier
                                .height(36.dp)
                                .referenceGlassPill(18.dp)
                                .padding(horizontal = 8.dp)
                                .ownTouches(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val fontSize = if (wide < 230.dp) 12.sp else 14.sp
                            Text("Clear", color = if (Pc.light) Color(0xFF1A1A1A) else Color.White, fontSize = fontSize, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false, modifier = Modifier.clickable { vm.clearReference() }.padding(horizontal = 8.dp, vertical = 6.dp))
                            Text("Import", color = if (Pc.light) Color(0xFF1A1A1A) else Color.White, fontSize = fontSize, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false, modifier = Modifier.clickable { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }.padding(horizontal = 8.dp, vertical = 6.dp))
                        }
                    } else {
                        Spacer(Modifier.size(1.dp))
                    }

                    Box(
                        Modifier
                            .size(36.dp)
                            .referenceGlassPill(18.dp)
                            .clickable { vm.changeReferenceOn(false) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(PcIcons.Cross, contentDescription = "Close", tint = if (Pc.light) Color(0xFF1A1A1A) else Color.White, modifier = Modifier.size(18.dp))
                    }
                }

                Row(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 12.dp, vertical = 12.dp)
                        .height(36.dp)
                        .widthIn(max = 260.dp)
                        .fillMaxWidth()
                        .referenceGlassPill(18.dp)
                        .padding(3.dp)
                        .ownTouches(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val third = if (vm.modelOpen) CanvasViewModel.ReferenceMode.MODEL to "3D" else CanvasViewModel.ReferenceMode.FACE to "Face"
                    val modes = listOf(CanvasViewModel.ReferenceMode.CANVAS to "Canvas", CanvasViewModel.ReferenceMode.IMAGE to "Image", third)
                    for ((mode, label) in modes) {
                        val on = vm.referenceMode == mode
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(if (on) Pc.Accent else Color.Transparent)
                                .clickable { vm.changeReferenceMode(mode) },
                            contentAlignment = Alignment.Center,
                        ) {
                            val fontSize = if (wide < 230.dp) 12.sp else 14.sp
                            Text(label, color = if (on) Color.White else (if (Pc.light) Color(0xFF222222) else Color.White.copy(alpha = 0.88f)), fontSize = fontSize, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        // Bottom Right resize handle
        Box(
            Modifier
                .align(Alignment.TopStart)
                .offset(x = wide - 40.dp, y = topMargin + tall - 40.dp)
                .size(56.dp)
                .pointerInput(Unit) { detectDragGestures { change, amount -> change.consume(); vm.resizeReference(with(density) { amount.x.toDp() }, with(density) { amount.y.toDp() }, fromLeft = false) } }
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawArc(
                    color = handleBorder,
                    startAngle = 5f,
                    sweepAngle = 80f,
                    useCenter = false,
                    topLeft = Offset(-16.dp.toPx(), -16.dp.toPx()),
                    size = Size(60.dp.toPx(), 60.dp.toPx()),
                    style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round)
                )
                drawArc(
                    color = handleColor,
                    startAngle = 5f,
                    sweepAngle = 80f,
                    useCenter = false,
                    topLeft = Offset(-16.dp.toPx(), -16.dp.toPx()),
                    size = Size(60.dp.toPx(), 60.dp.toPx()),
                    style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }
    }
}

/** The window's picture area ([width] × [height] pixels) and [picture]'s size, for the core's view of it. */
private fun pictureSizes(width: Float, height: Float, picture: ImageBitmap) =
    io.github.artcraftandroid.procraft.core.ReferenceSizes(width, height, picture.width.toFloat(), picture.height.toFloat())

/**
 * Touches on the window's [picture] (none: an empty window): a tap hides the bars or brings them
 * back, two fit the picture; a finger held still for the eyedropper's delay picks a colour from it,
 * following the finger until it lets go; a finger moves it, two zoom and move it. [toScreen] turns
 * a point in the picture's area into one in the window, for the loupe.
 */
private suspend fun PointerInputScope.pictureGestures(vm: CanvasViewModel, picture: ImageBitmap?, toScreen: (Offset) -> Offset) {
    awaitEachGesture {
        val first = awaitFirstDown(requireUnconsumed = false)
        first.consume()
        val sizes = picture?.let { pictureSizes(size.width.toFloat(), size.height.toFloat(), it) }
        val hold = if (picture == null) Long.MAX_VALUE else (vm.gestures.delay(io.github.artcraftandroid.procraft.core.GesturePurpose.EYEDROPPER) * 1000f).toLong().coerceAtLeast(1L)
        val slop = viewConfiguration.touchSlop
        var fingers = 1
        var moved = false
        // held still (no other finger, not moved) until the delay is up: null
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
                val view = if (vm.referenceMode == CanvasViewModel.ReferenceMode.IMAGE) vm.referenceImageView else vm.referenceCanvasView
                val at = io.github.artcraftandroid.procraft.core.referencePicturePoint(view, sizes, p.x, p.y) ?: return
                vm.pickReference(picture, at[0], at[1], at[2], toScreen(p))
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
        // lifted where it landed: a tap, or the first of two
        if (!moved) {
            val second = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) { awaitFirstDown(requireUnconsumed = false) }
            second?.consume()
            if (second != null) vm.fitReference()
            return@awaitEachGesture
        }
        // panning, 2-finger zoom/rotate
        var gestureScale = 1f
        var latestScale = 1f
        var latestMs = 0L
        var oldestScale = 1f
        var oldestMs = 0L
        var fittedByPinch = false
        var previousFingers = 0
        var previousP0 = Offset.Zero
        var previousP1 = Offset.Zero
        
        while (fingers > 0) {
            val e = awaitPointerEvent()
            e.changes.forEach { it.consume() }
            val both = e.changes.filter { it.pressed }
            fingers = both.size
            if (both.isEmpty() || sizes == null) continue
            val nowMs = e.changes.firstOrNull()?.uptimeMillis ?: 0L
            
            if (both.size >= 2) {
                val p0 = both[0].position
                val p1 = both[1].position
                if (previousFingers >= 2) {
                    val angleBefore = kotlin.math.atan2(previousP1.y - previousP0.y, previousP1.x - previousP0.x)
                    val angleAfter = kotlin.math.atan2(p1.y - p0.y, p1.x - p0.x)
                    var turn = angleAfter - angleBefore
                    if (turn > Math.PI) turn -= (2.0 * Math.PI).toFloat()
                    if (turn < -Math.PI) turn += (2.0 * Math.PI).toFloat()
                    
                    val centerBefore = (previousP0 + previousP1) / 2f
                    val centerAfter = (p0 + p1) / 2f
                    val distBefore = (previousP0 - previousP1).getDistance()
                    val distAfter = (p0 - p1).getDistance()
                    val spread = if (distBefore > 0f) distAfter / distBefore else 1f
                    
                    vm.pinchReference(sizes, centerBefore, centerAfter, spread, turn)
                    
                    gestureScale *= spread
                    latestScale = gestureScale
                    latestMs = nowMs
                    if (oldestMs == 0L || nowMs - oldestMs > 45L) {
                        oldestScale = gestureScale
                        oldestMs = nowMs
                    }
                }
                previousFingers = both.size
                previousP0 = p0
                previousP1 = p1
            } else if (both.size == 1) {
                if (previousFingers >= 2) {
                    val pinchSpeed = if (latestMs > oldestMs) (latestScale - oldestScale) / ((latestMs - oldestMs) / 1000f) else 0f
                    val currentView = if (vm.referenceMode == CanvasViewModel.ReferenceMode.IMAGE) vm.referenceImageView else vm.referenceCanvasView
                    if (pinchSpeed < -2.5f && (currentView.zoom < 1.0f || gestureScale < 0.72f)) {
                        vm.fitReference()
                        fittedByPinch = true
                    }
                }
                if (!fittedByPinch) {
                    val p0 = both[0].position
                    if (previousFingers == 1) {
                        vm.pinchReference(sizes, previousP0, p0, 1f, 0f)
                    }
                    previousP0 = p0
                }
                previousFingers = both.size
            }
        }
    }
}
