package io.github.artcraftandroid.procraft.ui

import android.graphics.BlurMaskFilter
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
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
     * Where the app's window is on the screen (pixels): not its corner in a split screen or a
     * window of its own, so a place on the screen is made one in the window.
     */
    var windowOnScreen: () -> Offset = { Offset.Zero }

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
fun Modifier.rememberFrost(corner: Dp): Modifier = this.then(rememberFrost(corner, BarGlass()))

/**
 * How a bar's glass differs from a panel's: it shows as much as [shown], [moved] (window pixels) as
 * the bar slides out of its place, its box goes [pastLeft] and [pastRight] further (to take the
 * corners of a bar's screen edge off the screen), and as a [window] what is behind only softens.
 */
data class BarGlass(val shown: Float = 1f, val moved: Offset = Offset.Zero, val pastLeft: Dp = 0.dp, val pastRight: Dp = 0.dp, val window: Boolean = false)

/** [Modifier.rememberFrost] for a bar, as [glass] says. */
@Composable
fun rememberFrost(corner: Dp, glass: BarGlass = BarGlass()): Modifier {
    if (Pc.disableLiquidGlass) return Modifier
    val backdrops = LocalBackdrops.current ?: return Modifier
    val key = remember { Any() }
    val density = LocalDensity.current
    // the blur grows and fades with the panel
    val look = LocalPanelLook.current
    var box by remember { mutableStateOf<FloatArray?>(null) }
    DisposableEffect(backdrops) { onDispose { backdrops.remove(key) } }
    // read here, not in the effect: a bar that never changes must still be told where it landed
    val placed = box
    SideEffect {
        placed?.let { (x0, y0, x1, y1, corner) ->
            val (px, py, k) = Triple(look.pivot.x, look.pivot.y, look.scale)
            val (dx, dy) = glass.moved
            val region = floatArrayOf(
                px + (x0 + dx - px) * k, py + (y0 + dy - py) * k, px + (x1 + dx - px) * k, py + (y1 + dy - py) * k,
                corner * k, look.alpha * glass.shown,
            )
            backdrops.put(key, region, glass.window)
        }
    }
    return Modifier.onGloballyPositioned { c ->
        // by the screen, so that it works from popups too, then in the window as the canvas is
        val at = c.positionOnScreen() - backdrops.windowOnScreen()
        val (left, right) = with(density) { glass.pastLeft.toPx() to glass.pastRight.toPx() }
        box = floatArrayOf(at.x - left, at.y, at.x + c.size.width + right, at.y + c.size.height, with(density) { corner.toPx() })
    }
}


/**
 * A panel hanging from the top bar. [popoverPlace]
 * finds where it goes. Without a [fill] of its own it is frosted over the canvas: translucent,
 * with what is behind it blurred. [width] is the body's.
 */
@Composable
fun Popover(
    width: Dp,
    modifier: Modifier = Modifier,
    fill: Color? = null,
    corner: Dp = Pc.PopoverCorner,
    content: @Composable ColumnScope.() -> Unit,
) {
    val backdrops = LocalBackdrops.current.takeIf { fill == null && Pc.PopoverFrost.alpha < 1f }
    val paint = fill ?: if (backdrops != null) Pc.PopoverFrost else Pc.PopoverFill
    val key = remember { Any() }
    val density = LocalDensity.current
    // the blur grows and fades with the panel: its body as drawn (already grown), and how much
    // it shows
    val look = LocalPanelLook.current
    var body by remember { mutableStateOf<FloatArray?>(null) }
    if (backdrops != null) {
        DisposableEffect(backdrops) { onDispose { backdrops.remove(key) } }
        // read here, so its being placed (or moved) comes back through here
        val placed = body
        SideEffect { placed?.let { backdrops.put(key, it + look.alpha) } }
    }
    val frost = if (backdrops == null) {
        Modifier
    } else {
        Modifier.onGloballyPositioned { c ->
            val at = c.positionInWindow()
            val k = look.scale
            val radius = with(density) { corner.toPx() }
            body = floatArrayOf(at.x, at.y, at.x + c.size.width * k, at.y + c.size.height * k, radius * k)
        }
    }
    Box(
        modifier.width(width).then(frost).drawWithContent {
            val radius = CornerRadius(corner.toPx())
            val outline = Path().apply {
                addRoundRect(RoundRect(0f, 0f, size.width, size.height, radius))
            }
            drawIntoCanvas { canvas ->
                val shadow = Paint().apply {
                    color = Pc.PopoverShadow
                    asFrameworkPaint().maskFilter = BlurMaskFilter(Pc.PopoverShadowRadius.toPx(), BlurMaskFilter.Blur.NORMAL)
                }
                // only around the panel: none of it shows through
                canvas.save()
                canvas.clipPath(outline, ClipOp.Difference)
                canvas.drawPath(outline, shadow)
                canvas.restore()
            }
            drawPath(outline, paint)
            drawContent()
            // Inner rim highlight for liquid glass popovers
            if (!Pc.disableLiquidGlass && paint.alpha < 1f) {
                drawPath(
                    path = outline,
                    color = Color.White.copy(alpha = 0.15f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx())
                )
            }
        },
    ) {
        Column(Modifier.clip(RoundedCornerShape(corner)), content = content)
    }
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
