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

private val LoupeOuter = 69.dp
private val LoupeInner = 53.5.dp

/** Where the loupe's middle is for [pick] (window pixels, [density] of them a dp): [PickState.lift] above its point. */
internal fun loupeMiddle(pick: PickState, density: Float) = IntOffset(pick.x.roundToInt(), pick.y.roundToInt() - (pick.lift * density).roundToInt())

/** The bar under the top bar while the eyedropper is open (on the canvas, or the reference window). */
@Composable
fun PickingBar(modifier: Modifier = Modifier, fromReference: Boolean = false) {
    val pillCorner = 16.dp
    val pillMod = if (Pc.disableLiquidGlass) {
        Modifier
            .shadow(6.dp, RoundedCornerShape(pillCorner))
            .clip(RoundedCornerShape(pillCorner))
            .background(Pc.MessageBar)
    } else {
        Modifier
            .then(rememberFrost(pillCorner))
            .clip(RoundedCornerShape(pillCorner))
            .background(if (Pc.light) Color(0x16FFFFFF) else Color(0x1A000000))
            .border(0.75.dp, if (Pc.light) Color(0x88FFFFFF) else Color(0x36FFFFFF), RoundedCornerShape(pillCorner))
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
uniform float uImgSize;
uniform float uDensity;
uniform float3 uPicked;
uniform float3 uCurrent;

half4 main(float2 fragCoord) {
    float2 p = fragCoord - uCenter;
    float dist = length(p);
    float d = dist - uRadius;
    float coverage = 1.0 - smoothstep(-0.75, 0.75, d);
    if (coverage <= 0.001) {
        return half4(0.0);
    }

    float rn = clamp(dist / max(uRadius, 1.0), 0.0, 1.0);
    float2 dir = dist > 1e-4 ? (p / dist) : float2(0.0, -1.0);

    // Convex Liquid Glass magnifier optical refraction (achromatic: zero RGB dispersion)
    // Center stays clear & magnified for pinpoint picking; outer meniscus bends smoothly like a real lens
    float edgeZone = smoothstep(0.52, 1.0, rn);
    float bend = (edgeZone * edgeZone) / sqrt(max(1.0 - edgeZone * edgeZone * 0.86, 0.14));
    float mappedR = rn * (0.72 + 0.10 * rn * rn) - bend * 0.15;
    float2 uv = float2(0.5) + dir * clamp(mappedR * 0.5, 0.0, 0.495);
    float2 texPos = clamp(uv * uImgSize, float2(0.5), float2(max(uImgSize - 0.5, 0.5)));

    float3 rgb = float3(img.eval(texPos).rgb);

    // Slight optical vibrancy lift inside the glass lens
    float luma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
    rgb = clamp(mix(float3(luma), rgb, 1.08), float3(0.0), float3(1.0));

    // Soft-feathered color perimeter (top = picked, bottom = current) blending organically into the magnifier edge
    float halfBlend = smoothstep(-0.14, 0.14, p.y / max(uRadius, 1.0));
    float3 rimColor = mix(uPicked, uCurrent, halfBlend);
    float colorMask = smoothstep(0.56, 0.96, rn);
    float softColorAmt = colorMask * colorMask * 0.82;
    rgb = mix(rgb, rimColor, softColorAmt);

    // Subtle glass dome specular & crisp curved rim catchlight
    float rimW = max(2.4 * uDensity, 2.2);
    float rimT = 1.0 - clamp(-d / rimW, 0.0, 1.0);
    float crispRim = (rimT * rimT) * smoothstep(0.0, max(0.85 * uDensity, 0.8), -d);
    float wideMeniscus = smoothstep(0.72, 0.98, rn) * (1.0 - smoothstep(0.97, 1.0, rn));

    float2 keyDir = normalize(float2(-0.55, -0.83));
    float2 bounceDir = normalize(float2(0.55, 0.83));
    float dk = max(dot(dir, keyDir), 0.0);
    float db = max(dot(dir, bounceDir), 0.0);
    float dirSpec = dk * dk * 0.52 + db * db * sqrt(max(db, 0.0)) * 0.24;
    float highlight = (dirSpec + 0.16) * crispRim + (dirSpec * 0.18 + 0.025) * wideMeniscus;

    // Gentle dome gloss near top-left lens crown
    float domeGloss = exp(-length(p / max(uRadius, 1.0) - float2(-0.30, -0.36)) * 4.4) * 0.11;
    rgb = clamp(rgb + float3(highlight + domeGloss), float3(0.0), float3(1.0));

    return half4(half3(rgb * coverage), half(coverage));
}
"""

@Composable
fun Loupe(pick: PickState, current: Color, modifier: Modifier) {
    val density = LocalDensity.current
    val side = with(density) { (LoupeOuter * 2 + 16.dp).roundToPx() }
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
        val picked = pick.rgb?.let { CanvasSpace.color(it) } ?: current

        // Soft floating glass shadow under the magnifier
        drawIntoCanvas { canvas ->
            val shadow = Paint().apply {
                color = Color(0x36000000)
                asFrameworkPaint().maskFilter = BlurMaskFilter(5.dp.toPx(), BlurMaskFilter.Blur.NORMAL)
            }
            canvas.drawCircle(c + Offset(0f, 2.5.dp.toPx()), outer, shadow)
        }

        val img = pick.image
        if (!Pc.disableLiquidGlass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && runtimeShader != null && img != null) {
            val bmp = img.asAndroidBitmap()
            val bmpShader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
            }
            val pCol = picked.convert(ColorSpaces.Srgb)
            val cCol = current.convert(ColorSpaces.Srgb)
            runtimeShader.setInputShader("img", bmpShader)
            runtimeShader.setFloatUniform("uCenter", c.x, c.y)
            runtimeShader.setFloatUniform("uRadius", outer)
            runtimeShader.setFloatUniform("uImgSize", bmp.width.toFloat().coerceAtLeast(1f))
            runtimeShader.setFloatUniform("uDensity", this.density)
            runtimeShader.setFloatUniform("uPicked", pCol.red, pCol.green, pCol.blue)
            runtimeShader.setFloatUniform("uCurrent", cCol.red, cCol.green, cCol.blue)
            shaderPaint.shader = runtimeShader
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawCircle(c.x, c.y, outer + 1.5f, shaderPaint)
            }
        } else if (!Pc.disableLiquidGlass) {
            // Soft feathered magnifier fallback for API < 33 or before first image frame
            clipPath(Path().apply { addOval(Rect(c, outer)) }) {
                img?.let { image ->
                    val shown = (outer * 2).roundToInt()
                    drawImage(
                        image,
                        dstOffset = IntOffset((c.x - shown / 2f).roundToInt(), (c.y - shown / 2f).roundToInt()),
                        dstSize = IntSize(shown, shown),
                        filterQuality = FilterQuality.Medium,
                    )
                }
                clipPath(Path().apply { addRect(Rect(c.x - outer, c.y - outer, c.x + outer, c.y)) }) {
                    drawCircle(
                        Brush.radialGradient(
                            0.55f to Color.Transparent,
                            0.98f to picked.copy(alpha = 0.82f),
                            center = c,
                            radius = outer,
                        ),
                        outer,
                        c,
                    )
                }
                clipPath(Path().apply { addRect(Rect(c.x - outer, c.y, c.x + outer, c.y + outer)) }) {
                    drawCircle(
                        Brush.radialGradient(
                            0.55f to Color.Transparent,
                            0.98f to current.copy(alpha = 0.82f),
                            center = c,
                            radius = outer,
                        ),
                        outer,
                        c,
                    )
                }
            }
            drawCircle(
                Brush.linearGradient(
                    listOf(Color(0xCCFFFFFF), Color(0x22FFFFFF), Color(0x70FFFFFF)),
                    start = Offset(c.x - outer, c.y - outer),
                    end = Offset(c.x + outer, c.y + outer),
                ),
                outer - 0.75.dp.toPx(),
                c,
                style = Stroke(1.5.dp.toPx()),
            )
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
