package io.github.artcraftandroid.procraft.ui

import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.mutableIntStateOf
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.geometry.Size
import android.graphics.BlurMaskFilter
import android.graphics.RenderEffect
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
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
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import io.github.artcraftandroid.procraft.core.RustGlassAnim
import io.github.artcraftandroid.procraft.core.RustGlassFrame
import kotlin.math.abs

private fun lerpf(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Presets for the pure-Rust Liquid Glass animation engine. */
enum class LiquidMorphPreset(val spec: LiquidMorphSpec) {
    PANEL(LiquidMorphSpec(targetCorner = 24.dp)),
    CONTEXT_MENU(LiquidMorphSpec(targetCorner = 22.dp)),
    MODAL(LiquidMorphSpec(targetCorner = 26.dp)),
    SHEET(LiquidMorphSpec(targetCorner = 22.dp)),
}

@Stable
data class LiquidMorphSpec(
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
 * Shared registry coordinating hand-offs between source buttons/bars ([LiquidMorphAnchor] / [registerMorphAnchor])
 * and pure-Rust morphing menus/panels.
 */
@Stable
class LiquidMorphHost {
    private val anchors = mutableStateMapOf<String, LiquidAnchorInfo>()
    private val activeProgress = mutableStateMapOf<String, Float>()
    private val takenOver = mutableStateMapOf<String, Boolean>()
    private val expandingMap = mutableStateMapOf<String, Boolean>()
    private val activeRects = mutableStateMapOf<String, MorphFrameRect>()
    private val activeGlassAlphas = mutableStateMapOf<String, Float>()
    private val barRestoreCallbacks = HashMap<String, () -> Unit>()
    private val barHideCallbacks = HashMap<String, () -> Unit>()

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
            if (activeRects.containsKey(id)) activeRects.remove(id)
            if (activeGlassAlphas.containsKey(id)) activeGlassAlphas.remove(id)
        }
    }

    fun updateActiveRect(id: String, rect: MorphFrameRect) {
        val prev = activeRects[id]
        if (prev != null &&
            abs(prev.left - rect.left) < 0.5f &&
            abs(prev.top - rect.top) < 0.5f &&
            abs(prev.right - rect.right) < 0.5f &&
            abs(prev.bottom - rect.bottom) < 0.5f &&
            abs(prev.cornerPx - rect.cornerPx) < 0.5f
        ) {
            return
        }
        activeRects[id] = rect
    }

    fun activeRectOf(id: String?): MorphFrameRect? = id?.let { activeRects[it] }

    fun updateActiveGlassAlpha(id: String, alpha: Float) {
        val clamped = alpha.coerceIn(0f, 1f)
        val prev = activeGlassAlphas[id]
        if (prev != null && abs(prev - clamped) < 0.01f) return
        activeGlassAlphas[id] = clamped
    }

    fun activeGlassAlphaOf(id: String?): Float = id?.let { activeGlassAlphas[it] } ?: 1f

    fun isTakenOver(id: String): Boolean = takenOver[id] == true

    fun isExpanding(id: String): Boolean = expandingMap[id] == true

    fun progressOf(id: String): Float = activeProgress[id] ?: 0f

    fun registerBarBackdropCallbacks(id: String, onRestore: () -> Unit, onHide: () -> Unit) {
        barRestoreCallbacks[id] = onRestore
        barHideCallbacks[id] = onHide
    }

    fun unregisterBarBackdropCallbacks(id: String) {
        barRestoreCallbacks.remove(id)
        barHideCallbacks.remove(id)
    }

    fun restoreBarBackdrop(id: String) {
        barRestoreCallbacks[id]?.invoke()
    }

    fun hideBarBackdrop(id: String) {
        barHideCallbacks[id]?.invoke()
    }
}

val LocalLiquidMorphHost = staticCompositionLocalOf<LiquidMorphHost?> { null }
internal val LocalMorphAnchorId = compositionLocalOf<String?> { null }

@Composable
fun ProvideLiquidMorphHost(
    host: LiquidMorphHost = remember { LiquidMorphHost() },
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalLiquidMorphHost provides host, content = content)
}

/**
 * Lightweight modifier that registers any button/badge's screen rect into [LocalLiquidMorphHost]
 * so menus/numpads can flow directly out of it using the pure-Rust Liquid engine.
 */
fun Modifier.registerMorphAnchor(
    anchorId: String,
    corner: Dp = 12.dp,
): Modifier = composed {
    val host = LocalLiquidMorphHost.current ?: return@composed this
    val density = LocalDensity.current
    val cornerPx = with(density) { corner.toPx() }
    DisposableEffect(host, anchorId) {
        onDispose { host.removeAnchor(anchorId) }
    }
    this
        .onGloballyPositioned { c ->
            if (!c.isAttached || host.isTakenOver(anchorId)) return@onGloballyPositioned
            val drawn = c.boundsInWindow()
            if (drawn.width < 2f || drawn.height < 2f) return@onGloballyPositioned
            val rootOnScreen = c.positionOnScreen() - c.positionInWindow()
            val rect = Rect(
                rootOnScreen.x + drawn.left,
                rootOnScreen.y + drawn.top,
                rootOnScreen.x + drawn.right,
                rootOnScreen.y + drawn.bottom,
            )
            host.updateAnchor(anchorId, rect, cornerPx)
        }
        .pointerInput(host, anchorId) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val down = event.changes.firstOrNull { it.pressed && !it.previousPressed }
                    if (down != null && size.width > 0 && size.height > 0) {
                        host.recordTap(
                            anchorId,
                            down.position.x / size.width.toFloat(),
                            down.position.y / size.height.toFloat(),
                        )
                    }
                }
            }
        }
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

/** Per-frame snapshot backed directly by the pure-Rust [RustGlassAnim] engine. */
@Stable
data class LiquidMorphState(
    val engine: RustGlassAnim,
    val frame: RustGlassFrame,
    val visible: Boolean,
    val expanding: Boolean,
    val isAnimating: Boolean,
    val progress: Float,
    val posProgress: Float = progress,
    val spec: LiquidMorphSpec,
    val anchorId: String? = null,
    val anchor: LiquidAnchorInfo? = null,
    val origin: TransformOrigin = TransformOrigin(0.5f, 0.5f),
    val alphaOverride: Float = 1f,
    val clampToTarget: Boolean = false,
    val isModal: Boolean = false,
) {
    val hasAnchor: Boolean get() = anchor != null

    val isSettled: Boolean
        get() = expanding && frame.settled && alphaOverride >= 0.999f

    val formingBlurDp: Float
        get() = if (isSettled) 0f else frame.formingBlurDp

    val glassAlpha: Float
        get() = ((if (expanding && anchor != null && !isModal) 1f else frame.glassAlpha) * alphaOverride).coerceIn(0f, 1f)

    val contentAlpha: Float
        get() = (frame.contentAlpha * alphaOverride).coerceIn(0f, 1f)

    val contentScale: Float
        get() = frame.contentScale

    val detailAlpha: Float
        get() = smoothstep(0.30f, 0.88f, progress.coerceIn(0f, 1f)) * alphaOverride

    val stretchRimGlow: Float
        get() = frame.rimGlow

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

    /** Configures the Rust Liquid engine with live screen coordinates and returns its exact frame (crash-safe). */
    fun syncRustGeometry(target: Rect, targetCornerPx: Float, density: Float): RustGlassFrame {
        val a = anchor
        return runCatching {
            engine.configure(
                hasAnchor = a != null,
                anchorL = a?.screenRect?.left ?: 0f,
                anchorT = a?.screenRect?.top ?: 0f,
                anchorR = a?.screenRect?.right ?: 0f,
                anchorB = a?.screenRect?.bottom ?: 0f,
                anchorCornerPx = a?.cornerPx ?: targetCornerPx,
                tapXFrac = a?.tapXFraction ?: origin.pivotFractionX,
                tapYFrac = a?.tapYFraction ?: origin.pivotFractionY,
                targetL = target.left,
                targetT = target.top,
                targetR = target.right,
                targetB = target.bottom,
                targetCornerPx = targetCornerPx,
                originX = origin.pivotFractionX,
                originY = origin.pivotFractionY,
                clampToTarget = clampToTarget,
                density = density,
            )
        }.getOrElse { frame }
    }

    fun computeScreenRect(target: Rect, targetCornerPx: Float, density: Float): MorphFrameRect {
        val f = syncRustGeometry(target, targetCornerPx, density)
        return MorphFrameRect(f.left, f.top, f.right, f.bottom, f.cornerPx)
    }

    fun projectBackdrop(
        targetScreenRect: Rect,
        targetCornerPx: Float,
        density: Float,
        backdrops: Backdrops,
        alpha: Float,
    ): FloatArray {
        val f = syncRustGeometry(targetScreenRect, targetCornerPx, density)
        val w = (f.right - f.left).coerceAtLeast(1f)
        val h = (f.bottom - f.top).coerceAtLeast(1f)
        val tl = backdrops.onCanvas(Offset(f.left, f.top))
        return floatArrayOf(
            tl.x,
            tl.y,
            tl.x + w,
            tl.y + h,
            f.cornerPx,
            (alpha * f.glassAlpha * alphaOverride).coerceIn(0f, 1f),
        )
    }
}

val LocalLiquidMorph = compositionLocalOf<LiquidMorphState?> { null }

/**
 * Pure-Rust Liquid Glass morph controller (`RustGlassAnim` in `crates/core/src/rust_glass_anim.rs`).
 * Drives all `Flow::PINCH -> Flow::GROW / Flow::SHRINK` physics and `forming_blur` in native Rust
 * at 120Hz, going completely idle once settled.
 */
private class MorphSyncBox(
    var lastExpanded: Boolean? = null,
    var lastTrigger: Any? = null,
    var frame: RustGlassFrame,
)

@Composable
fun rememberLiquidMorph(
    expanded: Boolean,
    triggerKey: Any? = expanded,
    preset: LiquidMorphPreset = LiquidMorphPreset.CONTEXT_MENU,
    spec: LiquidMorphSpec = preset.spec,
    skipClose: Boolean = false,
): LiquidMorphState {
    val isModal = preset == LiquidMorphPreset.MODAL
    // Rely on UniFFI's built-in UniffiCleaner for GC cleanup so overlapping MenuLayerHost / layout
    // callbacks during simultaneous close or rapid open/close spam can never hit use-after-free.
    val engine = remember(isModal) { RustGlassAnim(isModal) }
    val sync = remember(engine) { MorphSyncBox(frame = engine.currentFrame()) }
    var animTick by remember(engine) { mutableIntStateOf(0) }

    // Apply open/close state synchronously during composition so Frame 0 layout & Backdrops never emit 0-alpha
    if (sync.lastExpanded != expanded || (expanded && sync.lastTrigger != triggerKey)) {
        sync.lastExpanded = expanded
        sync.lastTrigger = triggerKey
        runCatching { engine.setExpanded(expanded, skipClose) }.getOrNull()?.let { sync.frame = it }
    }

    LaunchedEffect(engine, expanded, triggerKey, skipClose) {
        val pace = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (pace <= 0.01f) {
            runCatching { engine.snap(expanded) }.getOrNull()?.let { sync.frame = it }
            animTick++
            return@LaunchedEffect
        }

        if (!expanded && (skipClose || !sync.frame.visible)) {
            animTick++
            return@LaunchedEffect
        }

        val paceDiv = pace.coerceIn(0.25f, 4f)
        var lastNs = withFrameNanos { it }
        while (true) {
            val nowNs = withFrameNanos { it }
            val dt = ((nowNs - lastNs) / 1_000_000_000f / paceDiv).coerceIn(0.001f, 0.033f)
            lastNs = nowNs
            val next = runCatching { engine.step(dt) }.getOrElse { break }
            sync.frame = next
            animTick++
            if (!next.visible && !expanded) {
                break
            }
            if (!next.moving) {
                break
            }
        }
    }

    val tick = animTick
    val frame = sync.frame
    val isVisible = if (tick >= 0) (expanded || frame.visible) else false
    val isAnimating = frame.moving || (expanded && !frame.settled) || (!expanded && isVisible)

    return LiquidMorphState(
        engine = engine,
        frame = frame,
        visible = isVisible,
        expanding = expanded,
        isAnimating = isAnimating,
        progress = frame.progress,
        spec = spec,
        isModal = isModal,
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

    val barGlassTaken = takenOver && (host?.activeRectOf(anchorId) != null)
    val isExpandingNow = host?.isExpanding(anchorId) == true
    val activeGlassAlpha = host?.activeGlassAlphaOf(anchorId) ?: 1f
    val barShown = when {
        !Pc.disableLiquidGlass -> 1f
        !barGlassTaken -> 1f
        isExpandingNow -> 0f
        // Only crossfade the toolbar back in when a panel fades out in place (panelFading / undocking);
        // during normal orb-to-toolbar close, activeGlassAlpha stays 1f until exact landing (zero double wadah!).
        activeGlassAlpha < 0.98f -> (1f - activeGlassAlpha).coerceIn(0f, 1f)
        else -> 0f
    }

    CompositionLocalProvider(LocalMorphAnchorId provides anchorId) {
        val surfaceMod = glassSurface(barShown)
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
                .then(surfaceMod),
            contentAlignment = Alignment.Center,
        ) {
            CompositionLocalProvider(LocalMorphAnchorId provides null) {
                Box(
                    Modifier.maskMorphAnchorContent(anchorId),
                    contentAlignment = Alignment.Center,
                    content = content,
                )
            }
        }
    }
}

/**
 * Strictly masks a source button/bar's content inside the live morphing glass orb outline
 * (hardware `setRoundRectOutline` + gentle forming blur, zero in-place scale-out or floating icons).
 */
fun Modifier.maskMorphAnchorContent(anchorId: String?): Modifier = composed {
    if (anchorId == null) return@composed this
    val host = LocalLiquidMorphHost.current ?: return@composed this
    val anchorPosRef = remember { arrayOfNulls<Offset>(1) }
    val contentLayer = rememberGraphicsLayer()
    val maskLayer = rememberGraphicsLayer()

    this
        .onGloballyPositioned { c ->
            if (!c.isAttached) return@onGloballyPositioned
            val drawn = c.boundsInWindow()
            val rootOnScreen = c.positionOnScreen() - c.positionInWindow()
            anchorPosRef[0] = Offset(rootOnScreen.x + drawn.left, rootOnScreen.y + drawn.top)
        }
        .drawWithContent {
            val taken = host.isTakenOver(anchorId)
            if (!taken) {
                contentLayer.alpha = 1f
                contentLayer.renderEffect = null
                drawContent()
                return@drawWithContent
            }
            val progress = host.progressOf(anchorId)
            val iconAlpha = (1f - smoothstep(0.02f, 0.18f, progress)).coerceIn(0f, 1f)
            if (iconAlpha <= 0.005f) return@drawWithContent

            val live = host.activeRectOf(anchorId)
            val anchorPos = anchorPosRef[0]
            if (live == null || anchorPos == null) {
                if (progress < 0.04f) drawContent()
                return@drawWithContent
            }

            val ml = live.left - anchorPos.x
            val mt = live.top - anchorPos.y
            val mr = live.right - anchorPos.x
            val mb = live.bottom - anchorPos.y
            val localW = (mr - ml).coerceAtLeast(1f)
            val localH = (mb - mt).coerceAtLeast(1f)

            // Skip if the morphing orb has already moved completely away from this control
            if (mr <= -size.width || mb <= -size.height || ml >= size.width * 2f || mt >= size.height * 2f) {
                return@drawWithContent
            }

            val blurPx = smoothstep(0.02f, 0.16f, progress) * 5.5f * density
            val useBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 0.5f

            contentLayer.alpha = iconAlpha
            contentLayer.renderEffect = if (useBlur) {
                RenderEffect
                    .createBlurEffect(blurPx, blurPx, android.graphics.Shader.TileMode.CLAMP)
                    .asComposeRenderEffect()
            } else {
                null
            }
            contentLayer.record {
                this@drawWithContent.drawContent()
            }

            val mw = localW.roundToInt().coerceIn(1, 4096)
            val mh = localH.roundToInt().coerceIn(1, 4096)
            val maskCorner = live.cornerPx.coerceIn(0f, minOf(localW, localH) * 0.5f)
            maskLayer.clip = true
            maskLayer.renderEffect = null
            maskLayer.alpha = 1f
            maskLayer.setRoundRectOutline(Offset.Zero, Size(mw.toFloat(), mh.toFloat()), maskCorner)
            maskLayer.record(size = IntSize(mw, mh)) {
                translate(left = -ml, top = -mt) {
                    drawLayer(contentLayer)
                }
            }
            translate(left = ml, top = mt) {
                drawLayer(maskLayer)
            }
        }
}

/**
 * Core modifier driven by the pure-Rust `Liquid` physics engine:
 * - Renders the flowing orb -> capsule -> rounded-rect glass outline
 * - Clips full-size content (drifting by 0.2x with the drop) + hardware `forming_blur` focus-in
 */
fun Modifier.liquidGlassMorph(
    morph: LiquidMorphState,
    corner: Dp = morph.spec.targetCorner,
    solidFallbackFill: Color? = null,
    selfDrawsBackdrop: Boolean = false,
    enableSheen: Boolean = !Pc.disableLiquidGlass,
): Modifier = composed {
    val host = LocalLiquidMorphHost.current
    val isLight = Pc.light
    val steadyFrost = Pc.PopoverFrost
    val density = LocalDensity.current
    val cornerPx = with(density) { corner.toPx() }
    val targetRectRef = remember { arrayOfNulls<Rect>(1) }
    val contentLayer = rememberGraphicsLayer()
    val maskLayer = rememberGraphicsLayer()

    this
        .onGloballyPositioned { c ->
            if (!c.isAttached) return@onGloballyPositioned
            val pos = c.positionOnScreen()
            val w = c.size.width.toFloat()
            val h = c.size.height.toFloat()
            if (w > 1f && h > 1f) {
                val rect = Rect(pos.x, pos.y, pos.x + w, pos.y + h)
                targetRectRef[0] = rect
                val rf = morph.syncRustGeometry(rect, cornerPx, density.density)
                val aid = morph.anchorId
                if (aid != null && rf.visible && (rf.right - rf.left) > 2f && (rf.bottom - rf.top) > 2f) {
                    host?.updateActiveRect(aid, MorphFrameRect(rf.left, rf.top, rf.right, rf.bottom, rf.cornerPx))
                    host?.updateActiveGlassAlpha(aid, (rf.glassAlpha * morph.alphaOverride).coerceIn(0f, 1f))
                }
            }
        }
        .drawWithContent {
            if (morph.isSettled) {
                contentLayer.alpha = 1f
                contentLayer.renderEffect = null
                val aid = morph.anchorId
                val placedSettled = targetRectRef[0]
                if (aid != null && placedSettled != null) {
                    host?.updateActiveRect(
                        aid,
                        MorphFrameRect(placedSettled.left, placedSettled.top, placedSettled.right, placedSettled.bottom, cornerPx),
                    )
                    host?.updateActiveGlassAlpha(aid, 1f)
                }
                drawContent()
                return@drawWithContent
            }
            val placed = targetRectRef[0] ?: return@drawWithContent
            // Read live frame directly from Rust (guaranteed synced with targetRect & anchor)
            val rf = morph.syncRustGeometry(placed, cornerPx, this.density)
            val aid = morph.anchorId
            if (!rf.visible) {
                if (aid != null) host?.updateActiveGlassAlpha(aid, 0f)
                return@drawWithContent
            }
            val gAlphaNow = (rf.glassAlpha * morph.alphaOverride).coerceIn(0f, 1f)
            if (aid != null && (rf.right - rf.left) > 2f && (rf.bottom - rf.top) > 2f) {
                host?.updateActiveRect(aid, MorphFrameRect(rf.left, rf.top, rf.right, rf.bottom, rf.cornerPx))
                host?.updateActiveGlassAlpha(aid, gAlphaNow)
            }

            val localLeft = rf.left - placed.left
            val localTop = rf.top - placed.top
            val localRight = rf.right - placed.left
            val localBottom = rf.bottom - placed.top
            val localW = (localRight - localLeft).coerceAtLeast(1f)
            val localH = (localBottom - localTop).coerceAtLeast(1f)
            val rr = RoundRect(
                localLeft,
                localTop,
                localLeft + localW,
                localTop + localH,
                CornerRadius(rf.cornerPx, rf.cornerPx),
            )
            val path = Path().apply { addRoundRect(rr) }

            val gAlpha = (rf.glassAlpha * morph.alphaOverride).coerceIn(0f, 1f)
            if (gAlpha <= 0.002f) return@drawWithContent

            // 2. Seamless glass wash during early orb phase (matches rust-glass bright orb)
            val rimGlow = rf.rimGlow
            val contentA = (rf.contentAlpha * morph.alphaOverride).coerceIn(0f, 1f)
            when {
                solidFallbackFill != null -> {
                    drawPath(path, solidFallbackFill.copy(alpha = solidFallbackFill.alpha * gAlpha))
                }
                Pc.disableLiquidGlass -> {
                    drawPath(path, Pc.PopoverFill.copy(alpha = gAlpha))
                }
                selfDrawsBackdrop -> {
                    val beadAlpha = (1f - smoothstep(0.35f, 0.82f, contentA)) * gAlpha
                    if (beadAlpha > 0.004f) {
                        val beadTint = if (isLight) Color(0x6AF6F6F6) else Color(0x52181818)
                        val specularEdge = if (isLight) Color(0x88FFFFFF) else Color(0x30FFFFFF)
                        drawPath(path, beadTint.copy(alpha = beadTint.alpha * beadAlpha))
                        drawPath(path, color = specularEdge.copy(alpha = specularEdge.alpha * beadAlpha), style = Stroke(width = 0.85.dp.toPx()))
                    }
                }
                else -> {
                    drawPath(path, steadyFrost.copy(alpha = steadyFrost.alpha * gAlpha))
                    val mistAlpha = rimGlow * (if (isLight) 0.055f else 0.045f) * gAlpha
                    if (mistAlpha > 0.002f) {
                        drawPath(path, Color.White.copy(alpha = mistAlpha))
                    }
                }
            }

            // 3. Full-size content revealed inside the flowing orb + 0.2x drop drift + hardware forming_blur
            if (contentA > 0.006f && size.width > 2f && size.height > 2f) {
                val scale = rf.contentScale
                val drawX = rf.contentDriftX + size.width * (1f - scale) * 0.5f
                val drawY = rf.contentDriftY + size.height * (1f - scale) * 0.5f
                val blurPx = rf.formingBlurDp * this.density
                val useBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 0.55f
                val needLayer = useBlur || (selfDrawsBackdrop && contentA < 0.995f)

                if (needLayer) {
                    contentLayer.alpha = if (selfDrawsBackdrop) contentA else 1f
                    contentLayer.renderEffect = if (useBlur) {
                        RenderEffect
                            .createBlurEffect(blurPx, blurPx, android.graphics.Shader.TileMode.CLAMP)
                            .asComposeRenderEffect()
                    } else {
                        null
                    }
                    contentLayer.record {
                        this@drawWithContent.drawContent()
                    }
                    // Strictly clip RenderEffect-blurred layer via hardware RenderNode outline so content never bleeds outside the orb!
                    val mw = localW.roundToInt().coerceIn(1, 4096)
                    val mh = localH.roundToInt().coerceIn(1, 4096)
                    val maskCorner = rf.cornerPx.coerceIn(0f, minOf(localW, localH) * 0.5f)
                    maskLayer.clip = true
                    maskLayer.renderEffect = null
                    maskLayer.alpha = 1f
                    maskLayer.setRoundRectOutline(Offset.Zero, Size(mw.toFloat(), mh.toFloat()), maskCorner)
                    maskLayer.record(size = IntSize(mw, mh)) {
                        withTransform({
                            translate(left = drawX - localLeft, top = drawY - localTop)
                            if (scale != 1f) scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
                        }) {
                            drawLayer(contentLayer)
                        }
                    }
                    translate(left = localLeft, top = localTop) {
                        drawLayer(maskLayer)
                    }
                } else {
                    contentLayer.alpha = 1f
                    contentLayer.renderEffect = null
                    clipPath(path) {
                        withTransform({
                            translate(left = drawX, top = drawY)
                            if (scale != 1f) scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
                        }) {
                            this@drawWithContent.drawContent()
                        }
                    }
                }
            }

            // 4. Delicate glass orb rim sheen while flowing (fades out cleanly before settle)
            if (enableSheen && rimGlow > 0.006f) {
                val rimAlpha = rimGlow * (if (isLight) 0.28f else 0.20f) * gAlpha
                val sheenBrush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = rimAlpha),
                        Color.White.copy(alpha = rimAlpha * 0.12f),
                        Color.White.copy(alpha = rimAlpha * 0.26f),
                    ),
                    start = Offset(localLeft, localTop),
                    end = Offset(localLeft + localW, localTop + localH),
                )
                drawPath(path, brush = sheenBrush, style = Stroke(width = 1.1.dp.toPx()))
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
                ,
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
        clampToTarget = false,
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
                    ,
            ) {
                Column(content = content)
            }
        }
    }
}

/**
 * Centered Liquid Glass modal transition driven by pure-Rust `Tuning::APPEAR` / `Tuning::LEAVE`.
 */
@Composable
fun RustGlassModalOverlay(
    open: Boolean,
    onDismiss: () -> Unit,
    triggerKey: Any,
    corner: Dp = 26.dp,
    content: @Composable BoxScope.(dialogModifier: Modifier) -> Unit,
) {
    if (open) {
        androidx.activity.compose.BackHandler(onBack = onDismiss)
    }

    val isLight = Pc.light
    val scrimCol = Color.Black.copy(alpha = if (isLight) 0.24f else 0.38f)
    val backdrops = LocalBackdrops.current

    AnimatedVisibility(
        visible = open,
        enter = fadeIn(androidx.compose.animation.core.tween(220)),
        exit = fadeOut(androidx.compose.animation.core.tween(180)),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    if (Pc.disableLiquidGlass || backdrops == null) {
                        drawRect(scrimCol)
                    } else {
                        val _ver = backdrops.version
                        val glassRects = backdrops.allGlassRects()
                        if (_ver < 0 || glassRects.isEmpty()) {
                            drawRect(scrimCol)
                        } else {
                            val holes = Path().apply {
                                for (r in glassRects) {
                                    val cr = r[4].coerceAtLeast(0f)
                                    addRoundRect(RoundRect(r[0], r[1], r[2], r[3], CornerRadius(cr, cr)))
                                }
                            }
                            clipPath(holes, ClipOp.Difference) {
                                drawRect(scrimCol)
                            }
                        }
                    }
                }
                .pointerInput(open, onDismiss) {
                    if (!open) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        onDismiss()
                    }
                },
        )
    }

    AnimatedVisibility(
        visible = open,
        enter = slideInVertically(Motion.studioIn()) { it },
        exit = slideOutVertically(Motion.studioOut()) { it },
    ) {
        val steadyLook = PanelLook(
            alpha = 1f,
            scale = 1f,
            pivot = Offset.Zero,
            contentAlpha = 1f,
            morph = null,
        )
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CompositionLocalProvider(LocalLiquidMorph provides null) {
                ProvidePanelLook(steadyLook) {
                    content(Modifier)
                }
            }
        }
    }
}

/**
 * Pure Rust WGSL floating modal glass surface matching Brush Studio 1:1.
 */
@Composable
internal fun Modifier.rustModalGlassSurface(corner: Dp = 26.dp): Modifier {
    val shape = SmoothRoundedCornerShape(corner)
    if (Pc.disableLiquidGlass) {
        val solidBg = if (Pc.light) Color(0xFFF3F3F3) else Color(0xFF1F1F1F)
        return this
            .clip(shape)
            .background(solidBg)
    }
    return this
        .then(rememberFrost(corner, BarGlass()))
        .drawBehind {
            val rPx = corner.toPx()
            val outline = Path().apply {
                addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(rPx, rPx)))
            }
            drawIntoCanvas { canvas ->
                val shadowPaint = Paint().apply {
                    color = Pc.PopoverShadow
                    asFrameworkPaint().maskFilter = BlurMaskFilter(
                        Pc.PopoverShadowRadius.toPx(),
                        BlurMaskFilter.Blur.NORMAL,
                    )
                }
                canvas.save()
                canvas.clipPath(outline, ClipOp.Difference)
                canvas.drawPath(outline, shadowPaint)
                canvas.restore()
            }
            drawPath(outline, Pc.PopoverFrost)
        }
        .clip(shape)
}
