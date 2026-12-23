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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/**
 * Passive press observer on [PointerEventPass.Initial]: tracks touch press/release without
 * consuming events so every slider's & switch's existing gesture handling stays untouched.
 */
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

/** Smooth springy swell (0f = crisp solid white iOS pill, 1f = iOS 26 Liquid Glass lens). */
@Composable
internal fun rememberIos26Glass(pressed: Boolean): Float {
    val value by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = if (pressed) {
            spring(dampingRatio = 0.64f, stiffness = 520f)
        } else {
            spring(dampingRatio = 0.76f, stiffness = 380f)
        },
        label = "ios26Glass",
    )
    return value.coerceIn(0f, 1.15f)
}

private const val IOS26_GLASS_KNOB_AGSL = """
uniform float2 uSize;
uniform float2 uKnobSize;
uniform float uTrackH;
uniform float uGlass;
uniform float uIsLight;
uniform float uIsSwitch;
uniform float uFillLeft;
uniform float uFillRight;
uniform float uDensity;
uniform float4 uAccent;
uniform float4 uTrack;
uniform float4 uIdle;

float sdPill(float2 p, float2 hs) {
    float r = min(hs.x, hs.y);
    float2 q = abs(p) - (hs - float2(r, r));
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}

float2 pillNormal(float2 p, float2 hs) {
    float e = 0.5;
    float dx = sdPill(p + float2(e, 0.0), hs) - sdPill(p - float2(e, 0.0), hs);
    float dy = sdPill(p + float2(0.0, e), hs) - sdPill(p - float2(0.0, e), hs);
    float2 g = float2(dx, dy);
    float l = length(g);
    return l > 0.0001 ? g / l : float2(0.0, -1.0);
}

// Analytical scene directly beneath the liquid glass lens (straight RGBA)
float4 sampleUnder(float2 q, float2 hs) {
    float aa = max(0.75, 0.45 * uDensity);
    if (uIsSwitch > 0.5) {
        // Switch track tongue entering from the active side with a rounded cap inside the glass
        float qx = (uFillLeft > 0.5) ? q.x : -q.x;
        float th = hs.y * 0.46;
        float capX = hs.x * 0.16;
        float dTongue = length(float2(max(qx - capX, 0.0), q.y)) - th;
        float m = smoothstep(aa, -aa, dTongue);
        return float4(uAccent.rgb, m * uAccent.a);
    } else {
        float th = max(uTrackH * 0.56, 1.85 * uDensity);
        float barMask = smoothstep(th + aa, th - aa, abs(q.y));
        if (uFillLeft > 0.5 && uFillRight < 0.5) {
            // Left active rounded-tip bar + right inactive track
            float dAct = length(float2(max(q.x, 0.0), q.y)) - th;
            float act = smoothstep(aa, -aa, dAct);
            float inact = clamp(barMask - act, 0.0, 1.0);
            float a = clamp(act + inact, 0.0, 1.0);
            float3 c = (uAccent.rgb * act + uTrack.rgb * inact) / max(a, 0.0001);
            return float4(c, a);
        } else if (uFillRight > 0.5 && uFillLeft < 0.5) {
            // Right active (two-way slider dragged left) + left inactive
            float dAct = length(float2(max(-q.x, 0.0), q.y)) - th;
            float act = smoothstep(aa, -aa, dAct);
            float inact = clamp(barMask - act, 0.0, 1.0);
            float a = clamp(act + inact, 0.0, 1.0);
            float3 c = (uAccent.rgb * act + uTrack.rgb * inact) / max(a, 0.0001);
            return float4(c, a);
        } else {
            return float4(uTrack.rgb, barMask);
        }
    }
}

half4 main(float2 fragCoord) {
    float2 p = fragCoord - uSize * 0.5;
    float2 hs = max(uKnobSize * 0.5, float2(2.0));
    float r = min(hs.x, hs.y);
    float d = sdPill(p, hs);
    float aa = max(0.75, 0.45 * uDensity);
    float inside = smoothstep(aa, -aa, d);

    // 1. Clean soft elevation shadow + faint caustic outer glow outside the glass pill
    float dSh = sdPill(p - float2(0.0, 1.8 * uDensity), hs);
    float sh = exp(-max(dSh, 0.0) / (4.2 * uDensity)) * (uIsLight > 0.5 ? 0.14 : 0.34) * uGlass;
    float activeSide = (uFillLeft > 0.5 && uFillRight < 0.5)
        ? smoothstep(hs.x * 0.5, -hs.x * 0.7, p.x)
        : ((uFillRight > 0.5 && uFillLeft < 0.5) ? smoothstep(-hs.x * 0.5, hs.x * 0.7, p.x) : 0.65);
    float glow = exp(-max(d, 0.0) / (7.8 * uDensity)) * (uIsLight > 0.5 ? 0.15 : 0.22) * uGlass * (0.45 + 0.55 * activeSide);
    float outAlpha = clamp(sh + glow, 0.0, 1.0) * (1.0 - inside);
    float3 outRgb = (uAccent.rgb * glow) / max(sh + glow, 0.0001);

    if (inside <= 0.001) {
        return half4(outRgb * outAlpha, outAlpha);
    }

    // 2. True Snell's Law Convex-Bezel Refraction with Chromatic RGB Dispersion
    float edgeDist = max(-d, 0.0);
    float bezel = max(r * (uIsSwitch > 0.5 ? 0.68 : 0.62), 2.0);
    float rimT = clamp(edgeDist / bezel, 0.0, 1.0);
    float oneMinus = 1.0 - rimT;
    float z = sqrt(max(1.0 - oneMinus * oneMinus, 0.025));
    float slope = oneMinus / max(z, 0.155);
    float2 n2 = pillNormal(p, hs);

    // Subtle center lens magnification + strong curved rim refraction pulling toward the centerline
    float disp = r * (uIsSwitch > 0.5 ? 0.19 : 0.175) * slope * uGlass;
    float2 pCenter = p * (1.0 - 0.10 * uGlass * rimT);

    // Chromatic RGB dispersion (Blue bends more than Green & Red -> natural cyan-blue bezel fringe)
    float2 qR = pCenter - n2 * (disp * 0.85);
    float2 qG = pCenter - n2 * (disp * 1.00);
    float2 qB = pCenter - n2 * (disp * 1.18);

    float4 sR = sampleUnder(qR, hs);
    float4 sG = sampleUnder(qG, hs);
    float4 sB = sampleUnder(qB, hs);

    float rA = sR.a;
    float gA = sG.a;
    float bA = sB.a;
    float refAlpha = max(rA, max(gA, bA));

    // Spectral dispersion tint where B/G refract ahead of R along the meniscus
    float3 refPremul = float3(sR.r * rA, sG.g * gA, sB.b * bA);
    float dispEdge = clamp((bA - rA) * 1.45, 0.0, 1.0);
    float3 cyanBoost = float3(0.18, 0.94, 1.0) * dispEdge * 0.55;
    refPremul = clamp(refPremul + cyanBoost * refAlpha, float3(0.0), float3(1.0));

    // 3. Crystal-clear glass interior + Fresnel specular rim (NO foggy haze in the center!)
    float fresnel = pow(oneMinus, 3.0);
    float thinRim = smoothstep(2.2 * uDensity, 0.0, edgeDist);
    float topSpec = smoothstep(0.18, -0.95, p.y / max(r, 1.0));
    float botSpec = smoothstep(-0.18, 0.95, p.y / max(r, 1.0));

    // Clear dome glass specular sheen
    float clearAlpha = uIsLight > 0.5
        ? (0.14 + 0.34 * fresnel + 0.24 * topSpec * fresnel) * uGlass
        : (0.04 + 0.20 * fresnel + 0.26 * topSpec * fresnel + 0.12 * botSpec * fresnel) * uGlass;
    float3 clearRgb = uIsLight > 0.5
        ? float3(1.0, 1.0, 1.0)
        : mix(float3(0.75, 0.86, 1.0), float3(1.0, 1.0, 1.0), 0.55 + 0.45 * topSpec);

    // Subtle crisp glass outline catching light around the entire bezel
    float rimLine = thinRim * (0.48 + 0.42 * topSpec + 0.22 * botSpec) * uGlass;
    float3 rimColor = mix(float3(1.0, 1.0, 1.0), mix(uAccent.rgb, float3(0.32, 0.95, 1.0), 0.55), refAlpha * 0.72);

    // Composite refracted scene (premul) + clear glass reflection + specular rim
    float3 glassPremul = refPremul + clearRgb * clearAlpha * (1.0 - refAlpha * 0.88);
    float glassAlpha = clamp(refAlpha + clearAlpha * (1.0 - refAlpha * 0.88), 0.0, 1.0);

    // Add crisp specular catchlight on top
    glassPremul = clamp(glassPremul + rimColor * rimLine * 0.75, float3(0.0), float3(1.0));
    glassAlpha = clamp(glassAlpha + rimLine * 0.62 * (1.0 - glassAlpha), 0.0, 1.0);

    // 4. Seamless transition from solid white idle iOS pill -> clear refracting liquid glass
    float idleMix = smoothstep(0.45, 0.0, uGlass);
    float3 idlePremul = uIdle.rgb * uIdle.a;
    float3 finalPremul = mix(glassPremul, idlePremul, idleMix);
    float finalAlpha = mix(glassAlpha, uIdle.a, idleMix);

    float3 outPremul = outRgb * outAlpha;
    float3 combPremul = finalPremul * inside + outPremul;
    float combAlpha = clamp(finalAlpha * inside + outAlpha, 0.0, 1.0);
    return half4(combPremul, combAlpha);
}
"""

private object Ios26GlassShaderPool {
    private const val POOL_SIZE = 8
    private var idx = 0
    private val shaders: Array<RuntimeShader?> by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Array(POOL_SIZE) { RuntimeShader(IOS26_GLASS_KNOB_AGSL) }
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

/**
 * Computes the swollen iOS 26 glass capsule size for a given base knob and glass progress.
 */
internal fun ios26LensSize(
    baseWidth: Float,
    baseHeight: Float,
    glass: Float,
    density: Float,
    isSwitch: Boolean,
): Size {
    val g = glass.coerceIn(0f, 1.15f)
    val targetW = if (isSwitch) baseWidth * 1.38f else maxOf(baseWidth * 1.65f, 38f * density)
    val targetH = if (isSwitch) baseHeight * 1.48f else maxOf(baseHeight * 1.82f, 24f * density)
    return Size(
        width = baseWidth + (targetW - baseWidth) * g,
        height = baseHeight + (targetH - baseHeight) * g,
    )
}

/**
 * Draws an iOS 26 Liquid Glass knob for sliders and switches using real per-pixel AGSL Snell
 * refraction and RGB chromatic dispersion (API 33+), falling back cleanly on older versions.
 */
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
) {
    val g = if (enabled) glass.coerceIn(0f, 1.15f) else 0f
    val gClamp = g.coerceIn(0f, 1f)

    // Idle or Liquid Glass disabled: crisp solid white iOS pill
    if (gClamp <= 0.008f || Pc.disableLiquidGlass) {
        val scale = if (Pc.disableLiquidGlass && gClamp > 0.008f) 1f + 0.14f * g else 1f
        val w = baseWidth * scale
        val h = baseHeight * scale
        val tl = Offset(center.x - w * 0.5f, center.y - h * 0.5f)
        val cr = CornerRadius(h * 0.5f)
        drawRoundRect(
            color = Color(0x2E000000),
            topLeft = Offset(tl.x, tl.y + 1.dp.toPx()),
            size = Size(w, h),
            cornerRadius = cr,
        )
        drawRoundRect(color = idleKnobColor, topLeft = tl, size = Size(w, h), cornerRadius = cr)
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

    val lensSize = ios26LensSize(baseWidth, baseHeight, g, density, isSwitch)
    val pair = Ios26GlassShaderPool.acquire()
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
        shader.setFloatUniform("uDensity", density)
        shader.setFloatUniform("uAccent", accentColor.red, accentColor.green, accentColor.blue, accentColor.alpha)
        shader.setFloatUniform("uTrack", trackColor.red, trackColor.green, trackColor.blue, trackColor.alpha)
        shader.setFloatUniform("uIdle", idleKnobColor.red, idleKnobColor.green, idleKnobColor.blue, idleKnobColor.alpha)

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

    // Fallback for Android < 13
    val w = lensSize.width
    val h = lensSize.height
    val tl = Offset(center.x - w * 0.5f, center.y - h * 0.5f)
    val cr = CornerRadius(h * 0.5f)
    drawRoundRect(
        color = idleKnobColor.copy(alpha = (1f - 0.72f * gClamp).coerceIn(0.18f, 1f)),
        topLeft = tl,
        size = Size(w, h),
        cornerRadius = cr,
    )
    drawRoundRect(
        color = accentColor.copy(alpha = 0.85f * gClamp),
        topLeft = tl,
        size = Size(w, h),
        cornerRadius = cr,
        style = Stroke(width = 1.5.dp.toPx()),
    )
}
