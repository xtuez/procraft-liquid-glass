package io.github.artcraftandroid.procraft.ui

import io.github.artcraftandroid.procraft.tr
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.SelectionKind
import io.github.artcraftandroid.procraft.canvas.SelectionPopup
import io.github.artcraftandroid.procraft.canvas.toScreen
import io.github.artcraftandroid.procraft.core.selectMarkSegments
import kotlin.math.roundToInt
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextOverflow
import io.github.artcraftandroid.procraft.canvas.BottomTopPanel
import io.github.artcraftandroid.procraft.canvas.Panel

/** The selection toolbar's buttons with room for all of it (landscape), its widest icon, and its ways' pill. */
private val SelectionButtonRoomy = 83.dp
private val SelectionIcon = 44.dp
private val SelectionPill = 524.dp
private val FeatherWidth = 250.dp
private val StartDot = Color(0xFFC7C7C7)

/** The selection tool's hover mark: a thin dark line over a light edge, seen on any colour. */
private val MarkLine = Color(0x8C000000)
private val MarkEdge = Color(0x8CFFFFFF)
private val SavedThumb = Color(0xFF000000)
/** A kept selection's row slid left this far shows Delete (59 x 38, 13 in from the right) beside it. */
private val SavedReveal = 82.dp
private val SavedDelete = Color(0xFFEE4246)

/** The selection tool's floating toolbar: its four ways, and what can be done with the selection. */
@Composable
fun SelectionToolbar(vm: CanvasViewModel, screenWidth: Dp, modifier: Modifier = Modifier) {
    val has = vm.hasSelection
    val drawing = vm.freehand.isNotEmpty()
    FloatingToolbar(
        toolbarLayout(screenWidth, 8, SelectionButtonRoomy, SelectionIcon, SelectionPill),
        onBackground = { vm.selectionPopup = SelectionPopup.NONE },
        modifier = modifier,
        segments = {
            for (kind in SelectionKind.entries) {
                val icon = when (kind) {
                    SelectionKind.AUTOMATIC -> PcIcons.Automatic
                    SelectionKind.FREEHAND -> PcIcons.Freehand
                    SelectionKind.RECTANGLE -> PcIcons.RectangleShape
                    SelectionKind.ELLIPSE -> PcIcons.EllipseShape
                }
                // drawn in a 44 frame, shown 41 across
                Segment(icon, kind.label, vm.selectionKind == kind, iconSize = 41.dp) { vm.chooseSelectionKind(kind) }
            }
        },
    ) { w ->
        // a long name smaller only where the buttons are narrow
        val long = if (w < SelectionButtonRoomy) 11.sp else 12.5.sp
        // selecting by colour always adds: Add shows chosen, and only the other ways can remove,
        // and only from a selection there is
        val joins = vm.selectionKind != SelectionKind.AUTOMATIC
        val removable = joins && has
        ToolbarButton(PcIcons.SelectAdd, tr("Add"), active = !removable || !vm.selectionRemoves, width = w, iconSize = 44.dp) {
            if (joins) vm.chooseSelectionRemoves(false)
        }
        ToolbarButton(PcIcons.SelectRemove, tr("Remove"), active = removable && vm.selectionRemoves, enabled = removable, width = w, iconSize = 44.dp) { vm.chooseSelectionRemoves(true) }
        ToolbarButton(PcIcons.Invert, tr("Invert"), enabled = has, width = w, iconSize = 44.dp) { vm.invertSelection() }
        ToolbarButton(PcIcons.SelectCopyPaste, tr("Copy & Paste"), enabled = has || drawing, width = w, iconSize = 44.dp, labelSize = long) { vm.copySelectionToLayer() }
        ToolbarButton(PcIcons.Feather, tr("Feather"), active = vm.selectionPopup == SelectionPopup.FEATHER, enabled = has || drawing, width = w, iconSize = 44.dp) {
            vm.openSelectionPopup(SelectionPopup.FEATHER)
        }
        ToolbarButton(PcIcons.SaveLoad, tr("Save & Load"), active = vm.selectionPopup == SelectionPopup.SAVED, enabled = has || drawing, width = w, iconSize = 44.dp, labelSize = long) {
            vm.openSelectionPopup(SelectionPopup.SAVED)
        }
        ToolbarButton(PcIcons.ColorFill, tr("Color Fill"), active = vm.colorFill, width = w, iconSize = 37.dp) { vm.toggleColorFill() }
        // on a model: a selection reaches every surface under it
        if (vm.modelOpen) ToolbarButton(PcIcons.XRay, tr("X-Ray"), active = vm.selectionXRay, width = w, iconSize = 44.dp) { vm.toggleSelectionXRay() }
        ToolbarButton(PcIcons.ClearSelection, tr("Clear"), enabled = has || drawing, width = w, iconSize = 44.dp) { vm.clearSelection() }
    }
}

/** A popover over the selection toolbar: feathering the selection, or the selections kept. */
@Composable
fun SelectionPopover(vm: CanvasViewModel, screenWidth: Dp, screenHeight: Dp) {
    val popup = vm.selectionPopup
    if (popup == SelectionPopup.NONE) return
    val width = if (popup == SelectionPopup.FEATHER) FeatherWidth else MenuWidth
    val layout = toolbarLayout(screenWidth, 8, SelectionButtonRoomy, SelectionIcon, SelectionPill)
    val centre = toolbarButtonCentre(screenWidth, layout, if (popup == SelectionPopup.FEATHER) 4 else 5, 8)
    val left = (centre - width / 2).coerceIn(0.dp, screenWidth - width)
    MenuPopover(left, toolbarButtonsTop(screenHeight), width) {
        when (popup) {
            SelectionPopup.FEATHER -> {
                MenuTitle(tr("Feather"))
                Spacer(Modifier.height(4.dp))
                Column(Modifier.fillMaxWidth().clip(SmoothRoundedCornerShape(MenuGroupCorner)).background(MenuGroup).padding(vertical = 8.dp)) {
                    val amount = vm.featherAmount
                    SliderRow(tr("Amount"), amount, if (amount <= 0f) tr("None") else "${(amount * 100).roundToInt()}%", onEnd = { vm.featherLetGo() }) { vm.featherTo(it) }
                }
            }
            SelectionPopup.SAVED -> SavedSelections(vm)
            SelectionPopup.NONE -> Unit
        }
    }
}

@Composable
private fun SavedSelections(vm: CanvasViewModel) {
    Row(Modifier.fillMaxWidth().height(40.dp).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Selections"), color = MenuText, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.015).em, maxLines = 1, modifier = Modifier.weight(1f))
        Box(Modifier.size(40.dp, 36.dp).tap { vm.saveSelection() }, contentAlignment = Alignment.Center) {
            Icon(PcIcons.Add, contentDescription = tr("Save new selection"), tint = MenuText, modifier = Modifier.requiredSize(40.dp))
        }
    }
    Spacer(Modifier.height(8.dp))
    // one row at a time slid open; a tap on another row, or on it, closes it. The newest is at the
    // top, each named by its place among them, oldest first
    var open by remember { mutableStateOf<Int?>(null) }
    LazyColumn(
        Modifier.fillMaxWidth().height(172.dp), verticalArrangement = Arrangement.spacedBy(1.dp),
        flingBehavior = rememberScrollFling(),
        overscrollEffect = rememberScrollEdges(),
    ) {
        items(vm.savedSelections) { row ->
            val i = vm.savedSelections - 1 - row
            SavedSelectionRow(
                i, vm.savedThumbnails[i], open == i,
                onOpen = { open = if (it) i else null },
                onTap = { if (open != null) open = null else vm.loadSelection(i) },
                onDelete = {
                    open = null
                    vm.deleteSavedSelection(i)
                },
            )
        }
    }
}

/**
 * A kept selection's row ([i], its [thumbnail]): a tap loads it; slid left under a finger, told from the list's
 * scroll as the brushes' are ([detectRowSwipe]), it shows Delete.
 */
@Composable
internal fun SavedSelectionRow(i: Int, thumbnail: ImageBitmap?, open: Boolean, onOpen: (Boolean) -> Unit, onTap: () -> Unit, onDelete: () -> Unit) {
    val reveal = with(LocalDensity.current) { SavedReveal.toPx() }
    var dragging by remember { mutableStateOf(false) }
    var dragX by remember { mutableFloatStateOf(0f) }
    val x by animateFloatAsState(if (dragging) dragX else if (open) -reveal else 0f, if (dragging) snap() else Motion.swipeSettle(), label = "swipe")
    Box(Modifier.fillMaxWidth().height(51.dp).clipToBounds()) {
        Box(
            Modifier.align(Alignment.CenterEnd).padding(end = 13.dp).size(59.dp, 38.dp).clip(SmoothRoundedCornerShape(11.dp)).background(SavedDelete).tap(onDelete),
            contentAlignment = Alignment.Center,
        ) {
            Text(tr("Delete"), color = Color.White, fontSize = 15.sp, maxLines = 1)
        }
        Row(
            Modifier.fillMaxSize().offset { IntOffset(x.roundToInt(), 0) }.clip(SmoothRoundedCornerShape(MenuGroupCorner)).background(MenuGroup)
                .pointerInput(i) {
                    detectRowSwipe(
                        onDragStart = {
                            dragX = x
                            dragging = true
                        },
                        onDragEnd = {
                            dragging = false
                            onOpen(dragX < -reveal / 2f)
                        },
                        onDragCancel = { dragging = false },
                    ) { change, dx ->
                        change.consume()
                        dragX = (dragX + dx).coerceIn(-reveal, 0f)
                    }
                }
                .tap(onTap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(64.dp, 46.dp).clip(SmoothRoundedCornerShape(topStart = MenuGroupCorner, bottomStart = MenuGroupCorner)).background(SavedThumb), contentAlignment = Alignment.Center) {
                thumbnail?.let { Image(it, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
            }
            Spacer(Modifier.width(14.dp))
            MenuLabel("Selection ${i + 1}", modifier = Modifier.weight(1f))
        }
    }
}

/**
 * What the selection tool shows while a shape is made: the rectangle or ellipse being dragged and
 * the freehand path (dashed, its first point a dot to close it on), and the bar and crosshair while
 * a colour selection's threshold is dragged.
 */
@Composable
fun SelectionOverlay(vm: CanvasViewModel, barTop: Dp) {
    val drag = vm.shapeDrag
    val path = vm.freehand
    val threshold = vm.thresholdDrag
    val taken = vm.takenBox
    val outlines = vm.selectionOutlines
    val mark = vm.selectMarkAt
    if (drag == null && path.isEmpty() && threshold == null && taken.size != 8 && outlines.isEmpty() && mark == null) return
    Canvas(Modifier.fillMaxSize()) {
        // where the pen or a pointer hovers: the tool's mark, four short bars round a gap, thin and
        // dark over a light edge
        mark?.let { at ->
            val bars = selectMarkSegments()
            for ((colour, width) in listOf(MarkEdge to 2.5.dp.toPx(), MarkLine to 1.dp.toPx())) {
                for (i in 0 until bars.size - 3 step 4) {
                    drawLine(
                        colour,
                        Offset(at.x + bars[i].dp.toPx(), at.y + bars[i + 1].dp.toPx()),
                        Offset(at.x + bars[i + 2].dp.toPx(), at.y + bars[i + 3].dp.toPx()),
                        width,
                    )
                }
            }
        }
        // the shapes joined to the selection while the tool is open: their paths, dashed
        for (outline in outlines) {
            if (outline.size < 2) continue
            val points = outline.map { vm.canvasToWindow(it) }
            dashed(
                Path().apply {
                    moveTo(points[0].x, points[0].y)
                    for (p in points.drop(1)) lineTo(p.x, p.y)
                    close()
                },
            )
        }
        // the strokes the selection takes on a plugin's layer: their box, as the transform box shows
        if (taken.size == 8) {
            val m = vm.viewMatrix
            val corners = List(4) { toScreen(taken[2 * it], taken[2 * it + 1], m) }
            val edge = Path().apply {
                moveTo(corners[0].x, corners[0].y)
                for (c in corners.drop(1)) lineTo(c.x, c.y)
                close()
            }
            val dash = 5.dp.toPx()
            val width = 1.dp.toPx()
            drawPath(edge, DashGap, style = Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash), dash)))
            drawPath(edge, Dash, style = Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash), 0f)))
            for (c in corners) node(c, NodeBlue, 1f)
        }
        drag?.let { (a, b) ->
            val outline = Path().apply {
                val r = Rect(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
                if (vm.selectionKind == SelectionKind.ELLIPSE) addOval(r) else addRect(r)
            }
            dashed(outline)
        }
        if (path.isNotEmpty()) {
            val points = path.map { vm.canvasToWindow(it) }
            val line = Path().apply {
                moveTo(points[0].x, points[0].y)
                for (p in points.drop(1)) lineTo(p.x, p.y)
            }
            dashed(line)
            drawCircle(StartDot, 5.5.dp.toPx(), points[0])
        }
        threshold?.let { (p, _) ->
            // a thin cross where the colour is picked
            val arm = 8.dp.toPx()
            val w = 1.dp.toPx()
            drawLine(Dash, Offset(p.x - arm, p.y), Offset(p.x + arm, p.y), w)
            drawLine(Dash, Offset(p.x, p.y - arm), Offset(p.x, p.y + arm), w)
        }
    }
    threshold?.let { (_, t) ->
        Box(Modifier.offset(y = barTop).fillMaxWidth().height(24.dp).background(Pc.MessageBar), contentAlignment = Alignment.Center) {
            Text(tr("Selection Threshold {0}", formatPercent(t)), color = Pc.MessageText, fontSize = 14.sp)
        }
    }
}

/** A path drawn as the selection's outline: thin dark dashes over light ones. */
private fun DrawScope.dashed(path: Path) {
    val dash = 5.dp.toPx()
    val width = 0.75.dp.toPx()
    drawPath(path, DashGap, style = Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash), dash)))
    drawPath(path, Dash, style = Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash), 0f)))
}

/** A threshold (0..1) as a percentage with one decimal. */
private fun formatPercent(t: Float): String = "${(t * 1000).roundToInt() / 10f}%"

/**
 * Compact Actions-style Selection popover for Bottom Interface:
 * hangs from the top-right pill with seamless LiquidGlassMorph, keeps canvas touches active
 * for drawing selections, and organizes all selection modes, actions, Feather, and Save & Load cleanly.
 */
@Composable
fun CompactSelectionPanel(
    vm: CanvasViewModel,
    clearCorner: Offset = Offset.Zero,
) {
    val active = vm.selecting && !vm.barsHidden
    PanelPresence(active, false, fading = false, onFaded = {}) { _, alpha, scale, origin ->
        val morphHostNow = LocalLiquidMorphHost.current
        val rawMorph = LocalLiquidMorph.current
        val anchorId = if (!Pc.disableLiquidGlass) "bottom_top_right" else null
        val morphActive = rawMorph != null && rawMorph.visible
        SideEffect {
            if (morphHostNow != null && anchorId != null &&
                vm.bottomTopPanel == BottomTopPanel.NONE &&
                vm.panel != Panel.SHAPE_TOOL &&
                !vm.guideEditing
            ) {
                morphHostNow.setMorphActive(anchorId, rawMorph?.progress ?: 0f, morphActive)
            }
        }
        DisposableEffect(morphHostNow) {
            onDispose {
                if (anchorId != null &&
                    vm.bottomTopPanel == BottomTopPanel.NONE &&
                    vm.panel != Panel.SHAPE_TOOL &&
                    !vm.guideEditing
                ) {
                    morphHostNow?.setMorphActive(anchorId, 0f, false)
                }
            }
        }

        val selCover = remember { Any() }
        DisposableEffect(selCover) { onDispose { vm.covers(selCover, null) } }

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val pWidth = 348.dp
            val pLeft = (maxWidth - pWidth - 16.dp).coerceAtLeast(16.dp)
            val pTop = if (anchorId != null) Pc.barDrop + 4.dp else Pc.barShown + 6.dp
            // Points to button #5 from right (Selection, 204dp from right edge of pill)
            val arrowX = (pWidth - 204.dp).coerceIn(28.dp, pWidth - 28.dp)
            val density = LocalDensity.current
            val leftPx = with(density) { pLeft.roundToPx() }
            val topPx = with(density) { pTop.roundToPx() }
            val pivot = with(density) { origin + Offset((pLeft + arrowX).toPx(), pTop.toPx()) }
            val growFrom = TransformOrigin((arrowX / pWidth).coerceIn(0f, 1f), 0f)

            val panelMorph = rawMorph?.withContext(
                anchorId = anchorId,
                anchor = morphHostNow?.anchorOf(anchorId),
                origin = growFrom,
                alphaOverride = 1f,
            )
            val panelLook = if (panelMorph != null) {
                PanelLook(
                    alpha = panelMorph.glassAlpha,
                    scale = 1f,
                    pivot = pivot,
                    contentAlpha = panelMorph.contentAlpha,
                    morph = panelMorph,
                )
            } else {
                PanelLook(alpha, scale, pivot)
            }
            val morphMod = if (panelMorph != null) {
                Modifier.liquidGlassMorph(morph = panelMorph, corner = 24.dp)
            } else {
                Modifier.graphicsLayer {
                    this.alpha = alpha
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = growFrom
                }
            }

            val has = vm.hasSelection
            val drawing = vm.freehand.isNotEmpty()
            val joins = vm.selectionKind != SelectionKind.AUTOMATIC
            val removable = joins && has

            CompositionLocalProvider(LocalLiquidMorph provides panelMorph) {
                ProvidePanelLook(panelLook) {
                    Popover(
                        width = pWidth,
                        arrowX = arrowX,
                        modifier = Modifier
                            .offset { IntOffset(leftPx, topPx) }
                            .then(morphMod)
                            .then(if (!active) Modifier.takingNoTouches() else Modifier)
                            .onGloballyPositioned { vm.covers(selCover, it.boundsInRoot().translate(-clearCorner)) }
                            .heightIn(max = (maxHeight - pTop - 78.dp).coerceAtLeast(260.dp)),
                    ) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            // Header: Selection + Done
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    tr("Selection"),
                                    color = Pc.PanelTitle,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f),
                                )
                                Box(
                                    Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(Pc.Accent)
                                        .tap { vm.closeSelecting() },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        PcIcons.DoneTick,
                                        contentDescription = tr("Done"),
                                        tint = Color.White,
                                        modifier = Modifier.requiredSize(28.dp),
                                    )
                                }
                            }

                            Spacer(Modifier.height(10.dp))

                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .kineticVerticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                // 2x2 Selection Mode grid
                                val kinds = SelectionKind.entries
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for (row in 0 until 2) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            for (col in 0 until 2) {
                                                val kind = kinds[row * 2 + col]
                                                val icon = when (kind) {
                                                    SelectionKind.AUTOMATIC -> PcIcons.Automatic
                                                    SelectionKind.FREEHAND -> PcIcons.Freehand
                                                    SelectionKind.RECTANGLE -> PcIcons.RectangleShape
                                                    SelectionKind.ELLIPSE -> PcIcons.EllipseShape
                                                }
                                                val chosen = vm.selectionKind == kind
                                                Row(
                                                    Modifier
                                                        .weight(1f)
                                                        .height(38.dp)
                                                        .clip(SmoothRoundedCornerShape(11.dp))
                                                        .background(if (chosen) Pc.Accent else Pc.ActionsGroup)
                                                        .tap { vm.chooseSelectionKind(kind) }
                                                        .padding(horizontal = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.Center,
                                                ) {
                                                    Icon(
                                                        icon,
                                                        contentDescription = null,
                                                        tint = if (chosen) Color.White else Pc.ActionsRow,
                                                        modifier = Modifier.requiredSize(26.dp),
                                                    )
                                                    Spacer(Modifier.width(5.dp))
                                                    Text(
                                                        kind.label,
                                                        color = if (chosen) Color.White else Pc.ActionsRow,
                                                        fontSize = 13.5.sp,
                                                        fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // Add / Remove segmented switch
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(SmoothRoundedCornerShape(12.dp))
                                        .background(Pc.ActionsGroup)
                                        .padding(3.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    val addActive = !removable || !vm.selectionRemoves
                                    val removeActive = removable && vm.selectionRemoves
                                    Row(
                                        Modifier
                                            .weight(1f)
                                            .height(34.dp)
                                            .clip(SmoothRoundedCornerShape(9.dp))
                                            .background(if (addActive) Pc.Accent else Color.Transparent)
                                            .tap { if (joins) vm.chooseSelectionRemoves(false) },
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                    ) {
                                        Icon(
                                            PcIcons.SelectAdd,
                                            contentDescription = null,
                                            tint = if (addActive) Color.White else Pc.ActionsRow,
                                            modifier = Modifier.requiredSize(24.dp),
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            tr("Add"),
                                            color = if (addActive) Color.White else Pc.ActionsRow,
                                            fontSize = 13.5.sp,
                                            fontWeight = if (addActive) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 1,
                                        )
                                    }
                                    Row(
                                        Modifier
                                            .weight(1f)
                                            .height(34.dp)
                                            .clip(SmoothRoundedCornerShape(9.dp))
                                            .background(if (removeActive) Pc.Accent else Color.Transparent)
                                            .then(if (removable) Modifier.tap { vm.chooseSelectionRemoves(true) } else Modifier),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                    ) {
                                        val remInk = when {
                                            removeActive -> Color.White
                                            removable -> Pc.ActionsRow
                                            else -> Pc.ActionsDisabled
                                        }
                                        Icon(
                                            PcIcons.SelectRemove,
                                            contentDescription = null,
                                            tint = remInk,
                                            modifier = Modifier.requiredSize(24.dp),
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            tr("Remove"),
                                            color = remInk,
                                            fontSize = 13.5.sp,
                                            fontWeight = if (removeActive) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 1,
                                        )
                                    }
                                }

                                // 2-column quick action tiles
                                @Composable
                                fun SelectionActionTile(
                                    icon: androidx.compose.ui.graphics.vector.ImageVector,
                                    label: String,
                                    enabled: Boolean = true,
                                    highlighted: Boolean = false,
                                    iconSize: Dp = 26.dp,
                                    modifier: Modifier = Modifier,
                                    onClick: () -> Unit,
                                ) {
                                    val ink = when {
                                        highlighted -> Color.White
                                        enabled -> Pc.ActionsRow
                                        else -> Pc.ActionsDisabled
                                    }
                                    Row(
                                        modifier
                                            .height(42.dp)
                                            .clip(SmoothRoundedCornerShape(11.dp))
                                            .background(if (highlighted) Pc.Accent else Pc.ActionsGroup)
                                            .then(if (enabled) Modifier.tap(onClick) else Modifier)
                                            .padding(horizontal = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    ) {
                                        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.requiredSize(iconSize))
                                        Text(
                                            label,
                                            color = ink,
                                            fontSize = 13.5.sp,
                                            fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        SelectionActionTile(PcIcons.Invert, tr("Invert"), enabled = has, modifier = Modifier.weight(1f)) { vm.invertSelection() }
                                        SelectionActionTile(PcIcons.SelectCopyPaste, tr("Copy & Paste"), enabled = has || drawing, modifier = Modifier.weight(1f)) { vm.copySelectionToLayer() }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        SelectionActionTile(PcIcons.ColorFill, tr("Color Fill"), highlighted = vm.colorFill, iconSize = 23.dp, modifier = Modifier.weight(1f)) { vm.toggleColorFill() }
                                        SelectionActionTile(PcIcons.ClearSelection, tr("Clear"), enabled = has || drawing, modifier = Modifier.weight(1f)) { vm.clearSelection() }
                                    }
                                    if (vm.modelOpen) {
                                        SelectionActionTile(PcIcons.XRay, tr("X-Ray"), highlighted = vm.selectionXRay, modifier = Modifier.fillMaxWidth()) { vm.toggleSelectionXRay() }
                                    }
                                }

                                // Expandable Feather & Save/Load group
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(SmoothRoundedCornerShape(13.dp))
                                        .background(Pc.ActionsGroup),
                                ) {
                                    val featherEnabled = has || drawing
                                    val featherOpen = vm.selectionPopup == SelectionPopup.FEATHER
                                    val featherVal = if (vm.featherAmount <= 0f) tr("None") else "${(vm.featherAmount * 100).roundToInt()}%"
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(44.dp)
                                            .then(if (featherEnabled) Modifier.tap { vm.openSelectionPopup(SelectionPopup.FEATHER) } else Modifier)
                                            .padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        val fInk = if (featherOpen) Pc.Accent else if (featherEnabled) Pc.ActionsRow else Pc.ActionsDisabled
                                        Icon(PcIcons.Feather, contentDescription = null, tint = fInk, modifier = Modifier.requiredSize(26.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(tr("Feather"), color = fInk, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                        Text(featherVal, color = fInk.copy(alpha = 0.78f), fontSize = 13.5.sp, maxLines = 1)
                                    }
                                    if (featherOpen && featherEnabled) {
                                        Box(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 8.dp)) {
                                            SliderRow(
                                                tr("Amount"),
                                                vm.featherAmount,
                                                featherVal,
                                                onEnd = { vm.featherLetGo() },
                                            ) { vm.featherTo(it) }
                                        }
                                    }

                                    Box(Modifier.fillMaxWidth().height(1.dp).background(Pc.ActionsSeparator))

                                    val savedEnabled = has || drawing || vm.savedSelections > 0
                                    val savedOpen = vm.selectionPopup == SelectionPopup.SAVED
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(44.dp)
                                            .then(if (savedEnabled) Modifier.tap { vm.openSelectionPopup(SelectionPopup.SAVED) } else Modifier)
                                            .padding(horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        val sInk = if (savedOpen) Pc.Accent else if (savedEnabled) Pc.ActionsRow else Pc.ActionsDisabled
                                        Icon(PcIcons.SaveLoad, contentDescription = null, tint = sInk, modifier = Modifier.requiredSize(26.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(tr("Save & Load"), color = sInk, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                        if (vm.savedSelections > 0) {
                                            Text("${vm.savedSelections}", color = sInk.copy(alpha = 0.78f), fontSize = 13.5.sp, maxLines = 1)
                                        }
                                    }
                                    if (savedOpen) {
                                        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) {
                                            SavedSelections(vm)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
