package io.github.artcraftandroid.procraft.ui

import android.graphics.Paint as AndroidPaint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.pow

internal fun Modifier.trackGlassPress(
    enabled: Boolean = true,
    onPressed: (Boolean) -> Unit,
): Modifier = composed {
    val latestOnPressed by rememberUpdatedState(onPressed)
    pointerInput(enabled) {
        if (!enabled) {
            latestOnPressed(false)
            return@pointerInput
        }
        awaitPointerEventScope {
            while (true) {
                val down = awaitPointerEvent(PointerEventPass.Initial)
                if (down.changes.any { it.pressed && !it.previousPressed }) {
                    latestOnPressed(true)
                    try {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            if (ev.changes.none { it.pressed }) break
                        }
                    } finally {
                        latestOnPressed(false)
                    }
                }
            }
        }
    }
}

@Composable
internal fun rememberIos26Glass(pressed: Boolean): Float {
    val value by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = if (pressed) {
            spring(dampingRatio = 0.72f, stiffness = 540f)
        } else {
            spring(dampingRatio = 0.76f, stiffness = 310f)
        },
        label = "ios26Glass",
    )
    return value.coerceIn(0f, 1.15f)
}

private const val RUST_GLASS_LENS_AGSL = """
uniform float2 uSize;
uniform float2 uKnobSize;
uniform float uTrackH;
uniform float uGlass;
uniform float uIsLight;
uniform float uIsSwitch;
uniform float uFillLeft;
uniform float uFillRight;
uniform float uSwitchPos;
uniform float uDensity;
uniform float4 uAccent;
uniform float4 uTrack;
uniform float4 uIdle;

float3 sdCapsuleGrad(float2 p, float2 hs) {
    float minH = min(hs.x, hs.y);
    float aspect = max(hs.x, hs.y) / max(minH, 0.1);
    float k = clamp((aspect - 1.0) / 0.3, 0.0, 1.0);
    float2 r = mix(float2(minH), min(float2(minH * 1.16), hs), k);
    r = max(r, float2(0.01));
    float n = mix(2.0, 2.18, k);
    float2 s = float2(p.x >= 0.0 ? 1.0 : -1.0, p.y >= 0.0 ? 1.0 : -1.0);
    float2 q = abs(p) - (hs - r);
    if (q.x > 0.0 && q.y > 0.0) {
        float2 u = max(q / r, float2(0.0001));
        float l = pow(pow(u.x, n) + pow(u.y, n), 1.0 / n);
        float kk = pow(l, 1.0 - n);
        float2 g = float2(pow(u.x, n - 1.0), pow(u.y, n - 1.0)) * kk / r;
        float gl = max(length(g), 0.00001);
        return float3((l - 1.0) / gl, s * g / gl);
    }
    float2 e = q - r;
    if (e.x > e.y) {
        return float3(e.x, s.x, 0.0);
    }
    return float3(e.y, 0.0, s.y);
}

float sdRoundBox(float2 p, float2 hs, float r) {
    float rr = min(r, min(hs.x, hs.y));
    float2 q = abs(p) - (hs - float2(rr));
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - rr;
}

float bevel(float t) {
    float u = 1.0 - clamp(t, 0.0, 1.0);
    return 1.0 - sqrt(max(1.0 - u * u, 0.0));
}

float edgeAA(float d) {
    return smoothstep(0.72, -0.72, d);
}

float4 sampleTrack(float2 q) {
    if (uIsSwitch > 0.5) {
        float offX = (11.0 - 22.0 * uSwitchPos) * uDensity;
        float2 trHs = float2(31.5 * uDensity, max(uTrackH * 0.5, 13.5 * uDensity));
        float dTr = sdRoundBox(q - float2(offX, 0.0), trHs, trHs.y);
        float m = edgeAA(dTr);
        return float4(uTrack.rgb, m * uTrack.a);
    } else {
        float th = max(uTrackH * 0.5, 1.8 * uDensity);
        float barMask = edgeAA(abs(q.y) - th);
        if (uFillLeft > 0.5 && uFillRight < 0.5) {
            float dAct = length(float2(max(q.x, 0.0), q.y)) - th;
            float act = edgeAA(dAct) * uAccent.a;
            float inact = max(barMask - act, 0.0) * uTrack.a;
            float a = clamp(act + inact, 0.0, 1.0);
            float3 c = (uAccent.rgb * act + uTrack.rgb * inact) / max(a, 0.0001);
            return float4(c, a);
        } else if (uFillRight > 0.5 && uFillLeft < 0.5) {
            float dAct = length(float2(max(-q.x, 0.0), q.y)) - th;
            float act = edgeAA(dAct) * uAccent.a;
            float inact = max(barMask - act, 0.0) * uTrack.a;
            float a = clamp(act + inact, 0.0, 1.0);
            float3 c = (uAccent.rgb * act + uTrack.rgb * inact) / max(a, 0.0001);
            return float4(c, a);
        } else {
            return float4(uTrack.rgb, barMask * uTrack.a);
        }
    }
}

half4 main(float2 fragCoord) {
    float2 p = fragCoord - uSize * 0.5;
    float2 hs = max(uKnobSize * 0.5, float2(2.0));
    float darkness = 1.0 - uIsLight;
    float t = clamp(uGlass, 0.0, 1.0);

    float scaleK = clamp(uKnobSize.y / max(34.0 * uDensity, 1.0), 0.58, 1.55);
    float ppp = uDensity * scaleK;

    float3 f = sdCapsuleGrad(p, hs);
    float d = f.x;
    float2 n = f.yz;
    float cov = edgeAA(d);

    float shRad = 8.3 * ppp;
    float shY = 5.4 * ppp;
    float ds = sdCapsuleGrad(p - float2(0.0, shY), hs).x;
    float xRing = (ds + 0.2 * shRad) / max(0.44 * shRad, 1.0);
    float ring = exp(-0.5 * xRing * xRing) * (1.0 + 0.6 * darkness);
    float shadowA = 0.0;

    float outerDark = 0.0;
    if (cov < 1.0) {
        float lineOut = exp(-pow(max(d, 0.0) / max(0.55 * uDensity, 1.0), 2.4));
        float sides = mix(0.28 * (1.0 - darkness), 1.0, n.x * n.x);
        outerDark = 0.65 * mix(0.36, 0.22, darkness) * sides * lineOut * t;
    }
    float underA = clamp(1.0 - (1.0 - shadowA) * (1.0 - outerDark), 0.0, 1.0);
    float4 under = float4(0.0, 0.0, 0.0, underA);

    if (cov <= 0.001) {
        return half4(under);
    }

    float depth = max(-d, 0.0);
    float4 tr;
    if (uIsSwitch > 0.5) {
        // Two-zone switch droplet optics matching image_1dae07:
        // 1) Outer rim (0..2.8 dp): strong inward pull wraps a crisp thin colored ring around the bezel
        // 2) Inner horseshoe band (1.5..9.5 dp): outward pinch reveals the clean C-shaped gap around the rounded track tongue
        float ringU = 1.0 - clamp(depth / max(3.1 * ppp, 0.5), 0.0, 1.0);
        float pullIn = 18.5 * ppp * pow(ringU, 1.65) * t;
        float pinchT = clamp((depth - 1.15 * ppp) / max(8.6 * ppp, 0.5), 0.0, 1.0);
        float pushOut = 8.8 * ppp * sin(3.14159265 * pinchT) * t;
        float shift = pushOut - pullIn;
        tr = sampleTrack(p + n * shift);
        if (depth < 9.8 * ppp) {
            float d2 = max(depth - 0.42, 0.0);
            float r2 = 1.0 - clamp(d2 / max(3.1 * ppp, 0.5), 0.0, 1.0);
            float p2 = clamp((d2 - 1.15 * ppp) / max(8.6 * ppp, 0.5), 0.0, 1.0);
            float s2 = 8.8 * ppp * sin(3.14159265 * p2) * t - 18.5 * ppp * pow(r2, 1.65) * t;
            tr = 0.62 * tr + 0.38 * sampleTrack(p + n * s2);
        }
    } else {
        float innerH = max(7.4 * ppp, 0.5);
        float outerH = max(1.6 * ppp, 0.5);
        float outerAmt = 6.0 * ppp * t;
        float innerAmt = 17.4 * ppp * t;
        float shift = outerAmt * bevel(depth / outerH) - innerAmt * bevel(depth / innerH);
        tr = sampleTrack(p * (1.0 - 0.04 * t) + n * shift);
        if (depth < innerH) {
            float d2 = max(depth - 0.45, 0.0);
            float s2 = outerAmt * bevel(d2 / outerH) - innerAmt * bevel(d2 / innerH);
            tr = 0.65 * tr + 0.35 * sampleTrack(p * (1.0 - 0.04 * t) + n * s2);
        }
    }

    float3 clearTint = mix(float3(0.99, 0.995, 1.0), float3(0.22, 0.24, 0.28), darkness);
    // Keep the C-shaped horseshoe gap crystal clear (so light/dark panel background shines cleanly through)
    float baseBodyA = (uIsSwitch > 0.5 ? mix(0.14, 0.20, darkness) : mix(0.11, 0.34, darkness)) * t;

    float trBlend = tr.a;
    float3 c = mix(clearTint, tr.rgb, trBlend);
    float liftAmt = (uIsSwitch > 0.5 ? mix(0.05, 0.04, darkness) : mix(0.08, 0.06, darkness)) * t;
    c = clamp(c + float3(liftAmt * (1.0 - 0.6 * trBlend)), float3(0.0), float3(1.0));
    float lensA = clamp(trBlend + baseBodyA * (1.0 - trBlend), 0.0, 1.0);

    c *= (1.0 - 0.11 * ring * t);

    float rimW = max(0.85 * ppp, 0.9);
    float rimLine = exp(-((depth / rimW) * (depth / rimW)));
    float innerGlow = 0.16 * exp(-depth / max(2.8 * ppp, 1.0));
    float level = n.y * n.y;
    float added = 0.36 * level * (rimLine + innerGlow) * mix(0.32, 0.58, darkness) * t;
    c = min(c + float3(added), float3(1.0));
    lensA = clamp(lensA + added * 0.88 * (1.0 - lensA), 0.0, 1.0);

    float inSide = exp(-((depth / max(0.85 * uDensity, 0.9)) * (depth / max(0.85 * uDensity, 0.9)))) * n.x * n.x;
    float sideDark = inSide * mix(0.18, 0.12, darkness) * t;
    c *= (1.0 - sideDark);
    lensA = clamp(lensA + sideDark * 0.45 * (1.0 - lensA), 0.0, 1.0);

    float idleMix = pow(max(1.0 - t * 1.35, 0.0), 1.2);
    float3 finalRgb = mix(c, uIdle.rgb, idleMix);
    float finalA = mix(lensA, uIdle.a, idleMix);

    float a = cov * finalA;
    float4 outCol = float4(clamp(finalRgb, float3(0.0), float3(1.0)) * a, a) + under * (1.0 - a);
    return half4(outCol);
}
"""

private object RustGlassLensPool {
    private const val POOL_SIZE = 4
    private var idx = 0
    private val shaders: Array<RuntimeShader?> by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Array(POOL_SIZE) { runCatching { RuntimeShader(RUST_GLASS_LENS_AGSL) }.getOrNull() }
        } else {
            emptyArray()
        }
    }
    private val paints: Array<AndroidPaint> by lazy {
        Array(POOL_SIZE) { AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG) }
    }

    fun acquire(): Pair<RuntimeShader, AndroidPaint>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || shaders.isEmpty()) return null
        val i = idx
        idx = (idx + 1) and (POOL_SIZE - 1)
        val s = shaders[i] ?: return null
        val p = paints[i]
        p.shader = s
        return s to p
    }
}

private fun Color.toSrgbSafe(): Color =
    if (colorSpace == ColorSpaces.Srgb) this else convert(ColorSpaces.Srgb)

internal fun ios26LensSize(
    baseWidth: Float,
    baseHeight: Float,
    glass: Float,
    density: Float,
    isSwitch: Boolean,
    stretchX: Float = 0f,
): Size {
    val g = glass.coerceIn(0f, 1.15f)
    val targetW = if (isSwitch) baseWidth * 1.46f else maxOf(baseWidth * 1.56f, 44f * density)
    val targetH = if (isSwitch) baseHeight * 1.54f else maxOf(baseHeight * 1.54f, 26f * density)
    val w0 = baseWidth + (targetW - baseWidth) * g
    val h0 = baseHeight + (targetH - baseHeight) * g
    val s = (1f + stretchX).coerceIn(0.84f, 1.18f)
    return Size(width = w0 * s, height = h0 / s)
}

internal fun DrawScope.drawIos26GlassSliderKnob(
    center: Offset,
    baseWidth: Float,
    baseHeight: Float,
    glass: Float,
    accentColor: Color = Pc.Accent,
    trackColor: Color = if (Pc.light) Color(0xFFD6D6DC) else Color(0xFF4A4A52),
    idleKnobColor: Color = Color.White,
    trackHeight: Float = 3.dp.toPx(),
    fillLeft: Boolean = true,
    fillRight: Boolean = false,
    enabled: Boolean = true,
    isSwitch: Boolean = false,
    switchProgress: Float = if (fillLeft) 1f else 0f,
    stretchX: Float = 0f,
) {
    val accentSrgb = accentColor.toSrgbSafe()
    val trackSrgb = trackColor.toSrgbSafe()
    val idleSrgb = idleKnobColor.toSrgbSafe()

    val g = if (enabled) glass.coerceIn(0f, 1.15f) else 0f
    val gClamp = g.coerceIn(0f, 1f)

    if (gClamp <= 0.008f || Pc.disableLiquidGlass) {
        val scale = if (Pc.disableLiquidGlass && gClamp > 0.008f) 1f + 0.14f * g else 1f
        val w = baseWidth * scale
        val h = baseHeight * scale
        val tl = Offset(center.x - w * 0.5f, center.y - h * 0.5f)
        val cr = CornerRadius(h * 0.5f)
        drawRoundRect(color = idleSrgb, topLeft = tl, size = Size(w, h), cornerRadius = cr)
        if (Pc.light && enabled) {
            drawRoundRect(
                color = Color(0x1C000000),
                topLeft = tl,
                size = Size(w, h),
                cornerRadius = cr,
                style = Stroke(width = 0.7.dp.toPx()),
            )
        }
        return
    }

    val lensSize = ios26LensSize(baseWidth, baseHeight, g, density, isSwitch, stretchX)
    val pair = RustGlassLensPool.acquire()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && pair != null) {
        val (shader, paint) = pair
        val pad = 16.dp.toPx()
        val boxW = lensSize.width + pad * 2f
        val boxH = lensSize.height + pad * 2f
        shader.setFloatUniform("uSize", boxW, boxH)
        shader.setFloatUniform("uKnobSize", lensSize.width, lensSize.height)
        shader.setFloatUniform("uTrackH", trackHeight)
        shader.setFloatUniform("uGlass", gClamp)
        shader.setFloatUniform("uIsLight", if (Pc.light) 1f else 0f)
        shader.setFloatUniform("uIsSwitch", if (isSwitch) 1f else 0f)
        shader.setFloatUniform("uFillLeft", if (fillLeft) 1f else 0f)
        shader.setFloatUniform("uFillRight", if (fillRight) 1f else 0f)
        shader.setFloatUniform("uSwitchPos", switchProgress.coerceIn(0f, 1f))
        shader.setFloatUniform("uDensity", density)
        shader.setFloatUniform("uAccent", accentSrgb.red, accentSrgb.green, accentSrgb.blue, accentSrgb.alpha)
        shader.setFloatUniform("uTrack", trackSrgb.red, trackSrgb.green, trackSrgb.blue, trackSrgb.alpha)
        shader.setFloatUniform("uIdle", idleSrgb.red, idleSrgb.green, idleSrgb.blue, idleSrgb.alpha)

        val left = center.x - boxW * 0.5f
        val top = center.y - boxH * 0.5f
        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            nc.save()
            nc.translate(left, top)
            nc.drawRect(0f, 0f, boxW, boxH, paint)
            nc.restore()
        }
        return
    }

    val w = lensSize.width
    val h = lensSize.height
    val tl = Offset(center.x - w * 0.5f, center.y - h * 0.5f)
    val cr = CornerRadius(h * 0.5f)
    val idleMix = (1f - gClamp * 1.35f).coerceAtLeast(0f).pow(1.2f)
    drawRoundRect(
        color = idleSrgb.copy(alpha = (0.18f + 0.82f * idleMix).coerceIn(0f, 1f)),
        topLeft = tl,
        size = Size(w, h),
        cornerRadius = cr,
    )
    drawRoundRect(
        color = Color.White.copy(alpha = 0.28f * gClamp),
        topLeft = tl,
        size = Size(w, h),
        cornerRadius = cr,
        style = Stroke(width = 1.dp.toPx()),
    )
}
