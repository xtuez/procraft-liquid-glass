package io.github.artcraftandroid.procraft.ui

import android.graphics.BlurMaskFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private fun lerpf(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * After Effects Optics Compensation (Reverse Lens Distortion = ON, centered at exact center).
 * Normalized on BOTH visible mask axes so short & tall menus curve cleanly along the glass edge.
 */
private const val OPTICS_COMPENSATION_AGSL = """
uniform shader content;
uniform float2 uSize;
uniform float2 uMaskHalf;
uniform float uWarp;

float4 sampleSafe(float2 pos) {
    float2 c = clamp(pos, float2(0.5), max(uSize - float2(0.5), float2(0.5)));
    return float4(content.eval(c));
}

half4 main(float2 fragCoord) {
    float2 halfSize = max(uSize * 0.5, float2(1.0));
    float2 p = fragCoord - halfSize;

    float2 norm = p / max(uMaskHalf, float2(1.0));
    float rNorm = length(norm);
    float u = rNorm * (uWarp * 1.75);
    float factor = (u > 0.0005) ? (atan(u) / u) : 1.0;

    float2 samplePos = halfSize + p * factor;

    float r = length(p);
    float2 dir = r > 0.001 ? (p / r) : float2(0.0);
    float edgeAmt = clamp(u * 0.70, 0.0, 1.6);
    float chromaPx = uWarp * 1.55 * edgeAmt;
    float blurPx = uWarp * 1.45 * edgeAmt;

    float4 cG = sampleSafe(samplePos);
    float4 cR = sampleSafe(samplePos + dir * chromaPx);
    float4 cB = sampleSafe(samplePos - dir * chromaPx);
    float outA = clamp(max(cG.a, (cR.a + cB.a) * 0.5), 0.0, 1.0);
    float4 col = float4(cR.r, cG.g, cB.b, outA);

    if (blurPx > 0.25) {
        float4 b1 = sampleSafe(samplePos + float2( blurPx, 0.0));
        float4 b2 = sampleSafe(samplePos + float2(-blurPx, 0.0));
        float4 b3 = sampleSafe(samplePos + float2(0.0,  blurPx));
        float4 b4 = sampleSafe(samplePos + float2(0.0, -blurPx));
        col = col * 0.58 + (b1 + b2 + b3 + b4) * 0.105;
    }

    return half4(half3(col.rgb), half(col.a));
}
"""

@Volatile
private var opticsShaderWarmed = false

private fun warmOpticsShaderOnce() {
    if (opticsShaderWarmed || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    opticsShaderWarmed = true
    runCatching { RuntimeShader(OPTICS_COMPENSATION_AGSL) }
}

/**
 * Reusable iOS 26.2 / WWDC25-style Single-Container Liquid Glass Morphing system.
 */
enum class LiquidMorphPreset(val spec: LiquidMorphSpec) {
    /** Top-bar floating panels (Layers, Brush Library, Color, Actions, Adjustments). */
    PANEL(
        LiquidMorphSpec(
            orbDiameter = 74.dp,
            openDamping = 0.78f,
            openStiffness = 105f,
            closeDamping = 0.88f,
            closeStiffness = 160f,
            posOpenDamping = 0.62f,
            posOpenStiffness = 235f,
            posCloseDamping = 0.84f,
            posCloseStiffness = 260f,
            positionDip = 68.dp,
            overshootScale = 0.36f,
            opticsStrength = 1.0f,
            contentStartZoom = 0.58f,
            targetCorner = 24.dp,
        ),
    ),

    /** Floating context menus & dropdowns expanding out of a button or anchor. */
    CONTEXT_MENU(
        LiquidMorphSpec(
            orbDiameter = 56.dp,
            openDamping = 0.76f,
            openStiffness = 140f,
            closeDamping = 0.88f,
            closeStiffness = 210f,
            posOpenDamping = 0.60f,
            posOpenStiffness = 290f,
            posCloseDamping = 0.84f,
            posCloseStiffness = 320f,
            positionDip = 46.dp,
            overshootScale = 0.36f,
            opticsStrength = 0.94f,
            contentStartZoom = 0.62f,
            targetCorner = 22.dp,
        ),
    ),

    /** Compact sheets or secondary popovers. */
    SHEET(
        LiquidMorphSpec(
            orbDiameter = 66.dp,
            openDamping = 0.80f,
            openStiffness = 125f,
            closeDamping = 0.90f,
            closeStiffness = 185f,
            posOpenDamping = 0.64f,
            posOpenStiffness = 260f,
            posCloseDamping = 0.86f,
            posCloseStiffness = 280f,
            positionDip = 48.dp,
            overshootScale = 0.32f,
            opticsStrength = 0.88f,
            contentStartZoom = 0.64f,
            targetCorner = 22.dp,
        ),
    ),
}

@Stable
data class LiquidMorphSpec(
    val orbDiameter: Dp = 72.dp,
    val openDamping: Float = 0.78f,
    val openStiffness: Float = 105f,
    val closeDamping: Float = 0.88f,
    val closeStiffness: Float = 160f,
    val posOpenDamping: Float = 0.62f,
    val posOpenStiffness: Float = 235f,
    val posCloseDamping: Float = 0.84f,
    val posCloseStiffness: Float = 260f,
    val positionDip: Dp = 68.dp,
    val overshootScale: Float = 0.36f,
    val opticsStrength: Float = 1.0f,
    val contentStartZoom: Float = 0.58f,
    val targetCorner: Dp = 24.dp,
)

@Stable
data class LiquidAnchorInfo(
    val screenRect: Rect,
    val cornerPx: Float,
    val tapXFraction: Float = 0.5f,
    val tapYFraction: Float = 0.5f,
)

/**
 * Shared registry coordinating hand-offs between source pills ([LiquidMorphAnchor])
 * and morphing menus/panels ([LiquidGlassMorphContainer] / [LiquidGlassContextMenu] / [PanelPresence] / [MenuPresence]).
 */
@Stable
class LiquidMorphHost {
    init {
        warmOpticsShaderOnce()
    }

    private val anchors = mutableStateMapOf<String, LiquidAnchorInfo>()
    private val activeProgress = mutableStateMapOf<String, Float>()
    private val takenOver = mutableStateMapOf<String, Boolean>()
    private val expandingMap = mutableStateMapOf<String, Boolean>()

    fun updateAnchor(id: String, screenRect: Rect, cornerPx: Float) {
        val prev = anchors[id]
        val tapX = prev?.tapXFraction ?: 0.5f
        val tapY = prev?.tapYFraction ?: 0.5f
        if (prev != null && prev.screenRect == screenRect && abs(prev.cornerPx - cornerPx) < 0.25f) return
        anchors[id] = LiquidAnchorInfo(screenRect, cornerPx, tapX, tapY)
    }

    fun recordTap(id: String, tapXFraction: Float, tapYFraction: Float = 0.5f) {
        val prev = anchors[id] ?: return
        anchors[id] = prev.copy(
            tapXFraction = tapXFraction.coerceIn(0.06f, 0.94f),
            tapYFraction = tapYFraction.coerceIn(0.06f, 0.94f),
        )
    }

    fun removeAnchor(id: String) {
        anchors.remove(id)
    }

    fun anchorOf(id: String?): LiquidAnchorInfo? = id?.let { anchors[it] }

    fun setMorphActive(id: String, progress: Float, active: Boolean, expanding: Boolean = false) {
        if (active) {
            if (takenOver[id] != true) takenOver[id] = true
            if (expandingMap[id] != expanding) expandingMap[id] = expanding
            val prev = activeProgress[id]
            if (prev == null || abs(prev - progress) > 0.0005f) {
                activeProgress[id] = progress
            }
        } else {
            if (takenOver.containsKey(id)) takenOver.remove(id)
            if (activeProgress.containsKey(id)) activeProgress.remove(id)
            if (expandingMap.containsKey(id)) expandingMap.remove(id)
        }
    }

    fun isTakenOver(id: String): Boolean = takenOver[id] == true

    fun isExpanding(id: String): Boolean = expandingMap[id] == true

    fun progressOf(id: String): Float = activeProgress[id] ?: 0f
}

val LocalLiquidMorphHost = staticCompositionLocalOf<LiquidMorphHost?> { null }

@Composable
fun ProvideLiquidMorphHost(
    host: LiquidMorphHost = remember { LiquidMorphHost() },
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalLiquidMorphHost provides host, content = content)
}

/** Computed geometry of the morphing Liquid Glass container for the current frame (screen pixels). */
@Stable
data class MorphFrameRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val cornerPx: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(1f)
    val height: Float get() = (bottom - top).coerceAtLeast(1f)
}

/**
 * Per-frame snapshot of a Single-Container Liquid Glass morph.
 */
@Stable
data class LiquidMorphState(
    val visible: Boolean,
    val expanding: Boolean,
    val isAnimating: Boolean,
    /** Size/morph spring progress: `0f` = source pill/orb, `~0.32f` = plump glass orb, `1f` = full menu. */
    val progress: Float,
    /** Faster leading position spring so the orb dips early and rises back up while the panel blooms. */
    val posProgress: Float = progress,
    val spec: LiquidMorphSpec,
    val anchorId: String? = null,
    val anchor: LiquidAnchorInfo? = null,
    val origin: TransformOrigin = TransformOrigin(0.5f, 0.5f),
    val alphaOverride: Float = 1f,
    /** Keep morphed rect inside target bounds when hosted in a tight Android PopupWindow. */
    val clampToTarget: Boolean = false,
) {
    val hasAnchor: Boolean get() = anchor != null

    val isSettled: Boolean
        get() = expanding && !isAnimating && alphaOverride >= 0.999f

    val glassAlpha: Float
        get() {
            val base = if (anchor != null) {
                // Instant full glass from Frame 0 on open; smooth handoff back to anchor bar on close
                if (expanding) 1f else smoothstep(0.005f, 0.06f, progress)
            } else if (expanding) {
                // Unanchored popovers (numpad, menus) start visibly frosted immediately on Frame 0
                lerpf(0.65f, 1f, smoothstep(0f, 0.10f, progress))
            } else {
                smoothstep(0f, 0.24f, progress)
            }
            return (base * alphaOverride).coerceIn(0f, 1f)
        }

    val contentAlpha: Float
        get() {
            val t = progress.coerceIn(0f, 1f)
            val base = if (anchor != null) {
                if (expanding) smoothstep(0.32f, 0.72f, t) else smoothstep(0.36f, 0.78f, t)
            } else {
                if (expanding) smoothstep(0.16f, 0.64f, t) else smoothstep(0.24f, 0.72f, t)
            }
            return (base * alphaOverride).coerceIn(0f, 1f)
        }

    /** Strictly uniform zoom-in for inner content (never squashed/gepeng!). */
    val contentZoom: Float
        get() {
            val t = progress.coerceIn(0f, 1f)
            val over = (progress - 1f).coerceAtLeast(0f)
            val zoomProgress = smoothstep(if (anchor != null) 0.28f else 0.12f, 0.96f, t)
            val base = lerpf(spec.contentStartZoom, 1f, zoomProgress)
            return (base * (1f + over * (spec.overshootScale * 0.35f))).coerceIn(0.45f, 1.04f)
        }

    val detailAlpha: Float
        get() = smoothstep(0.34f, 0.88f, progress.coerceIn(0f, 1f)) * alphaOverride

    val stretchRimGlow: Float
        get() {
            val t = progress.coerceIn(0f, 1f)
            if (t <= 0.01f || t >= 0.92f) return 0f
            return sin(((t - 0.01f) / 0.91f) * PI).toFloat().coerceIn(0f, 1f)
        }

    val opticsWarp: Float
        get() {
            val t = progress.coerceIn(0f, 1f)
            if (t >= 0.97f) return 0f
            val start = if (anchor != null) 0.42f else 0.22f
            val env = (1f - smoothstep(start, 0.97f, t)).pow(1.05f)
            return (env * spec.opticsStrength).coerceIn(0f, 1.25f)
        }

    fun withContext(
        anchorId: String?,
        anchor: LiquidAnchorInfo?,
        origin: TransformOrigin,
        alphaOverride: Float = this.alphaOverride,
        clampToTarget: Boolean = this.clampToTarget,
    ): LiquidMorphState = copy(
        anchorId = anchorId,
        anchor = anchor,
        origin = origin,
        alphaOverride = alphaOverride,
        clampToTarget = clampToTarget,
    )

    fun computeScreenRect(target: Rect, targetCornerPx: Float, density: Float): MorphFrameRect {
        val t = progress.coerceIn(0f, 1f)
        val over = (progress - 1f).coerceAtLeast(0f)

        val src = anchor?.screenRect ?: run {
            val d = (spec.orbDiameter.value * density).coerceAtMost(minOf(target.width, target.height))
            val ax = target.left + target.width * origin.pivotFractionX
            val ay = target.top + target.height * origin.pivotFractionY
            val sl = (ax - d * 0.5f).coerceIn(target.left, (target.right - d).coerceAtLeast(target.left))
            val st = (ay - d * 0.5f).coerceIn(target.top, (target.bottom - d).coerceAtLeast(target.top))
            Rect(sl, st, sl + d, st + d)
        }

        val sW = src.width.coerceAtLeast(1f)
        val sH = src.height.coerceAtLeast(1f)
        val tW = target.width.coerceAtLeast(1f)
        val tH = target.height.coerceAtLeast(1f)

        val sCX = src.left + sW * 0.5f
        val sCY = src.top + sH * 0.5f
        val tCX = target.left + tW * 0.5f
        val tCY = target.top + tH * 0.5f

        val tapFrac = (anchor?.tapXFraction ?: origin.pivotFractionX).coerceIn(0f, 1f)
        val edgeInset = minOf(sH * 0.5f, sW * 0.45f)
        val tapMin = src.left + edgeInset
        val tapMax = maxOf(tapMin, src.right - edgeInset)
        val tapX = (src.left + sW * tapFrac).coerceIn(tapMin, tapMax)

        val orbSize = (spec.orbDiameter.value * density)
            .coerceAtMost(minOf(tW * 0.85f, tH * 0.85f))
            .coerceAtLeast(minOf(sH * 1.25f, minOf(tW, tH)))
        val orbW = orbSize
        val orbH = (orbSize * 1.06f).coerceAtMost(tH)
        val isTallRail = anchor != null && sH > sW * 1.15f
        val tapY = if (isTallRail) {
            val yInset = minOf(sW * 0.5f, sH * 0.45f)
            val yMin = src.top + yInset
            val yMax = maxOf(yMin, src.bottom - yInset)
            (src.top + sH * (anchor?.tapYFraction ?: origin.pivotFractionY).coerceIn(0f, 1f)).coerceIn(yMin, yMax)
        } else {
            sCY
        }
        val orbCX = lerpf(if (isTallRail) sCX else tapX, tCX, 0.22f)
        val orbCY = lerpf(tapY, tCY, 0.16f)

        val hasWideSource = anchor != null && sW > orbW * 1.15f
        val toOrb = if (hasWideSource) smoothstep(0.00f, 0.34f, t) else smoothstep(0.00f, 0.18f, t)
        val primaryBloom = if (hasWideSource) smoothstep(0.26f, 0.94f, t) else smoothstep(0.08f, 0.90f, t)
        val crossBloom = if (hasWideSource) smoothstep(0.38f, 1.00f, t) else smoothstep(0.20f, 1.00f, t)

        val verticalDominant = tH >= tW * 0.85f
        val bloomW = if (verticalDominant) crossBloom else primaryBloom
        val bloomH = if (verticalDominant) primaryBloom else crossBloom

        val wStage1 = lerpf(sW, orbW, toOrb)
        val hStage1 = lerpf(sH, orbH, toOrb)
        var curW = lerpf(wStage1, tW, bloomW)
        var curH = lerpf(hStage1, tH, bloomH)

        // Volume-conserving fluid teardrop elongation mid-flight
        val stretchEnv = sin(smoothstep(if (hasWideSource) 0.22f else 0.06f, 0.88f, t) * PI).toFloat().coerceIn(0f, 1f)
        if (verticalDominant) {
            curH *= (1f + 0.085f * stretchEnv)
            curW *= (1f - 0.055f * stretchEnv)
        } else {
            curW *= (1f + 0.085f * stretchEnv)
            curH *= (1f - 0.055f * stretchEnv)
        }

        // Gentle elastic scale settle
        val ox = 1f + over * spec.overshootScale
        val oy = 1f + over * (spec.overshootScale * 1.15f)
        curW *= ox
        curH *= oy

        // Early fluid position trajectory driven by leading spring (posProgress - progress)
        val lead = posProgress - progress
        val dy = tCY - sCY
        val dx = tCX - sCX
        val vFactor = (abs(dy) / (30f * density)).coerceIn(0f, 1f)
        val hFactor = (abs(dx) / (30f * density)).coerceIn(0f, 1f)
        val dirY = if (dy >= 0f) 1f else -1f
        val dirX = if (dx >= 0f) 1f else -1f

        val edgeBlend = smoothstep(0.0f, 0.88f, t)
        val anchoredCY = when {
            abs(dy) < 2f * density -> lerpf(sCY, tCY, edgeBlend)
            dy > 0f -> lerpf(src.top, target.top, edgeBlend) + curH * 0.5f
            else -> lerpf(src.bottom, target.bottom, edgeBlend) - curH * 0.5f
        }
        val dipY = dirY * (spec.positionDip.value * density) * vFactor * lead
        val curCY = anchoredCY + dipY

        val cxStage1 = lerpf(sCX, orbCX, toOrb)
        val dipX = dirX * (22f * density) * hFactor * lead
        val curCX = lerpf(cxStage1, tCX, smoothstep(if (hasWideSource) 0.24f else 0.12f, 0.94f, t)) + dipX

        var left = curCX - curW * 0.5f
        var right = curCX + curW * 0.5f
        var top = curCY - curH * 0.5f
        var bottom = curCY + curH * 0.5f

        if (clampToTarget) {
            val cw = curW.coerceAtMost(tW)
            val ch = curH.coerceAtMost(tH)
            left = (curCX - cw * 0.5f).coerceIn(target.left, (target.right - cw).coerceAtLeast(target.left))
            top = (curCY - ch * 0.5f).coerceIn(target.top, (target.bottom - ch).coerceAtLeast(target.top))
            right = left + cw
            bottom = top + ch
            curW = cw
            curH = ch
        }

        val fullPillR = minOf(curW, curH) * 0.5f
        val cornerRelax = smoothstep(if (hasWideSource) 0.46f else 0.30f, 0.96f, t)
        val cornerPx = lerpf(fullPillR, targetCornerPx, cornerRelax).coerceIn(0f, fullPillR)

        return MorphFrameRect(left, top, right, bottom, cornerPx)
    }

    fun projectBackdrop(
        targetScreenRect: Rect,
        targetCornerPx: Float,
        density: Float,
        backdrops: Backdrops,
        alpha: Float,
    ): FloatArray {
        val r = computeScreenRect(targetScreenRect, targetCornerPx, density)
        val tl = backdrops.onCanvas(Offset(r.left, r.top))
        return floatArrayOf(
            tl.x,
            tl.y,
            tl.x + r.width,
            tl.y + r.height,
            r.cornerPx,
            (alpha * glassAlpha).coerceIn(0f, 1f),
        )
    }
}

val LocalLiquidMorph = compositionLocalOf<LiquidMorphState?> { null }

/**
 * Cold-start-safe, dt-clamped dual-spring Liquid Glass morph controller:
 * - Always animates from `0f -> 1f` even when first mounted with `expanded = true` (fixes WindowMenu/LayerOptions cuts).
 * - Waits 1 clean layout frame before starting on fresh open so heavy cold-start composition doesn't eat the animation.
 * - Clamps per-frame `dt <= 25ms` so cold-start shader compile / GC stalls NEVER skip the animation into a cut or fade.
 */
@Composable
fun rememberLiquidMorph(
    expanded: Boolean,
    triggerKey: Any? = expanded,
    preset: LiquidMorphPreset = LiquidMorphPreset.CONTEXT_MENU,
    spec: LiquidMorphSpec = preset.spec,
    skipClose: Boolean = false,
): LiquidMorphState {
    var p by remember { mutableFloatStateOf(0f) }
    var posP by remember { mutableFloatStateOf(0f) }
    val vel = remember { floatArrayOf(0f, 0f) } // [vp, vPosP]
    var visible by remember { mutableStateOf(expanded) }
    var isAnimating by remember { mutableStateOf(expanded) }
    var initialized by remember { mutableStateOf(false) }
    var lastTrigger by remember { mutableStateOf(if (expanded) triggerKey else null) }

    LaunchedEffect(expanded, triggerKey, skipClose) {
        val pace = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        val firstMountOpen = !initialized && expanded
        initialized = true

        if (expanded) {
            val freshOpen = !visible || firstMountOpen
            val switched = !freshOpen && lastTrigger != triggerKey
            lastTrigger = triggerKey
            isAnimating = true
            visible = true

            if (pace <= 0.01f) {
                p = 1f
                posP = 1f
                vel[0] = 0f
                vel[1] = 0f
                isAnimating = false
                return@LaunchedEffect
            }

            if (freshOpen) {
                p = 0f
                posP = 0f
                vel[0] = 0f
                vel[1] = 0f
            } else if (switched) {
                p = 0.28f
                posP = 0.34f
                vel[0] = 0f
                vel[1] = 0f
            }

            val kp = spec.openStiffness
            val cp = 2f * spec.openDamping * sqrt(kp)
            val kPos = spec.posOpenStiffness
            val cPos = 2f * spec.posOpenDamping * sqrt(kPos)
            val paceDiv = pace.coerceIn(0.25f, 4f)

            var curP = p
            var curPosP = posP
            var curVp = vel[0]
            var curVPosP = vel[1]
            var lastNs = withFrameNanos { it }
            // Immediate first spring kick so the panel starts morphing on frame 1 with zero dead pause
            if (freshOpen || switched) {
                val kickDt = (0.012f / paceDiv).coerceIn(0.004f, 0.016f)
                val subDt = kickDt * 0.25f
                repeat(4) {
                    val ap = kp * (1f - curP) - cp * curVp
                    curVp += ap * subDt
                    curP += curVp * subDt
                    val aPos = kPos * (1f - curPosP) - cPos * curVPosP
                    curVPosP += aPos * subDt
                    curPosP += curVPosP * subDt
                }
                p = curP
                posP = curPosP
                vel[0] = curVp
                vel[1] = curVPosP
            }

            while (true) {
                val nowNs = withFrameNanos { it }
                val rawDt = (nowNs - lastNs) / 1_000_000_000f
                lastNs = nowNs
                val dt = (rawDt / paceDiv).coerceIn(0.001f, 0.025f)
                val subDt = dt * 0.25f

                repeat(4) {
                    val ap = kp * (1f - curP) - cp * curVp
                    curVp += ap * subDt
                    curP += curVp * subDt

                    val aPos = kPos * (1f - curPosP) - cPos * curVPosP
                    curVPosP += aPos * subDt
                    curPosP += curVPosP * subDt
                }

                p = curP
                posP = curPosP
                vel[0] = curVp
                vel[1] = curVPosP

                if (abs(1f - curP) < 0.0008f && abs(curVp) < 0.008f &&
                    abs(1f - curPosP) < 0.0008f && abs(curVPosP) < 0.008f
                ) {
                    break
                }
            }

            p = 1f
            posP = 1f
            vel[0] = 0f
            vel[1] = 0f
            isAnimating = false
        } else {
            lastTrigger = null
            if (skipClose || pace <= 0.01f) {
                p = 0f
                posP = 0f
                vel[0] = 0f
                vel[1] = 0f
                isAnimating = false
                visible = false
                return@LaunchedEffect
            }
            if (!visible) {
                p = 0f
                posP = 0f
                vel[0] = 0f
                vel[1] = 0f
                isAnimating = false
                return@LaunchedEffect
            }

            isAnimating = true
            val kp = spec.closeStiffness
            val cp = 2f * spec.closeDamping * sqrt(kp)
            val kPos = spec.posCloseStiffness
            val cPos = 2f * spec.posCloseDamping * sqrt(kPos)
            val paceDiv = pace.coerceIn(0.25f, 4f)

            var curP = p
            var curPosP = posP
            var curVp = vel[0]
            var curVPosP = vel[1]
            var lastNs = withFrameNanos { it }

            while (true) {
                val nowNs = withFrameNanos { it }
                val rawDt = (nowNs - lastNs) / 1_000_000_000f
                lastNs = nowNs
                val dt = (rawDt / paceDiv).coerceIn(0.001f, 0.025f)
                val subDt = dt * 0.25f

                repeat(4) {
                    val ap = kp * (0f - curP) - cp * curVp
                    curVp += ap * subDt
                    curP += curVp * subDt

                    val aPos = kPos * (0f - curPosP) - cPos * curVPosP
                    curVPosP += aPos * subDt
                    curPosP += curVPosP * subDt
                }

                p = curP
                posP = curPosP
                vel[0] = curVp
                vel[1] = curVPosP

                if (abs(curP) < 0.008f && abs(curVp) < 0.05f &&
                    abs(curPosP) < 0.012f && abs(curVPosP) < 0.06f
                ) {
                    break
                }
            }

            p = 0f
            posP = 0f
            vel[0] = 0f
            vel[1] = 0f
            isAnimating = false
            visible = false
        }
    }

    val effectiveP = if (expanded && !visible) 0f else p
    val effectivePosP = if (expanded && !visible) 0f else posP
    val liveAnimating = isAnimating ||
        (expanded && (!visible || abs(effectiveP - 1f) > 0.004f || abs(effectivePosP - 1f) > 0.004f)) ||
        (!expanded && visible)

    return LiquidMorphState(
        visible = visible || expanded,
        expanding = expanded,
        isAnimating = liveAnimating,
        progress = effectiveP,
        posProgress = effectivePosP,
        spec = spec,
    )
}

@Composable
fun LiquidMorphAnchor(
    anchorId: String,
    corner: Dp,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    glassSurface: @Composable (shown: Float) -> Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val host = LocalLiquidMorphHost.current
    val density = LocalDensity.current
    val cornerPx = with(density) { corner.toPx() }
    val takenOver = active || host?.isTakenOver(anchorId) == true
    val progress = host?.progressOf(anchorId) ?: 0f

    DisposableEffect(host, anchorId) {
        onDispose { host?.removeAnchor(anchorId) }
    }

    val iconAlpha = if (!takenOver) 1f else (1f - smoothstep(0.02f, 0.16f, progress)).coerceIn(0f, 1f)
    val iconScale = if (!takenOver) 1f else lerpf(0.68f, 1f, iconAlpha)
    val tapX = host?.anchorOf(anchorId)?.tapXFraction ?: 0.5f
    val tapY = host?.anchorOf(anchorId)?.tapYFraction ?: 0.5f
    // Keep the anchor bar's Rust backdrop alive until the morphing panel's own glass is on screen
    // AND restore it cleanly BEFORE the closing panel unmounts (eliminates 1-2 frame glass blink).
    val barGlassTaken = takenOver && (host?.isExpanding(anchorId) == true || progress >= 0.055f)

    Box(
        modifier
            .onGloballyPositioned { c ->
                if (active || host?.isTakenOver(anchorId) == true) return@onGloballyPositioned
                val drawn = c.boundsInWindow()
                if (drawn.width < 4f || drawn.height < 4f) return@onGloballyPositioned
                val rootOnScreen = c.positionOnScreen() - c.positionInWindow()
                val rect = Rect(
                    rootOnScreen.x + drawn.left,
                    rootOnScreen.y + drawn.top,
                    rootOnScreen.x + drawn.right,
                    rootOnScreen.y + drawn.bottom,
                )
                host?.updateAnchor(anchorId, rect, cornerPx)
            }
            .pointerInput(host, anchorId) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val down = event.changes.firstOrNull { it.pressed && !it.previousPressed }
                        if (down != null && size.width > 0 && size.height > 0) {
                            host?.recordTap(
                                anchorId,
                                down.position.x / size.width.toFloat(),
                                down.position.y / size.height.toFloat(),
                            )
                        }
                    }
                }
            }
            .then(glassSurface(if (barGlassTaken) 0f else 1f)),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.graphicsLayer {
                alpha = iconAlpha
                scaleX = iconScale
                scaleY = iconScale
                transformOrigin = TransformOrigin(tapX, tapY)
            },
            contentAlignment = Alignment.Center,
            content = content,
        )
    }
}

/**
 * Core reusable modifier: morphs any panel, dropdown, or context menu smoothly with
 * orb -> early dip -> anisotropic liquid stretch -> center-anchored uniform zoom -> Reverse Optics Compensation.
 */
fun Modifier.liquidGlassMorph(
    morph: LiquidMorphState,
    corner: Dp = morph.spec.targetCorner,
    solidFallbackFill: Color? = null,
    selfDrawsBackdrop: Boolean = false,
    enableSheen: Boolean = !Pc.disableLiquidGlass,
): Modifier = composed {
    val isLight = Pc.light
    val steadyFrost = Pc.PopoverFrost
    // Synchronous ref updated during placement (before draw) so Frame 0 NEVER mixes local & screen coords
    val targetRectRef = remember { arrayOfNulls<Rect>(1) }
    val contentLayer = rememberGraphicsLayer()
    val beadLayer = rememberGraphicsLayer()
    val opticsShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            RuntimeShader(OPTICS_COMPENSATION_AGSL)
        } else {
            null
        }
    }
    val beadShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            RuntimeShader(GALLERY_HEADER_LIQUID_GLASS_AGSL)
        } else {
            null
        }
    }

    this
        .onGloballyPositioned { c ->
            val pos = c.positionOnScreen()
            val w = c.size.width.toFloat()
            val h = c.size.height.toFloat()
            if (w > 1f && h > 1f) {
                targetRectRef[0] = Rect(pos.x, pos.y, pos.x + w, pos.y + h)
            }
        }
        .drawWithContent {
            if (morph.isSettled) {
                contentLayer.alpha = 1f
                contentLayer.renderEffect = null
                drawContent()
                return@drawWithContent
            }
            val placed = targetRectRef[0]
            if (placed == null && morph.hasAnchor) {
                return@drawWithContent
            }
            val tgt = placed ?: Rect(0f, 0f, size.width, size.height)
            val cornerPx = corner.toPx()
            val frame = morph.computeScreenRect(tgt, cornerPx, density)
            val localLeft = frame.left - tgt.left
            val localTop = frame.top - tgt.top
            val localRight = frame.right - tgt.left
            val localBottom = frame.bottom - tgt.top
            val localCX = (localLeft + localRight) * 0.5f
            val localCY = (localTop + localBottom) * 0.5f
            val rr = RoundRect(localLeft, localTop, localRight, localBottom, CornerRadius(frame.cornerPx, frame.cornerPx))
            val path = Path().apply { addRoundRect(rr) }

            val gAlpha = morph.glassAlpha
            if (gAlpha <= 0.002f) return@drawWithContent

            // 1. Soft outer shadow (skipped when clamped to tight PopupWindow so it won't clip flat)
            if (!morph.clampToTarget) {
                val shadowAlpha = Pc.PopoverShadow.alpha * (0.25f + 0.75f * morph.detailAlpha) * gAlpha
                if (shadowAlpha > 0.005f) {
                    drawIntoCanvas { canvas ->
                        val shadowPaint = Paint().apply {
                            color = Pc.PopoverShadow.copy(alpha = shadowAlpha)
                            asFrameworkPaint().maskFilter = BlurMaskFilter(
                                (Pc.PopoverShadowRadius.toPx() * (0.55f + 0.45f * morph.detailAlpha)).coerceAtLeast(1f),
                                BlurMaskFilter.Blur.NORMAL,
                            )
                        }
                        canvas.save()
                        canvas.clipPath(path, ClipOp.Difference)
                        canvas.drawPath(path, shadowPaint)
                        canvas.restore()
                    }
                }
            }

            // 2. Seamless glass wash (zero brightness jump at settle)
            val rimGlow = morph.stretchRimGlow
            when {
                solidFallbackFill != null -> {
                    drawPath(path, solidFallbackFill.copy(alpha = solidFallbackFill.alpha * gAlpha))
                }
                Pc.disableLiquidGlass -> {
                    drawPath(path, Pc.PopoverFill.copy(alpha = gAlpha))
                }
                selfDrawsBackdrop -> {
                    val handoffAlpha = if (morph.hasAnchor) smoothstep(0.02f, 0.16f, morph.progress) else 1f
                    val beadAlpha = (1f - smoothstep(0.42f, 0.85f, morph.contentAlpha)) * gAlpha * handoffAlpha
                    if (beadAlpha > 0.004f) {
                        val specularEdge = if (isLight) Color(0xB8FFFFFF) else Color(0x30FFFFFF)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && beadShader != null) {
                            val bw = frame.width.coerceAtLeast(2f)
                            val bh = frame.height.coerceAtLeast(2f)
                            val beadBg = if (isLight) Color(0xFFECEEF2) else Color(0xFF040406)
                            beadLayer.alpha = beadAlpha
                            beadLayer.record(size = IntSize(bw.roundToInt().coerceAtLeast(2), bh.roundToInt().coerceAtLeast(2))) {
                                drawRect(beadBg)
                            }
                            beadShader.setFloatUniform("uSize", bw, bh)
                            beadShader.setFloatUniform("uRadius", frame.cornerPx.coerceAtMost(minOf(bw, bh) * 0.5f))
                            beadShader.setFloatUniform("uDensity", density)
                            beadShader.setFloatUniform("uIsLight", if (isLight) 1f else 0f)
                            beadLayer.renderEffect = RenderEffect
                                .createRuntimeShaderEffect(beadShader, "content")
                                .asComposeRenderEffect()
                            clipPath(path) {
                                translate(left = localLeft, top = localTop) {
                                    drawLayer(beadLayer)
                                }
                            }
                            drawPath(path, color = specularEdge.copy(alpha = specularEdge.alpha * beadAlpha), style = Stroke(width = 0.75.dp.toPx()))
                        } else {
                            val beadTint = if (isLight) Color(0xD4F6F6F9) else Color(0xCC0B0C10)
                            drawPath(path, beadTint.copy(alpha = beadTint.alpha * beadAlpha))
                            drawPath(path, color = specularEdge.copy(alpha = specularEdge.alpha * beadAlpha), style = Stroke(width = 0.75.dp.toPx()))
                        }
                    }
                }
                else -> {
                    drawPath(path, steadyFrost.copy(alpha = steadyFrost.alpha * gAlpha))
                    val mistAlpha = rimGlow * (if (isLight) 0.065f else 0.055f) * gAlpha
                    if (mistAlpha > 0.002f) {
                        drawPath(path, Color.White.copy(alpha = mistAlpha))
                    }
                }
            }

            // 3. Strictly UNIFORM-ZOOMED content centered at exact center + masked + Reverse Optics Compensation
            if (morph.contentAlpha > 0.006f && size.width > 2f && size.height > 2f) {
                val zoom = morph.contentZoom
                val scaledW = size.width * zoom
                val scaledH = size.height * zoom
                val drawX = localCX - scaledW * 0.5f
                val drawY = localCY - scaledH * 0.5f
                val localW = (localRight - localLeft).coerceAtLeast(1f)
                val localH = (localBottom - localTop).coerceAtLeast(1f)
                val maskHalfW = (localW * 0.5f / zoom).coerceIn(8f, size.width * 0.5f)
                val maskHalfH = (localH * 0.5f / zoom).coerceIn(8f, size.height * 0.5f)
                val warp = morph.opticsWarp
                val useOptics = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && opticsShader != null && warp > 0.003f
                val needLayer = useOptics || (selfDrawsBackdrop && morph.contentAlpha < 0.995f)

                if (needLayer) {
                    contentLayer.alpha = if (selfDrawsBackdrop) morph.contentAlpha else 1f
                    contentLayer.record {
                        this@drawWithContent.drawContent()
                    }
                    contentLayer.renderEffect = if (useOptics) {
                        opticsShader!!.setFloatUniform("uSize", size.width, size.height)
                        opticsShader.setFloatUniform("uMaskHalf", maskHalfW, maskHalfH)
                        opticsShader.setFloatUniform("uWarp", warp)
                        RenderEffect
                            .createRuntimeShaderEffect(opticsShader, "content")
                            .asComposeRenderEffect()
                    } else {
                        null
                    }
                    clipPath(path) {
                        withTransform({
                            translate(left = drawX, top = drawY)
                            scale(scaleX = zoom, scaleY = zoom, pivot = Offset.Zero)
                        }) {
                            drawLayer(contentLayer)
                        }
                    }
                } else {
                    contentLayer.alpha = 1f
                    contentLayer.renderEffect = null
                    clipPath(path) {
                        withTransform({
                            translate(left = drawX, top = drawY)
                            scale(scaleX = zoom, scaleY = zoom, pivot = Offset.Zero)
                        }) {
                            this@drawWithContent.drawContent()
                        }
                    }
                }
            }

            // 4. Delicate curved specular highlight fading cleanly to 0 before settle
            if (enableSheen && rimGlow > 0.006f) {
                val rimHandoff = if (selfDrawsBackdrop && morph.hasAnchor) smoothstep(0.02f, 0.16f, morph.progress) else 1f
                val rimAlpha = rimGlow * (if (isLight) 0.34f else 0.24f) * gAlpha * rimHandoff
                val sheenBrush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = rimAlpha),
                        Color.White.copy(alpha = rimAlpha * 0.10f),
                        Color.White.copy(alpha = rimAlpha * 0.30f),
                    ),
                    start = Offset(localLeft, localTop),
                    end = Offset(localRight, localBottom),
                )
                drawPath(path, brush = sheenBrush, style = Stroke(width = 1.25.dp.toPx()))
            }
        }
}

@Composable
fun LiquidGlassMorphContainer(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    anchorId: String? = null,
    origin: TransformOrigin = TransformOrigin(0.5f, 0.5f),
    corner: Dp = 22.dp,
    preset: LiquidMorphPreset = LiquidMorphPreset.CONTEXT_MENU,
    useLiquidGlass: Boolean = true,
    overPanel: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val host = LocalLiquidMorphHost.current
    val morph = rememberLiquidMorph(expanded = expanded, triggerKey = if (expanded) (anchorId ?: true) else null, preset = preset)
    val active = morph.visible
    LaunchedEffect(host, anchorId, active, morph.progress, morph.expanding) {
        if (host != null && anchorId != null) {
            host.setMorphActive(anchorId, morph.progress, active, morph.expanding)
        }
    }
    DisposableEffect(host, anchorId) {
        onDispose {
            if (host != null && anchorId != null) host.setMorphActive(anchorId, 0f, false)
        }
    }
    if (!active) return

    val anchored = morph.withContext(
        anchorId = anchorId,
        anchor = host?.anchorOf(anchorId),
        origin = origin,
    )
    val look = PanelLook(
        alpha = anchored.glassAlpha,
        scale = 1f,
        pivot = Offset.Zero,
        contentAlpha = anchored.contentAlpha,
        morph = anchored,
    )
    ProvidePanelLook(look) {
        Box(
            modifier
                .liquidGlassMorph(morph = anchored, corner = corner, selfDrawsBackdrop = useLiquidGlass)
                .then(if (useLiquidGlass) Modifier.liquidGlassMenu(corner = corner, overPanel = overPanel) else Modifier)
                .then(if (!expanded) Modifier.takingNoTouches() else Modifier),
        ) {
            Column(content = content)
        }
    }
}

@Composable
fun LiquidGlassContextMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    positionProvider: PopupPositionProvider,
    modifier: Modifier = Modifier,
    anchorId: String? = null,
    origin: TransformOrigin = TransformOrigin(0.5f, 0.5f),
    corner: Dp = 22.dp,
    overPanel: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val host = LocalLiquidMorphHost.current
    val morph = rememberLiquidMorph(expanded = expanded, triggerKey = if (expanded) (anchorId ?: true) else null, preset = LiquidMorphPreset.CONTEXT_MENU)
    val active = morph.visible
    LaunchedEffect(host, anchorId, active, morph.progress, morph.expanding) {
        if (host != null && anchorId != null) {
            host.setMorphActive(anchorId, morph.progress, active, morph.expanding)
        }
    }
    DisposableEffect(host, anchorId) {
        onDispose {
            if (host != null && anchorId != null) host.setMorphActive(anchorId, 0f, false)
        }
    }
    if (!active) return

    val anchored = morph.withContext(
        anchorId = anchorId,
        anchor = host?.anchorOf(anchorId),
        origin = origin,
        clampToTarget = anchorId == null,
    )
    val look = PanelLook(
        alpha = anchored.glassAlpha,
        scale = 1f,
        pivot = Offset.Zero,
        contentAlpha = anchored.contentAlpha,
        morph = anchored,
    )
    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true, clippingEnabled = false),
    ) {
        ProvidePanelLook(look) {
            Box(
                modifier
                    .liquidGlassMorph(morph = anchored, corner = corner, selfDrawsBackdrop = true)
                    .liquidGlassMenu(corner = corner, overPanel = overPanel)
                    .then(if (!expanded) Modifier.takingNoTouches() else Modifier),
            ) {
                Column(content = content)
            }
        }
    }
}
