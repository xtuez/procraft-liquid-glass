package io.github.artcraftandroid.procraft.ui
import androidx.compose.ui.graphics.nativeCanvas

import android.graphics.BlurMaskFilter
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Where frosted panels are told about: on the canvas screen only, which has a canvas behind them. */
val LocalBackdrops = staticCompositionLocalOf<Backdrops?> { null }

/**
 * The rounded bodies of the frosted panels and bars shown now, and the thin glass of the side bar's
 * tracks (window pixels), sent on whenever they change.
 */
class Backdrops(private val send: (List<Float>, List<Float>) -> Unit) {
    /**
     * Where the canvas's corner is on the screen (pixels), so a place on the screen is made one on
     * the canvas: see [canvasCorner].
     */
    var canvasOnScreen: () -> Offset = { Offset.Zero }

    /** Where [onScreen] (pixels) is on the canvas. */
    fun onCanvas(onScreen: Offset): Offset = onScreen - canvasOnScreen()

    private val regions = LinkedHashMap<Any, FloatArray>()
    private val windows = LinkedHashMap<Any, FloatArray>()
    var version by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    fun allGlassRects(): List<FloatArray> {
        val out = ArrayList<FloatArray>(regions.size + windows.size)
        for (r in regions.values) if (r.size >= 6 && r[5] > 0.05f) out.add(r)
        for (w in windows.values) if (w.size >= 6 && w[5] > 0.05f) out.add(w)
        return out
    }

    private fun sendAll() = send(regions.values.flatMap { it.asList() }, windows.values.flatMap { it.asList() })

    fun resend() = sendAll()

    fun put(key: Any, region: FloatArray, window: Boolean = false) {
        val into = if (window) windows else regions
        if (into[key]?.contentEquals(region) == true) return
        into[key] = region
        version++
        sendAll()
    }

    fun remove(key: Any) {
        if (regions.remove(key) == null && windows.remove(key) == null) return
        version++
        sendAll()
    }
}

/**
 * Makes the node it is put on frosted glass over the canvas while it is shown: what is behind its
 * rounded box ([corner]) is blurred. Works from popups too (it goes by screen position).
 */
@Composable
fun rememberFrost(corner: Dp): Modifier = rememberFrost(corner, BarGlass())

/**
 * How a bar's glass differs from a panel's: it shows as much as [shown], [moved] (window pixels) as
 * the bar slides out of its place, its box goes [pastLeft], [pastRight], [pastBottom] and [pastTop] further (to
 * take the corners of a bar's or a sheet's screen edge off the screen), and as a [window] what is
 * behind only softens.
 */
data class BarGlass(
    val shown: Float = 1f,
    val moved: Offset = Offset.Zero,
    val pastLeft: Dp = 0.dp,
    val pastRight: Dp = 0.dp,
    val window: Boolean = false,
    val pastBottom: Dp = 0.dp,
    val pastTop: Dp = 0.dp,
)

/** [rememberFrost] for a bar, as [glass] says. */
@Composable
fun rememberFrost(corner: Dp, glass: BarGlass): Modifier {
    if (Pc.disableLiquidGlass || LocalSolidPanels.current) return Modifier
    val backdrops = LocalBackdrops.current ?: return Modifier
    val key = remember { Any() }
    val density = LocalDensity.current
    // the blur grows and fades with the panel — pushed synchronously on layout for zero-frame delay
    val look = LocalPanelLook.current
    val lookNow = androidx.compose.runtime.rememberUpdatedState(look)
    val glassNow = androidx.compose.runtime.rememberUpdatedState(glass)
    val boxRef = remember { arrayOfNulls<FloatArray>(1) }
    val screenRectRef = remember { arrayOfNulls<Rect>(1) }
    val cornerPx = with(density) { corner.toPx() }

    fun pushFrostNow() {
        val curLook = lookNow.value
        val curGlass = glassNow.value
        val effAlpha = curLook.alpha * curGlass.shown
        if (effAlpha <= 0.001f) {
            backdrops.remove(key)
            return
        }
        val morph = curLook.morph
        val sRect = screenRectRef[0]
        if (morph != null && !morph.isSettled && sRect != null) {
            val region = morph.projectBackdrop(
                targetScreenRect = sRect,
                targetCornerPx = cornerPx,
                density = density.density,
                backdrops = backdrops,
                alpha = effAlpha,
            )
            backdrops.put(key, region, curGlass.window)
            return
        }
        boxRef[0]?.let { (x0, y0, x1, y1, cPx) ->
            val (px, py) = curLook.pivot.x to curLook.pivot.y
            val sx = curLook.scaleX
            val sy = curLook.scaleY
            val dx = curGlass.moved.x
            val dy = curGlass.moved.y
            val rx0 = px + (x0 + dx - px) * sx + curLook.shift.x
            val ry0 = py + (y0 + dy - py) * sy + curLook.shift.y
            val rx1 = px + (x1 + dx - px) * sx + curLook.shift.x
            val ry1 = py + (y1 + dy - py) * sy + curLook.shift.y
            val maxR = (minOf(rx1 - rx0, ry1 - ry0) * 0.5f).coerceAtLeast(0f)
            val region = floatArrayOf(rx0, ry0, rx1, ry1, (cPx * minOf(sx, sy)).coerceIn(0f, maxR), effAlpha)
            backdrops.put(key, region, curGlass.window)
        }
    }

    DisposableEffect(backdrops) { onDispose { backdrops.remove(key) } }
    SideEffect { pushFrostNow() }
    return Modifier.onGloballyPositioned { c ->
        val drawn = c.boundsInWindow()
        val rootOnScreen = c.positionOnScreen() - c.positionInWindow()
        screenRectRef[0] = Rect(
            rootOnScreen.x + drawn.left,
            rootOnScreen.y + drawn.top,
            rootOnScreen.x + drawn.right,
            rootOnScreen.y + drawn.bottom,
        )
        val curLook = lookNow.value
        val curGlass = glassNow.value
        val at = backdrops.onCanvas(rootOnScreen + drawn.topLeft)
        val lsx = curLook.scaleX.takeIf { it > 0.05f } ?: 1f
        val lsy = curLook.scaleY.takeIf { it > 0.05f } ?: 1f
        val ux = if (curLook.pivot == Offset.Zero && lsx == 1f) at.x - curLook.shift.x else curLook.pivot.x + ((at.x - curLook.shift.x) - curLook.pivot.x) / lsx
        val uy = if (curLook.pivot == Offset.Zero && lsy == 1f) at.y - curLook.shift.y else curLook.pivot.y + ((at.y - curLook.shift.y) - curLook.pivot.y) / lsy
        val (left, right) = with(density) { curGlass.pastLeft.toPx() to curGlass.pastRight.toPx() }
        val (below, above) = with(density) { curGlass.pastBottom.toPx() to curGlass.pastTop.toPx() }
        val w = kotlin.math.round(drawn.width / lsx).toInt().coerceAtLeast(1)
        val h = kotlin.math.round(drawn.height / lsy).toInt().coerceAtLeast(1)
        boxRef[0] = frostBox(Offset(ux, uy), w, h, left, right, below, cornerPx, above)
        pushFrostNow()
    }
}

/**
 * Where the canvas's corner is on the screen (pixels): the corner of the window's content
 * ([contentOnScreen]), moved in by what the interface keeps [clear] of. The content's, not the
 * window's: in a window of its own or a split screen the window's frame holds a caption bar above
 * the content, so the frame's corner is that much higher than the canvas's.
 */
internal fun canvasCorner(contentOnScreen: Offset, clear: Clearance): Offset = contentOnScreen + clear.corner

/**
 * The frosted box (x0, y0, x1, y1 and its corners' radius, canvas pixels) of a node [width] by
 * [height] at [onCanvas], [left], [right], [below] and [above] further out than it.
 */
internal fun frostBox(onCanvas: Offset, width: Int, height: Int, left: Float, right: Float, below: Float, corner: Float, above: Float = 0f): FloatArray =
    floatArrayOf(onCanvas.x - left, onCanvas.y - above, onCanvas.x + width + right, onCanvas.y + height + below, corner)


/**
 * How solid a panel's frost is: as the interface has it ([frost], what is behind showing through blurred), or wholly
 * [solid]. Only the canvas blurs behind the frost: a window or a bar under a panel would show through it sharp, so a
 * panel that may lie over one (a floating window, or any panel while the panels float) hides it entirely.
 */
internal fun frostAlpha(frost: Float, solid: Boolean): Float = if (solid) 1f else frost

/**
 * Whether every panel is drawn solid: while the panels float (a plugin lays them out), a window lies over the bars and
 * other windows and a panel over a window, and only the canvas blurs behind the frost.
 */
val LocalSolidPanels = androidx.compose.runtime.staticCompositionLocalOf { false }

/** The side of a popover its arrow sticks out of, pointing at its button; or none. */
enum class ArrowSide { TOP, BOTTOM, LEFT, RIGHT, NONE }

/**
 * Where the panel opening now hangs from a button Edit layout moved: the side its arrow is on, and how
 * far along that side its tip is (the panel's own dp). The panel's own popover takes it in place of
 * an arrow up from under the top bar; nothing that opens inside it does.
 */
class Hang(val side: ArrowSide, val arrow: Dp)

/** The hang of the panel opening now, while Edit layout moved its button. */
val LocalHang = staticCompositionLocalOf<Hang?> { null }

/**
 * A panel floating in a window of its own (every panel may, while a plugin lets it): how wide and tall the window lays it
 * out (its own dp), and what its strip and corner do. The panel's own popover draws as that window, with no arrow and a
 * strip over it; nothing that opens inside it does.
 */
class FloatWindow(val width: Dp, val height: Dp, val frame: FloatingFrame, val sizable: Boolean)

/** The window the panel showing now floats in, if it does. */
val LocalFloat = staticCompositionLocalOf<FloatWindow?> { null }

/**
 * A panel hanging from the top bar, with an arrow pointing up at its button: [arrowX] is the tip's
 * distance from the panel's left edge (from its top, for an arrow on the [side]). [popoverPlace]
 * finds where it goes. Without a [fill] of its own it is frosted over the canvas: translucent,
 * with what is behind it blurred. [width] is the body's: a side arrow adds to it. Hanging from a
 * button Edit layout moved ([LocalHang]), an arrow that would point up points at it instead.
 */
@Composable
fun Popover(
    width: Dp,
    arrowX: Dp,
    modifier: Modifier = Modifier,
    fill: Color? = null,
    corner: Dp = Pc.PopoverCorner,
    side: ArrowSide = ArrowSide.TOP,
    content: @Composable ColumnScope.() -> Unit,
) {
    val hang = LocalHang.current?.takeIf { side == ArrowSide.TOP }
    val float = LocalFloat.current?.takeIf { side == ArrowSide.TOP }
    androidx.compose.runtime.CompositionLocalProvider(LocalHang provides null, LocalFloat provides null) {
        if (float != null) {
            // floating: as big as its window, its strip over it and the room for its corner under it
            PopoverBody(float.width, 0.dp, modifier.height(float.height), fill, corner, ArrowSide.NONE, window = true) {
                FloatingTop(float.frame)
                androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxWidth()) {
                    Column(Modifier.fillMaxSize(), content = content)
                }
                if (float.sizable) FloatingBottom(float.frame)
            }
        } else {
            val fluidTop = LocalLiquidMorph.current?.hasAnchor == true && hang == null && side == ArrowSide.TOP
            val useSide = if (fluidTop) ArrowSide.NONE else (hang?.side ?: side)
            val useCorner = if (fluidTop) 24.dp else corner
            PopoverBody(width, hang?.arrow ?: arrowX, modifier, fill, useCorner, useSide, content = content)
        }
    }
}

@Composable
private fun PopoverBody(
    width: Dp,
    arrowX: Dp,
    modifier: Modifier,
    fill: Color?,
    corner: Dp,
    side: ArrowSide,
    window: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val backdrops = LocalBackdrops.current.takeIf { fill == null && Pc.PopoverFrost.alpha < 1f }
    // frosted; a floating window, which may lie over the bars and other windows (only the canvas
    // blurs behind the frost), solid so what is under it doesn't read through
    val solid = window || LocalSolidPanels.current
    val frosted = Pc.PopoverFrost.copy(alpha = frostAlpha(Pc.PopoverFrost.alpha, solid))
    val paint = fill ?: if (backdrops != null) frosted else Pc.PopoverFill
    val key = remember { Any() }
    val density = LocalDensity.current
    // the blur grows and fades with the panel: its body as drawn (already grown), and how much
    // it shows
    val look = LocalPanelLook.current
    val lookNow = androidx.compose.runtime.rememberUpdatedState(look)
    val bodyRef = remember { arrayOfNulls<FloatArray>(1) }
    val fullBoxRef = remember { arrayOfNulls<FloatArray>(1) }
    val bodyScreenRectRef = remember { arrayOfNulls<Rect>(1) }
    val cornerPx = with(density) { corner.toPx() }
    val jellyGroup = LocalJellyPanelGroup.current
    val jellyController = LocalHoldDragMenu.current
    val jellySpring = remember(jellyController, jellyGroup) {
        if (jellyController != null && jellyGroup != null) jellyController.springFor(jellyGroup) else null
    }
    val baseBackdropRef = remember { arrayOfNulls<FloatArray>(1) }
    fun applyJellyBackdrop(region: FloatArray): FloatArray {
        val sp = jellySpring ?: return region
        val fb = fullBoxRef[0] ?: return region
        val t = computeJellyTransform(
            px = sp.animX.value,
            py = sp.animY.value,
            density = density.density,
            strength = sp.strength,
            pivotY = sp.pivotY,
        )
        if (!t.active) return region
        val pivX = fb[0] + (fb[2] - fb[0]) * t.pivFracX
        val pivY = fb[1] + (fb[3] - fb[1]) * t.pivFracY
        val rx0 = pivX + (region[0] - pivX) * t.sx + t.tx
        val ry0 = pivY + (region[1] - pivY) * t.sy + t.ty
        val rx1 = pivX + (region[2] - pivX) * t.sx + t.tx
        val ry1 = pivY + (region[3] - pivY) * t.sy + t.ty
        val maxR = (minOf(rx1 - rx0, ry1 - ry0) * 0.5f).coerceAtLeast(0f)
        val nr = (region[4] * minOf(t.sx, t.sy)).coerceIn(0f, maxR)
        return floatArrayOf(rx0, ry0, rx1, ry1, nr, region[5])
    }
    fun pushBodyBackdropNow() {
        val bd = backdrops ?: return
        val curLook = lookNow.value
        if (curLook.alpha <= 0.001f) {
            baseBackdropRef[0] = null
            bd.remove(key)
            return
        }
        val morph = curLook.morph
        if (morph != null && !morph.isSettled) {
            val effTarget = bodyScreenRectRef[0] ?: morph.anchor?.screenRect
            if (effTarget != null) {
                val region = morph.projectBackdrop(
                    targetScreenRect = effTarget,
                    targetCornerPx = cornerPx,
                    density = density.density,
                    backdrops = bd,
                    alpha = curLook.alpha,
                )
                baseBackdropRef[0] = region
                bd.put(key, applyJellyBackdrop(region))
                return
            }
        }
        bodyRef[0]?.let { base ->
            val sx = curLook.scaleX
            val sy = curLook.scaleY
            val px = curLook.pivot.x
            val py = curLook.pivot.y
            val rx0 = px + (base[0] - px) * sx + curLook.shift.x
            val ry0 = py + (base[1] - py) * sy + curLook.shift.y
            val rx1 = px + (base[2] - px) * sx + curLook.shift.x
            val ry1 = py + (base[3] - py) * sy + curLook.shift.y
            val maxR = (minOf(rx1 - rx0, ry1 - ry0) * 0.5f).coerceAtLeast(0f)
            val region = floatArrayOf(rx0, ry0, rx1, ry1, (base[4] * minOf(sx, sy)).coerceIn(0f, maxR), curLook.alpha)
            baseBackdropRef[0] = region
            bd.put(key, applyJellyBackdrop(region))
        }
    }
    if (backdrops != null) {
        DisposableEffect(backdrops) {
            onDispose {
                baseBackdropRef[0] = null
                backdrops.remove(key)
            }
        }
        SideEffect { pushBodyBackdropNow() }
    }
    val frost = if (backdrops == null) {
        Modifier
    } else {
        Modifier.onGloballyPositioned { c ->
            val posOnScreen = c.positionOnScreen()
            val (arrowH, radius) = with(density) { Pc.ArrowHeight.toPx() to corner.toPx() }
            val (l, t, r) = Triple(if (side == ArrowSide.LEFT) arrowH else 0f, if (side == ArrowSide.TOP) arrowH else 0f, if (side == ArrowSide.RIGHT) arrowH else 0f)
            val b = if (side == ArrowSide.BOTTOM) arrowH else 0f
            bodyScreenRectRef[0] = Rect(
                posOnScreen.x + l,
                posOnScreen.y + t,
                posOnScreen.x + c.size.width - r,
                posOnScreen.y + c.size.height - b,
            )
            val at = backdrops.onCanvas(posOnScreen)
            fullBoxRef[0] = floatArrayOf(at.x, at.y, at.x + c.size.width.toFloat(), at.y + c.size.height.toFloat())
            bodyRef[0] = floatArrayOf(at.x + l, at.y + t, at.x + (c.size.width - r), at.y + (c.size.height - b), radius)
            pushBodyBackdropNow()
        }
    }
    val jellySync = if (backdrops != null && jellySpring != null) {
        Modifier.drawWithContent {
            val base = baseBackdropRef[0]
            if (base != null) {
                backdrops.put(key, applyJellyBackdrop(base))
            }
            drawContent()
        }
    } else {
        Modifier
    }
    val sideways = side == ArrowSide.LEFT || side == ArrowSide.RIGHT
    val morphing = look.morph?.let { !it.isSettled } == true
    Box(
        modifier.width(if (sideways) width + Pc.ArrowHeight else width).then(frost).then(jellySync).drawBehind {
            if (morphing) return@drawBehind
            val arrowH = Pc.ArrowHeight.toPx()
            val at = arrowX.toPx()
            val half = arrowH
            val tip = 2.dp.toPx()
            val radius = CornerRadius(corner.toPx())
            // a corner the arrow comes near is rounded less, so that the arrow rises from a
            // straight edge rather than hanging over the curve (at a small interface size, or a
            // button near the screen's edge)
            val near = { from: Float -> CornerRadius((from - half - tip).coerceIn(0f, corner.toPx())) }
            val outline = Path().apply {
                when (side) {
                    ArrowSide.TOP -> {
                        addRoundRect(RoundRect(0f, arrowH, size.width, size.height, near(at), near(size.width - at), radius, radius))
                        moveTo(at - half - tip, arrowH + 0.5f)
                        lineTo(at - tip, tip)
                        quadraticTo(at, 0f, at + tip, tip)
                        lineTo(at + half + tip, arrowH + 0.5f)
                        close()
                    }
                    ArrowSide.BOTTOM -> {
                        val h = size.height
                        addRoundRect(RoundRect(0f, 0f, size.width, h - arrowH, radius, radius, near(size.width - at), near(at)))
                        moveTo(at - half - tip, h - arrowH - 0.5f)
                        lineTo(at - tip, h - tip)
                        quadraticTo(at, h, at + tip, h - tip)
                        lineTo(at + half + tip, h - arrowH - 0.5f)
                        close()
                    }
                    ArrowSide.LEFT -> {
                        addRoundRect(RoundRect(arrowH, 0f, size.width, size.height, near(at), radius, radius, near(size.height - at)))
                        moveTo(arrowH + 0.5f, at - half - tip)
                        lineTo(tip, at - tip)
                        quadraticTo(0f, at, tip, at + tip)
                        lineTo(arrowH + 0.5f, at + half + tip)
                        close()
                    }
                    ArrowSide.RIGHT -> {
                        val w = size.width
                        addRoundRect(RoundRect(0f, 0f, w - arrowH, size.height, radius, near(at), near(size.height - at), radius))
                        moveTo(w - arrowH - 0.5f, at - half - tip)
                        lineTo(w - tip, at - tip)
                        quadraticTo(w, at, w - tip, at + tip)
                        lineTo(w - arrowH - 0.5f, at + half + tip)
                        close()
                    }
                    ArrowSide.NONE -> addRoundRect(RoundRect(0f, 0f, size.width, size.height, radius))
                }
            }
            drawIntoCanvas { canvas ->
                val shadow = Paint().apply {
                    color = Pc.PopoverShadow.copy(alpha = Pc.PopoverShadow.alpha * (look.morph?.detailAlpha ?: 1f))
                    asFrameworkPaint().maskFilter = BlurMaskFilter(Pc.PopoverShadowRadius.toPx(), BlurMaskFilter.Blur.NORMAL)
                }
                // only around the panel: none of it shows through
                canvas.save()
                canvas.clipPath(outline, ClipOp.Difference)
                canvas.drawPath(outline, shadow)
                canvas.restore()
            }
            drawPath(outline, paint)
        },
    ) {
        val inset = when (side) {
            ArrowSide.TOP -> Modifier.padding(top = Pc.ArrowHeight)
            ArrowSide.BOTTOM -> Modifier.padding(bottom = Pc.ArrowHeight)
            ArrowSide.LEFT -> Modifier.padding(start = Pc.ArrowHeight)
            ArrowSide.RIGHT -> Modifier.padding(end = Pc.ArrowHeight)
            ArrowSide.NONE -> Modifier
        }
        val contentAlpha = look.contentAlpha
        val colMod = if (morphing) {
            inset.graphicsLayer { alpha = contentAlpha }.takingItsPresses()
        } else if (contentAlpha < 0.999f) {
            inset.clip(RoundedCornerShape(corner)).graphicsLayer { alpha = contentAlpha }.takingItsPresses()
        } else {
            inset.clip(RoundedCornerShape(corner)).takingItsPresses()
        }
        Column(colMod, content = content)
    }
}

/**
 * A panel's body keeps every press on it, as the original's do: one its rows and buttons leave (its
 * title bar's empty middle, say) does nothing, where it fell through to the canvas under the panel,
 * which closed it. Only the press is taken, after what lies on the body has seen it, so its rows'
 * taps, drags and scrolls go on as before (a second finger's press too, for a pinch).
 */
internal fun Modifier.takingItsPresses(): Modifier = pointerInput(Unit) {
    awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() }
}

/** Where a popover [width] wide goes on a screen [screenWidth] wide: its left edge and arrow tip. */
data class PopoverPlace(val left: Dp, val arrowX: Dp)

/**
 * A popover is centred on its button (the tip sits [Pc.ArrowShift] right of the button's centre)
 * and kept [Pc.PopoverGap] inside the screen, and at least [minLeft] from its left edge (clear of
 * the side bar). In a window too narrow for all that (split screen) it goes in the window's middle
 * and over the side bar: what runs off the edge can't be reached.
 */
fun popoverPlace(width: Dp, buttonCentreX: Dp, screenWidth: Dp, minLeft: Dp = Pc.PopoverGap, minRight: Dp = Pc.PopoverGap): PopoverPlace {
    val tip = buttonCentreX + Pc.ArrowShift
    val furthest = screenWidth - minRight - width
    val left = if (furthest >= minLeft) (tip - width / 2).coerceIn(minLeft, furthest) else ((screenWidth - width) / 2).coerceAtLeast(0.dp)
    return PopoverPlace(left, tip - left)
}

@Composable
fun Popover(
    width: Dp,
    modifier: Modifier = Modifier,
    fill: Color? = null,
    corner: Dp = Pc.PopoverCorner,
    content: @Composable ColumnScope.() -> Unit,
) = Popover(width, 0.dp, modifier, fill, corner, ArrowSide.NONE, content)

/**
 * Unified Liquid Glass surface for dropdown menus (Brush library, Layers, Colors, Actions, etc.).
 * Uses live WGSL refraction via [rememberFrost] plus a clean translucent sheen without hard borders.
 */
private const val MENU_LIQUID_GLASS_AGSL = """
uniform shader img;
uniform float2 uSize;
uniform float uRadius;
uniform float uDensity;
uniform float uIsLight;
uniform float2 uTexSize;
uniform float2 uMenuOriginInTex;
uniform float2 uMenuSizeInTex;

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

half4 sampleAt(float2 q) {
    float2 norm = q / max(uSize, float2(1.0));
    float2 texPos = uMenuOriginInTex + norm * uMenuSizeInTex;
    texPos = clamp(texPos, float2(0.5), max(uTexSize - float2(0.5), float2(0.5)));
    return img.eval(texPos);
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

    // 13-tap Gaussian blur (~4.0 dp) so panel text behind stays diffused while curved refraction pops
    float s = max(0.75 * uDensity, 0.75);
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
    float finalAlpha = coverage * imgAlpha;
    if (finalAlpha <= 0.001) {
        return half4(0.0);
    }

    float3 rgb = float3(acc.rgb) / max(imgAlpha, 0.001);

    // Keep underlying colors vibrant as they diffuse through the frosted glass
    float luma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
    float satBoost = mix(1.22, 1.16, uIsLight);
    rgb = clamp(mix(float3(luma), rgb, satBoost), float3(0.0), float3(1.0));

    // Frosted slate-dark tint (dark) / richer frosted milky-white tint (light)
    float3 tintRgb = mix(float3(0.08, 0.085, 0.105), float3(0.965, 0.972, 0.985), uIsLight);
    float tintAmt = mix(0.34, 0.44, uIsLight);
    rgb = mix(rgb, tintRgb, tintAmt);

    // Readability & frost diffusion guard on high-contrast backgrounds
    float postLuma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
    if (uIsLight < 0.5) {
        float glare = smoothstep(0.62, 0.95, postLuma);
        rgb = mix(rgb, float3(0.08, 0.085, 0.105), glare * 0.22);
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

private data class MenuBackdropCapture(
    val bitmap: android.graphics.Bitmap,
    val shader: android.graphics.BitmapShader,
    val srcLeft: Int,
    val srcTop: Int,
    val srcWidth: Int,
    val srcHeight: Int,
)

private fun findActivity(context: android.content.Context): android.app.Activity? {
    var c = context
    while (c is android.content.ContextWrapper) {
        if (c is android.app.Activity) return c
        c = c.baseContext
    }
    return null
}

private fun findSurfaceView(v: android.view.View): android.view.SurfaceView? {
    if (v is android.view.SurfaceView && v.isAttachedToWindow && v.width > 0 && v.height > 0 && v.holder.surface.isValid) {
        return v
    }
    if (v is android.view.ViewGroup) {
        for (i in 0 until v.childCount) {
            findSurfaceView(v.getChildAt(i))?.let { return it }
        }
    }
    return null
}

@androidx.compose.runtime.Composable
internal fun androidx.compose.ui.Modifier.liquidGlassMenu(
    corner: androidx.compose.ui.unit.Dp = 20.dp,
    overPanel: Boolean = false,
): androidx.compose.ui.Modifier {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(corner)
    if (Pc.disableLiquidGlass) {
        val fill = if (overPanel) Pc.GlassMenuOverPanel else Pc.MenuFill
        return this.clip(shape).drawBehind { drawRect(fill) }
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val activity = remember(context) { findActivity(context) }
    val inMenuLayer = LocalInMenuLayer.current
    val isLight = Pc.light
    val useAgsl = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU && activity != null && !inMenuLayer

    var capture by remember { mutableStateOf<MenuBackdropCapture?>(null) }
    var menuWinRect by remember { mutableStateOf<FloatArray?>(null) }
    val lastKey = remember { arrayOf<String?>(null) }
    val inFlight = remember { booleanArrayOf(false) }
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    val runtimeShader = remember {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            android.graphics.RuntimeShader(MENU_LIQUID_GLASS_AGSL)
        } else {
            null
        }
    }
    val shaderPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
    }

    val pendingRect = remember { arrayOfNulls<FloatArray>(1) }
    val captureMod = if (useAgsl && activity != null) {
        androidx.compose.ui.Modifier.onGloballyPositioned { c ->
            if (!c.isAttached) return@onGloballyPositioned
            val drawn = c.boundsInWindow()
            if (drawn.width < 2f || drawn.height < 2f) return@onGloballyPositioned
            val rootOnScreen = c.positionOnScreen() - c.positionInWindow()
            val screenLeft = rootOnScreen.x + drawn.left
            val screenTop = rootOnScreen.y + drawn.top
            val win = activity.window ?: return@onGloballyPositioned
            val decor = win.decorView
            if (decor.width <= 0 || decor.height <= 0 || decor.windowToken == null) return@onGloballyPositioned
            val winLoc = IntArray(2)
            decor.getLocationOnScreen(winLoc)
            val left = screenLeft - winLoc[0]
            val top = screenTop - winLoc[1]
            val w = drawn.width
            val h = drawn.height
            menuWinRect = floatArrayOf(left, top, w, h)

            fun requestComposite(rLeft: Float, rTop: Float, rW: Float, rH: Float) {
                val key = "${(rLeft / 2f).toInt()},${(rTop / 2f).toInt()},${(rW / 2f).toInt()},${(rH / 2f).toInt()}"
                if (key == lastKey[0]) return
                if (inFlight[0]) {
                    pendingRect[0] = floatArrayOf(rLeft, rTop, rW, rH)
                    return
                }
                lastKey[0] = key
                val d = decor.resources.displayMetrics.density
                val pad = (32f * d).toInt()
                val sx0 = (rLeft.toInt() - pad).coerceIn(0, decor.width - 1)
                val sy0 = (rTop.toInt() - pad).coerceIn(0, decor.height - 1)
                val sx1 = ((rLeft + rW).toInt() + pad).coerceIn(sx0 + 1, decor.width)
                val sy1 = ((rTop + rH).toInt() + pad).coerceIn(sy0 + 1, decor.height)
                val sw = sx1 - sx0
                val sh = sy1 - sy0
                if (sw < 2 || sh < 2) return

                val bmpW = (sw * 0.5f).toInt().coerceAtLeast(2)
                val bmpH = (sh * 0.5f).toInt().coerceAtLeast(2)
                val blurRadius = if (overPanel) {
                    (4.4f * d).toInt().coerceIn(5, 13)
                } else {
                    (3.4f * d).toInt().coerceIn(4, 10)
                }

                fun finishCapture(finalBmp: android.graphics.Bitmap?) {
                    inFlight[0] = false
                    if (finalBmp != null) {
                        blurBackdropBitmap(finalBmp, blurRadius)
                        val shdr = android.graphics.BitmapShader(
                            finalBmp,
                            android.graphics.Shader.TileMode.CLAMP,
                            android.graphics.Shader.TileMode.CLAMP,
                        )
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                            shdr.filterMode = android.graphics.BitmapShader.FILTER_MODE_LINEAR
                        }
                        capture = MenuBackdropCapture(finalBmp, shdr, sx0, sy0, sw, sh)
                    }
                    val next = pendingRect[0]
                    if (next != null) {
                        pendingRect[0] = null
                        requestComposite(next[0], next[1], next[2], next[3])
                    }
                }

                val sv = findSurfaceView(decor)
                val bmpUi = android.graphics.Bitmap.createBitmap(bmpW, bmpH, android.graphics.Bitmap.Config.ARGB_8888)
                inFlight[0] = true

                if (sv != null) {
                    val svLoc = IntArray(2)
                    sv.getLocationOnScreen(svLoc)
                    val svOffX = svLoc[0] - winLoc[0]
                    val svOffY = svLoc[1] - winLoc[1]
                    val svX0 = (sx0 - svOffX).coerceIn(0, sv.width - 1)
                    val svY0 = (sy0 - svOffY).coerceIn(0, sv.height - 1)
                    val svX1 = (sx1 - svOffX).coerceIn(svX0 + 1, sv.width)
                    val svY1 = (sy1 - svOffY).coerceIn(svY0 + 1, sv.height)
                    val svW = svX1 - svX0
                    val svH = svY1 - svY0
                    val bmpSv = android.graphics.Bitmap.createBitmap(
                        (svW * 0.5f).toInt().coerceAtLeast(1),
                        (svH * 0.5f).toInt().coerceAtLeast(1),
                        android.graphics.Bitmap.Config.ARGB_8888,
                    )
                    runCatching {
                        android.view.PixelCopy.request(
                            sv,
                            android.graphics.Rect(svX0, svY0, svX1, svY1),
                            bmpSv,
                            { svRes ->
                                runCatching {
                                    android.view.PixelCopy.request(
                                        win,
                                        android.graphics.Rect(sx0, sy0, sx1, sy1),
                                        bmpUi,
                                        { winRes ->
                                            if (svRes == android.view.PixelCopy.SUCCESS && winRes == android.view.PixelCopy.SUCCESS) {
                                                val bmpFinal = android.graphics.Bitmap.createBitmap(bmpW, bmpH, android.graphics.Bitmap.Config.ARGB_8888)
                                                val canvas = android.graphics.Canvas(bmpFinal)
                                                canvas.drawColor(if (isLight) 0xFFF0F0F0.toInt() else 0xFF141416.toInt())
                                                val scX = bmpW.toFloat() / sw.coerceAtLeast(1)
                                                val scY = bmpH.toFloat() / sh.coerceAtLeast(1)
                                                val dst = android.graphics.RectF(
                                                    (svX0 + svOffX - sx0) * scX,
                                                    (svY0 + svOffY - sy0) * scY,
                                                    (svX1 + svOffX - sx0) * scX,
                                                    (svY1 + svOffY - sy0) * scY,
                                                )
                                                val p = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
                                                canvas.drawBitmap(bmpSv, null, dst, p)
                                                canvas.drawBitmap(bmpUi, 0f, 0f, null)
                                                bmpSv.recycle()
                                                bmpUi.recycle()
                                                finishCapture(bmpFinal)
                                            } else if (winRes == android.view.PixelCopy.SUCCESS) {
                                                bmpSv.recycle()
                                                finishCapture(bmpUi)
                                            } else {
                                                bmpSv.recycle()
                                                bmpUi.recycle()
                                                finishCapture(null)
                                            }
                                        },
                                        mainHandler,
                                    )
                                }.onFailure {
                                    bmpSv.recycle()
                                    bmpUi.recycle()
                                    finishCapture(null)
                                }
                            },
                            mainHandler,
                        )
                    }.onFailure {
                        bmpSv.recycle()
                        bmpUi.recycle()
                        finishCapture(null)
                    }
                } else {
                    runCatching {
                        android.view.PixelCopy.request(
                            win,
                            android.graphics.Rect(sx0, sy0, sx1, sy1),
                            bmpUi,
                            { winRes ->
                                if (winRes == android.view.PixelCopy.SUCCESS) {
                                    finishCapture(bmpUi)
                                } else {
                                    bmpUi.recycle()
                                    finishCapture(null)
                                }
                            },
                            mainHandler,
                        )
                    }.onFailure {
                        bmpUi.recycle()
                        finishCapture(null)
                    }
                }
            }

            requestComposite(left, top, w, h)
        }
    } else {
        androidx.compose.ui.Modifier
    }
    val sheen = androidx.compose.ui.graphics.Brush.linearGradient(
        listOf(
            androidx.compose.ui.graphics.Color.White.copy(alpha = if (isLight) 0.28f else 0.16f),
            androidx.compose.ui.graphics.Color.Transparent,
            androidx.compose.ui.graphics.Color.White.copy(alpha = if (isLight) 0.10f else 0.06f),
        ),
    )

    return this
        .then(if (!useAgsl) rememberFrost(corner) else androidx.compose.ui.Modifier)
        .then(captureMod)
        .clip(shape)
        .drawBehind {
            val cap = capture
            val rect = menuWinRect
            if (useAgsl && cap != null && rect != null && runtimeShader != null &&
                android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
            ) {
                val scaleX = cap.bitmap.width.toFloat() / cap.srcWidth.coerceAtLeast(1)
                val scaleY = cap.bitmap.height.toFloat() / cap.srcHeight.coerceAtLeast(1)
                val originX = (rect[0] - cap.srcLeft) * scaleX
                val originY = (rect[1] - cap.srcTop) * scaleY
                val sizeInTexX = rect[2] * scaleX
                val sizeInTexY = rect[3] * scaleY

                runtimeShader.setInputShader("img", cap.shader)
                runtimeShader.setFloatUniform("uSize", size.width, size.height)
                runtimeShader.setFloatUniform("uRadius", corner.toPx())
                runtimeShader.setFloatUniform("uDensity", this.density)
                runtimeShader.setFloatUniform("uIsLight", if (isLight) 1f else 0f)
                runtimeShader.setFloatUniform("uTexSize", cap.bitmap.width.toFloat(), cap.bitmap.height.toFloat())
                runtimeShader.setFloatUniform("uMenuOriginInTex", originX, originY)
                runtimeShader.setFloatUniform("uMenuSizeInTex", sizeInTexX, sizeInTexY)
                shaderPaint.shader = runtimeShader
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, shaderPaint)
                }
            } else {
                val fallback = if (overPanel) {
                    if (isLight) androidx.compose.ui.graphics.Color(0x6CECECF2) else androidx.compose.ui.graphics.Color(0x70202026)
                } else {
                    if (isLight) androidx.compose.ui.graphics.Color(0x28FFFFFF) else androidx.compose.ui.graphics.Color(0x281C1C20)
                }
                drawRect(fallback)
                drawRect(sheen)
            }
        }
}

/** Fast O(W*H) 3-pass premultiplied ARGB box blur: preserves alpha=0 over the canvas so WGSL frost shows through! */
private fun blurBackdropBitmap(bmp: android.graphics.Bitmap, radius: Int) {
    val r = radius.coerceIn(1, 24)
    val w = bmp.width
    val h = bmp.height
    if (w < 3 || h < 3) return
    val n = w * h
    val pix = IntArray(n)
    bmp.getPixels(pix, 0, w, 0, 0, w, h)
    var a0 = IntArray(n)
    var r0 = IntArray(n)
    var g0 = IntArray(n)
    var b0 = IntArray(n)
    var a1 = IntArray(n)
    var r1 = IntArray(n)
    var g1 = IntArray(n)
    var b1 = IntArray(n)
    for (i in 0 until n) {
        val c = pix[i]
        val a = (c ushr 24) and 0xFF
        a0[i] = a
        if (a > 0) {
            r0[i] = (((c ushr 16) and 0xFF) * a + 127) / 255
            g0[i] = (((c ushr 8) and 0xFF) * a + 127) / 255
            b0[i] = ((c and 0xFF) * a + 127) / 255
        }
    }
    val div = r * 2 + 1
    val half = div ushr 1
    repeat(3) {
        for (y in 0 until h) {
            val row = y * w
            var sA = 0
            var sR = 0
            var sG = 0
            var sB = 0
            for (k in -r..r) {
                val idx = row + k.coerceIn(0, w - 1)
                sA += a0[idx]; sR += r0[idx]; sG += g0[idx]; sB += b0[idx]
            }
            for (x in 0 until w) {
                val dst = row + x
                a1[dst] = (sA + half) / div
                r1[dst] = (sR + half) / div
                g1[dst] = (sG + half) / div
                b1[dst] = (sB + half) / div
                val add = row + (x + r + 1).coerceAtMost(w - 1)
                val rem = row + (x - r).coerceAtLeast(0)
                sA += a0[add] - a0[rem]
                sR += r0[add] - r0[rem]
                sG += g0[add] - g0[rem]
                sB += b0[add] - b0[rem]
            }
        }
        for (x in 0 until w) {
            var sA = 0
            var sR = 0
            var sG = 0
            var sB = 0
            for (k in -r..r) {
                val idx = k.coerceIn(0, h - 1) * w + x
                sA += a1[idx]; sR += r1[idx]; sG += g1[idx]; sB += b1[idx]
            }
            for (y in 0 until h) {
                val dst = y * w + x
                a0[dst] = (sA + half) / div
                r0[dst] = (sR + half) / div
                g0[dst] = (sG + half) / div
                b0[dst] = (sB + half) / div
                val add = (y + r + 1).coerceAtMost(h - 1) * w + x
                val rem = (y - r).coerceAtLeast(0) * w + x
                sA += a1[add] - a1[rem]
                sR += r1[add] - r1[rem]
                sG += g1[add] - g1[rem]
                sB += b1[add] - b1[rem]
            }
        }
    }
    for (i in 0 until n) {
        val a = a0[i].coerceIn(0, 255)
        if (a == 0) {
            pix[i] = 0
        } else {
            val hA = a ushr 1
            val ur = ((r0[i] * 255 + hA) / a).coerceIn(0, 255)
            val ug = ((g0[i] * 255 + hA) / a).coerceIn(0, 255)
            val ub = ((b0[i] * 255 + hA) / a).coerceIn(0, 255)
            pix[i] = (a shl 24) or (ur shl 16) or (ug shl 8) or ub
        }
    }
    bmp.setPixels(pix, 0, w, 0, 0, w, h)
}
