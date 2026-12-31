package io.github.artcraftandroid.procraft.ui
import androidx.compose.ui.layout.boundsInRoot

import io.github.artcraftandroid.procraft.tr
import androidx.compose.foundation.background
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.foundation.layout.wrapContentHeight
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.Panel
import io.github.artcraftandroid.procraft.core.ShadowStep
import io.github.artcraftandroid.procraft.core.SideSliderTap
import io.github.artcraftandroid.procraft.core.ToolKind
import io.github.artcraftandroid.procraft.core.sideSliderDragShare
import io.github.artcraftandroid.procraft.core.sideSliderShownPercent
import io.github.artcraftandroid.procraft.core.sideSliderDrags
import io.github.artcraftandroid.procraft.core.sideSliderLand
import io.github.artcraftandroid.procraft.core.sideSliderLift
import io.github.artcraftandroid.procraft.core.sideThumbShadow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import io.github.artcraftandroid.procraft.canvas.BottomTopPanel

private val SliderLeft = 5.dp
private val SizeTrackTop = 6.dp
private val OpacityTrackTop = 248.dp

/**
 * Whether window point [p] is over the top bar (down to [barBottom], window pixels) or the side bar
 * ([sideBar], where it is shown), with the bars shown ([hidden] not).
 */
internal fun overBars(p: Offset, barBottom: Float, sideBar: androidx.compose.ui.geometry.Rect?, hidden: Boolean): Boolean =
    !hidden && (p.y <= barBottom || sideBar?.contains(p) == true)

/**
 * Whether window point [p] is over the bars (see [overBars]) or one of [covers], the panels open over
 * the canvas (window pixels), however the bars show: the canvas under them isn't where the pen hovers.
 */
internal fun overInterface(
    p: Offset,
    barBottom: Float,
    sideBar: androidx.compose.ui.geometry.Rect?,
    hidden: Boolean,
    covers: Collection<androidx.compose.ui.geometry.Rect>,
): Boolean = overBars(p, barBottom, sideBar, hidden) || covers.any { it.contains(p) }

/** A tap target without a ripple: the bars show their state through colour alone. */
private fun Modifier.tap(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    clickable(remember { MutableInteractionSource() }, indication = null, enabled = enabled, onClick = onClick)
}

/**
 * A press let go soon does [action] once, as it is let go; held, it does it again every twentieth
 * of a second until let go (the shared core times it: [buttonRepeats], [buttonTapped]).
 */
private fun Modifier.repeating(enabled: Boolean, action: () -> Unit): Modifier = composed {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val act by rememberUpdatedState(action)
    pointerInput(enabled) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            awaitFirstDown().consume()
            val start = System.nanoTime()
            val held = { (System.nanoTime() - start) / 1e9 }
            var done = 0u
            val repeating = scope.launch {
                while (true) {
                    val due = io.github.artcraftandroid.procraft.core.buttonRepeats(held())
                    while (done < due) {
                        act()
                        done++
                    }
                    delay(REPEAT_LOOK_MS)
                }
            }
            val up = waitForUpOrCancellation()
            repeating.cancel()
            if (up != null && io.github.artcraftandroid.procraft.core.buttonTapped(held())) {
                up.consume()
                act()
            }
        }
    }
}

/** How often a held button looks whether its next repeat is due, ms (a frame). */
private const val REPEAT_LOOK_MS = 16L

/**
 * The bar across the top of the canvas: artwork actions on the left, painting tools on the right; its
 * buttons [drop] lower, below a cutout over them (a camera's: see [Cutouts]), its glass up over it.
 */
@Composable
fun TopBar(vm: CanvasViewModel, modifier: Modifier = Modifier, drop: Dp = 0.dp) {
    // (transparent edge-to-edge container; only the left/right pills keep their touches)
    BoxWithConstraints(modifier.fillMaxWidth().height(Pc.BarHeight + drop).padding(top = drop)) {
        val fit = Pc.barFit(maxWidth)
        val corner = Pc.BarButtonHeight / 2
        @Composable
        fun glassEffect(shown: Float = 1f): Modifier {
            return if (Pc.disableLiquidGlass) {
                if (shown <= 0.01f) {
                    Modifier
                } else {
                    Modifier
                        .clip(SmoothRoundedCornerShape(corner))
                        .background(Pc.Bar, SmoothRoundedCornerShape(corner))
                }
            } else {
                Modifier
                    .then(rememberFrost(corner, BarGlass(shown = shown)))
                    .clip(SmoothRoundedCornerShape(corner))
            }
        }

        val leftActive = !Pc.disableLiquidGlass && (vm.panel == Panel.ACTIONS || vm.panel == Panel.SHAPE_TOOL || vm.panel == Panel.ADJUSTMENTS || vm.panel == Panel.ARTBOARDS)
        val rightActive = !Pc.disableLiquidGlass && (vm.panel == Panel.BRUSHES || vm.panel == Panel.SPECIAL_PEN || vm.panel == Panel.LAYERS || vm.panel == Panel.COLOR)
        LiquidMorphAnchor(
            anchorId = "top_left",
            corner = corner,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 16.dp),
            active = leftActive,
            glassSurface = { shown -> glassEffect(shown) },
        ) {
            Row(
                Modifier.keepsItsTouches().trackGlassZone(GlassZone.TOP_LEFT, enabled = !vm.barsHidden).padding(start = 20.dp, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(fit.actionGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProvideGlassInk(GlassZone.TOP_LEFT, fallbackGlyph = Pc.BarGlyph, fallbackText = Pc.BarText, fallbackRing = Pc.ColorRing) {
                    ActionButtons(vm, fit, upright = false)
                }
            }
        }
        LiquidMorphAnchor(
            anchorId = "top_right",
            corner = corner,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 16.dp),
            active = rightActive,
            glassSurface = { shown -> glassEffect(shown) },
        ) {
            Row(
                Modifier.keepsItsTouches().trackGlassZone(GlassZone.TOP_RIGHT, enabled = !vm.barsHidden).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(fit.toolGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProvideGlassInk(GlassZone.TOP_RIGHT, fallbackGlyph = Pc.BarGlyph, fallbackText = Pc.BarText, fallbackRing = Pc.ColorRing) {
                    ToolButtons(vm, fit, upright = false)
                }
            }
        }
    }
}

/** Gallery and the actions: the top bar's left half, each button turned to stand in a column while [upright]. */
@Composable
private fun ActionButtons(vm: CanvasViewModel, fit: Pc.BarFit, upright: Boolean) {
    val gallery = if (upright) Modifier.size(Pc.BarButtonHeight, Pc.GalleryWidth) else Modifier.size(Pc.GalleryWidth, Pc.BarButtonHeight)
    Box(gallery.tap { vm.closeArtwork() }, contentAlignment = if (upright) Alignment.Center else Alignment.CenterStart) {
        // upright, the word reads up the column
        val turned = if (upright) Modifier.requiredSize(Pc.GalleryWidth, Pc.BarButtonHeight).graphicsLayer { rotationZ = -90f } else Modifier.offset(y = (-1).dp)
        Box(turned, contentAlignment = Alignment.CenterStart) {
            Text(tr("Gallery"), color = LocalGlassInk.current?.text ?: Pc.BarText, fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
        }
    }
    ActionButton(PcIcons.Actions, tr("Actions"), fit.button, selected = vm.panel == Panel.ACTIONS, upright = upright, panelGroup = "panel_actions", dragOpen = { if (vm.panel != Panel.ACTIONS) vm.toggle(Panel.ACTIONS) }, dragDismiss = { if (vm.panel == Panel.ACTIONS) vm.toggle(Panel.ACTIONS) }) { vm.toggle(Panel.ACTIONS) }
    ActionButton(PcIcons.ShapeTool, tr("Shapes"), fit.button, selected = vm.shapeToolActive || vm.panel == Panel.SHAPE_TOOL, glyph = 32.dp, upright = upright, rotation = -45f, panelGroup = "panel_shapes", dragOpen = { if (vm.panel != Panel.SHAPE_TOOL) vm.shapeToolPressed() }, dragDismiss = { if (vm.panel == Panel.SHAPE_TOOL) vm.toggle(Panel.SHAPE_TOOL) }) { vm.shapeToolPressed() }
    ActionButton(PcIcons.Adjustments, tr("Adjustments"), fit.button, selected = vm.panel == Panel.ADJUSTMENTS || vm.adjustment != null || vm.opacityLayer != null || vm.recoloring, upright = upright, panelGroup = "panel_adjustments", dragOpen = { if (vm.panel != Panel.ADJUSTMENTS) vm.adjustmentsPressed() }, dragDismiss = { if (vm.panel == Panel.ADJUSTMENTS) vm.toggle(Panel.ADJUSTMENTS) }) { vm.adjustmentsPressed() }
    // lit while the selection tool is open, or while something is selected; held, it selects
    // again the selection last made
    ActionButton(
        PcIcons.Selection,
        tr("Selection"),
        fit.button,
        selected = vm.selecting || vm.hasSelection,
        glyph = 33.dp,
        upright = upright,
        onHold = { vm.reloadSelection() },
    ) { vm.toggleSelecting() }
    ActionButton(PcIcons.Transform, tr("Transform"), fit.button, selected = vm.transforming, glyph = 44.dp, upright = upright) { vm.toggleTransform() }
    ArtboardTopBarButton(vm, fit.button, upright = upright)
}

/** The tools, Layers and the colour: the top bar's right half, standing in a column while [upright]. */
@Composable
private fun ToolButtons(vm: CanvasViewModel, fit: Pc.BarFit, upright: Boolean) {
    // the layers and colour panels take the highlight from the current tool while open
    val panelOpen = vm.panel == Panel.LAYERS || vm.panel == Panel.COLOR || vm.transforming || vm.selecting || vm.adjustment != null
    // painting an adjustment on (or cloning), the brush shows it
    ToolButton(
        if (vm.adjustPencil) PcIcons.BrushPaintedOn else PcIcons.Brush,
        tr("Paint"),
        fit.button,
        selected = vm.adjustPencil || (!panelOpen && !vm.specialPenActive && vm.tool == ToolKind.PAINT),
        onHold = { vm.toolHeld(ToolKind.PAINT) },
        upright = upright,
    ) {
        vm.toolPressed(ToolKind.PAINT)
    }
    ToolButton(PcIcons.BlurDrop, tr("Blur"), fit.button, selected = !panelOpen && !vm.specialPenActive && vm.tool == ToolKind.BLUR, onHold = { vm.toolHeld(ToolKind.BLUR) }, upright = upright, rotation = 45f) {
        vm.toolPressed(ToolKind.BLUR)
    }
    ToolButton(PcIcons.Smudge, tr("Smudge"), fit.button, selected = !panelOpen && !vm.specialPenActive && vm.tool == ToolKind.SMUDGE, onHold = { vm.toolHeld(ToolKind.SMUDGE) }, upright = upright) {
        vm.toolPressed(ToolKind.SMUDGE)
    }
    ToolButton(PcIcons.Erase, tr("Erase"), fit.button, selected = !panelOpen && !vm.specialPenActive && vm.tool == ToolKind.ERASE, onHold = { vm.toolHeld(ToolKind.ERASE) }, upright = upright) {
        vm.toolPressed(ToolKind.ERASE)
    }
    ToolButton(PcIcons.SpecialPen, tr("Special Pen"), fit.button, selected = vm.specialPenActive || vm.panel == Panel.SPECIAL_PEN, upright = upright, panelGroup = "panel_special_pen", dragOpen = { if (vm.panel != Panel.SPECIAL_PEN) vm.specialPenPressed() }, dragDismiss = { if (vm.panel == Panel.SPECIAL_PEN) vm.toggle(Panel.SPECIAL_PEN) }) {
        vm.specialPenPressed()
    }
    ToolButton(PcIcons.Layers, tr("Layers"), fit.button, selected = vm.panel == Panel.LAYERS, upright = upright, panelGroup = "panel_layers", dragOpen = { if (vm.panel != Panel.LAYERS) vm.toggle(Panel.LAYERS) }, dragDismiss = { if (vm.panel == Panel.LAYERS) vm.toggle(Panel.LAYERS) }) { vm.toggle(Panel.LAYERS) }
    ColorButton(vm, fit.button, upright)
}

/** The room at either end of half of the top bar moved by Edit layout, past its first and last buttons. */
val TopBarHalfEnd = 10.dp

/** How long half of the top bar is ([left], else the right), laid in a row on a bar [barWidth] wide: its buttons, gaps and ends. */
fun topBarHalfLength(left: Boolean, barWidth: Dp): Dp {
    val fit = Pc.barFit(barWidth)
    return if (left) {
        TopBarHalfEnd * 2 + Pc.GalleryWidth + (fit.button + fit.actionGap) * 6
    } else {
        TopBarHalfEnd * 2 + fit.button * 7 + fit.toolGap * 6
    }
}

/** How long a moved bar's corners take to turn square or round as it comes to an edge or leaves it. */
private const val BarCornerMillis = 150

/**
 * A bar's corners as Edit layout leaves it: [radius] round all round, but square on each side of it against the
 * window's edges ([sides], the bar's own way up), each easing over as the bar is dragged so none snaps. Top-left,
 * top-right, bottom-right, bottom-left.
 */
@Composable
internal fun barCorners(sides: io.github.artcraftandroid.procraft.core.BarSides, radius: Dp): List<Dp> {
    val square = listOf(sides.left || sides.top, sides.top || sides.right, sides.right || sides.bottom, sides.bottom || sides.left)
    return square.map {
        androidx.compose.animation.core.animateDpAsState(
            if (it) 0.dp else radius,
            androidx.compose.animation.core.tween(BarCornerMillis),
            label = tr("bar corner"),
        ).value
    }
}

/**
 * [sides] of a bar as the window has them, as the bar's own: for one drawn lying down by turning it a quarter back
 * about its top-left (its own left lies at the window's bottom, its top at the left, and so on round).
 */
internal fun turnedSides(sides: io.github.artcraftandroid.procraft.core.BarSides): io.github.artcraftandroid.procraft.core.BarSides =
    io.github.artcraftandroid.procraft.core.BarSides(left = sides.bottom, top = sides.left, right = sides.top, bottom = sides.right)

/** [sides] of a bar against the window's edges as its glass reaches past them, [past] out (none: as a free bar's). */
internal fun pastEdges(sides: io.github.artcraftandroid.procraft.core.BarSides?, past: Dp, glass: BarGlass): BarGlass =
    if (sides == null) {
        glass
    } else {
        glass.copy(
            pastLeft = if (sides.left) past else 0.dp,
            pastRight = if (sides.right) past else 0.dp,
            pastBottom = if (sides.bottom) past else 0.dp,
            pastTop = if (sides.top) past else 0.dp,
        )
    }

/**
 * Half of the top bar ([left], else the right) where Edit layout moved it: on glass of its own, its buttons in a row,
 * or in a column while [upright] against a side; as long either way ([topBarHalfLength]). Round at its ends, square on
 * the sides of it against the window's edges ([edges]).
 */
@Composable
fun TopBarHalf(vm: CanvasViewModel, left: Boolean, upright: Boolean, barWidth: Dp, modifier: Modifier, edges: io.github.artcraftandroid.procraft.core.BarSides? = null) {
    val fit = Pc.barFit(barWidth)
    val gap = if (left) fit.actionGap else fit.toolGap
    val c = barCorners(edges ?: io.github.artcraftandroid.procraft.core.BarSides(left = false, top = false, right = false, bottom = false), Pc.BarHeight / 2)
    val halfZone = if (left) GlassZone.TOP_LEFT else GlassZone.TOP_RIGHT
    val glass = modifier.clip(SmoothRoundedCornerShape(c[0], c[1], c[2], c[3])).background(Pc.Bar).keepsItsTouches().trackGlassZone(halfZone, enabled = !vm.barsHidden)
    ProvideGlassInk(halfZone, fallbackGlyph = Pc.BarGlyph, fallbackText = Pc.BarText, fallbackRing = Pc.ColorRing) {
        if (upright) {
            androidx.compose.foundation.layout.Column(
                glass.size(Pc.BarHeight, topBarHalfLength(left, barWidth)).padding(vertical = TopBarHalfEnd),
                verticalArrangement = Arrangement.spacedBy(gap),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (left) ActionButtons(vm, fit, upright = true) else ToolButtons(vm, fit, upright = true)
            }
        } else {
            Row(
                glass.size(topBarHalfLength(left, barWidth), Pc.BarHeight).padding(horizontal = TopBarHalfEnd),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (left) ActionButtons(vm, fit, upright = false) else ToolButtons(vm, fit, upright = false)
            }
        }
    }
}

/** An action button: its glyph on a dark disc, which turns blue while its panel is open. */
@Composable
private fun ActionButton(
    icon: ImageVector,
    label: String,
    width: Dp,
    selected: Boolean = false,
    glyph: Dp = 36.dp,
    upright: Boolean = false,
    rotation: Float = 0f,
    onHold: (() -> Unit)? = null,
    panelGroup: String? = null,
    dragOpen: (() -> Unit)? = null,
    dragDismiss: (() -> Unit)? = null,
    onClick: () -> Unit = {},
) {
    val lit = animateHighlight(selected)
    val k = Pc.barGlyphScale(width)
    val triggerId = "btn_act_$label"
    val groupId = panelGroup ?: triggerId
    val touch = Modifier
        .jellyButton(triggerId)
        .holdDragTrigger(
            triggerId = triggerId,
            groupId = groupId,
            onTap = onClick,
            onDragOpen = dragOpen,
            onDragDismiss = dragDismiss,
            onStationaryHold = onHold,
        )
    Box(Modifier.buttonSize(width, upright).then(touch), contentAlignment = Alignment.Center) {
        // the glyphs are drawn in a 44 frame, shown [glyph] across (most 36)
        Icon(
            icon,
            contentDescription = label,
            tint = lerp(LocalGlassInk.current?.glyph ?: Pc.BarGlyph, Pc.BarGlyphSelected, lit),
            modifier = Modifier.requiredSize(glyph * k).graphicsLayer { rotationZ = rotation },
        )
    }
}

/** A tap target that also does [onHold] when held instead. */
private fun Modifier.tapOrHold(onClick: () -> Unit, onHold: () -> Unit): Modifier = composed {
    val tap by rememberUpdatedState(onClick)
    val hold by rememberUpdatedState(onHold)
    pointerInput(Unit) { detectTapGestures(onLongPress = { hold() }, onTap = { tap() }) }
}

/** A tool button: tapped, the tool (or its brushes); held ([onHold]), it takes the current brush. */
@Composable
private fun ToolButton(
    icon: ImageVector,
    label: String,
    width: Dp,
    selected: Boolean,
    onHold: (() -> Unit)? = null,
    upright: Boolean = false,
    rotation: Float = 0f,
    panelGroup: String? = null,
    dragOpen: (() -> Unit)? = null,
    dragDismiss: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val triggerId = "btn_tool_$label"
    val groupId = panelGroup ?: "panel_brushes"
    val touch = Modifier
        .jellyButton(triggerId)
        .holdDragTrigger(
            triggerId = triggerId,
            groupId = groupId,
            onTap = onClick,
            onDragOpen = dragOpen ?: onClick,
            onDragDismiss = dragDismiss,
            onStationaryHold = onHold,
        )
    Box(Modifier.buttonSize(width, upright).then(touch), contentAlignment = Alignment.Center) {
        Icon(
            icon,
            contentDescription = label,
            tint = lerp(LocalGlassInk.current?.glyph ?: Pc.BarGlyph, Pc.BarGlyphSelected, animateHighlight(selected)),
            modifier = Modifier.requiredSize(29.dp * Pc.barGlyphScale(width)).graphicsLayer { rotationZ = rotation },
        )
    }
}

/** A button of the top bar's: [width] along the bar, its height across; turned, in a column while [upright]. */
private fun Modifier.buttonSize(width: Dp, upright: Boolean): Modifier =
    if (upright) size(Pc.BarButtonHeight, width) else size(width, Pc.BarButtonHeight)

@Composable
private fun ColorButton(vm: CanvasViewModel, width: Dp, upright: Boolean = false) {
    val rgb = vm.colorRgb()
    // ringed only where the colour would fade into the bar: dark ones on the dark bar, light ones
    // on the light bar
    val barInk = LocalGlassInk.current
    val overLight = barInk?.isLightBg ?: Pc.light
    val ringed = if (overLight) vm.brightness > LIGHT_RING_ABOVE else vm.brightness < DARK_RING_BELOW
    val ringColor = barInk?.colorRing ?: Pc.ColorRing
    // held a moment, the previous colour (and held again, back)
    // dragged out onto the canvas, it fills there (ColorDrop)
    Box(Modifier.buttonSize(width, upright).dropSource(vm, onHold = { vm.previousColor() }) { vm.toggle(Panel.COLOR) }, contentAlignment = Alignment.Center) {
        val dot = Modifier.size(Pc.ColorDot * Pc.barGlyphScale(width)).clip(CircleShape).background(CanvasSpace.color(rgb))
        Box(if (ringed) dot.border(1.dp, ringColor, CircleShape) else dot)
    }
}

/** The colour button's brightness (HSB) under which it is ringed on the dark bar. */
private const val DARK_RING_BELOW = 0.35f

/** The colour button's brightness over which it is ringed on the light bar. */
private const val LIGHT_RING_ABOVE = 0.85f

/**
 * The side bar's body across, in its own pixels ([width] wide from 0), stretched [stretch] toward the
 * finger: the bar is placed that far out from its edge, so its body reaches back as far on its edge
 * side (left, or right if [right]-handed) to stay against the window's edge. (left, right).
 */
internal fun sideBarBody(width: Float, stretch: Float, right: Boolean): Pair<Float, Float> {
    val s = stretch.coerceAtLeast(0f)
    return if (right) 0f to width + s else (0f - s) to width
}

/**
 * The side bar against the left edge (the right one, [right]-handed): brush size, the modify
 * button, opacity, undo and redo, its tracks [trackHeight] long. On the right everything is
 * mirrored but the glyphs. Stretched [stretch] toward the finger (its modify button dragged out),
 * it is placed that far out by its caller and its glass reaches back as far: its edge side stays
 * against the window's edge (see [sideBarBody]). Moved by Edit layout, it is square only on the sides of it against the
 * window's edges ([edges], its own way up), and round all round away from them. [turn] slides it into its side or lays
 * it down: its glass goes with it (what [modifier] does, as it slides out of sight, the glass follows by [shown]).
 */
@Composable
fun SideBar(
    vm: CanvasViewModel,
    modifier: Modifier = Modifier,
    turn: Modifier = Modifier,
    right: Boolean = false,
    trackHeight: Dp = Pc.SliderHeight,
    shown: Float = 1f,
    stretch: Dp = 0.dp,
    edges: io.github.artcraftandroid.procraft.core.BarSides? = null,
    glassEdges: io.github.artcraftandroid.procraft.core.BarSides? = edges,
) {
    // a control's left edge, mirrored on the right
    fun x(left: Dp, width: Dp) = if (right) Pc.SideBarWidth - left - width else left
    // shorter tracks bring what is under each up with them
    val shorter = Pc.SliderHeight - trackHeight
    val opacityTop = OpacityTrackTop - shorter
    // its glass slides out with it as the interface hides, its screen side's corners off the screen
    val floatPad = if (edges == null) 16.dp else 0.dp
    val topExt = if (vm.showSliderPercentages) 24.dp else 0.dp
    val botExt = if (vm.showSliderPercentages) 18.dp else 0.dp
    val pillCorner = if (edges == null) Pc.SideBarWidth / 2 else Pc.SideBarCorner
    val aside = with(androidx.compose.ui.platform.LocalDensity.current) { (Pc.SideBarWidth + floatPad).toPx() } * (1f - shown) * if (right) 1f else -1f
    val moved = Offset(aside, 0f)
    // its glass goes past the screen's edge (to take that side's corners off the screen), the
    // further for its stretch
    val past = if (edges == null) 0.dp else Pc.SideBarCorner + stretch.coerceAtLeast(0.dp)
    // floating pill when docked (edges == null); edge-snapped when moved in Edit layout
    val body = if (edges == null) {
        BarGlass(shown, moved, pastLeft = 0.dp, pastRight = 0.dp)
    } else {
        pastEdges(glassEdges, past, BarGlass(shown, moved, pastLeft = if (right) 0.dp else past, pastRight = if (right) past else 0.dp))
    }
    val corners = edges?.let { barCorners(it, Pc.SideBarCorner) }
    val track = BarGlass(shown, moved, window = true).takeIf { Pc.sliderLook.frosted != true }
    val floatMargin = Modifier.padding(start = if (!right) floatPad else 0.dp, end = if (right) floatPad else 0.dp)
    Box(
        floatMargin
            .then(turn)
            .then(modifier)
            .then(if (Pc.disableLiquidGlass) Modifier.clip(SmoothRoundedCornerShape(pillCorner)) else rememberFrost(pillCorner, body))
            .size(Pc.SideBarWidth, Pc.SideBarHeight - shorter * 2 + topExt + botExt)
            // a touch on it keeps a slider's panel up
            .onGloballyPositioned { vm.sideBarOnWindow = it.boundsInWindow() }
            .drawBehind {
                // translucent, with windows where the slider tracks are: they show what is behind
                val r = pillCorner.toPx()
                val track = Size(Pc.SliderWidth.toPx(), trackHeight.toPx())
                val trackR = CornerRadius(Pc.SliderCorner.toPx())
                val windows = listOf(SizeTrackTop + topExt, opacityTop + topExt).map { top ->
                    val o = Offset(x(SliderLeft, Pc.SliderWidth).toPx(), top.toPx())
                    RoundRect(o.x, o.y, o.x + track.width, o.y + track.height, trackR)
                }
                val body = Path().apply {
                    fillType = PathFillType.EvenOdd
                    val (left, rightSide) = if (edges == null) 0f to size.width else sideBarBody(size.width, stretch.toPx(), right)
                    val outer = CornerRadius(r)
                    val each = corners?.map { CornerRadius(it.toPx()) }
                    addRoundRect(
                        when {
                            each != null -> RoundRect(left, 0f, rightSide, size.height, each[0], each[1], each[2], each[3])
                            else -> RoundRect(left, 0f, rightSide, size.height, outer, outer, outer, outer)
                        },
                    )
                    windows.forEach { addRoundRect(it) }
                }
                drawPath(body, Pc.SideBar)
                // a darker hairline round each window
                val edge = Pc.SliderEdgeWidth.toPx()
                val ring = Path().apply {
                    fillType = PathFillType.EvenOdd
                    for (w in windows) {
                        addRoundRect(RoundRect(w.left - edge, w.top - edge, w.right + edge, w.bottom + edge, CornerRadius(trackR.x + edge)))
                        addRoundRect(w)
                    }
                }
                if (Pc.disableLiquidGlass) drawPath(ring, Pc.SliderEdge)
            },
    ) {
        if (vm.showSliderPercentages) {
            val sideTopInk = rememberAdaptiveGlassInk(GlassZone.SIDE_TOP, fallbackGlyph = Pc.SideGlyph, fallbackDisabled = Pc.SideGlyphDisabled)
            Box(Modifier.offset(0.dp, SizeTrackTop + topExt - 27.dp).size(Pc.SideBarWidth, 26.dp).registerMorphAnchor("slider_num_size", 12.dp).trackGlassZone(GlassZone.SIDE_TOP, enabled = !vm.barsHidden).tap { vm.openSliderNumeric(true, (SizeTrackTop + topExt - 27.dp).value) }, contentAlignment = Alignment.Center) {
                Text("${sideSliderShownPercent(true, vm.size)}%", color = sideTopInk.text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        BrushSlider(vm.size, vm::changeSize, Modifier.offset(x(SliderLeft, Pc.SliderWidth), SizeTrackTop + topExt).then(if (Pc.disableLiquidGlass) Modifier.background(Pc.SliderTrack, SmoothRoundedCornerShape(Pc.SliderCorner)) else track?.let { rememberFrost(Pc.SliderCorner, it) } ?: Modifier), panel(vm, CanvasViewModel.SliderPanel.SIZE), vm.sizeNotches, trackHeight)
        // the modify button: the next touch on the canvas picks a colour
        // (where it is on the window as a touch goes on: the bar may move under the finger)
        val placed = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
        Box(
            Modifier.offset(x(5.dp, 40.dp), 191.dp - shorter + topExt).size(40.dp, 41.dp).onPlaced { placed[0] = it }.pointerInput(Unit) {
                // held, it changes what a canvas touch does; tapped, it does what Tap □ is set to;
                // dragged out from the bar's edge and then up or down, it moves the bar
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    // the window's pixels as the bar's points
                    fun onWindow(p: Offset): Offset = (placed[0]?.takeIf { it.isAttached }?.localToWindow(p) ?: p) / density
                    val first = onWindow(down.position)
                    val touch = vm.modifyTouch(down.id.value, first.x, first.y, down.uptimeMillis)
                    var lifted = false
                    try {
                        while (!lifted) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: continue
                            if (!c.pressed) {
                                // a cancelled touch ends already consumed; a lift doesn't
                                touch.lifted(c.id.value, cancelled = c.isConsumed)
                                c.consume()
                                lifted = true
                            } else {
                                val on = c.position.x in 0f..size.width.toFloat() && c.position.y in 0f..size.height.toFloat()
                                val at = onWindow(c.position)
                                touch.moved(c.id.value, at.x, at.y, c.uptimeMillis, onButton = on)
                                c.consume()
                            }
                        }
                    } finally {
                        // the bar put away mid-touch: let go of it all the same
                        if (!lifted) touch.lifted(down.id.value, cancelled = true)
                    }
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            val sideMidInk = rememberAdaptiveGlassInk(GlassZone.SIDE_MID, fallbackGlyph = Pc.SideGlyph, fallbackDisabled = Pc.SideGlyphDisabled)
            Box(
                Modifier.size(Pc.ModifySize).trackGlassZone(GlassZone.SIDE_MID, enabled = !vm.barsHidden).drawBehind {
                    val w = Pc.ModifyStroke.toPx()
                    drawRoundRect(
                        if (vm.modifyLit) Pc.Accent else sideMidInk.glyph,
                        topLeft = Offset(w / 2f, w / 2f),
                        size = Size(size.width - w, size.height - w),
                        cornerRadius = CornerRadius(Pc.ModifyCorner.toPx() - w / 2f),
                        style = Stroke(w),
                    )
                },
            )
        }
        if (vm.showSliderPercentages) {
            val sideBotInk = rememberAdaptiveGlassInk(GlassZone.SIDE_BOTTOM, fallbackGlyph = Pc.SideGlyph, fallbackDisabled = Pc.SideGlyphDisabled)
            Box(Modifier.offset(0.dp, opacityTop + trackHeight + topExt + 4.dp).size(Pc.SideBarWidth, 26.dp).registerMorphAnchor("slider_num_opacity", 12.dp).trackGlassZone(GlassZone.SIDE_BOTTOM, enabled = !vm.barsHidden).tap { vm.openSliderNumeric(false, (opacityTop + trackHeight + topExt + 4.dp).value) }, contentAlignment = Alignment.Center) {
                Text("${sideSliderShownPercent(false, vm.opacity)}%", color = sideBotInk.text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        BrushSlider(vm.opacity, vm::changeOpacity, Modifier.offset(x(SliderLeft, Pc.SliderWidth), opacityTop + topExt).then(if (Pc.disableLiquidGlass) Modifier.background(Pc.SliderTrack, SmoothRoundedCornerShape(Pc.SliderCorner)) else track?.let { rememberFrost(Pc.SliderCorner, it) } ?: Modifier), panel(vm, CanvasViewModel.SliderPanel.OPACITY), vm.opacityNotches, trackHeight)
        // beside the slider it belongs to, a little above it, outside the bar — with Liquid Glass Morph
        val lastSliderWhich = remember { androidx.compose.runtime.mutableStateOf(CanvasViewModel.SliderPanel.SIZE) }
        vm.sliderPanel?.let { lastSliderWhich.value = it }
        val sliderPanelOpen = vm.sliderPanel != null && !vm.sliderPanelFading
        val sliderMorph = rememberLiquidMorph(
            expanded = sliderPanelOpen,
            triggerKey = vm.sliderPanel,
            preset = LiquidMorphPreset.CONTEXT_MENU,
        )
        androidx.compose.runtime.LaunchedEffect(vm.sliderPanelFading, sliderMorph.visible) {
            if (vm.sliderPanelFading && !sliderMorph.visible) {
                vm.sliderPanel = null
                vm.sliderPanelFading = false
            }
        }
        if (sliderMorph.visible) {
            val which = vm.sliderPanel ?: lastSliderWhich.value
            val top = if (which == CanvasViewModel.SliderPanel.SIZE) SizeTrackTop + topExt else opacityTop + topExt
            val origin = if (right) {
                androidx.compose.ui.graphics.TransformOrigin(1f, 0.25f)
            } else {
                androidx.compose.ui.graphics.TransformOrigin(0f, 0.25f)
            }
            val anchored = sliderMorph.withContext(anchorId = null, anchor = null, origin = origin, clampToTarget = false)
            val panelLook = PanelLook(
                alpha = anchored.glassAlpha,
                scale = 1f,
                pivot = Offset.Zero,
                contentAlpha = anchored.contentAlpha,
                morph = anchored,
            )
            androidx.compose.runtime.CompositionLocalProvider(LocalLiquidMorph provides anchored) {
                ProvidePanelLook(panelLook) {
                    SliderPanel(
                        vm,
                        which,
                        Modifier
                            .offset(x(SliderLeft + Pc.SliderWidth + SliderPanelGap, SliderPanelSide), top - SliderPanelRise)
                            .wrapContentSize(Alignment.TopStart, unbounded = true)
                            .size(SliderPanelSide)
                            .liquidGlassMorph(morph = anchored, corner = 22.dp, solidFallbackFill = if (Pc.disableLiquidGlass) SliderPanelFill else null)
                            .then(if (!sliderPanelOpen) Modifier.takingNoTouches() else Modifier),
                        gone = { 0f },
                        right = right,
                    )
                }
            }
        }
        // held, each goes on undoing or redoing until let go
        SideButton(PcIcons.Undo, tr("Undo"), vm.canUndo, Modifier.offset(x(5.dp, 40.dp), 430.5.dp - shorter * 2 + topExt + botExt), repeats = true, zone = GlassZone.SIDE_UNDO) { vm.undoByPerson() }
        SideButton(PcIcons.Redo, tr("Redo"), vm.canRedo, Modifier.offset(x(5.dp, 40.dp), 472.5.dp - shorter * 2 + topExt + botExt), repeats = true, zone = GlassZone.SIDE_REDO) { vm.redoByPerson() }
    }
}

@Composable
private fun SideButton(icon: ImageVector, label: String, enabled: Boolean, modifier: Modifier, repeats: Boolean = false, zone: GlassZone? = null, onClick: () -> Unit) {
    // turning on or off (a stroke kept, the last step undone) fades over 0.15 s either way, linear,
    // as measured: the lit glyph over the unlit one
    val lit = androidx.compose.animation.core.animateFloatAsState(if (enabled) 1f else 0f, Motion.highlightOff(), label = "enabled").value
    val ink = if (zone != null) rememberAdaptiveGlassInk(zone, fallbackGlyph = Pc.SideGlyph, fallbackDisabled = Pc.SideGlyphDisabled) else null
    val activeGlyph = ink?.glyph ?: Pc.SideGlyph
    val disabledGlyph = ink?.glyphDisabled ?: Pc.SideGlyphDisabled
    val zoneMod = if (zone != null) Modifier.trackGlassZone(zone) else Modifier
    Box(modifier.size(40.dp, 41.dp).then(zoneMod).then(if (repeats) Modifier.repeating(enabled, onClick) else Modifier.tap(enabled, onClick)), contentAlignment = Alignment.Center) {
        // a 50 frame shown 36 across
        if (lit < 1f) Icon(icon, contentDescription = label.takeIf { lit <= 0f }, tint = disabledGlyph, modifier = Modifier.requiredSize(36.dp))
        if (lit > 0f) Icon(icon, contentDescription = label, tint = activeGlyph.copy(alpha = activeGlyph.alpha * lit), modifier = Modifier.requiredSize(36.dp))
    }
}

/**
 * What a slider does with its panel: [show] it (dragged or held, it comes up; held, it stays up when
 * the slider is let go, for its + to be tapped), [hide] it at once, [fade] it away (let go after a
 * drag), and whether a slider's panel is [up] (one fading away isn't).
 */
class SliderPanelHooks(val show: () -> Unit, val hide: () -> Unit, val up: () -> Boolean, val fade: () -> Unit = hide)

private fun panel(vm: CanvasViewModel, which: CanvasViewModel.SliderPanel) = SliderPanelHooks(
    show = {
        vm.sliderPanel = which
        vm.sliderPanelFading = false
    },
    hide = {
        vm.sliderPanel = null
        vm.sliderPanelFading = false
    },
    up = { vm.sliderPanel != null && !vm.sliderPanelFading },
    fade = { if (vm.sliderPanel != null) vm.sliderPanelFading = true },
)

private val SliderPanelSide = 190.dp
private val SliderPanelGap = 8.dp
private val SliderPanelRise = 10.dp
// dark glass over the canvas (what is behind it blurred), or light
private val SliderPanelFill get() = if (Pc.disableLiquidGlass) {
    if (Pc.light) Color(0xFFEBEBEB) else Color(0xFF3E3E3E)
} else {
    if (Pc.light) Color(0xA6EBEBEB) else Color(0xA63E3E3E)
}
private val SliderPanelInk get() = if (Pc.light) Color.Black else Color.White
// the dot is drawn in the interface's ink, not the brush's colour
private val SliderPanelDot get() = if (Pc.light) Color.Black else Color.White

/**
 * A slider's panel: its name and value ("Size 8%"), a button saving the value as a notch on the
 * slider ("+"; "-" takes away the notch it is on), and in the middle the brush's stamp as it would
 * paint now (soft where it is soft), its size on the screen (and at its opacity).
 */
@Composable
private fun SliderPanel(vm: CanvasViewModel, which: CanvasViewModel.SliderPanel, modifier: Modifier, gone: () -> Float = { 0f }, right: Boolean = false) {
    val size = which == CanvasViewModel.SliderPanel.SIZE
    val value = if (size) vm.size else vm.opacity
    val diameter = androidx.compose.runtime.remember(vm.size) { vm.brushScreenDiameter() }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val radius = with(density) { (diameter / 2f).coerceIn(1.5f, SliderPanelSide.toPx() / 2f - 8.dp.toPx()) }
    val side = (radius * 2f).roundToInt().coerceAtLeast(2)
    val stamp = androidx.compose.runtime.remember(vm.size, side) { vm.brushStamp(side) }
    
    val panelInk = rememberAdaptiveGlassInk(GlassZone.SLIDER_PANEL, fallbackGlyph = SliderPanelInk, fallbackText = SliderPanelInk)
    val morphing = LocalLiquidMorph.current?.let { !it.isSettled } == true
    val panelMod = if (Pc.disableLiquidGlass) {
        if (morphing) {
            Modifier
        } else {
            Modifier
                .then(if (Pc.disableLiquidGlass) Modifier.clip(SmoothRoundedCornerShape(22.dp)) else Modifier)
                .clip(SmoothRoundedCornerShape(22.dp))
                .background(SliderPanelFill)
                .border(1.dp, Pc.GlassMenuEdge, SmoothRoundedCornerShape(22.dp))
        }
    } else {
        Modifier
            .then(rememberFrost(22.dp, BarGlass(shown = 1f - gone().coerceIn(0f, 1f))))
            .then(if (morphing) Modifier else Modifier.clip(SmoothRoundedCornerShape(22.dp)))
    }

    Box(
        modifier
            // fading away: smaller toward the slider's side, and see-through
            .graphicsLayer {
                val g = gone().coerceIn(0f, 1f)
                val scale = 1f - (1f - Motion.SLIDER_PANEL_GONE_SCALE) * g
                scaleX = scale
                scaleY = scale
                alpha = 1f - g
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (right) 1f else 0f, 0.5f)
            }
            // a touch on it keeps it up
            .onGloballyPositioned { vm.sliderPanelOnWindow = it.boundsInWindow() }
            .trackGlassZone(GlassZone.SLIDER_PANEL)
            .then(panelMod),
    ) {
        Text(
            androidx.compose.ui.text.buildAnnotatedString {
                pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold))
                append(if (size) tr("Size") else tr("Opacity"))
                pop()
                append(" ${sideSliderShownPercent(size, value)}%")
            },
            color = panelInk.text,
            fontSize = 19.sp,
            maxLines = 1,
            modifier = Modifier.offset(16.dp, 6.dp).height(32.dp).wrapContentHeight(Alignment.CenterVertically),
        )
        // read again as the notches change, so a value saved or taken away shows at once
        val notches = if (size) vm.sizeNotches else vm.opacityNotches
        val onNotch = androidx.compose.runtime.remember(notches, value) { vm.notchAt(size, value) != null }
        val canSave = androidx.compose.runtime.remember(notches, value) { vm.canSaveNotch(size) }
        if (onNotch || canSave) {
            Box(Modifier.offset(150.dp, 6.dp).size(32.dp).tap { vm.toggleNotch(size) }, contentAlignment = Alignment.Center) {
                Icon(
                    if (onNotch) PcIcons.NotchRemove else PcIcons.NotchAdd,
                    contentDescription = if (onNotch) tr("Remove") else tr("Save"),
                    tint = panelInk.glyph,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        val ink = if (Pc.disableLiquidGlass) SliderPanelDot else panelInk.glyph.copy(alpha = 1f)
        val dotAlpha = if (size) 1f else value.coerceIn(0.02f, 1f)
        val dotColor = ink.copy(alpha = dotAlpha)
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            if (stamp == null) {
                drawCircle(dotColor, radius, center)
            } else {
                drawImage(
                    stamp,
                    topLeft = androidx.compose.ui.geometry.Offset(center.x - side / 2f, center.y - side / 2f),
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(dotColor),
                )
            }
        }
        
    }
}

/**
 * An upright slider, 1 at the top, as the core's side slider rules say: a touch landing well off
 * the thumb takes it there at once (and its [panel] away), the pen's from closer by than a
 * finger's; one gone a few points along drags it from there, finer the farther out to the side the
 * finger goes, and so does one that lands on or near the thumb, from where the thumb is. Dragged
 * or held still, its panel comes up; held, it stays up when the finger lifts, and let go after a
 * drag, it fades away; its thumb tapped quickly brings the panel up, or takes it away. Its [notches] (saved values) show as marks on the track;
 * a value dragged near one is pulled onto it, and a touch landing on one goes there. On a notch,
 * the thumb shows a blue bar.
 */
@Composable
fun BrushSlider(value: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier, panel: SliderPanelHooks? = null, notches: List<Float> = emptyList(), height: Dp = Pc.SliderHeight) {
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val hooks by rememberUpdatedState(panel)
    val marks by rememberUpdatedState(notches)
    fun near(v: Float, reach: Float = CanvasViewModel.NOTCH_NEAR) =
        marks.filter { kotlin.math.abs(it - v) < reach }.minByOrNull { kotlin.math.abs(it - v) }
    Box(
        modifier.size(Pc.SliderWidth, height)
            .pointerInput(height) {
                val travel = (height - Pc.ThumbHeight - Pc.ThumbInset * 2).toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val inset = Pc.ThumbInset.toPx()
                    val half = Pc.ThumbHeight.toPx() / 2f
                    // the thumb's reach either side of its middle, in the slider's values
                    val reach = half / travel
                    // where a point on the track stands for (the thumb's middle there)
                    fun valueAt(y: Float) = 1f - (y - inset - half) / travel
                    // as it was when the touch landed
                    val from = current
                    val panelWasUp = hooks?.up?.invoke() == true
                    // where the finger has taken it, before a notch pulls it in
                    var raw = current
                    // landing well off the thumb (points from its middle; the pen's reach is
                    // shorter, landing where it points), the thumb goes there at once, onto a
                    // notch it lands on, and a panel up goes
                    val thumbY = inset + half + travel * (1f - from)
                    val off = kotlin.math.hypot(down.position.x - size.width / 2f, down.position.y - thumbY).toDp().value
                    val pen = down.type == PointerType.Stylus || down.type == PointerType.Eraser
                    val landed = sideSliderLand(valueAt(down.position.y), off, pen, reach, marks)
                    if (landed != null) {
                        raw = landed
                        change(landed)
                        hooks?.hide()
                    }
                    val jumped = landed != null
                    var last = down.position.y
                    var lastAt = down.position
                    var liftedAt = down.uptimeMillis
                    var dragged = false
                    var held = false
                    var lifted = false
                    // the system took the touch back (the pen coming near takes the screen from a
                    // finger): it wasn't lifted, so the panel stays up for the pen to tap its +
                    var taken = false
                    // follows the finger; false once it is lifted. Another pointer's event (the
                    // pen hovering in) isn't this touch's.
                    suspend fun AwaitPointerEventScope.follow(): Boolean {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return true
                        lastAt = c.position
                        if (!c.pressed) {
                            liftedAt = c.uptimeMillis
                            // a cancelled touch ends already consumed; a lift doesn't
                            taken = c.isConsumed
                            return false
                        }
                        // gone a few points along, it drags the thumb: the whole way from where
                        // it landed (a finger's wobble as it taps moves nothing)
                        if (!dragged && sideSliderDrags((c.position.y - down.position.y).toDp().value)) {
                            dragged = true
                            hooks?.show()
                        }
                        val dy = c.position.y - last
                        if (dragged && dy != 0f) {
                            last = c.position.y
                            // the farther out to the side the finger is, the finer the thumb follows
                            val across = (c.position.x - size.width / 2f).toDp().value
                            raw = (raw - dy / travel * sideSliderDragShare(across)).coerceIn(0f, 1f)
                            change(near(raw) ?: raw)
                        }
                        c.consume()
                        return true
                    }
                    withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (!lifted && !dragged) lifted = !follow()
                    }
                    // held still: the panel comes up
                    if (!lifted && !dragged) {
                        held = true
                        hooks?.show()
                    }
                    while (!lifted) lifted = !follow()
                    // a touch the pen took wasn't let go: the panel stays up for the pen to tap its +;
                    // held still, it stays up too
                    if (taken) {
                        hooks?.show()
                    } else if (!held) {
                        // a quick tap on the thumb brings the panel up or takes it away (a jump
                        // was done as it landed)
                        val seconds = (liftedAt - down.uptimeMillis) / 1000.0
                        when (sideSliderLift(valueAt(lastAt.y), from, reach, jumped, dragged, seconds, panelWasUp)) {
                            is SideSliderTap.Panel -> hooks?.show()
                            is SideSliderTap.ClosePanel -> hooks?.hide()
                            // let go after a drag, its panel fades away (#546)
                            is SideSliderTap.FadePanel -> hooks?.fade?.invoke()
                            else -> Unit
                        }
                    }
                }
            }
            .drawBehind {
                val inset = Pc.ThumbInset.toPx()
                val thumb = Size(Pc.ThumbWidth.toPx(), Pc.ThumbHeight.toPx())
                val at = Offset((size.width - thumb.width) / 2f, inset + (size.height - thumb.height - inset * 2) * (1f - value))
                val knob = RoundRect(at.x, at.y, at.x + thumb.width, at.y + thumb.height, CornerRadius(thumb.height / 2f))
                // the track has a window where the thumb is, so the thumb shows over the bar alone;
                // a lighter rim runs round it
                val corner = Pc.SliderCorner.toPx()
                val rim = Pc.SliderRimWidth.toPx()
                val inside = RoundRect(rim, rim, size.width - rim, size.height - rim, CornerRadius(corner - rim))
                val track = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRoundRect(inside)
                    addRoundRect(knob)
                }
                drawPath(track, Pc.SliderTrack)
                val ring = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(corner)))
                    addRoundRect(inside)
                }
                drawPath(ring, Pc.SliderRim)
                // the notches: short bars across the track; on one, the thumb shows a blue bar
                val bar = Size(NotchWidth.toPx(), NotchHeight.toPx())
                val travel = size.height - thumb.height - inset * 2
                for (n in notches) {
                    val y = inset + thumb.height / 2f + travel * (1f - n)
                    drawRoundRect(Pc.NotchMark, Offset((size.width - bar.width) / 2f, y - bar.height / 2f), bar, CornerRadius(bar.height / 2f))
                }
                // the thumb's soft shadow, a point below it: under the thumb, only its rim shows
                for (step in ThumbShadow) {
                    val grow = step.grow.dp.toPx()
                    drawRoundRect(
                        Color.Black.copy(alpha = step.alpha),
                        Offset(at.x - grow, at.y - grow + step.down.dp.toPx()),
                        Size(thumb.width + grow * 2f, thumb.height + grow * 2f),
                        CornerRadius(thumb.height / 2f + grow),
                    )
                }
                drawPath(Path().apply { addRoundRect(knob) }, Pc.SliderThumb)
                if (notches.any { kotlin.math.abs(it - value) < 1e-4f }) {
                    drawRoundRect(Pc.Accent, Offset((size.width - bar.width) / 2f, at.y + (thumb.height - bar.height) / 2f), bar, CornerRadius(bar.height / 2f))
                }
            },
    )
}

/** Liquify's ring: its reach as a thin dark circle with a light edge, a fine cross in its middle. */
@Composable
private fun LiquifyRing(vm: CanvasViewModel) {
    val at = vm.liquifyRingAt ?: return
    val r = vm.liquifyRingRadius
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        for ((width, color) in listOf(3.dp.toPx() to Color.White, 1.dp.toPx() to Color.Black)) {
            drawCircle(color, r, at, style = Stroke(width))
            val arm = 5.dp.toPx()
            drawLine(color, at - Offset(arm, 0f), at + Offset(arm, 0f), width)
            drawLine(color, at - Offset(0f, arm), at + Offset(0f, arm), width)
        }
    }
}

private val NotchWidth = 20.dp
private val NotchHeight = 4.dp

/** How a side slider's thumb shadow is drawn: worked out once, the same on either look. */
private val ThumbShadow: List<ShadowStep> by lazy { sideThumbShadow() }

/**
 * The brush's outline where the pen paints or hovers, in the brush's own shape (the round tip's a
 * circle): a thin dark line with a light edge outside it, or in the colour painted with. Hovering, the brush's
 * stamp fills it in the colour, as strong as the brush paints, if its Hover fill says so; and both
 * fade in once the pen has hovered a moment (none as it comes back from a stroke).
 */
@Composable
fun BrushCursor(vm: CanvasViewModel) {
    LiquifyRing(vm)
    val at = vm.cursorAt ?: return
    val r = vm.cursorRadius
    if (r < 2f) return
    val style = vm.cursorStyle
    val paint = CanvasSpace.color(vm.colorRgb())
    val shape = vm.cursorShape
    val turn = vm.cursorTurn
    val fill = vm.cursorFill.takeIf { vm.cursorHovering }
    // as the brush would paint at its estimated pressure: as strong, and as big; and as far as
    // the hover has faded in
    val look = vm.cursorFillLook
    val painted = hoverFillStrength(vm.opacity, look.opacity)
    val strength = hoverFillStrength(vm.opacity, look.opacity, vm.cursorFillShown)
    val lines = vm.cursorShown.coerceIn(0f, 1f)
    if (lines <= 0f && (fill == null || strength <= 0f)) return
    val fillR = r * look.size.coerceIn(0f, 1f)
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        // the stamp under the outline, turned as the stamps are
        if (fill != null && fillR >= 1f && strength > 0f) {
            rotate(Math.toDegrees(turn.toDouble()).toFloat(), pivot = at) {
                drawImage(
                    fill,
                    dstOffset = androidx.compose.ui.unit.IntOffset((at.x - fillR).roundToInt(), (at.y - fillR).roundToInt()),
                    dstSize = androidx.compose.ui.unit.IntSize((2f * fillR).roundToInt(), (2f * fillR).roundToInt()),
                    alpha = strength,
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(paint),
                )
            }
        }
        // its loops across the brush's diameter, about where it is, turned as the stamps are
        // (moved `by` pixels along its light edge's way, outside it)
        val (sin, cos) = kotlin.math.sin(turn) to kotlin.math.cos(turn)
        val edges = vm.cursorEdges
        fun paths(by: Float) = shape.mapIndexed { k, ring ->
            val edge = edges.getOrNull(k)?.takeIf { it.size == ring.size }
            Path().apply {
                for (i in 0 until ring.size / 2) {
                    val dx = ring[i * 2] * r * 2f + (edge?.get(i * 2) ?: 0f) * by
                    val dy = ring[i * 2 + 1] * r * 2f + (edge?.get(i * 2 + 1) ?: 0f) * by
                    val x = at.x + dx * cos - dy * sin
                    val y = at.y + dx * sin + dy * cos
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }
        }
        fun outline(color: Color, width: Float, by: Float = 0f) {
            val shown = color.copy(alpha = color.alpha * lines)
            if (shape.isEmpty()) drawCircle(shown, r + by, at, style = Stroke(width))
            for (p in paths(by)) drawPath(p, shown, style = Stroke(width))
        }
        // a line with a light edge just outside it, so the two read as one line on any colour:
        // dark on light paint, light on dark (an edge on both sides showed two lines on dark)
        fun edged(color: Color, width: Float, edge: Color) {
            val edgeWidth = CURSOR_EDGE.dp.toPx()
            outline(edge, edgeWidth, by = (width + edgeWidth) / 2f)
            outline(color, width)
        }
        // (a fill at the faintest opacities is as good as none: the lines show with it; whether
        // it fills is what the brush paints, not how far it has faded in, so the lines don't
        // come and go as it does)
        if (lines > 0f) when (cursorLines(style, vm.cursorOutline, filled = fill != null && painted >= CURSOR_FILL_SEEN)) {
            CursorLines.NONE -> Unit
            CursorLines.CONTRAST -> edged(Color.Black, 1.dp.toPx(), Color.White)
            CursorLines.COLOUR -> edged(paint, 1.5.dp.toPx(), Color(0x99FFFFFF))
        }
    }
}

/** A hover fill drawn at least this strong (the brush's opacity) shows by itself. */
private const val CURSOR_FILL_SEEN = 0.1f

/** The brush cursor's light edge, how wide (dp): beside its line, outside it. */
private const val CURSOR_EDGE = 1f

/**
 * How strongly the hover fill shows: the opacity painted with ([opacity]), times what the brush's
 * estimated hover pressure leaves of it ([atPressure]), times how far the hover has faded it in
 * ([shown]).
 */
internal fun hoverFillStrength(opacity: Float, atPressure: Float, shown: Float = 1f): Float =
    opacity.coerceIn(0f, 1f) * atPressure.coerceIn(0f, 1f) * shown.coerceIn(0f, 1f)

/** How the brush cursor's outline is drawn: not at all, a thin dark line with a light edge, or in the colour. */
internal enum class CursorLines { NONE, CONTRAST, COLOUR }

/**
 * The brush cursor's outline in [style], for a brush whose own outline is [brushOutline] (0 none,
 * 1 contrasting lines, 2 the colour), its hover fill shown under it if [filled]. Per brush, one
 * whose own is none shows its fill alone where it has one (hovering); painting, or with no fill,
 * it still shows contrasting lines, so a brush cursor turned on never goes missing.
 */
internal fun cursorLines(style: CanvasViewModel.CursorStyle, brushOutline: Int, filled: Boolean): CursorLines = when (style) {
    CanvasViewModel.CursorStyle.CONTRAST -> CursorLines.CONTRAST
    CanvasViewModel.CursorStyle.COLOR -> CursorLines.COLOUR
    CanvasViewModel.CursorStyle.BRUSH -> when (brushOutline) {
        0 -> if (filled) CursorLines.NONE else CursorLines.CONTRAST
        2 -> CursorLines.COLOUR
        else -> CursorLines.CONTRAST
    }
}

// =========================================================================
// Bottom Interface v4: Balanced 1-Row Dock + Selection in Top-Right + Matched Sizer
// =========================================================================

/**
 * Top-right Liquid Glass pill shown ONLY when Bottom Interface is ON.
 * Left-to-right order:
 * 1. Drawing Guides (leftmost)
 * 2. Selection (between Drawing Guides and QuickMenu)
 * 3. QuickMenu
 * 4. Pressure & Smoothing
 * 5. Guides checklist
 * 6. Shapes (rightmost)
 */
@Composable
fun BottomTopRightBar(
    vm: CanvasViewModel,
    shown: Float = 1f,
    modifier: Modifier = Modifier,
) {
    val corner = Pc.BarButtonHeight / 2
    val density = androidx.compose.ui.platform.LocalDensity.current
    val upPx = -with(density) { 56.dp.toPx() } * (1f - shown)

    @Composable
    fun glassEffect(alphaShown: Float): Modifier {
        val eff = shown * alphaShown
        return if (Pc.disableLiquidGlass) {
            if (eff <= 0.01f) Modifier
            else Modifier
                .clip(SmoothRoundedCornerShape(corner))
                .background(Pc.Bar, SmoothRoundedCornerShape(corner))
        } else {
            Modifier
                .then(rememberFrost(corner, BarGlass(shown = eff, moved = Offset(0f, upPx))))
                .clip(SmoothRoundedCornerShape(corner))
        }
    }

    val topRightActive = !Pc.disableLiquidGlass && (
        vm.panel == Panel.SHAPE_TOOL ||
            vm.bottomTopPanel != BottomTopPanel.NONE ||
            vm.guideEditing ||
            vm.selecting
        )

    LiquidMorphAnchor(
        anchorId = "bottom_top_right",
        corner = corner,
        modifier = modifier,
        active = topRightActive,
        glassSurface = { s -> glassEffect(s) },
    ) {
        Row(
            Modifier
                .height(Pc.BarButtonHeight)
                .keepsItsTouches()
                .trackGlassZone(GlassZone.TOP_RIGHT, enabled = !vm.barsHidden)
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ProvideGlassInk(
                GlassZone.TOP_RIGHT,
                fallbackGlyph = Pc.BarGlyph,
                fallbackText = Pc.BarText,
                fallbackRing = Pc.ColorRing,
            ) {
                val baseGlyph = LocalGlassInk.current?.glyph ?: Pc.BarGlyph

                // #6 from right (leftmost): Compact Drawing Guides — minimalist drafting compass
                val guideEditLit = animateHighlight(vm.guideEditing)
                Box(
                    Modifier
                        .size(36.dp, Pc.BarButtonHeight)
                        .tap {
                            if (vm.selecting) vm.closeSelecting()
                            if (vm.guideEditing) vm.closeGuideEditor(keep = true) else vm.openGuideEditor()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val ink = lerp(baseGlyph, Pc.BarGlyphSelected, guideEditLit)
                    Canvas(Modifier.size(20.dp)) {
                        val sw = 1.65.dp.toPx()
                        val cx = size.width * 0.5f
                        val headY = size.height * 0.22f
                        val headR = size.width * 0.11f
                        drawLine(ink, Offset(cx, size.height * 0.06f), Offset(cx, headY - headR), sw, StrokeCap.Round)
                        drawCircle(ink, headR, Offset(cx, headY), style = Stroke(sw))
                        drawLine(ink, Offset(cx - headR * 0.65f, headY + headR * 0.85f), Offset(size.width * 0.20f, size.height * 0.88f), sw, StrokeCap.Round)
                        drawLine(ink, Offset(cx + headR * 0.65f, headY + headR * 0.85f), Offset(size.width * 0.80f, size.height * 0.88f), sw, StrokeCap.Round)
                        val arc = Path().apply {
                            moveTo(size.width * 0.19f, size.height * 0.61f)
                            quadraticTo(cx, size.height * 0.74f, size.width * 0.81f, size.height * 0.61f)
                        }
                        drawPath(arc, ink.copy(alpha = 0.82f), style = Stroke(sw * 0.9f, cap = StrokeCap.Round))
                    }
                }

                // #5 from right (between Drawing Guides & QuickMenu): Selection tool
                ActionButton(
                    PcIcons.Selection,
                    tr("Selection"),
                    36.dp,
                    selected = vm.selecting || vm.hasSelection,
                    glyph = 30.dp,
                    upright = false,
                    onHold = { vm.reloadSelection() },
                ) {
                    vm.bottomTopPanel = BottomTopPanel.NONE
                    if (vm.guideEditing) vm.closeGuideEditor(keep = true)
                    vm.toggleSelecting()
                }

                // #4 from right: QuickMenu — minimalist 2x2 rounded grid with top-right diamond accent
                val qmLit = animateHighlight(vm.bottomTopPanel == BottomTopPanel.QUICK_MENU)
                Box(
                    Modifier
                        .size(36.dp, Pc.BarButtonHeight)
                        .tap { vm.toggleBottomTopPanel(BottomTopPanel.QUICK_MENU) },
                    contentAlignment = Alignment.Center,
                ) {
                    val ink = lerp(baseGlyph, Pc.BarGlyphSelected, qmLit)
                    Canvas(Modifier.size(20.dp)) {
                        val sw = 1.6.dp.toPx()
                        val pad = size.width * 0.14f
                        val gap = size.width * 0.14f
                        val cell = (size.width - pad * 2f - gap) / 2f
                        val cr = CornerRadius(2.2.dp.toPx())
                        val st = Stroke(sw, join = StrokeJoin.Round)
                        drawRoundRect(ink, Offset(pad, pad), Size(cell, cell), cr, style = st)
                        drawRoundRect(ink, Offset(pad, pad + cell + gap), Size(cell, cell), cr, style = st)
                        drawRoundRect(ink, Offset(pad + cell + gap, pad + cell + gap), Size(cell, cell), cr, style = st)
                        val dCx = pad + cell + gap + cell * 0.5f
                        val dCy = pad + cell * 0.5f
                        val halfD = cell * 0.52f
                        val diamond = Path().apply {
                            moveTo(dCx, dCy - halfD)
                            lineTo(dCx + halfD, dCy)
                            lineTo(dCx, dCy + halfD)
                            lineTo(dCx - halfD, dCy)
                            close()
                        }
                        drawPath(diamond, ink, style = Stroke(sw, join = StrokeJoin.Round))
                    }
                }

                // #3 from right: Pressure & Smoothing — minimalist L-axis smooth curve
                val presLit = animateHighlight(vm.bottomTopPanel == BottomTopPanel.PRESSURE)
                Box(
                    Modifier
                        .size(36.dp, Pc.BarButtonHeight)
                        .tap { vm.toggleBottomTopPanel(BottomTopPanel.PRESSURE) },
                    contentAlignment = Alignment.Center,
                ) {
                    val ink = lerp(baseGlyph, Pc.BarGlyphSelected, presLit)
                    Canvas(Modifier.size(20.dp)) {
                        val sw = 1.65.dp.toPx()
                        val left = size.width * 0.16f
                        val right = size.width * 0.86f
                        val top = size.height * 0.18f
                        val bottom = size.height * 0.84f
                        val axis = Path().apply {
                            moveTo(left, top)
                            lineTo(left, bottom)
                            lineTo(right, bottom)
                        }
                        drawPath(axis, ink.copy(alpha = 0.42f), style = Stroke(sw * 0.9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                        val curve = Path().apply {
                            moveTo(left + sw * 0.4f, bottom - sw * 0.4f)
                            cubicTo(
                                size.width * 0.52f, bottom - size.height * 0.04f,
                                size.width * 0.56f, top + size.height * 0.04f,
                                right, top + size.height * 0.02f,
                            )
                        }
                        drawPath(curve, ink, style = Stroke(sw * 1.1f, cap = StrokeCap.Round))
                    }
                }

                // #2 from right: Guides checklist — minimalist airy rounded grid frame
                val guideLit = animateHighlight(vm.bottomTopPanel == BottomTopPanel.GUIDES || vm.guide?.on == true)
                Box(
                    Modifier
                        .size(36.dp, Pc.BarButtonHeight)
                        .tap { vm.toggleBottomTopPanel(BottomTopPanel.GUIDES) },
                    contentAlignment = Alignment.Center,
                ) {
                    val ink = lerp(baseGlyph, Pc.BarGlyphSelected, guideLit)
                    Canvas(Modifier.size(20.dp)) {
                        val sw = 1.6.dp.toPx()
                        val pad = size.width * 0.14f
                        val box = size.width - pad * 2f
                        val cr = CornerRadius(3.4.dp.toPx())
                        drawRoundRect(ink, Offset(pad, pad), Size(box, box), cr, style = Stroke(sw))
                        val mid = size.width * 0.5f
                        drawLine(ink.copy(alpha = 0.78f), Offset(mid, pad + sw * 0.5f), Offset(mid, size.height - pad - sw * 0.5f), sw * 0.82f)
                        drawLine(ink.copy(alpha = 0.78f), Offset(pad + sw * 0.5f, mid), Offset(size.width - pad - sw * 0.5f, mid), sw * 0.82f)
                    }
                }

                // #1 from right (rightmost): Shapes tool
                ActionButton(
                    PcIcons.ShapeTool,
                    tr("Shapes"),
                    36.dp,
                    selected = vm.shapeToolActive || vm.panel == Panel.SHAPE_TOOL,
                    glyph = 29.dp,
                    upright = false,
                    rotation = -45f,
                    panelGroup = "panel_shapes",
                    dragOpen = { if (vm.panel != Panel.SHAPE_TOOL) vm.shapeToolPressed() },
                    dragDismiss = { if (vm.panel == Panel.SHAPE_TOOL) vm.toggle(Panel.SHAPE_TOOL) },
                ) {
                    if (vm.selecting) vm.closeSelecting()
                    if (vm.guideEditing) vm.closeGuideEditor(keep = true)
                    vm.shapeToolPressed()
                }
            }
        }
    }
}

/**
 * Single 1-row unified Bottom Liquid Glass dock with balanced, uniform spacing and proportional sliders:
 * [Brush/Eraser] [Sizer 22dp] [Color 22dp] [Fullscreen] | [Size% + Size Slider] [Opacity Slider + Opacity%] [Undo] [Redo] | [Layers] [Gallery]
 */
@Composable
fun BottomUnifiedBar(
    vm: CanvasViewModel,
    maxWidth: Dp,
    showSliders: Boolean,
    shown: Float = 1f,
    modifier: Modifier = Modifier,
) {
    val corner = 25.dp
    val density = androidx.compose.ui.platform.LocalDensity.current
    val downPx = with(density) { 64.dp.toPx() } * (1f - shown)

    @Composable
    fun glassEffect(alphaShown: Float): Modifier {
        val eff = shown * alphaShown
        return if (Pc.disableLiquidGlass) {
            if (eff <= 0.01f) Modifier
            else Modifier
                .clip(SmoothRoundedCornerShape(corner))
                .background(Pc.Bar, SmoothRoundedCornerShape(corner))
        } else {
            Modifier
                .then(rememberFrost(corner, BarGlass(shown = eff, moved = Offset(0f, downPx))))
                .clip(SmoothRoundedCornerShape(corner))
        }
    }

    val dockActive = !Pc.disableLiquidGlass && (vm.panel == Panel.COLOR || vm.panel == Panel.LAYERS)
    val lastSliderWhich = remember { androidx.compose.runtime.mutableStateOf(CanvasViewModel.SliderPanel.SIZE) }
    vm.sliderPanel?.let { lastSliderWhich.value = it }
    val sliderPanelOpen = showSliders && !dockActive && vm.sliderPanel != null && !vm.sliderPanelFading
    val sliderMorph = rememberLiquidMorph(
        expanded = sliderPanelOpen,
        triggerKey = vm.sliderPanel,
        preset = LiquidMorphPreset.CONTEXT_MENU,
    )
    androidx.compose.runtime.LaunchedEffect(vm.sliderPanelFading, sliderMorph.visible) {
        if (vm.sliderPanelFading && !sliderMorph.visible) {
            vm.sliderPanel = null
            vm.sliderPanelFading = false
        }
    }

    // Proportional sliders + uniform spacing + generous side padding
    val avail = (maxWidth - 32.dp).coerceAtLeast(360.dp)
    val innerPad = if (avail >= 780.dp) 22.dp else 14.dp
    val sliderW = ((avail - 580.dp) / 2f).coerceIn(72.dp, 165.dp)
    val divColor = if (Pc.light) Color(0x1E000000) else Color(0x26FFFFFF)

    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 10.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        if (sliderMorph.visible) {
            val which = vm.sliderPanel ?: lastSliderWhich.value
            val xOff = if (which == CanvasViewModel.SliderPanel.SIZE) -(sliderW / 2 + 20.dp) else (sliderW / 2 - 4.dp)
            val anchored = sliderMorph.withContext(
                anchorId = null,
                anchor = null,
                origin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f),
                clampToTarget = false,
            )
            val panelLook = PanelLook(
                alpha = anchored.glassAlpha,
                scale = 1f,
                pivot = Offset.Zero,
                contentAlpha = anchored.contentAlpha,
                morph = anchored,
            )
            androidx.compose.runtime.CompositionLocalProvider(LocalLiquidMorph provides anchored) {
                ProvidePanelLook(panelLook) {
                    SliderPanel(
                        vm,
                        which,
                        Modifier
                            .offset(x = xOff, y = (-62).dp)
                            .wrapContentSize(Alignment.BottomCenter, unbounded = true)
                            .size(SliderPanelSide)
                            .liquidGlassMorph(morph = anchored, corner = 22.dp, solidFallbackFill = if (Pc.disableLiquidGlass) SliderPanelFill else null)
                            .then(if (!sliderPanelOpen) Modifier.takingNoTouches() else Modifier),
                        gone = { 0f },
                        right = false,
                    )
                }
            }
        }

        LiquidMorphAnchor(
            anchorId = "bottom_dock",
            corner = corner,
            modifier = Modifier.fillMaxWidth(),
            active = dockActive,
            glassSurface = { s -> glassEffect(s) },
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .keepsItsTouches()
                    .onGloballyPositioned { vm.sideBarOnWindow = it.boundsInWindow() }
                    .trackGlassZone(GlassZone.TOP_RIGHT, enabled = !vm.barsHidden)
                    .padding(horizontal = innerPad),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                ProvideGlassInk(
                    GlassZone.TOP_RIGHT,
                    fallbackGlyph = Pc.BarGlyph,
                    fallbackText = Pc.BarText,
                    fallbackRing = Pc.ColorRing,
                ) {
                    val dockInk = LocalGlassInk.current?.glyph ?: Pc.SideGlyph
                    val dockText = LocalGlassInk.current?.text ?: Pc.BarText

                    // Left cluster: Switch | Sizer (22dp circle) | Color (22dp circle) | Fullscreen
                    BrushEraserSwitchButton(vm, dockInk)
                    BrushSizerButton(vm, dockText)
                    ColorButton(vm, 36.dp, upright = false)
                    FullscreenToggleButton(vm, dockInk)

                    Box(Modifier.size(1.dp, 22.dp).background(divColor))

                    // Middle cluster: Proportional Size & Opacity sliders + Undo & Redo
                    if (showSliders) {
                        val sizePctAnchorRef = remember { arrayOfNulls<androidx.compose.ui.geometry.Rect>(1) }
                        val opacityPctAnchorRef = remember { arrayOfNulls<androidx.compose.ui.geometry.Rect>(1) }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                Modifier
                                    .widthIn(min = 32.dp)
                                    .height(34.dp)
                                    .registerMorphAnchor("slider_num_size", 10.dp)
                                    .onGloballyPositioned { sizePctAnchorRef[0] = it.boundsInRoot() }
                                    .tap {
                                        val b = sizePctAnchorRef[0]
                                        if (b != null) vm.openSliderNumeric(true, b.top, b.center.x)
                                        else vm.openSliderNumeric(true, 120f)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("${sideSliderShownPercent(true, vm.size)}%", color = dockText, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                            HorizontalBrushSlider(
                                value = vm.size,
                                onChange = vm::changeSize,
                                modifier = Modifier.width(sliderW),
                                panel = panel(vm, CanvasViewModel.SliderPanel.SIZE),
                                notches = vm.sizeNotches,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            HorizontalBrushSlider(
                                value = vm.opacity,
                                onChange = vm::changeOpacity,
                                modifier = Modifier.width(sliderW),
                                panel = panel(vm, CanvasViewModel.SliderPanel.OPACITY),
                                notches = vm.opacityNotches,
                            )
                            Box(
                                Modifier
                                    .widthIn(min = 36.dp)
                                    .height(34.dp)
                                    .registerMorphAnchor("slider_num_opacity", 10.dp)
                                    .onGloballyPositioned { opacityPctAnchorRef[0] = it.boundsInRoot() }
                                    .tap {
                                        val b = opacityPctAnchorRef[0]
                                        if (b != null) vm.openSliderNumeric(false, b.top, b.center.x)
                                        else vm.openSliderNumeric(false, 120f)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("${sideSliderShownPercent(false, vm.opacity)}%", color = dockText, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                    }

                    // Undo & Redo right beside the sliders with uniform spacing
                    SideButton(
                        PcIcons.Undo,
                        tr("Undo"),
                        vm.canUndo,
                        Modifier,
                        repeats = true,
                        zone = GlassZone.SIDE_UNDO,
                    ) { vm.undoByPerson() }
                    SideButton(
                        PcIcons.Redo,
                        tr("Redo"),
                        vm.canRedo,
                        Modifier,
                        repeats = true,
                        zone = GlassZone.SIDE_REDO,
                    ) { vm.redoByPerson() }

                    Box(Modifier.size(1.dp, 22.dp).background(divColor))

                    // Right cluster: Layers | Gallery
                    ToolButton(
                        PcIcons.Layers,
                        tr("Layers"),
                        36.dp,
                        selected = vm.panel == Panel.LAYERS,
                        upright = false,
                        panelGroup = "panel_layers",
                        dragOpen = { if (vm.panel != Panel.LAYERS) vm.toggle(Panel.LAYERS) },
                        dragDismiss = { if (vm.panel == Panel.LAYERS) vm.toggle(Panel.LAYERS) },
                    ) { vm.toggle(Panel.LAYERS) }
                    Box(
                        Modifier
                            .height(40.dp)
                            .tap { vm.closeArtwork() }
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            tr("Gallery"),
                            color = dockText,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

/** Custom minimalist Brush <-> Eraser toggle button. */
@Composable
private fun BrushEraserSwitchButton(vm: CanvasViewModel, baseInk: Color) {
    val isEraser = vm.tool == ToolKind.ERASE
    val active = animateHighlight(isEraser)
    val tint = lerp(baseInk, Pc.Accent, active)
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (isEraser) Pc.Accent.copy(alpha = 0.16f) else Color.Transparent)
            .tap {
                if (vm.panel != Panel.NONE) vm.closePanels()
                vm.toolPressed(if (isEraser) ToolKind.PAINT else ToolKind.ERASE)
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(19.dp)) {
            val sw = 1.6.dp.toPx()
            val nib = Path().apply {
                moveTo(size.width * 0.14f, size.height * 0.56f)
                lineTo(size.width * 0.52f, size.height * 0.18f)
                lineTo(size.width * 0.64f, size.height * 0.30f)
                lineTo(size.width * 0.26f, size.height * 0.68f)
                close()
            }
            if (!isEraser) drawPath(nib, tint) else drawPath(nib, tint, style = Stroke(sw, join = StrokeJoin.Round))
            val er = Path().apply {
                moveTo(size.width * 0.44f, size.height * 0.72f)
                lineTo(size.width * 0.72f, size.height * 0.44f)
                lineTo(size.width * 0.86f, size.height * 0.58f)
                lineTo(size.width * 0.58f, size.height * 0.86f)
                close()
            }
            if (isEraser) drawPath(er, tint) else drawPath(er, tint, style = Stroke(sw, join = StrokeJoin.Round))
            drawLine(tint.copy(alpha = 0.72f), Offset(size.width * 0.74f, size.height * 0.16f), Offset(size.width * 0.86f, size.height * 0.28f), sw * 0.85f, StrokeCap.Round)
            drawLine(tint.copy(alpha = 0.72f), Offset(size.width * 0.14f, size.height * 0.74f), Offset(size.width * 0.26f, size.height * 0.86f), sw * 0.85f, StrokeCap.Round)
        }
    }
}

/** Circular Brush Sizer matching exact Pc.ColorDot (22.dp) size; tap opens Brush Studio. */
@Composable
private fun BrushSizerButton(vm: CanvasViewModel, ink: Color) {
    val pct = sideSliderShownPercent(true, vm.size)
    val ringColor = if (Pc.light) Color(0x36000000) else Color(0x52FFFFFF)
    val fillColor = if (Pc.light) Color(0x14000000) else Color(0x1CFFFFFF)
    Box(
        Modifier
            .size(36.dp)
            .tap { vm.openStudio() },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(Pc.ColorDot)
                .clip(CircleShape)
                .background(fillColor)
                .border(1.1.dp, ringColor, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "$pct",
                color = ink,
                fontSize = if (pct >= 100) 8.sp else 9.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/** Custom minimalist Fullscreen toggle button (4 rounded corner brackets). */
@Composable
private fun FullscreenToggleButton(vm: CanvasViewModel, ink: Color) {
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .tap { vm.toggleBars() },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(18.dp)) {
            val sw = 1.65.dp.toPx()
            val pad = size.width * 0.14f
            val arm = size.width * 0.24f
            val w = size.width
            val h = size.height
            fun corner(x: Float, y: Float, dx: Float, dy: Float) {
                val p = Path().apply {
                    moveTo(x + dx, y)
                    lineTo(x, y)
                    lineTo(x, y + dy)
                }
                drawPath(p, ink, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            corner(pad, pad, arm, arm)
            corner(w - pad, pad, -arm, arm)
            corner(pad, h - pad, arm, -arm)
            corner(w - pad, h - pad, -arm, -arm)
        }
    }
}

@Composable
fun BottomToolRail(
    vm: CanvasViewModel,
    maxHeight: Dp,
    right: Boolean = false,
    shown: Float = 1f,
    modifier: Modifier = Modifier,
) {
    val corner = 24.dp
    val railWidth = 48.dp
    val density = androidx.compose.ui.platform.LocalDensity.current
    val asidePx = with(density) { (railWidth + 16.dp).toPx() } * (1f - shown) * if (right) 1f else -1f

    @Composable
    fun glassEffect(alphaShown: Float): Modifier {
        val eff = shown * alphaShown
        return if (Pc.disableLiquidGlass) {
            if (eff <= 0.01f) Modifier
            else Modifier
                .clip(SmoothRoundedCornerShape(corner))
                .background(Pc.Bar, SmoothRoundedCornerShape(corner))
        } else {
            Modifier
                .then(rememberFrost(corner, BarGlass(shown = eff, moved = Offset(asidePx, 0f))))
                .clip(SmoothRoundedCornerShape(corner))
        }
    }

    val railActive = !Pc.disableLiquidGlass && (
        vm.panel == Panel.ACTIONS ||
            vm.panel == Panel.ADJUSTMENTS ||
            vm.panel == Panel.BRUSHES ||
            vm.panel == Panel.SPECIAL_PEN ||
            vm.panel == Panel.ARTBOARDS
        )
    val btn = ((maxHeight - 180.dp) / 9f).coerceIn(32.dp, 42.dp)
    val panelOpen = vm.panel == Panel.LAYERS || vm.panel == Panel.COLOR || vm.transforming || vm.selecting || vm.adjustment != null
    val divColor = if (Pc.light) Color(0x22000000) else Color(0x28FFFFFF)

    Box(
        modifier.padding(
            start = if (!right) 14.dp else 0.dp,
            end = if (right) 14.dp else 0.dp,
            bottom = 60.dp,
        ),
    ) {
        LiquidMorphAnchor(
            anchorId = "bottom_rail",
            corner = corner,
            active = railActive,
            glassSurface = { s -> glassEffect(s) },
        ) {
            Column(
                Modifier
                    .width(railWidth)
                    .keepsItsTouches()
                    .trackGlassZone(GlassZone.TOP_LEFT, enabled = !vm.barsHidden)
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                ProvideGlassInk(
                    GlassZone.TOP_LEFT,
                    fallbackGlyph = Pc.BarGlyph,
                    fallbackText = Pc.BarText,
                    fallbackRing = Pc.ColorRing,
                ) {
                    Box(Modifier.onGloballyPositioned { vm.setBottomRailButtonY("ACTIONS", it.boundsInRoot().center.y) }) {
                        ActionButton(
                            PcIcons.Actions,
                            tr("Actions"),
                            btn,
                            selected = vm.panel == Panel.ACTIONS,
                            upright = true,
                            panelGroup = "panel_actions",
                            dragOpen = { if (vm.panel != Panel.ACTIONS) vm.toggle(Panel.ACTIONS) },
                            dragDismiss = { if (vm.panel == Panel.ACTIONS) vm.toggle(Panel.ACTIONS) },
                        ) { vm.toggle(Panel.ACTIONS) }
                    }
                    Box(Modifier.onGloballyPositioned { vm.setBottomRailButtonY("ADJUSTMENTS", it.boundsInRoot().center.y) }) {
                        ActionButton(
                            PcIcons.Adjustments,
                            tr("Adjustments"),
                            btn,
                            selected = vm.panel == Panel.ADJUSTMENTS || vm.adjustment != null || vm.opacityLayer != null || vm.recoloring,
                            upright = true,
                            panelGroup = "panel_adjustments",
                            dragOpen = { if (vm.panel != Panel.ADJUSTMENTS) vm.adjustmentsPressed() },
                            dragDismiss = { if (vm.panel == Panel.ADJUSTMENTS) vm.toggle(Panel.ADJUSTMENTS) },
                        ) { vm.adjustmentsPressed() }
                    }
                    ActionButton(
                        PcIcons.Transform,
                        tr("Transform"),
                        btn,
                        selected = vm.transforming,
                        glyph = 40.dp,
                        upright = true,
                    ) { vm.toggleTransform() }
                    Box(Modifier.onGloballyPositioned { vm.setBottomRailButtonY("ARTBOARDS", it.boundsInRoot().center.y) }) {
                        ArtboardTopBarButton(vm, btn, upright = true)
                    }

                    Box(Modifier.padding(vertical = 3.dp).size(24.dp, 1.dp).background(divColor))

                    Box(Modifier.onGloballyPositioned { vm.setBottomRailButtonY("BRUSH_PAINT", it.boundsInRoot().center.y) }) {
                        ToolButton(
                            if (vm.adjustPencil) PcIcons.BrushPaintedOn else PcIcons.Brush,
                            tr("Paint"),
                            btn,
                            selected = vm.adjustPencil || (!panelOpen && !vm.specialPenActive && vm.tool == ToolKind.PAINT),
                            onHold = { vm.toolHeld(ToolKind.PAINT) },
                            upright = true,
                        ) { vm.toolPressed(ToolKind.PAINT) }
                    }
                    Box(Modifier.onGloballyPositioned { vm.setBottomRailButtonY("BRUSH_BLUR", it.boundsInRoot().center.y) }) {
                        ToolButton(
                            PcIcons.BlurDrop,
                            tr("Blur"),
                            btn,
                            selected = !panelOpen && !vm.specialPenActive && vm.tool == ToolKind.BLUR,
                            onHold = { vm.toolHeld(ToolKind.BLUR) },
                            upright = true,
                            rotation = 45f,
                        ) { vm.toolPressed(ToolKind.BLUR) }
                    }
                    Box(Modifier.onGloballyPositioned { vm.setBottomRailButtonY("BRUSH_SMUDGE", it.boundsInRoot().center.y) }) {
                        ToolButton(
                            PcIcons.Smudge,
                            tr("Smudge"),
                            btn,
                            selected = !panelOpen && !vm.specialPenActive && vm.tool == ToolKind.SMUDGE,
                            onHold = { vm.toolHeld(ToolKind.SMUDGE) },
                            upright = true,
                        ) { vm.toolPressed(ToolKind.SMUDGE) }
                    }
                    Box(Modifier.onGloballyPositioned { vm.setBottomRailButtonY("BRUSH_ERASE", it.boundsInRoot().center.y) }) {
                        ToolButton(
                            PcIcons.Erase,
                            tr("Erase"),
                            btn,
                            selected = !panelOpen && !vm.specialPenActive && vm.tool == ToolKind.ERASE,
                            onHold = { vm.toolHeld(ToolKind.ERASE) },
                            upright = true,
                        ) { vm.toolPressed(ToolKind.ERASE) }
                    }
                    Box(Modifier.onGloballyPositioned { vm.setBottomRailButtonY("SPECIAL_PEN", it.boundsInRoot().center.y) }) {
                        ToolButton(
                            PcIcons.SpecialPen,
                            tr("Special Pen"),
                            btn,
                            selected = vm.specialPenActive || vm.panel == Panel.SPECIAL_PEN,
                            upright = true,
                            panelGroup = "panel_special_pen",
                            dragOpen = { if (vm.panel != Panel.SPECIAL_PEN) vm.specialPenPressed() },
                            dragDismiss = { if (vm.panel == Panel.SPECIAL_PEN) vm.toggle(Panel.SPECIAL_PEN) },
                        ) { vm.specialPenPressed() }
                    }

                    Box(Modifier.padding(vertical = 3.dp).size(24.dp, 1.dp).background(divColor))

                    BottomModifyButton(vm, btn)
                }
            }
        }
    }
}

@Composable
private fun BottomModifyButton(vm: CanvasViewModel, height: Dp) {
    val placed = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val ink = LocalGlassInk.current?.glyph ?: Pc.SideGlyph
    Box(
        Modifier
            .size(40.dp, height)
            .onPlaced { placed[0] = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    fun onWindow(p: Offset): Offset = (placed[0]?.takeIf { it.isAttached }?.localToWindow(p) ?: p) / density
                    val first = onWindow(down.position)
                    val touch = vm.modifyTouch(down.id.value, first.x, first.y, down.uptimeMillis)
                    var lifted = false
                    try {
                        while (!lifted) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: continue
                            if (!c.pressed) {
                                touch.lifted(c.id.value, cancelled = c.isConsumed)
                                c.consume()
                                lifted = true
                            } else {
                                val on = c.position.x in 0f..size.width.toFloat() && c.position.y in 0f..size.height.toFloat()
                                val at = onWindow(c.position)
                                touch.moved(c.id.value, at.x, at.y, c.uptimeMillis, onButton = on)
                                c.consume()
                            }
                        }
                    } finally {
                        if (!lifted) touch.lifted(down.id.value, cancelled = true)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(Pc.ModifySize * 0.92f).drawBehind {
                val w = Pc.ModifyStroke.toPx()
                drawRoundRect(
                    if (vm.modifyLit) Pc.Accent else ink,
                    topLeft = Offset(w / 2f, w / 2f),
                    size = Size(size.width - w, size.height - w),
                    cornerRadius = CornerRadius(Pc.ModifyCorner.toPx() - w / 2f),
                    style = Stroke(w),
                )
            },
        )
    }
}

/** Exact 90-degree horizontal rotation of BrushSlider with sleek proportional sizing. */
@Composable
private fun HorizontalBrushSlider(
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    panel: SliderPanelHooks? = null,
    notches: List<Float> = emptyList(),
) {
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val hooks by rememberUpdatedState(panel)
    val marks by rememberUpdatedState(notches)
    val trackHeight = 32.dp
    val thumbW = 16.dp
    val thumbH = 24.dp
    val insetDp = 4.dp
    fun near(v: Float, reach: Float = CanvasViewModel.NOTCH_NEAR) =
        marks.filter { kotlin.math.abs(it - v) < reach }.minByOrNull { kotlin.math.abs(it - v) }

    Box(
        modifier
            .height(trackHeight)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val inset = insetDp.toPx()
                    val half = thumbW.toPx() / 2f
                    val travel = (size.width - thumbW.toPx() - inset * 2f).coerceAtLeast(1f)
                    val reach = half / travel
                    fun valueAt(x: Float) = ((x - inset - half) / travel).coerceIn(0f, 1f)
                    val from = current
                    val panelWasUp = hooks?.up?.invoke() == true
                    var raw = current
                    val thumbX = inset + half + travel * from
                    val off = kotlin.math.hypot(down.position.x - thumbX, down.position.y - size.height / 2f).toDp().value
                    val pen = down.type == PointerType.Stylus || down.type == PointerType.Eraser
                    val landed = sideSliderLand(valueAt(down.position.x), off, pen, reach, marks)
                    if (landed != null) {
                        raw = landed
                        change(landed)
                        hooks?.hide()
                    }
                    val jumped = landed != null
                    var last = down.position.x
                    var lastAt = down.position
                    var liftedAt = down.uptimeMillis
                    var dragged = false
                    var held = false
                    var lifted = false
                    var taken = false
                    suspend fun AwaitPointerEventScope.follow(): Boolean {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return true
                        lastAt = c.position
                        if (!c.pressed) {
                            liftedAt = c.uptimeMillis
                            taken = c.isConsumed
                            return false
                        }
                        if (!dragged && sideSliderDrags((c.position.x - down.position.x).toDp().value)) {
                            dragged = true
                            hooks?.show()
                        }
                        val dx = c.position.x - last
                        if (dragged && dx != 0f) {
                            last = c.position.x
                            val across = (c.position.y - size.height / 2f).toDp().value
                            raw = (raw + dx / travel * sideSliderDragShare(across)).coerceIn(0f, 1f)
                            change(near(raw) ?: raw)
                        }
                        c.consume()
                        return true
                    }
                    withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (!lifted && !dragged) lifted = !follow()
                    }
                    if (!lifted && !dragged) {
                        held = true
                        hooks?.show()
                    }
                    while (!lifted) lifted = !follow()
                    if (taken) {
                        hooks?.show()
                    } else if (!held) {
                        val seconds = (liftedAt - down.uptimeMillis) / 1000.0
                        when (sideSliderLift(valueAt(lastAt.x), from, reach, jumped, dragged, seconds, panelWasUp)) {
                            is SideSliderTap.Panel -> hooks?.show()
                            is SideSliderTap.ClosePanel -> hooks?.hide()
                            is SideSliderTap.FadePanel -> hooks?.fade?.invoke()
                            else -> Unit
                        }
                    }
                }
            }
            .drawBehind {
                val inset = insetDp.toPx()
                val thumb = Size(thumbW.toPx(), thumbH.toPx())
                val travel = (size.width - thumb.width - inset * 2f).coerceAtLeast(1f)
                val at = Offset(inset + travel * value.coerceIn(0f, 1f), (size.height - thumb.height) / 2f)
                val knob = RoundRect(at.x, at.y, at.x + thumb.width, at.y + thumb.height, CornerRadius(thumb.width / 2f))
                val corner = 11.dp.toPx()
                val rim = Pc.SliderRimWidth.toPx()
                val inside = RoundRect(rim, rim, size.width - rim, size.height - rim, CornerRadius(corner - rim))
                val track = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRoundRect(inside)
                    addRoundRect(knob)
                }
                val trackFill = if (!Pc.disableLiquidGlass && Pc.light) Color(0x20000000) else Pc.SliderTrack
                drawPath(track, trackFill)
                val ring = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(corner)))
                    addRoundRect(inside)
                }
                val rimColor = if (!Pc.disableLiquidGlass && Pc.light) Color(0x28000000) else Pc.SliderRim
                drawPath(ring, rimColor)
                val bar = Size(NotchHeight.toPx(), (NotchWidth - 4.dp).toPx())
                for (n in notches) {
                    val x = inset + thumb.width / 2f + travel * n.coerceIn(0f, 1f)
                    drawRoundRect(Pc.NotchMark, Offset(x - bar.width / 2f, (size.height - bar.height) / 2f), bar, CornerRadius(bar.width / 2f))
                }
                for (step in ThumbShadow) {
                    val grow = step.grow.dp.toPx()
                    drawRoundRect(
                        Color.Black.copy(alpha = step.alpha),
                        Offset(at.x - grow, at.y - grow + step.down.dp.toPx()),
                        Size(thumb.width + grow * 2f, thumb.height + grow * 2f),
                        CornerRadius(thumb.width / 2f + grow),
                    )
                }
                drawPath(Path().apply { addRoundRect(knob) }, Pc.SliderThumb)
                if (notches.any { kotlin.math.abs(it - value) < 1e-4f }) {
                    drawRoundRect(Pc.Accent, Offset(at.x + (thumb.width - bar.width) / 2f, (size.height - bar.height) / 2f), bar, CornerRadius(bar.width / 2f))
                }
            },
    )
}

/**
 * Minimalist modern 45-degree Artboards button (clean rounded page + plus badge),
 * placed right beside the Transform cursor on the left top bar pill.
 */
@Composable
private fun ArtboardTopBarButton(
    vm: CanvasViewModel,
    width: Dp,
    upright: Boolean,
) {
    val selected = vm.panel == Panel.ARTBOARDS
    val lit = animateHighlight(selected)
    val baseInk = LocalGlassInk.current?.glyph ?: Pc.BarGlyph
    val ink = lerp(baseInk, Pc.BarGlyphSelected, lit)
    val glyphScale = Pc.barGlyphScale(width)
    val boxMod = if (upright) {
        Modifier.size(Pc.BarButtonHeight, width)
    } else {
        Modifier.size(width, Pc.BarButtonHeight)
    }
    Box(
        boxMod.tap { vm.toggle(Panel.ARTBOARDS) },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            Modifier
                .size(16.5.dp * glyphScale)
                .graphicsLayer {
                    rotationZ = 45f
                },
        ) {
            val w = size.width
            val h = size.height
            val sw = 1.35.dp.toPx() * glyphScale

            // Minimalist rounded document outline with crisp folded top-right corner & open bottom-right for (+)
            val page = Path().apply {
                moveTo(w * 0.56f, h * 0.10f)
                lineTo(w * 0.24f, h * 0.10f)
                quadraticTo(w * 0.12f, h * 0.10f, w * 0.12f, h * 0.22f)
                lineTo(w * 0.12f, h * 0.78f)
                quadraticTo(w * 0.12f, h * 0.90f, w * 0.24f, h * 0.90f)
                lineTo(w * 0.45f, h * 0.90f)
            }
            drawPath(page, ink, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))

            // Folded corner & upper right side stopping neatly above the (+) circle
            val fold = Path().apply {
                moveTo(w * 0.56f, h * 0.10f)
                lineTo(w * 0.80f, h * 0.34f)
                lineTo(w * 0.80f, h * 0.46f)
            }
            drawPath(fold, ink, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            val innerFold = Path().apply {
                moveTo(w * 0.56f, h * 0.10f)
                lineTo(w * 0.56f, h * 0.28f)
                quadraticTo(w * 0.56f, h * 0.34f, w * 0.62f, h * 0.34f)
                lineTo(w * 0.80f, h * 0.34f)
            }
            drawPath(innerFold, ink, style = Stroke(sw * 0.9f, cap = StrokeCap.Round, join = StrokeJoin.Round))

            // Two subtle minimalist content lines inside page
            drawLine(ink.copy(alpha = 0.55f), Offset(w * 0.26f, h * 0.46f), Offset(w * 0.50f, h * 0.46f), sw * 0.85f, StrokeCap.Round)
            drawLine(ink.copy(alpha = 0.55f), Offset(w * 0.26f, h * 0.62f), Offset(w * 0.44f, h * 0.62f), sw * 0.85f, StrokeCap.Round)

            // Crisp modern (+) badge at bottom-right
            val cx = w * 0.73f
            val cy = h * 0.73f
            val r = w * 0.23f
            drawCircle(ink, radius = r, center = Offset(cx, cy), style = Stroke(sw))
            val arm = r * 0.48f
            drawLine(ink, Offset(cx - arm, cy), Offset(cx + arm, cy), sw, StrokeCap.Round)
            drawLine(ink, Offset(cx, cy - arm), Offset(cx, cy + arm), sw, StrokeCap.Round)
        }
    }
}
