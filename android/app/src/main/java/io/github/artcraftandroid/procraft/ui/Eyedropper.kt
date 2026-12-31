package io.github.artcraftandroid.procraft.ui

import io.github.artcraftandroid.procraft.tr
import android.graphics.BlurMaskFilter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.procraft.canvas.PickState
import kotlin.math.roundToInt
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight

private val LoupeOuter = 82.dp
private val LoupeInner = 64.dp

/** Where the loupe's middle is for [pick] (window pixels, [density] of them a dp): [PickState.lift] above its point. */
internal fun loupeMiddle(pick: PickState, density: Float) = IntOffset(pick.x.roundToInt(), pick.y.roundToInt() - (pick.lift * density).roundToInt())

/** The bar under the top bar while the eyedropper is open (on the canvas, or the reference window). */
@Composable
fun PickingBar(modifier: Modifier = Modifier, fromReference: Boolean = false) {
    val pillCorner = 16.dp
    val pillMod = if (Pc.disableLiquidGlass) {
        Modifier
            .clip(SmoothRoundedCornerShape(pillCorner))
            .background(Pc.MessageBar)
    } else {
        Modifier
            .then(rememberFrost(pillCorner))
            .clip(SmoothRoundedCornerShape(pillCorner))
            .background(if (Pc.light) Color(0x16FFFFFF) else Color(0x1A000000))
            .border(0.75.dp, if (Pc.light) Color(0x88FFFFFF) else Color(0x36FFFFFF), SmoothRoundedCornerShape(pillCorner))
    }
    Box(modifier.padding(top = 8.dp).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Box(
            pillMod.padding(horizontal = 16.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (fromReference) tr("Picking color from reference") else tr("Picking color from canvas"),
                color = if (Pc.light) Color(0xFF222222) else Color.White,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

/**
 * The eyedropper's loupe, centred [PickState.lift] above the point it picks (40 above a finger, on
 * a pen's tip): a ring whose top half is the colour under the point and bottom half the current
 * colour, around what is shown there at twice the size.
 */
private const val LOUPE_MAGNIFIER_AGSL = """
uniform shader img;
uniform float2 uCenter;
uniform float uRadius;
uniform float2 uOrbCenter;
uniform float uOrbRadius;
uniform float uImgSize;
uniform float uDensity;
uniform float3 uPicked;

float smin(float a, float b, float k) {
    float h = clamp(0.5 + 0.5 * (b - a) / max(k, 1e-4), 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}

float sdGooey(float2 pos) {
    float dMain = length(pos - uCenter) - uRadius;
    float dOrb = length(pos - uOrbCenter) - uOrbRadius;
    return smin(dMain, dOrb, uRadius * 0.135);
}

float2 gooeyNormal(float2 pos) {
    float eps = max(1.25 * uDensity, 1.25);
    float dx = sdGooey(pos + float2(eps, 0.0)) - sdGooey(pos - float2(eps, 0.0));
    float dy = sdGooey(pos + float2(0.0, eps)) - sdGooey(pos - float2(0.0, eps));
    float2 g = float2(dx, dy);
    float len = length(g);
    return len > 1e-4 ? (g / len) : float2(0.0, -1.0);
}

half4 main(float2 fragCoord) {
    float dMain = length(fragCoord - uCenter) - uRadius;
    float dOrb = length(fragCoord - uOrbCenter) - uOrbRadius;
    float d = smin(dMain, dOrb, uRadius * 0.135);

    float coverage = 1.0 - smoothstep(-0.75, 0.75, d);
    if (coverage <= 0.001) {
        return half4(0.0);
    }

    // Crystal-clear Liquid Glass magnifier (zero gaussian blur, no color ring covering the pixels)
    float2 p = fragCoord - uCenter;
    float dist = length(p);
    float rn = clamp(dist / max(uRadius, 1.0), 0.0, 1.0);
    float2 dir = dist > 1e-4 ? (p / dist) : float2(0.0, -1.0);

    // Subtle meniscus optical bend only in the outer 24% rim so the interior stays sharp & undistorted
    float edgeZone = smoothstep(0.76, 1.0, rn);
    float bend = (edgeZone * edgeZone) / sqrt(max(1.0 - edgeZone * edgeZone * 0.85, 0.15));
    float mappedR = rn - bend * 0.09;
    float2 uv = float2(0.5) + dir * clamp(mappedR * 0.5, 0.0, 0.498);
    float2 texPos = clamp(uv * uImgSize, float2(0.5), float2(max(uImgSize - 0.5, 0.5)));
    float3 lensRgb = float3(img.eval(texPos).rgb);

    // Smooth glass-to-solid transition across the gooey neck; top-left orb stays pure solid uPicked
    float distOrb = length(fragCoord - uOrbCenter);
    float nearOrb = 1.0 - smoothstep(uOrbRadius * 1.02, uOrbRadius * 1.55, distOrb);
    float orbFill = smoothstep(-2.0 * uDensity, 5.5 * uDensity, dMain) * nearOrb;

    // Liquid Glass specular rim catchlight & meniscus sheen ONLY on the main lens
    float2 n2d = gooeyNormal(fragCoord);
    float rimW = max(2.6 * uDensity, 2.2);
    float rimT = 1.0 - clamp(-d / rimW, 0.0, 1.0);
    float crispRim = (rimT * rimT) * smoothstep(0.0, max(0.85 * uDensity, 0.8), -d);
    float wideSheen = pow(1.0 - clamp(-d / max(10.0 * uDensity, 7.5), 0.0, 1.0), 3.0)
        * smoothstep(0.0, max(1.1 * uDensity, 0.9), -d);

    float2 keyDir = normalize(float2(-0.55, -0.83));
    float2 bounceDir = normalize(float2(0.55, 0.83));
    float dk = max(dot(n2d, keyDir), 0.0);
    float db = max(dot(n2d, bounceDir), 0.0);
    float dirSpec = dk * dk * 0.56 + db * db * sqrt(max(db, 0.0)) * 0.26;
    float highlight = (dirSpec + 0.18) * crispRim + (dirSpec * 0.22 + 0.032) * wideSheen;
    float lensGloss = exp(-length(p / max(uRadius, 1.0) - float2(-0.34, -0.38)) * 5.2) * 0.06;

    float3 glassRgb = clamp(lensRgb + float3(highlight + lensGloss), float3(0.0), float3(1.0));
    float3 rgb = mix(glassRgb, uPicked, orbFill);
    return half4(half3(rgb * coverage), half(coverage));
}
"""

@Composable
fun Loupe(pick: PickState, current: Color, modifier: Modifier) {
    val density = LocalDensity.current
    val side = with(density) { (LoupeOuter * 2.9f + 24.dp).roundToPx() }
    val middle = loupeMiddle(pick, density.density)
    val runtimeShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RuntimeShader(LOUPE_MAGNIFIER_AGSL) else null
    }
    val shaderPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
    }
    Canvas(modifier.offset { IntOffset(middle.x - side / 2, middle.y - side / 2) }.size(with(density) { side.toDp() })) {
        val c = center
        val outer = LoupeOuter.toPx()
        val inner = LoupeInner.toPx()
        val orbCenter = Offset(c.x - outer * 0.90f, c.y - outer * 0.88f)
        val orbRadius = outer * 0.215f
        val picked = pick.rgb?.let { CanvasSpace.color(it) } ?: current

        // Soft floating glass shadow under the magnifier & gooey top-left color orb
        drawIntoCanvas { canvas ->
            val shadow = Paint().apply {
                color = Color(0x36000000)
                asFrameworkPaint().maskFilter = BlurMaskFilter(5.5.dp.toPx(), BlurMaskFilter.Blur.NORMAL)
            }
            val dy = 2.5.dp.toPx()
            canvas.drawCircle(c + Offset(0f, dy), outer, shadow)
            if (!Pc.disableLiquidGlass) {
                canvas.drawCircle(orbCenter + Offset(0f, dy), orbRadius, shadow)
            }
        }

        val img = pick.image
        if (!Pc.disableLiquidGlass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && runtimeShader != null && img != null) {
            val bmp = img.asAndroidBitmap()
            val bmpShader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = if (bmp.width <= 96) BitmapShader.FILTER_MODE_NEAREST else BitmapShader.FILTER_MODE_LINEAR
            }
            val pCol = picked.convert(ColorSpaces.Srgb)
            runtimeShader.setInputShader("img", bmpShader)
            runtimeShader.setFloatUniform("uCenter", c.x, c.y)
            runtimeShader.setFloatUniform("uRadius", outer)
            runtimeShader.setFloatUniform("uOrbCenter", orbCenter.x, orbCenter.y)
            runtimeShader.setFloatUniform("uOrbRadius", orbRadius)
            runtimeShader.setFloatUniform("uImgSize", bmp.width.toFloat().coerceAtLeast(1f))
            runtimeShader.setFloatUniform("uDensity", this.density)
            runtimeShader.setFloatUniform("uPicked", pCol.red, pCol.green, pCol.blue)
            shaderPaint.shader = runtimeShader
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, shaderPaint)
            }
        } else if (!Pc.disableLiquidGlass) {
            // Clear magnifier + top-left color orb fallback for API < 33 or before first image frame
            clipPath(Path().apply { addOval(Rect(c, outer)) }) {
                img?.let { image ->
                    val shown = (outer * 2).roundToInt()
                    drawImage(
                        image,
                        dstOffset = IntOffset((c.x - shown / 2f).roundToInt(), (c.y - shown / 2f).roundToInt()),
                        dstSize = IntSize(shown, shown),
                        filterQuality = FilterQuality.None,
                    )
                }
            }
            drawCircle(
                Brush.linearGradient(
                    listOf(Color(0xDDFFFFFF), Color(0x28FFFFFF), Color(0x80FFFFFF)),
                    start = Offset(c.x - outer, c.y - outer),
                    end = Offset(c.x + outer, c.y + outer),
                ),
                outer - 0.85.dp.toPx(),
                c,
                style = Stroke(1.7.dp.toPx()),
            )
            drawCircle(picked.convert(ColorSpaces.Srgb), orbRadius, orbCenter)
        } else {
            // Classic solid ring when Liquid Glass is disabled
            val ringMid = (outer + inner) / 2f
            val ring = Stroke(outer - inner)
            val arcBox = Rect(c.x - ringMid, c.y - ringMid, c.x + ringMid, c.y + ringMid)
            drawArc(picked, 180f, 180f, false, arcBox.topLeft, arcBox.size, style = ring)
            drawArc(current, 0f, 180f, false, arcBox.topLeft, arcBox.size, style = ring)
            img?.let { image ->
                clipPath(Path().apply { addOval(Rect(c, inner)) }) {
                    val shown = (inner * 2).roundToInt()
                    drawImage(
                        image,
                        dstOffset = IntOffset((c.x - shown / 2f).roundToInt(), (c.y - shown / 2f).roundToInt()),
                        dstSize = IntSize(shown, shown),
                        filterQuality = FilterQuality.None,
                    )
                }
            }
            val edge = Stroke(0.5.dp.toPx())
            drawCircle(Pc.LoupeEdge, outer, c, style = edge)
            drawCircle(Pc.LoupeEdge, inner, c, style = edge)
        }

        // Pinpoint crosshair in the middle of the lens
        val arm = Size(2.2.dp.toPx(), 1.dp.toPx())
        val gap = 2.dp.toPx()
        for ((dx, dy) in listOf(1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f)) {
            val sz = if (dx != 0f) arm else Size(arm.height, arm.width)
            val x = if (dx > 0f) c.x + gap else if (dx < 0f) c.x - gap - arm.width else c.x - arm.height / 2f
            val y = if (dy > 0f) c.y + gap else if (dy < 0f) c.y - gap - arm.width else c.y - arm.height / 2f
            drawRect(Color.White, Offset(x, y), sz, blendMode = BlendMode.Difference)
        }
    }
}
