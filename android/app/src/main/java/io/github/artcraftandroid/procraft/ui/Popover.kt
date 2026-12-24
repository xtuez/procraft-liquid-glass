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

    private fun sendAll() = send(regions.values.flatMap { it.asList() }, windows.values.flatMap { it.asList() })

    fun put(key: Any, region: FloatArray, window: Boolean = false) {
        val into = if (window) windows else regions
        if (into[key]?.contentEquals(region) == true) return
        into[key] = region
        sendAll()
    }

    fun remove(key: Any) {
        if (regions.remove(key) == null && windows.remove(key) == null) return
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
    // the blur grows and fades with the panel
    val look = LocalPanelLook.current
    var box by remember { mutableStateOf<FloatArray?>(null) }
    var screenRect by remember { mutableStateOf<Rect?>(null) }
    DisposableEffect(backdrops) { onDispose { backdrops.remove(key) } }
    val placed = box
    val sRect = screenRect
    SideEffect {
        val effAlpha = look.alpha * glass.shown
        if (effAlpha <= 0.001f) {
            backdrops.remove(key)
            return@SideEffect
        }
        val morph = look.morph
        if (morph != null && !morph.isSettled && sRect != null) {
            val region = morph.projectBackdrop(
                targetScreenRect = sRect,
                targetCornerPx = with(density) { corner.toPx() },
                density = density.density,
                backdrops = backdrops,
                alpha = effAlpha,
            )
            backdrops.put(key, region, glass.window)
            return@SideEffect
        }
        placed?.let { (x0, y0, x1, y1, cornerPx) ->
            val (px, py) = look.pivot.x to look.pivot.y
            val sx = look.scaleX
            val sy = look.scaleY
            val dx = glass.moved.x
            val dy = glass.moved.y
            val rx0 = px + (x0 + dx - px) * sx + look.shift.x
            val ry0 = py + (y0 + dy - py) * sy + look.shift.y
            val rx1 = px + (x1 + dx - px) * sx + look.shift.x
            val ry1 = py + (y1 + dy - py) * sy + look.shift.y
            val maxR = (minOf(rx1 - rx0, ry1 - ry0) * 0.5f).coerceAtLeast(0f)
            val region = floatArrayOf(rx0, ry0, rx1, ry1, (cornerPx * minOf(sx, sy)).coerceIn(0f, maxR), effAlpha)
            backdrops.put(key, region, glass.window)
        }
    }
    return Modifier.onGloballyPositioned { c ->
        val drawn = c.boundsInWindow()
        val rootOnScreen = c.positionOnScreen() - c.positionInWindow()
        screenRect = Rect(
            rootOnScreen.x + drawn.left,
            rootOnScreen.y + drawn.top,
            rootOnScreen.x + drawn.right,
            rootOnScreen.y + drawn.bottom,
        )
        val at = backdrops.onCanvas(rootOnScreen + drawn.topLeft)
        val lsx = look.scaleX.takeIf { it > 0.05f } ?: 1f
        val lsy = look.scaleY.takeIf { it > 0.05f } ?: 1f
        val ux = if (look.pivot == Offset.Zero && lsx == 1f) at.x - look.shift.x else look.pivot.x + ((at.x - look.shift.x) - look.pivot.x) / lsx
        val uy = if (look.pivot == Offset.Zero && lsy == 1f) at.y - look.shift.y else look.pivot.y + ((at.y - look.shift.y) - look.pivot.y) / lsy
        val (left, right) = with(density) { glass.pastLeft.toPx() to glass.pastRight.toPx() }
        val (below, above) = with(density) { glass.pastBottom.toPx() to glass.pastTop.toPx() }
        val w = kotlin.math.round(drawn.width / lsx).toInt().coerceAtLeast(1)
        val h = kotlin.math.round(drawn.height / lsy).toInt().coerceAtLeast(1)
        box = frostBox(Offset(ux, uy), w, h, left, right, below, with(density) { corner.toPx() }, above)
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
    var body by remember { mutableStateOf<FloatArray?>(null) }
    var fullBox by remember { mutableStateOf<FloatArray?>(null) }
    var bodyScreenRect by remember { mutableStateOf<Rect?>(null) }
    val jellyGroup = LocalJellyPanelGroup.current
    val jellyController = LocalHoldDragMenu.current
    val jellySpring = remember(jellyController, jellyGroup) {
        if (jellyController != null && jellyGroup != null) jellyController.springFor(jellyGroup) else null
    }
    val baseBackdropRef = remember { arrayOfNulls<FloatArray>(1) }
    fun applyJellyBackdrop(region: FloatArray): FloatArray {
        val sp = jellySpring ?: return region
        val fb = fullBox ?: return region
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
    if (backdrops != null) {
        DisposableEffect(backdrops) {
            onDispose {
                baseBackdropRef[0] = null
                backdrops.remove(key)
            }
        }
        val placed = body
        val sRect = bodyScreenRect
        SideEffect {
            if (look.alpha <= 0.001f) {
                baseBackdropRef[0] = null
                backdrops.remove(key)
                return@SideEffect
            }
            val morph = look.morph
            if (morph != null && !morph.isSettled) {
                val effTarget = sRect ?: morph.anchor?.screenRect
                if (effTarget != null) {
                    val region = morph.projectBackdrop(
                        targetScreenRect = effTarget,
                        targetCornerPx = with(density) { corner.toPx() },
                        density = density.density,
                        backdrops = backdrops,
                        alpha = look.alpha,
                    )
                    baseBackdropRef[0] = region
                    backdrops.put(key, applyJellyBackdrop(region))
                    return@SideEffect
                }
            }
            placed?.let { base ->
                val sx = look.scaleX
                val sy = look.scaleY
                val px = look.pivot.x
                val py = look.pivot.y
                val rx0 = px + (base[0] - px) * sx + look.shift.x
                val ry0 = py + (base[1] - py) * sy + look.shift.y
                val rx1 = px + (base[2] - px) * sx + look.shift.x
                val ry1 = py + (base[3] - py) * sy + look.shift.y
                val maxR = (minOf(rx1 - rx0, ry1 - ry0) * 0.5f).coerceAtLeast(0f)
                val region = floatArrayOf(rx0, ry0, rx1, ry1, (base[4] * minOf(sx, sy)).coerceIn(0f, maxR), look.alpha)
                baseBackdropRef[0] = region
                backdrops.put(key, applyJellyBackdrop(region))
            }
        }
    }
    val frost = if (backdrops == null) {
        Modifier
    } else {
        Modifier.onGloballyPositioned { c ->
            val posOnScreen = c.positionOnScreen()
            val (arrowH, radius) = with(density) { Pc.ArrowHeight.toPx() to corner.toPx() }
            val (l, t, r) = Triple(if (side == ArrowSide.LEFT) arrowH else 0f, if (side == ArrowSide.TOP) arrowH else 0f, if (side == ArrowSide.RIGHT) arrowH else 0f)
            val b = if (side == ArrowSide.BOTTOM) arrowH else 0f
            bodyScreenRect = Rect(
                posOnScreen.x + l,
                posOnScreen.y + t,
                posOnScreen.x + c.size.width - r,
                posOnScreen.y + c.size.height - b,
            )
            val at = backdrops.onCanvas(posOnScreen)
            fullBox = floatArrayOf(at.x, at.y, at.x + c.size.width.toFloat(), at.y + c.size.height.toFloat())
            body = floatArrayOf(at.x + l, at.y + t, at.x + (c.size.width - r), at.y + (c.size.height - b), radius)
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

    // Curved Liquid Glass bezel matching backdrop.wgsl & ReferenceUi
    float bezel = clamp(min(minHalf * 0.30, 12.0 * uDensity), 10.0, 32.0);
    float t = clamp(-d / bezel, 0.0, 1.0);
    float uEdge = 1.0 - t;
    float bend = (uEdge * uEdge) / sqrt(max(1.0 - uEdge * uEdge * 0.90, 0.10));
    float refractPx = bezel * 1.85 * clamp(bend, 0.0, 3.0);
    float2 warpedPos = fragCoord - n2d * refractPx;

    // 13-tap Gaussian blur (~4.0 dp) so panel text behind stays diffused while curved refraction pops
    float s = max(4.0 * uDensity, 2.5);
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

    float luma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
    float satBoost = mix(1.30, 1.22, uIsLight);
    rgb = mix(float3(luma), rgb, satBoost);

    float brightGain = mix(1.04, 0.98, uIsLight);
    rgb = clamp(rgb * brightGain, float3(0.0), float3(1.0));

    float3 glassWash = mix(float3(0.14, 0.14, 0.16), float3(0.95, 0.95, 0.97), uIsLight);
    float washAmt = mix(0.26, 0.30, uIsLight);
    rgb = mix(rgb, glassWash, washAmt);

    float softRim = (uEdge > 0.0 ? pow(uEdge, 3.0) : 0.0) * smoothstep(0.0, 2.5, -d);
    float2 keyDir = normalize(float2(-0.55, -0.83));
    float2 bounceDir = normalize(float2(0.55, 0.83));
    float dKey = max(dot(n2d, keyDir), 0.0);
    float dBounce = max(dot(n2d, bounceDir), 0.0);
    float specMain = dKey * dKey * 0.30;
    float specBounce = (dBounce > 0.0 ? pow(dBounce, 2.6) : 0.0) * 0.12;
    float highlight = (specMain + specBounce + 0.020) * softRim * mix(0.95, 0.85, uIsLight);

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

            val key = "${(left / 2f).toInt()},${(top / 2f).toInt()},${(w / 2f).toInt()},${(h / 2f).toInt()}"
            if (key == lastKey[0] || inFlight[0]) return@onGloballyPositioned
            lastKey[0] = key

            val pad = (24f * decor.resources.displayMetrics.density).toInt()
            val sx0 = (left.toInt() - pad).coerceIn(0, decor.width - 1)
            val sy0 = (top.toInt() - pad).coerceIn(0, decor.height - 1)
            val sx1 = ((left + w).toInt() + pad).coerceIn(sx0 + 1, decor.width)
            val sy1 = ((top + h).toInt() + pad).coerceIn(sy0 + 1, decor.height)
            val sw = sx1 - sx0
            val sh = sy1 - sy0
            if (sw < 2 || sh < 2) return@onGloballyPositioned

            val bmpW = (sw * 0.5f).toInt().coerceAtLeast(2)
            val bmpH = (sh * 0.5f).toInt().coerceAtLeast(2)
            val bmp = android.graphics.Bitmap.createBitmap(bmpW, bmpH, android.graphics.Bitmap.Config.ARGB_8888)
            inFlight[0] = true
            runCatching {
                android.view.PixelCopy.request(
                    win,
                    android.graphics.Rect(sx0, sy0, sx1, sy1),
                    bmp,
                    { res ->
                        inFlight[0] = false
                        if (res == android.view.PixelCopy.SUCCESS) {
                            val shdr = android.graphics.BitmapShader(
                                bmp,
                                android.graphics.Shader.TileMode.CLAMP,
                                android.graphics.Shader.TileMode.CLAMP,
                            )
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                                shdr.filterMode = android.graphics.BitmapShader.FILTER_MODE_LINEAR
                            }
                            capture = MenuBackdropCapture(bmp, shdr, sx0, sy0, sw, sh)
                        }
                    },
                    mainHandler,
                )
            }.onFailure {
                inFlight[0] = false
            }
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
        .then(rememberFrost(corner))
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
