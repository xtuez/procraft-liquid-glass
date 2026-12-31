package io.github.artcraftandroid.procraft.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.draw.shadow
import androidx.compose.runtime.mutableStateListOf
import android.os.Build
import android.graphics.Shader
import android.graphics.RuntimeShader
import android.graphics.RenderEffect
import android.graphics.BitmapShader
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.ui.layout.positionOnScreen
import androidx.lifecycle.viewModelScope
import io.github.artcraftandroid.procraft.canvas.groups
import io.github.artcraftandroid.procraft.canvas.label
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import io.github.artcraftandroid.procraft.core.Adjustment
import io.github.artcraftandroid.procraft.tr
import android.graphics.BlurMaskFilter
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.core.LayerInfo
import io.github.artcraftandroid.procraft.core.LayerOption
import io.github.artcraftandroid.procraft.core.LayerType
import io.github.artcraftandroid.procraft.core.RowDrop
import io.github.artcraftandroid.procraft.core.blendCoast
import io.github.artcraftandroid.procraft.core.blendCoastAt
import io.github.artcraftandroid.procraft.core.blendTap
import io.github.artcraftandroid.procraft.core.blendTapAt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val LayersWidth = 384.dp
private val RowHeight = 69.dp
/** A layer with a mask, and the mask, are a little shorter. */
private val MaskedRowHeight = 65.dp
private val RowGap = 5.dp
/** A dragged row this near an end of the list scrolls it, at most this far a second. */
private val DragEdge = 56.dp
private val DragScroll = 480.dp
/** A dragged row this far out past the panel's side is lifted out of it, to drop elsewhere. */
private val LiftReach = 24.dp
private val ListCorner = 15.dp
/** A group's row height, and how far in each level of group sits. */
private val GroupHeight = 44.dp
private val GroupIndent = 21.dp
private val GroupLine = Color(0xFF4E4E4E)
/**
 * A closed group's row is taller: its line (20 under the row's top and 20 over its bottom) opens
 * into a window 4 in from them, on its layers' rows drawn small; opening or closing, over this long.
 */
private val GroupClosedHeight = 82.dp
private val GroupLineInset = 20.dp
private val GroupWindowInset = 4.dp
private const val GROUP_TURN_MS = 150
/** The rows' width in the list, which a closed group's window draws its layers' rows to fit. */
private val ListWidth = 360.dp
/** A row's thumbnail (a group's line) held over by a dragged row long enough to take it. */
private val HeldOutline = Color.White
private val MaskOwnerRow = Color(0xFF2C5281)
/** Swiping a row left shows these buttons, each this wide, this far apart. */
private val SwipeButton = 82.dp
private val SwipeGap = 5.dp
private val SwipeFill = Color(0xFF3F3F3F)
private val SwipeInk = Color(0xFFC1C1C1)
private val SwipeDelete = Color(0xFFFF473D)
/** How far right a row slides to be picked. */
private val PickReach = 72.dp
/** A picked row (the current one stays blue). */
private val PickedRow = Color(0xFF2C5281)
private val LockedLetter = Color(0xFF808080)
/** The options never go higher than this from the window's top (the top bar and a gap). */
private val OptionsTop = 57.dp

/**
 * The layers panel: top layer first. Tap a layer to make it current, tap the current one for its
 * options, tap the blend letter for blend mode and opacity, hold and drag to reorder (out past the
 * panel's side, it is lifted out to drop on the canvas or, through the gallery, into another
 * artwork), swipe left for lock, duplicate and delete, swipe right to pick it to act on with the
 * current one (the title's menu then groups, merges, shares, duplicates or deletes them).
 */
@Composable
fun LayersPanel(vm: CanvasViewModel, arrowX: Dp, modifier: Modifier = Modifier, floating: FloatingFrame? = null) {
    var options by remember { mutableStateOf<ULong?>(null) }
    var blendFor by remember { mutableStateOf<ULong?>(null) }
    // blend modes opening under a layer: the rows under it go at once and the panel grows over where
    // they were; closing, it shrinks back to them and they come back a moment later. [blendAt] is
    // the row they open under (-1 when nothing is moving), [belowShown] the rows under it.
    var blendAt by remember { mutableIntStateOf(-1) }
    var belowShown by remember { mutableFloatStateOf(1f) }
    val blendScope = rememberCoroutineScope()
    var blendSettled by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun changeBlend(id: ULong?) {
        if (id == blendFor) return
        if (id != null) vm.warmLayer(id)
        val shown = vm.layers.filter { !vm.hidden(it) }
        val at = listOfNotNull(blendFor, id).map { b -> shown.indexOfFirst { it.id == b } }.filter { it >= 0 }.minOrNull() ?: -1
        val opening = id != null
        blendFor = id
        blendAt = at
        belowShown = 0f
        blendSettled?.cancel()
        blendSettled = blendScope.launch {
            kotlinx.coroutines.delay(if (opening) Motion.BLEND_OPEN_MS else Motion.BLEND_CLOSE_MS + Motion.BLEND_ROWS_WAIT_MS)
            androidx.compose.animation.core.animate(0f, 1f, animationSpec = Motion.blendRowsBack()) { v, _ -> belowShown = v }
            blendAt = -1
        }
    }
    var renaming by remember { mutableStateOf<ULong?>(null) }
    var swiped by remember { mutableStateOf<ULong?>(null) }
    var titleMenu by remember { mutableStateOf(false) }
    // the + offering plugins' kinds of layer beside a plain one
    var addMenu by remember { mutableStateOf(false) }
    // the filter layers' list the +'s Filter Layer opens
    var filterList by remember { mutableStateOf(false) }
    var deletingChosen by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var dragId by remember { mutableStateOf<ULong?>(null) }
    // where the dragged rows were as the drag began, and how far the finger and the list have gone
    // since: the rows follow the finger, whatever place the list lays them in
    var drag by remember { mutableStateOf<RowDrag?>(null) }
    // the rows that go with the dragged one (its mask, a group's layers)
    var dragUnit by remember { mutableStateOf(emptySet<ULong>()) }
    // Suppresses LazyColumn double-slide right after drop and triggers Gallery-style elastic scale bounce
    var dropSettling by remember { mutableStateOf(false) }
    var droppedUnit by remember { mutableStateOf(emptySet<ULong>()) }
    var dropNonce by remember { mutableIntStateOf(0) }
    var dropSettleJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // Live GPU backdrop of underlying layers (only recorded while actively dragging a layer)
    val listBackdropLayer = rememberGraphicsLayer()
    var listBoxOrigin by remember { mutableStateOf(Offset.Zero) }
    var dragStartRects: Map<ULong, Rect> by remember { mutableStateOf(emptyMap()) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    // HarmonyOS 7 GPU particle-dissolve overlays for deleted/cleared layers
    val dissolvingEffects = remember { mutableStateListOf<LayerDissolveItem>() }
    var dissolveSeq by remember { mutableIntStateOf(0) }
    // Holds deleted row slot height via invisible Spacer AFTER committing delete on Frame 0
    // so the canvas updates immediately while HarmonyOS 7 particles dissolve with zero overlap.
    val pendingDissolveHeights = remember { androidx.compose.runtime.mutableStateMapOf<ULong, Float>() }
    val dissolveGhosts = remember { androidx.compose.runtime.mutableStateMapOf<ULong, DissolveGhost>() }
    val activeDissolveBatches = remember { androidx.compose.runtime.mutableStateMapOf<Int, Boolean>() }
    DisposableEffect(Unit) {
        onDispose {
            activeDissolveBatches.clear()
            dissolveGhosts.clear()
            pendingDissolveHeights.clear()
        }
    }
    fun startDissolveDelete(
        origin: Offset,
        items: List<Triple<ULong, android.graphics.Bitmap, Rect>>,
        commit: (() -> Unit)?,
    ) {
        if (items.isEmpty()) {
            commit?.invoke()
            return
        }
        val batchSeq = ++dissolveSeq
        val isMultiUpward = items.size > 1
        val ordered = if (isMultiUpward) items.sortedByDescending { it.third.bottom } else items
        val shownBefore = if (commit != null) vm.layers.filter { !vm.hidden(it) } else emptyList()
        val stagedGhosts = ArrayList<DissolveGhost>()
        var maxDelayMs = 0L

        for ((idx, entry) in ordered.withIndex()) {
            val (id, bmp, winRect) = entry
            val localRect = Rect(
                winRect.left - origin.x,
                winRect.top - origin.y,
                winRect.right - origin.x,
                winRect.bottom - origin.y,
            )
            val delayMs = if (isMultiUpward) (idx * 55L).coerceAtMost(240L) else 0L
            if (delayMs > maxDelayMs) maxDelayMs = delayMs
            dissolvingEffects.add(
                LayerDissolveItem(
                    id = ++dissolveSeq,
                    bitmap = bmp,
                    localRect = localRect,
                    upwardPlume = isMultiUpward,
                    startDelayMs = delayMs,
                ),
            )
            if (commit != null) {
                val origIdx = shownBefore.indexOfFirst { it.id == id }
                if (origIdx >= 0) {
                    stagedGhosts.add(
                        DissolveGhost(
                            id = id,
                            info = shownBefore[origIdx],
                            index = origIdx,
                            heightPx = winRect.height.roundToInt().coerceAtLeast(1),
                        ),
                    )
                }
            }
        }
        if (commit == null) return

        // Execute actual Rust delete IMMEDIATELY on Frame 0 so canvas responds right away
        commit()
        val remainingIds = vm.layers.asSequence().filter { !vm.hidden(it) }.map { it.id }.toHashSet()
        val confirmed = stagedGhosts.filter { it.id !in remainingIds }
        if (confirmed.isEmpty()) return

        val ids = confirmed.map { it.id }
        for (g in confirmed) {
            dissolveGhosts[g.id] = g
            pendingDissolveHeights[g.id] = 1f
        }
        activeDissolveBatches[batchSeq] = true
        val holdMs = if (isMultiUpward) (560L + maxDelayMs).coerceAtMost(820L) else 490L
        scope.launch {
            kotlinx.coroutines.delay(holdMs)
            val anim = Animatable(1f)
            anim.animateTo(0f, tween(210, easing = Motion.Settle)) {
                if (activeDissolveBatches.containsKey(batchSeq)) {
                    for (id in ids) pendingDissolveHeights[id] = value
                }
            }
            activeDissolveBatches.remove(batchSeq)
            for (id in ids) {
                pendingDissolveHeights.remove(id)
                dissolveGhosts.remove(id)
            }
        }
    }
    // the drag as the shared core follows it: where the dragged row lands if let go now (held onto
    // a row, its thumbnail outlined), and how far each other row stands aside to show it
    val rowDragging = remember { arrayOfNulls<io.github.artcraftandroid.procraft.core.RowDragging>(1) }
    var dropAt by remember { mutableStateOf<RowDrop?>(null) }
    var asides by remember { mutableStateOf(emptyMap<ULong, Float>()) }
    // where each row is in the window: for dropping a dragged row and placing the options
    val rows = remember { mutableMapOf<ULong, Rect>() }
    // where layers held out of a panel drop: on its rows, within its box
    DisposableEffect(rows) {
        vm.layerRows = rows
        onDispose {
            // (a panel torn off shows floating as it goes from where it hung: that one's rows stay)
            if (vm.layerRows === rows) {
                vm.layerRows = emptyMap()
                vm.layersBox = null
            }
        }
    }

    // a model's meshes are pictured as the model is seen when the panel opens
    if (vm.modelOpen) LaunchedEffect(Unit) { vm.refreshSubmeshThumbnails() }
    // floating in a window of its own: as wide as the window, no arrow, a strip over it and under it
    val side = if (floating != null) ArrowSide.NONE else ArrowSide.TOP
    Popover(floating?.width ?: LayersWidth, arrowX, modifier.onGloballyPositioned { vm.layersBox = it.boundsInWindow() }, side = side) {
        floating?.let { FloatingTop(it) }
        // kept while they fade out
        val open = options?.let { id -> vm.layers.firstOrNull { it.id == id }?.let { l -> rows[id]?.let { l to it } } }
        val last = remember { arrayOfNulls<Pair<LayerInfo, Rect>>(1) }
        if (open != null) last[0] = open
        last[0]?.let { (l, row) -> LayerOptions(open != null, vm, l, row.center.y, onRename = { renaming = l.id }, onDone = { options = null }) }
        Box {
            val activeBoardLabel = if (vm.collectionBoards.size > 1) {
                vm.collectionBoards.firstOrNull { it.id == vm.activeBoardId }?.name?.let { "${tr("Layers")} · $it" } ?: tr("Layers")
            } else {
                tr("Layers")
            }
            PanelHeader(
                activeBoardLabel,
                chevron = false,
                onTitle = null,
                menu = {},
            ) {
                val kinds = vm.layerKinds()
                val filters = vm.layerFilters()
                val asks = kinds.isNotEmpty() || filters.isNotEmpty()
                Row(
                    Modifier.padding(top = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LayersGlassCircleButton(
                        active = vm.anyPicked || titleMenu,
                        anchorId = "layers_more",
                        onClick = { titleMenu = !titleMenu },
                    ) {
                        Icon(
                            PcIcons.More,
                            contentDescription = tr("More"),
                            tint = Pc.PanelGlyph,
                            modifier = Modifier.size(21.dp),
                        )
                        LayersTitleMenu(
                            open = titleMenu,
                            vm = vm,
                            onDismiss = { titleMenu = false },
                            onShare = {
                                scope.launch {
                                    val files = vm.chosenLayerFiles()
                                    if (files.isNotEmpty()) offerToShare(vm, context, files, "image/png")
                                }
                            },
                            onDelete = { deletingChosen = true },
                        )
                    }
                    LayersGlassCircleButton(
                        active = addMenu && asks,
                        onClick = { if (!asks) vm.addLayer() else addMenu = true },
                    ) {
                        Icon(
                            PcIcons.PlusMedium,
                            contentDescription = tr("New layer"),
                            tint = Pc.PanelGlyph,
                            modifier = Modifier.requiredSize(24.dp),
                        )
                        NewLayerMenu(addMenu && asks, kinds, filters.isNotEmpty(), vm, onDismiss = { addMenu = false }, onFilters = { filterList = true })
                    }
                }
                if (filterList) {
                    FilterLayerList(filters, onPick = { filterList = false; vm.addFilterLayer(it) }, onClose = { filterList = false })
                }
            }
            // hanging from its button, its grabber tears it off into a window of its own, while a plugin lets it
            if (floating == null && io.github.artcraftandroid.procraft.core.FloatingPanel.LAYERS in Pc.floatingPanels) {
                PanelGrabber(vm, io.github.artcraftandroid.procraft.core.FloatingPanel.LAYERS)
            }
        }
        // Start scrolled near the currently selected layer (and center it in the viewport)
        // every time the Layers panel opens instead of resetting to the top.
        fun currentLayerScrollIndex(): Int? {
            val visibleLayers = vm.layers.filter { !vm.hidden(it) }
            if (visibleLayers.isEmpty()) return null
            val byId = vm.layers.associateBy { it.id }
            var focusId: ULong? = vm.layers.firstOrNull { it.current }?.id ?: return null
            var shownIdx = -1
            var hops = 0
            while (focusId != null && hops < 32) {
                val idx = visibleLayers.indexOfFirst { it.id == focusId }
                if (idx >= 0) {
                    shownIdx = idx
                    break
                }
                focusId = byId[focusId]?.parent
                hops++
            }
            if (shownIdx < 0) return null
            if (!vm.modelOpen) return shownIdx
            var flatIdx = 0
            vm.textureSets.forEachIndexed { set, _ ->
                val meshes = vm.submeshes.withIndex().filter { it.value.textureSet.toInt() == set }
                if (meshes.isEmpty()) return@forEachIndexed
                flatIdx += 1
                meshes.forEach { (m, _) ->
                    flatIdx += 1
                    if (vm.openSubmesh == m && set == vm.textureSet) {
                        return flatIdx + shownIdx
                    }
                }
            }
            return null
        }
        val initialFocusIdx = remember { currentLayerScrollIndex() }
        // a layer added at the top of what shows comes in there, the rows under it sliding down,
        // rather than the list holding its place and leaving the new row out of sight above
        val list = rememberLazyListState(
            initialFirstVisibleItemIndex = ((initialFocusIdx ?: 0) - 3).coerceAtLeast(0),
        )
        LaunchedEffect(Unit) {
            val targetIdx = initialFocusIdx ?: currentLayerScrollIndex() ?: return@LaunchedEffect
            var tries = 0
            while (list.layoutInfo.viewportSize.height <= 0 && tries < 12) {
                withFrameNanos { }
                tries++
            }
            val vpStart = list.layoutInfo.viewportStartOffset
            val vpEnd = list.layoutInfo.viewportEndOffset
            if (vpEnd <= vpStart) return@LaunchedEffect
            var itemInfo = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIdx }
            if (itemInfo == null) {
                list.scrollToItem(targetIdx, 0)
                withFrameNanos { }
                itemInfo = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == targetIdx }
            }
            if (itemInfo != null) {
                val vpCenter = (vpStart + vpEnd) / 2
                val itemCenter = itemInfo.offset + itemInfo.size / 2
                val delta = (itemCenter - vpCenter).toFloat()
                if (kotlin.math.abs(delta) > 2f) {
                    list.scrollBy(delta)
                }
            }
        }
        val ids = vm.layers.filter { !vm.hidden(it) }.map { it.id }
        val lastIds = remember { arrayOfNulls<List<ULong>>(1) }
        val before = lastIds[0]
        if (before != null && ids != before) {
            val added = ids.indices.firstOrNull { ids[it] !in before }
            if (added != null && added <= list.firstVisibleItemIndex) list.requestScrollToItem(added)
        }
        lastIds[0] = ids
        var listAt by remember { mutableStateOf(Offset.Zero) }
        val listBox = remember { arrayOf(Rect.Zero) }
        // held near an end of the list it scrolls, faster the nearer, the row staying under the finger
        val rowGap = with(LocalDensity.current) { RowGap.toPx() }
        val dragEdge = with(LocalDensity.current) { DragEdge.toPx() }
        val dragScroll = with(LocalDensity.current) { DragScroll.toPx() }
        val liftReach = with(LocalDensity.current) { LiftReach.toPx() }
        LaunchedEffect(dragId) {
            val id = dragId ?: return@LaunchedEffect
            var last = androidx.compose.runtime.withFrameNanos { it }
            while (true) {
                val now = androidx.compose.runtime.withFrameNanos { it }
                val seconds = (now - last) / 1e9f
                last = now
                val d = drag?.takeIf { it.id == id } ?: continue
                // under the finger, wherever the list lays the row
                val y = d.middle()
                // where it lands, by the rows where they show (the gap open); kept still over one a
                // moment, it goes onto it
                rowDragging[0]?.moved(vm.shownRows(d.rowsNow(rows)), rowGap, y, now / 1e9)?.let { step ->
                    dropAt = step.place
                    asides = step.aside.associate { it.id to it.by }
                }
                val box = listBox[0]
                val towards = when {
                    y < box.top + dragEdge -> (y - box.top - dragEdge) / dragEdge
                    y > box.bottom - dragEdge -> (y - box.bottom + dragEdge) / dragEdge
                    else -> 0f
                }.coerceIn(-1f, 1f)
                if (towards != 0f) {
                    val scrolled = list.scrollBy(towards * dragScroll * seconds)
                    drag = drag?.takeIf { it.id == id }?.scrolledBy(scrolled)
                }
            }
        }
        // two rows being pinched, each following its finger part of the way
        var squeeze by remember { mutableStateOf<Squeeze?>(null) }
        
        val shown = remember(vm.layers) { vm.layers.filter { !vm.hidden(it) } }
        val displayShown = if (dissolveGhosts.isEmpty()) {
            shown
        } else {
            val present = HashSet<ULong>(shown.size)
            for (item in shown) present.add(item.id)
            val merged = ArrayList<LayerInfo>(shown.size + dissolveGhosts.size)
            merged.addAll(shown)
            for (g in dissolveGhosts.values.sortedBy { it.index }) {
                if (g.id !in present) {
                    merged.add(g.index.coerceIn(0, merged.size), g.info)
                    present.add(g.id)
                }
            }
            merged
        }
        val alone = remember(vm.layers) { vm.layers.count { it.kind != LayerType.MASK } == 1 }
        val currentLayer = remember(vm.layers) { vm.layers.firstOrNull { it.current } }
        val ownerHighlightId = remember(currentLayer, vm.layers) {
            when {
                currentLayer == null -> null
                currentLayer.kind == LayerType.MASK -> currentLayer.parent
                else -> vm.layers.firstOrNull { it.kind == LayerType.MASK && it.parent == currentLayer.id }?.id
            }
        }
        val blendCodeMap = remember(vm.blendModeList) {
            vm.blendModeList.associate { m ->
                val code = when {
                    m.name in TWO_LETTER_BLENDS -> m.name.take(2)
                    else -> {
                        val words = m.name.split(' ')
                        if (words.size == 1) m.name.take(1) else words[0].take(1) + words[1].take(1).lowercase()
                    }
                }
                m.id to code
            }
        }

        val fxExpanded = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateMapOf<ULong, Boolean>() }
        Box(
            Modifier
                .weight(1f, fill = floating != null)
                .fillMaxWidth()
                .onGloballyPositioned { listBoxOrigin = it.positionInWindow() },
        ) {
        LazyColumn(
            // (floating, it fills its window)
            Modifier
                .fillMaxWidth()
                .then(if (floating != null) Modifier.fillMaxHeight() else Modifier)
                .clipToBounds()
                .drawWithContent {
                    if (dragId != null && !Pc.disableLiquidGlass && dragStartRects.isNotEmpty()) {
                        listBackdropLayer.record {
                            this@drawWithContent.drawContent()
                        }
                        val cutPath = Path()
                        val cornerPx = ListCorner.toPx() * 1.028f
                        var hasCut = false
                        for (id in dragUnit) {
                            val sr = dragStartRects[id] ?: continue
                            val cx = (sr.left - listBoxOrigin.x) + sr.width * 0.5f
                            val cy = (sr.top - listBoxOrigin.y + dragOffsetY) + sr.height * 0.5f
                            val hw = sr.width * 0.5f * 1.028f
                            val hh = sr.height * 0.5f * 1.028f
                            cutPath.addRoundRect(
                                RoundRect(
                                    left = cx - hw,
                                    top = cy - hh,
                                    right = cx + hw,
                                    bottom = cy + hh,
                                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                                ),
                            )
                            hasCut = true
                        }
                        if (hasCut) {
                            clipPath(path = cutPath, clipOp = ClipOp.Difference) {
                                drawLayer(listBackdropLayer)
                            }
                        } else {
                            drawLayer(listBackdropLayer)
                        }
                    } else {
                        drawContent()
                    }
                }
                .padding(horizontal = 12.dp)
                .holdDragAutoScroll("panel_layers", list)
                .onGloballyPositioned {
                    listAt = it.positionInWindow()
                    listBox[0] = it.boundsInWindow()
                }
                // two rows pinched together merge with every layer between
                .pinchRows({ listAt }, { y -> rows.entries.firstOrNull { y >= it.value.top && y <= it.value.bottom }?.key }, { squeeze = it }) { a, b ->
                    vm.mergeBetween(a, b)
                },
            state = list,
            verticalArrangement = Arrangement.spacedBy(RowGap),
            contentPadding = PaddingValues(bottom = 12.dp),
            flingBehavior = rememberScrollFling(),
            overscrollEffect = rememberScrollEdges(),
        ) {
            // a layer's row: in the list, or on a model under its submesh, indented
            val layerItem: @Composable LazyItemScope.(Int, LayerInfo, Shape, Dp, String?) -> Unit = { index, l, shape, indent, subtitle ->
                val dissolveGhost = dissolveGhosts[l.id]
                if (dissolveGhost != null) {
                    val frac = (pendingDissolveHeights[l.id] ?: 0f).coerceIn(0f, 1f)
                    val hDp = with(LocalDensity.current) { (dissolveGhost.heightPx * frac).toDp() }
                    Spacer(Modifier.fillMaxWidth().height(hDp))
                } else {
                val dragging = l.id in dragUnit
                DisposableEffect(l.id) { onDispose { rows.remove(l.id) } }
                // scrolled out of the list as it is dragged, the row stays, its gesture going on
                val pinnable = androidx.compose.ui.layout.LocalPinnableContainer.current
                val pinned = remember { arrayOfNulls<androidx.compose.ui.layout.PinnableContainer.PinnedHandle>(1) }
                // standing aside to open the gap where the dragged rows land
                val aside by androidx.compose.animation.core.animateFloatAsState(
                    if (dragId == null || dragging) 0f else asides[l.id] ?: 0f,
                    Motion.rowFade(),
                )
                // Soft elastic lift while held & gentle cushioned settle upon dropping
                val dragScale = remember { Animatable(1f) }
                LaunchedEffect(dragging) {
                    if (dragging) {
                        dragScale.animateTo(1.028f, tween(140, easing = Motion.EaseOut))
                    } else if (l.id !in droppedUnit) {
                        dragScale.animateTo(1f, spring(dampingRatio = 0.80f, stiffness = 340f))
                    }
                }
                LaunchedEffect(dropNonce) {
                    if (dropNonce > 0 && l.id in droppedUnit) {
                        dragScale.animateTo(0.978f, tween(85, easing = Motion.EaseInOut))
                        dragScale.animateTo(1f, spring(dampingRatio = 0.76f, stiffness = 320f))
                    }
                }
                val isJustDropped = dropSettling && l.id in droppedUnit
                Column(
                    Modifier.animateItem(
                        Motion.rowFade(),
                        if (dragging || dropSettling || blendAt >= 0 || dissolveGhosts.isNotEmpty()) null else Motion.rowMove(),
                        if (!Pc.disableLiquidGlass) null else Motion.rowFade(),
                    )
                        .onGloballyPositioned { rows[l.id] = it.boundsInWindow() }
                        .zIndex(if (dragging) 2f else if (isJustDropped) 1.5f else squeeze?.above(l.id) ?: 0f)
                        // dragged, drawn under the finger from wherever the list lays it (scrolled
                        // away, it lays the row beside the rows it shows, not where it belongs)
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints)
                            val dissolveFrac = pendingDissolveHeights[l.id]
                            if (dissolveFrac != null) {
                                val h = (placeable.height * dissolveFrac).roundToInt().coerceAtLeast(0)
                                layout(placeable.width, h) {
                                    // Slot stays open & invisible during HarmonyOS 7 dissolve, then smoothly collapses
                                }
                            } else {
                                layout(placeable.width, placeable.height) {
                                    // (read only by the dragged rows: the others aren't placed again as it moves)
                                    val d = if (dragging) drag else null
                                    if (d != null) {
                                        val shift = coordinates?.positionInWindow()?.let { d.shift(l.id, it.y) } ?: (d.moved + d.scrolled)
                                        placeable.placeWithLayer(0, 0) { translationY = shift }
                                    } else {
                                        placeable.place(0, 0)
                                    }
                                }
                            }
                        }
                        .graphicsLayer {
                            val activeAside = if (dragging || dropSettling) 0f else aside
                            translationY = if (dragging) 0f else (squeeze?.offset(l.id) ?: 0f) + activeAside
                            scaleX = dragScale.value
                            scaleY = dragScale.value
                            val hideForGlassOverlay = dragging && !Pc.disableLiquidGlass && dragStartRects.containsKey(l.id)
                            alpha = if (hideForGlassOverlay) 0f else if (blendAt in 0 until index) belowShown else 1f
                        }
                        .twoFingers(
                            l.kind == LayerType.PAINT,
                            onTap = {
                                // two fingers tapped on a layer (not a group or mask): its opacity, dragged across the canvas
                                vm.selectLayer(l.id)
                                vm.startLayerOpacity()
                            },
                            // swiped right, its Alpha Lock on or off; held, its contents selected
                            onSwipeRight = { vm.toggleAlphaLock(l) },
                            onHold = { vm.selectLayerContents(l) },
                        )
                        .pointerInput(l.id) {
                            if (l.kind == LayerType.MASK) return@pointerInput
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    dropSettleJob?.cancel()
                                    dropSettling = false
                                    droppedUnit = emptySet()
                                    val unit = vm.movingWith(l) + l.id
                                    val startMap = unit.mapNotNull { k -> rows[k]?.let { k to it } }.toMap()
                                    dragStartRects = startMap
                                    dragOffsetY = 0f
                                    dragId = l.id
                                    drag = RowDrag(l.id, startMap)
                                    dragUnit = unit
                                    rowDragging[0]?.close()
                                    rowDragging[0] = vm.dragRows(l.id)
                                    dropAt = null
                                    asides = emptyMap()
                                    swiped = null
                                    pinned[0] = pinnable?.pin()
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragOffsetY += amount.y
                                    drag = drag?.takeIf { it.id == l.id }?.movedBy(amount.y)
                                    // dragged out past the panel's side, the row (with what goes with it) is
                                    // lifted out, held by the finger from then on wherever it goes
                                    val at = vm.fingersAt[change.id]
                                    val box = vm.layersBox
                                    if (at != null && box != null && (at.x < box.left - liftReach || at.x > box.right + liftReach)) {
                                        vm.liftLayers(l, change.id, at, drag?.corner() ?: at)
                                    }
                                },
                                onDragEnd = {
                                    val unitDropped = dragUnit.ifEmpty { setOf(l.id) }
                                    // Lock placement animations & aside offsets BEFORE mutating list so dropped layer
                                    // stays put right under the finger with zero double-slide, then bounces elastically
                                    dropSettling = true
                                    droppedUnit = unitDropped
                                    dropNonce++
                                    dropSettleJob?.cancel()
                                    dropSettleJob = scope.launch {
                                        kotlinx.coroutines.delay(340L)
                                        dropSettling = false
                                        droppedUnit = emptySet()
                                    }
                                    drag?.takeIf { it.id == l.id }?.let { d ->
                                        val at = System.nanoTime() / 1e9
                                        rowDragging[0]?.moved(vm.shownRows(d.rowsNow(rows)), rowGap, d.middle(), at)?.let { vm.dropRow(l, it.place) }
                                    }
                                    dragId = null
                                    drag = null
                                    dragUnit = emptySet()
                                    dragStartRects = emptyMap()
                                    dragOffsetY = 0f
                                    rowDragging[0]?.close()
                                    rowDragging[0] = null
                                    dropAt = null
                                    asides = emptyMap()
                                    pinned[0]?.release()
                                    pinned[0] = null
                                },
                                onDragCancel = {
                                    dragId = null
                                    drag = null
                                    dragUnit = emptySet()
                                    dragStartRects = emptyMap()
                                    dragOffsetY = 0f
                                    rowDragging[0]?.close()
                                    rowDragging[0] = null
                                    dropAt = null
                                    asides = emptyMap()
                                    pinned[0]?.release()
                                    pinned[0] = null
                                },
                            )
                        },
                ) {
                    val onTap = {
                        swiped = null
                        // on a model the row means the layer itself: its colour, no channel's tile
                        if (vm.modelOpen && vm.channelTileChosen && l.kind != LayerType.GROUP) {
                            vm.leaveChannelTiles()
                            if (!l.current) vm.selectLayer(l.id)
                        } else if (vm.anyPicked) {
                            // picks give way to the layer tapped, the current one too
                            vm.selectLayer(l.id)
                            options = null
                        } else if (l.current) {
                            options = if (options == l.id) null else l.id
                            changeBlend(null)
                        } else {
                            vm.selectLayer(l.id)
                            options = null
                        }
                    }
                    // renamed in place
                    val name: @Composable (Color, Modifier) -> Unit = { ink, m ->
                        if (renaming == l.id) {
                            InlineName(l.name, ink, 17.sp, m) {
                                vm.rename(l, it)
                                renaming = null
                            }
                        } else {
                            Text(l.name, color = ink, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = m)
                        }
                    }
                    SwipeRow(
                        vm = vm,
                        l = l,
                        open = swiped == l.id,
                        enabled = dragId == null && !pendingDissolveHeights.containsKey(l.id),
                        blendCode = blendCodeMap[l.blend] ?: "N",
                        selected = l.current && !(vm.modelOpen && vm.channelTileChosen),
                        owner = (l.id == ownerHighlightId),
                        onOpen = { swiped = if (it) l.id else null },
                        onPick = { vm.pickLayer(l) },
                        onDissolve = { bmp, winRect, commitDelete ->
                            startDissolveDelete(listBoxOrigin, listOf(Triple(l.id, bmp, winRect)), commitDelete)
                        },
                    ) {
                        // held over long enough to go onto it: its thumbnail (a group's line) outlined
                        val held = (dropAt as? RowDrop.Onto)?.target == l.id
                        if (l.kind == LayerType.GROUP) {
                            GroupRow(
                                vm, l, shape, name, onTap,
                                onBlend = {
                                    changeBlend(if (blendFor == l.id) null else l.id)
                                    options = null
                                },
                                blendCode = blendCodeMap[l.blend] ?: "N",
                                indent = indent,
                                held = held,
                            ) { vm.toggleCollapsed(l) }
                        } else LayerRow(
                            vm,
                            l,
                            shape,
                            name,
                            // the current mask's layer, or the current layer's mask
                            owner = (l.id == ownerHighlightId),
                            onTap = onTap,
                            onBlend = {
                                changeBlend(if (blendFor == l.id) null else l.id)
                                options = null
                            },
                            blendCode = blendCodeMap[l.blend] ?: "N",
                            indent = indent,
                            subtitle = subtitle,
                            // on a model: its channels, and the row giving its blue to the channel painted
                            onCube = if (vm.modelOpen && l.kind != LayerType.MASK) ({ vm.toggleChannelTray(l.id) }) else null,
                            cubeLit = vm.modelOpen && l.current && vm.channelTileChosen,
                            selected = l.current && !(vm.modelOpen && vm.channelTileChosen),
                            held = held,
                        
                            showFxChevron = l.kind != LayerType.ADJUSTMENT && l.adjustmentItems.isNotEmpty(),
                            fxOpen = fxExpanded[l.id] ?: true,
                            onToggleFx = { fxExpanded[l.id] = !(fxExpanded[l.id] ?: true) },
                        )
                    }
                    if (vm.modelOpen && vm.channelTrayFor == l.id) ChannelTray(vm, l)
                    // the blend modes open under the row, the panel growing as they fade in, and close back
                    androidx.compose.animation.AnimatedVisibility(
                        blendFor == l.id,
                        // held at the top, uncovered as the panel grows and covered as it shrinks
                        enter = androidx.compose.animation.expandVertically(Motion.blendOpenSize(), expandFrom = Alignment.Top) +
                            androidx.compose.animation.fadeIn(Motion.blendOpen()),
                        exit = androidx.compose.animation.shrinkVertically(Motion.blendCloseSize(), shrinkTowards = Alignment.Top) +
                            androidx.compose.animation.fadeOut(Motion.blendClose()),
                    ) { BlendEditor(vm, l, open = blendFor == l.id) }
                    if (l.kind == LayerType.ADJUSTMENT) {
                        androidx.compose.animation.AnimatedVisibility(
                            !l.collapsed,
                            enter = androidx.compose.animation.expandVertically(Motion.blendOpenSize(), expandFrom = Alignment.Top) +
                                androidx.compose.animation.fadeIn(Motion.blendOpen()),
                            exit = androidx.compose.animation.shrinkVertically(Motion.blendCloseSize(), shrinkTowards = Alignment.Top) +
                                androidx.compose.animation.fadeOut(Motion.blendClose()),
                        ) { AdjustmentStackRows(vm, l, indent) }
                    } else if (l.adjustmentItems.isNotEmpty()) {
                        androidx.compose.animation.AnimatedVisibility(
                            fxExpanded[l.id] ?: true,
                            enter = androidx.compose.animation.expandVertically(Motion.blendOpenSize(), expandFrom = Alignment.Top) +
                                androidx.compose.animation.fadeIn(Motion.blendOpen()),
                            exit = androidx.compose.animation.shrinkVertically(Motion.blendCloseSize(), shrinkTowards = Alignment.Top) +
                                androidx.compose.animation.fadeOut(Motion.blendClose()),
                        ) { AdjustmentStackRows(vm, l, indent) }
                    }
                }
                }
            }
            if (!vm.modelOpen) {
                itemsIndexed(displayShown, key = { _, l -> l.id.toLong() }) { index, l ->
                    val shape = SmoothRoundedCornerShape(ListCorner)
                    layerItem(index, l, shape, 0.dp, null)
                }
            } else {
                // on a model: each texture set headed by its name, its meshes under it; the open
                // mesh's texture set's layers under that, shared by every mesh in the set
                vm.textureSets.forEachIndexed { set, setName ->
                    val meshes = vm.submeshes.withIndex().filter { it.value.textureSet.toInt() == set }
                    if (meshes.isEmpty()) return@forEachIndexed
                    item(key = "set $set") { SetHeader(setName, first = set == 0) }
                    meshes.forEachIndexed { k, (m, info) ->
                        val open = vm.openSubmesh == m
                        val lastMesh = k == meshes.size - 1
                        val layersUnder = open && set == vm.textureSet && shown.isNotEmpty()
                        item(key = "mesh $m") {
                            SubmeshRow(
                                vm,
                                m,
                                info.name,
                                open = layersUnder,
                                shape = SmoothRoundedCornerShape(
                                    topStart = if (k == 0) ListCorner else 0.dp,
                                    topEnd = if (k == 0) ListCorner else 0.dp,
                                    bottomStart = if (lastMesh && !layersUnder) ListCorner else 0.dp,
                                    bottomEnd = if (lastMesh && !layersUnder) ListCorner else 0.dp,
                                ),
                            )
                        }
                        if (layersUnder) {
                            itemsIndexed(shown, key = { _, l -> "layer ${l.id}" }) { index, l ->
                                val shape = SmoothRoundedCornerShape(ListCorner)
                                layerItem(index, l, shape, GroupIndent, if (meshes.size > 1) tr("Shared") else null)
                            }
                        }
                    }
                }
            }
            // it moves down and up with the rows above it
            if (!vm.modelOpen) item(key = "background") {
                Box(
                    Modifier.animateItem(null, if (dragId != null || dropSettling || blendAt >= 0 || dissolveGhosts.isNotEmpty()) null else Motion.rowMove(), null)
                        .padding(top = 10.dp).graphicsLayer { alpha = if (blendAt >= 0) belowShown else 1f },
                ) {
                    Column {
                        BackgroundRow(vm)
                        PluginLayersRows(vm)
                    }
                }
            }
        }
        // Floating Liquid Glass dragged layer(s): padded GPU blur + curved-bezel AGSL refraction (zero inner box!)
        if (dragId != null && !Pc.disableLiquidGlass && dragStartRects.isNotEmpty()) {
            val densityNow = LocalDensity.current
            val dragItems = shown.filter { it.id in dragUnit && dragStartRects.containsKey(it.id) }
            val dragShape = SmoothRoundedCornerShape(ListCorner)
            val dragIndent = if (vm.modelOpen) GroupIndent else 0.dp
            val isLight = Pc.light
            for (dl in dragItems) {
                val sr = dragStartRects[dl.id] ?: continue
                androidx.compose.runtime.key(dl.id) {
                    val lx = sr.left - listBoxOrigin.x
                    val ly = sr.top - listBoxOrigin.y + dragOffsetY
                    val cardW = with(densityNow) { sr.width.toDp() }
                    val cardH = with(densityNow) { sr.height.toDp() }
                    val isSel = dl.current && !(vm.modelOpen && vm.channelTileChosen)
                    val isOwner = dl.id == ownerHighlightId
                    val dragGlassLayer = rememberGraphicsLayer()
                    val dragRefractShader = remember {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            runCatching { RuntimeShader(DRAG_LAYER_LIQUID_GLASS_AGSL) }.getOrNull()
                        } else {
                            null
                        }
                    }
                    val glassTint = when {
                        isSel -> Pc.RowSelected.copy(alpha = if (isLight) 0.86f else 0.78f)
                        dl.picked -> PickedRow.copy(alpha = 0.34f)
                        isOwner -> MaskOwnerRow.copy(alpha = 0.32f)
                        isLight -> Color.White.copy(alpha = 0.32f)
                        else -> Color(0xFF161820).copy(alpha = 0.32f)
                    }
                    Column(
                        Modifier
                            .offset { IntOffset(lx.roundToInt(), ly.roundToInt()) }
                            .size(cardW, cardH)
                            .graphicsLayer {
                                scaleX = 1.028f
                                scaleY = 1.028f
                                clip = false
                            },
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .drawBehind {
                                val rPx = ListCorner.toPx()
                                val outline = Path().apply {
                                    addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(rPx, rPx)))
                                }
                                // 2. Padded GPU blur + real curved-bezel AGSL Liquid Glass refraction of underlying rows
                                val wPx = size.width.roundToInt().coerceAtLeast(2)
                                val hPx = size.height.roundToInt().coerceAtLeast(2)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && dragRefractShader != null) {
                                    val padPx = kotlin.math.ceil(24.dp.toPx()).toInt().coerceAtLeast(24)
                                    val blurPx = 11.dp.toPx().coerceIn(8f, 36f)
                                    val blurEff = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                                    dragRefractShader.setFloatUniform("uCardSize", size.width, size.height)
                                    dragRefractShader.setFloatUniform("uPad", padPx.toFloat())
                                    dragRefractShader.setFloatUniform("uRadius", rPx)
                                    dragRefractShader.setFloatUniform("uDensity", density)
                                    dragRefractShader.setFloatUniform("uIsLight", if (isLight) 1f else 0f)
                                    dragRefractShader.setFloatUniform("uTint", glassTint.red, glassTint.green, glassTint.blue, glassTint.alpha)
                                    val refractEff = RenderEffect.createRuntimeShaderEffect(dragRefractShader, "content")
                                    dragGlassLayer.renderEffect = RenderEffect.createChainEffect(refractEff, blurEff).asComposeRenderEffect()
                                    dragGlassLayer.record(size = IntSize(wPx + padPx * 2, hPx + padPx * 2)) {
                                        translate(left = -lx + padPx.toFloat(), top = -ly + padPx.toFloat()) {
                                            drawLayer(listBackdropLayer)
                                        }
                                    }
                                    translate(left = -padPx.toFloat(), top = -padPx.toFloat()) {
                                        drawLayer(dragGlassLayer)
                                    }
                                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    val padPx = kotlin.math.ceil(20.dp.toPx()).toInt().coerceAtLeast(20)
                                    val blurPx = 11.dp.toPx().coerceIn(8f, 36f)
                                    dragGlassLayer.renderEffect = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP).asComposeRenderEffect()
                                    dragGlassLayer.record(size = IntSize(wPx + padPx * 2, hPx + padPx * 2)) {
                                        translate(left = -lx + padPx.toFloat(), top = -ly + padPx.toFloat()) {
                                            drawLayer(listBackdropLayer)
                                        }
                                    }
                                    clipPath(outline) {
                                        translate(left = -padPx.toFloat(), top = -padPx.toFloat()) {
                                            drawLayer(dragGlassLayer)
                                        }
                                        drawRect(glassTint)
                                    }
                                } else {
                                    drawPath(outline, glassTint.copy(alpha = 0.85f))
                                }
                            },
                    ) {
                        // Clean foreground content only (elevated = true skips duplicate inner background/border box)
                        val staticName: @Composable (Color, Modifier) -> Unit = { ink, m ->
                            Text(dl.name, color = ink, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = m)
                        }
                        if (dl.kind == LayerType.GROUP) {
                            GroupRow(
                                vm = vm,
                                l = dl,
                                shape = dragShape,
                                name = staticName,
                                onTap = {},
                                onBlend = {},
                                blendCode = blendCodeMap[dl.blend] ?: "N",
                                indent = dragIndent,
                                held = false,
                                elevated = true,
                                onToggle = {},
                            )
                        } else {
                            LayerRow(
                                vm = vm,
                                l = dl,
                                shape = dragShape,
                                name = staticName,
                                owner = isOwner,
                                onTap = {},
                                onBlend = {},
                                blendCode = blendCodeMap[dl.blend] ?: "N",
                                indent = dragIndent,
                                selected = isSel,
                                held = false,
                                elevated = true,
                            )
                        }
                        }
                        if (dl.kind != LayerType.GROUP && ((dl.kind == LayerType.ADJUSTMENT && !dl.collapsed) || (dl.adjustmentItems.isNotEmpty() && (fxExpanded[dl.id] ?: true)))) {
                            AdjustmentStackRows(vm, dl, dragIndent)
                        }
                    }
                }
            }
        }
        // HarmonyOS 7 GPU Particle Dissolve overlay for deleted/cleared layers
        for (fx in dissolvingEffects.toList()) {
            androidx.compose.runtime.key(fx.id) {
                HarmonyLayerDissolveOverlay(
                    item = fx,
                    modifier = Modifier.matchParentSize(),
                    onFinished = {
                        dissolvingEffects.removeAll { it.id == fx.id }
                        if (!fx.bitmap.isRecycled) fx.bitmap.recycle()
                    },
                )
            }
        }
        }
        floating?.let { FloatingBottom(it) }
    }
    // Delete on a locked layer's row: why not, OK alone
    Alert(
        if (vm.lockedDeleteTold) Unit else null,
        title = { tr("Locked layer selection") },
        message = { tr("A locked layer can’t be deleted. Unlock it first.") },
        action = tr("OK"),
        icon = PcIcons.PageLocked,
        destructive = false,
        alone = true,
        onCancel = { vm.lockedDeleteTold = false },
        onAction = { vm.lockedDeleteTold = false },
    )
    // the title menu's Delete asks first
    Alert(
        if (deletingChosen) Unit else null,
        title = { tr("Delete these layers?") },
        message = { tr("Undo brings them back.") },
        action = tr("Delete"),
        icon = PcIcons.Trash,
        onCancel = { deletingChosen = false },
        onAction = {
            if (vm.chosenLocked()) {
                vm.lockedDeleteTold = true
            } else if (!Pc.disableLiquidGlass) {
                val targets = vm.layers.filter { it.picked || it.current }
                val batch = ArrayList<Triple<ULong, android.graphics.Bitmap, Rect>>()
                val dPx = android.content.res.Resources.getSystem().displayMetrics.density
                for (tl in targets) {
                    val wr = rows[tl.id] ?: continue
                    if (wr.width > 4f && wr.height > 4f) {
                        val snap = renderLayerCardSnapshot(
                            l = tl,
                            thumb = vm.thumbnails[tl.id]?.asAndroidBitmap(),
                            blendCode = vm.blendModeList.firstOrNull { it.id == tl.blend }?.name?.take(1)?.uppercase() ?: "N",
                            widthPx = wr.width.roundToInt(),
                            heightPx = wr.height.roundToInt(),
                            density = dPx,
                            selected = tl.current,
                            picked = tl.picked,
                            owner = false,
                            isLight = Pc.light,
                        )
                        batch.add(Triple(tl.id, snap, wr))
                    }
                }
                val isClearingAll = vm.layers.count { it.kind != LayerType.MASK } <= targets.count { it.kind != LayerType.MASK }
                if (batch.isNotEmpty() && !isClearingAll) {
                    startDissolveDelete(listBoxOrigin, batch) { vm.deletePicked() }
                } else {
                    if (batch.isNotEmpty()) startDissolveDelete(listBoxOrigin, batch, null)
                    vm.deletePicked()
                }
            } else {
                vm.deletePicked()
            }
            deletingChosen = false
        },
    )
}

/**
 * The title's menu, under it: Select All; Group and Merge (with layers picked); Share and
 * Duplicate; Delete.
 */
@Composable
private fun LayersGlassCircleButton(
    active: Boolean,
    anchorId: String? = null, onClick: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    val isLight = Pc.light
    val fillColor = when {
        Pc.disableLiquidGlass -> if (active) Pc.Accent.copy(alpha = 0.22f) else if (isLight) Color(0xFFE0E0E4) else Color(0xFF38383C)
        active -> Pc.Accent.copy(alpha = if (isLight) 0.20f else 0.28f)
        isLight -> Color(0x52FFFFFF)
        else -> Color(0x1EFFFFFF)
    }
    Box(
        Modifier
            .size(36.dp)
            .maskMorphAnchorContent(anchorId)
            .clip(CircleShape)
            .background(fillColor)
            .glassCornerHighlights(corner = 18.dp, isCircle = true, selected = active)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
private fun LayersTitleMenu(open: Boolean, vm: CanvasViewModel, onDismiss: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit) {
    val picked = vm.anyPicked
    var adjFlyout by remember(open) { mutableStateOf(false) }
    var solidFlyout by remember(open) { mutableStateOf(false) }
    var solidColor by remember { mutableStateOf(Color(0xFF4A90E2)) }
    val density = LocalDensity.current
    val gapPx = with(density) { 8.dp.roundToPx() }
    val dismissAll = {
        adjFlyout = false
        solidFlyout = false
        onDismiss()
    }
    val flyWidth = 248.dp
    val mainWidth = 276.dp
    val totalWidth = flyWidth + 8.dp + mainWidth
    val densityNow = LocalDensity.current
    val viewNow = androidx.compose.ui.platform.LocalView.current
    val screenH = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
    val popupHeight = (screenH - 112.dp).coerceIn(360.dp, 620.dp)
    var anchorBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val morphHost = LocalLiquidMorphHost.current
    androidx.compose.runtime.DisposableEffect(morphHost) {
        onDispose { morphHost?.removeAnchor("layers_more") }
    }
    // Track live window & screen position of the (...) trigger button for pure-Rust Liquid morph
    Box(
        Modifier
            .size(0.dp)
            .onGloballyPositioned { c ->
                val target = c.parentLayoutCoordinates?.takeIf { it.isAttached } ?: c
                val b = target.boundsInWindow()
                if (b.height > 1f) {
                    anchorBounds = b
                    if (morphHost?.isTakenOver("layers_more") != true) {
                        val rootOnScreen = target.positionOnScreen() - target.positionInWindow()
                        morphHost?.updateAnchor(
                            "layers_more",
                            androidx.compose.ui.geometry.Rect(
                                rootOnScreen.x + b.left,
                                rootOnScreen.y + b.top,
                                rootOnScreen.x + b.right,
                                rootOnScreen.y + b.bottom,
                            ),
                            b.height * 0.5f,
                        )
                    }
                }
            },
    )
    val winHeightPx = viewNow.height.toFloat().takeIf { it > 1f } ?: with(densityNow) { screenH.toPx() }
    val safeTopPx = with(densityNow) { (Pc.barShown + 8.dp).toPx() }
    val safeBotPx = with(densityNow) { 12.dp.toPx() }
    val ab = anchorBounds
    val liveAbove = if (ab != null) {
        val spaceAbove = (ab.top - gapPx - safeTopPx).coerceAtLeast(0f)
        val spaceBelow = (winHeightPx - ab.bottom - gapPx - safeBotPx).coerceAtLeast(0f)
        val wantBelowPx = with(densityNow) { 420.dp.toPx() }
        spaceBelow < wantBelowPx && spaceAbove > spaceBelow
    } else {
        false
    }
    val liveBoxH = if (ab != null) {
        val spaceAbove = (ab.top - gapPx - safeTopPx).coerceAtLeast(0f)
        val spaceBelow = (winHeightPx - ab.bottom - gapPx - safeBotPx).coerceAtLeast(0f)
        with(densityNow) { (if (liveAbove) spaceAbove else spaceBelow).toDp() }.coerceIn(220.dp, popupHeight)
    } else {
        popupHeight
    }
    val latchedAbove = remember { mutableStateOf(liveAbove) }
    val latchedBoxH = remember { mutableStateOf(liveBoxH) }
    if (open) {
        latchedAbove.value = liveAbove
        latchedBoxH.value = liveBoxH
    }
    val openAbove = if (open) liveAbove else latchedAbove.value
    val menuBoxH = if (open) liveBoxH else latchedBoxH.value

    MenuPresence(open, androidx.compose.ui.graphics.TransformOrigin(1f, if (openAbove) 1f else 0f), anchorId = "layers_more", corner = 20.dp, clampToTarget = false) { look ->
        PcPopup(
            popupPositionProvider = MenuPlace { a, size ->
                val y = if (openAbove) a.top - gapPx - size.height else a.bottom + gapPx
                IntOffset(a.right - size.width, y)
            },
            onDismissRequest = dismissAll,
            properties = PopupProperties(focusable = true),
        ) {
            // Fixed popup bounds anchored tightly to the (...) button so Adjustments fly-out never shifts it
            Box(
                Modifier
                    .width(totalWidth)
                    .height(menuBoxH)
                    .then(if (open) Modifier.pointerInput(Unit) { detectTapGestures { dismissAll() } } else Modifier),
            ) {
                Box(Modifier.align(if (openAbove) Alignment.BottomStart else Alignment.TopStart)) {
                    MenuPresence(open && solidFlyout, androidx.compose.ui.graphics.TransformOrigin(1f, if (openAbove) 0.72f else 0.28f)) { flyLook ->
                        SolidLayerColorFlyout(
                            color = solidColor,
                            modifier = flyLook.width(flyWidth),
                            onColorChange = { solidColor = it },
                            onAddLayer = { chosen ->
                                dismissAll()
                                vm.addSolidColorLayer(chosen.red, chosen.green, chosen.blue)
                            },
                            onClose = { solidFlyout = false },
                        )
                    }
                    MenuPresence(open && adjFlyout, androidx.compose.ui.graphics.TransformOrigin(1f, if (openAbove) 0.84f else 0.16f)) { flyLook ->
                        val flyScroll = rememberScrollState()
                        Column(
                            flyLook
                                .width(flyWidth)
                                .heightIn(max = (menuBoxH - 8.dp).coerceAtLeast(180.dp))
                                .liquidGlassMenu(20.dp, overPanel = true)
                                .clickable(interactionSource = null, indication = null) {}
                                .verticalScroll(flyScroll)
                                .padding(vertical = 8.dp),
                        ) {
                            Text(
                                tr("Adjustments"),
                                color = Pc.PanelTitle,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 6.dp),
                            )
                            for ((gi, group) in Adjustment.groups.withIndex()) {
                                if (gi > 0) MenuDivider(gap = 6.dp)
                                for (a in group) {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(38.dp)
                                            .clickable {
                                                dismissAll()
                                                vm.addAdjustmentLayerWith(a)
                                            }
                                            .padding(horizontal = 16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            a.label,
                                            color = Pc.MenuInk,
                                            fontSize = 16.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                val mainScroll = rememberScrollState()
                Column(
                    Modifier
                        .align(if (openAbove) Alignment.BottomEnd else Alignment.TopEnd)
                        .then(look)
                        .width(mainWidth)
                        .heightIn(max = menuBoxH)
                        .liquidGlassMenu(20.dp, overPanel = true)
                        .clickable(interactionSource = null, indication = null) {}
                        .verticalScroll(mainScroll)
                        .padding(vertical = 7.dp),
                ) {
                    MenuItem(PcIcons.PlusMedium, tr("Add Artboard"), iconSize = 34.dp) {
                        dismissAll()
                        vm.addCollectionArtboard()
                    }
                    if (vm.collectionBoards.size > 1) {
                        MenuItem(PcIcons.Layers, tr("Duplicate Artboard"), iconSize = 36.dp) {
                            dismissAll()
                            vm.duplicateActiveArtboard()
                        }
                        MenuItem(PcIcons.FullScreen, tr("Fit All Artboards"), iconSize = 39.dp) {
                            dismissAll()
                            vm.fitAllCollectionBoards()
                        }
                    }
                    MenuDivider(gap = 6.dp)
                    MenuItem(PcIcons.MenuSelectAll, tr("Select All")) {
                        dismissAll()
                        vm.pickAllLayers()
                    }
                    MenuDivider(gap = 6.dp)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(if (adjFlyout) (if (Pc.light) Color(0x16000000) else Color(0x22FFFFFF)) else Color.Transparent),
                    ) {
                        MenuItem(
                            icon = PcIcons.Adjustments,
                            label = tr("Add Adjustment layer"),
                            trailing = PcIcons.MenuChevron,
                            iconSize = 42.dp,
                        ) {
                            solidFlyout = false
                            adjFlyout = !adjFlyout
                        }
                    }
                    MenuItem(tr("Add text"), Pc.MenuInk, null, onClick = {
                        dismissAll()
                        vm.addText()
                    }) {
                        Text("T", color = Pc.MenuInk, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                    MenuItem(PcIcons.MenuFromCanvas, tr("Add from canvas")) {
                        dismissAll()
                        vm.addLayerFromCanvas()
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(if (solidFlyout) (if (Pc.light) Color(0x16000000) else Color(0x22FFFFFF)) else Color.Transparent),
                    ) {
                        MenuItem(
                            icon = PcIcons.MenuSolidLayer,
                            label = tr("Add Solid Layer"),
                            trailing = PcIcons.MenuChevron,
                        ) {
                            adjFlyout = false
                            solidFlyout = !solidFlyout
                        }
                    }
                    MenuDivider(gap = 6.dp)
                    if (picked) {
                        MenuItem(PcIcons.MenuGroup, tr("Group")) {
                            dismissAll()
                            vm.groupPicked()
                        }
                        MenuItem(PcIcons.MenuMerge, tr("Merge")) {
                            dismissAll()
                            vm.mergePicked()
                        }
                        MenuDivider(gap = 6.dp)
                    }
                    MenuItem(PcIcons.MenuShare, tr("Share")) {
                        dismissAll()
                        onShare()
                    }
                    MenuItem(PcIcons.MenuDuplicate, tr("Duplicate")) {
                        dismissAll()
                        vm.duplicatePicked()
                    }
                    MenuDivider(gap = 6.dp)
                    MenuItem(PcIcons.MenuTrash, tr("Delete"), Pc.MenuDanger) {
                        dismissAll()
                        onDelete()
                    }
                }
            }
        }
    }
}

/**
 * The + with plugins' kinds of layer on: a plain layer, or one of each kind, named as the plugin names it; with
 * filter layers offered ([filters]), a Filter Layer that lists them ([onFilters]).
 */
@Composable
private fun NewLayerMenu(
    open: Boolean,
    kinds: List<io.github.artcraftandroid.procraft.core.PluginKind>,
    filters: Boolean,
    vm: CanvasViewModel,
    onDismiss: () -> Unit,
    onFilters: () -> Unit,
) {
    LibraryMenu(
        open,
        androidx.compose.ui.graphics.TransformOrigin(1f, 0f),
        MenuPlace { a, size -> IntOffset(a.right - size.width, a.bottom) },
        onDismiss,
        overPanel = true,
    ) {
        MenuItem(PcIcons.MenuNewLayer, tr("Layer")) {
            onDismiss()
            vm.addLayer()
        }
        for (kind in kinds) {
            // beside its badge, as its layers' thumbnails show it (a plug when it draws none)
            val badge = remember(kind) { io.github.artcraftandroid.procraft.core.pluginKindBadge(kind) }
            val ink = Pc.MenuInk
            MenuItem(kind.label, ink, null, onClick = {
                onDismiss()
                vm.addPluginLayer(kind.key)
            }) {
                androidx.compose.foundation.Canvas(Modifier.size(MenuBadgeWidth, MenuBadgeHeight)) { badgeDrawing(badge, ink, MenuBadgeLine.toPx()) }
            }
        }
        if (filters) {
            val badge = remember { io.github.artcraftandroid.procraft.core.filterLayerBadge() }
            val ink = Pc.MenuInk
            MenuItem(tr("Filter Layer"), ink, null, onClick = {
                onDismiss()
                onFilters()
            }) {
                androidx.compose.foundation.Canvas(Modifier.size(MenuBadgeWidth, MenuBadgeHeight)) { badgeDrawing(badge, ink, MenuBadgeLine.toPx()) }
            }
        }
    }
}

/** A kind's badge as a menu row's glyph: its box 1.6 times a thumbnail's (18 by 14), its lines as thick as the menu glyphs'. */
private val MenuBadgeWidth = 28.8.dp
private val MenuBadgeHeight = 22.4.dp
private val MenuBadgeLine = 2.4.dp

/**
 * A row that slides left to show Lock, Duplicate (not for a mask) and Delete, or a little right to
 * pick it ([onPick]), springing back.
 */
@Composable
private fun SwipeRow(
    vm: CanvasViewModel,
    l: LayerInfo,
    open: Boolean,
    enabled: Boolean,
    alone: Boolean = false,
    blendCode: String = "N",
    selected: Boolean = l.current,
    owner: Boolean = false,
    onOpen: (Boolean) -> Unit,
    onPick: () -> Unit,
    onDissolve: ((android.graphics.Bitmap, Rect, (() -> Unit)?) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val isAlone = vm.layers.count { it.kind != LayerType.MASK } == 1
    val canDeepDuplicate = l.kind != LayerType.MASK
    val canDissolve = !l.locked && !(vm.modelOpen && vm.submeshes.count { it.textureSet.toInt() == vm.textureSet } > 1)
    val densityPx = LocalDensity.current.density
    val rowRectRef = remember(l.id) { arrayOf(Rect.Zero) }
    val swipeOffRef = remember(l.id) { floatArrayOf(0f) }
    val btnCount = if (l.kind == LayerType.MASK) 2 else 3
    val delLabel = if (isAlone) tr("Clear") else tr("Delete")
    val lockLabel = if (l.locked) tr("Unlock") else tr("Lock")
    val dupLabel = tr("Duplicate")
    val isLight = Pc.light
    val cardColor = when {
        selected -> Pc.RowSelected.copy(alpha = if (isLight) 0.86f else 0.78f)
        l.picked -> PickedRow.copy(alpha = if (isLight) 0.82f else 0.72f)
        owner -> MaskOwnerRow.copy(alpha = if (isLight) 0.76f else 0.66f)
        isLight -> Color(0x64FFFFFF)
        else -> Color(0x2A181A20)
    }
    val runDelete: () -> Unit = {
        val wr = rowRectRef[0]
        if (canDissolve && onDissolve != null && !Pc.disableLiquidGlass && wr.width > 4f && wr.height > 4f) {
            val snap = renderLayerCardSnapshot(
                l = l,
                thumb = vm.thumbnails[l.id]?.asAndroidBitmap(),
                blendCode = blendCode,
                widthPx = wr.width.roundToInt(),
                heightPx = wr.height.roundToInt(),
                density = densityPx,
                selected = selected,
                picked = l.picked,
                owner = owner,
                isLight = Pc.light,
                swipeOffsetPx = swipeOffRef[0],
                buttons = btnCount,
                deleteLabel = delLabel,
                lockLabel = lockLabel,
                duplicateLabel = dupLabel,
            )
            if (isAlone) {
                onDissolve(snap, wr, null)
                vm.clear(l)
            } else {
                onDissolve(snap, wr) { vm.deleteAsking(l) }
            }
        } else {
            if (isAlone) vm.clear(l) else vm.deleteAsking(l)
        }
        onOpen(false)
    }
    SlidingLayerRow(
        key = l.id,
        buttons = btnCount,
        open = open,
        enabled = enabled,
        cardColor = cardColor,
        onOpen = onOpen,
        onPick = onPick,
        onDeepLeft = runDelete,
        deepLeftLabel = delLabel,
        onDeepRight = if (canDeepDuplicate) ({
            vm.duplicate(l)
            onOpen(false)
        }) else null,
        deepRightLabel = dupLabel,
        onBoundsChanged = { rowRectRef[0] = it },
        onOffsetChanged = { swipeOffRef[0] = it },
        actions = {
            SwipeAction(lockLabel, SwipeFill, SwipeInk) {
                vm.toggleLocked(l)
                onOpen(false)
            }
            if (l.kind != LayerType.MASK) SwipeAction(dupLabel, SwipeFill, SwipeInk) {
                vm.duplicate(l)
                onOpen(false)
            }
            SwipeAction(delLabel, SwipeDelete, Color.White, isDanger = true) {
                runDelete()
            }
        },
        content = content,
    )
}

/**
 * A layer's row ([key]) that slides left to show its [buttons] buttons ([actions]), or a little right to pick it
 * ([onPick]), springing back. Let go, [opens] tells from the finger's whole way across (points, left negative) and
 * whether it was [open] whether it is open now ([onOpen] when that changes). The row is told from the list's scroll
 * as the brushes' are ([detectRowSwipe]).
 */
@Composable
internal fun SlidingLayerRow(
    key: Any,
    buttons: Int,
    open: Boolean,
    enabled: Boolean,
    cardColor: Color = Pc.LayerRow,
    onOpen: (Boolean) -> Unit,
    onPick: () -> Unit,
    opens: (moved: Float, open: Boolean) -> Boolean = { moved, was -> io.github.artcraftandroid.procraft.core.layerRowOpens(moved, was) },
    onDeepLeft: (() -> Unit)? = null,
    deepLeftLabel: String = "",
    onDeepRight: (() -> Unit)? = null,
    deepRightLabel: String = "",
    onBoundsChanged: ((Rect) -> Unit)? = null,
    onOffsetChanged: ((Float) -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit,
    content: @Composable () -> Unit,
) {
    val densityObj = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val reach = with(densityObj) { (SwipeButton * buttons + SwipeGap * (buttons - 1) + 6.dp).toPx() }
    val pickReach = with(densityObj) { PickReach.toPx() }
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(open, reach) { offset.animateTo(if (open) -reach else 0f, Motion.swipeSettle()) }
    var width by remember { mutableIntStateOf(0) }

    val rowW = width.toFloat().coerceAtLeast(reach + with(densityObj) { 80.dp.toPx() })
    val deepLeftThresh = maxOf(reach + with(densityObj) { 36.dp.toPx() }, rowW * 0.74f)
    val deepLeftMax = maxOf(deepLeftThresh + with(densityObj) { 36.dp.toPx() }, rowW * 0.92f)
    val deepRightThresh = maxOf(pickReach + with(densityObj) { 96.dp.toPx() }, rowW * 0.56f)
    val deepRightMax = maxOf(deepRightThresh + with(densityObj) { 44.dp.toPx() }, rowW * 0.78f)
    // Start budding slightly earlier so the Duplicate droplet emerges with a long, continuous mitosis pull
    val rightBudStart = pickReach * 0.68f

    val off = offset.value
    androidx.compose.runtime.SideEffect { onOffsetChanged?.invoke(off) }

    val deepLeftArmed = onDeepLeft != null && off <= -deepLeftThresh
    val deepRightArmed = onDeepRight != null && !open && off >= deepRightThresh
    val showDeepRightBud = onDeepRight != null && !open && off > rightBudStart

    // Continuous left-swipe expansion progress (0f = normal 2/3 buttons, 1f = full-width red Delete pill)
    val leftRevealW = (-off).coerceAtLeast(0f)
    val leftExpandT = if (onDeepLeft != null && leftRevealW > reach) {
        ((leftRevealW - reach) / (deepLeftThresh - reach).coerceAtLeast(1f)).coerceIn(0f, 1f)
    } else {
        0f
    }
    val expandE = leftExpandT * leftExpandT * (3f - 2f * leftExpandT)

    // Smooth snap-apart factor when crossing deep-delete or deep-duplicate haptic threshold
    val deepLeftSnap by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (deepLeftArmed) 1f else 0f,
        animationSpec = tween(95, easing = Motion.EaseOut),
        label = "deepLeftSnap",
    )
    val deepRightSnap by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (deepRightArmed) 1f else 0f,
        animationSpec = tween(95, easing = Motion.EaseOut),
        label = "deepRightSnap",
    )

    val isLight = Pc.light
    val glassOn = !Pc.disableLiquidGlass
    val useUnifiedGooey = glassOn &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        (off < -0.75f || showDeepRightBud)

    val splitShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(LAYER_GOOEY_SPLIT_AGSL) }.getOrNull()
        } else {
            null
        }
    }
    val splitPaint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }

    val gapPx = with(densityObj) { SwipeGap.toPx() }
    val rPx = with(densityObj) { ListCorner.toPx() }
    val leftRevealFrac = (leftRevealW / reach.coerceAtLeast(1f)).coerceIn(0f, 1f)
    val leftPillAlpha = ((leftRevealFrac - 0.30f) / 0.36f).coerceIn(0f, 1f)
    // Lock & Duplicate labels fade cleanly as the expanding red Delete pill swallows them
    val otherPillAlpha = (leftPillAlpha * (1f - expandE * 2.6f).coerceIn(0f, 1f)).coerceIn(0f, 1f)

    // Continuous mitosis geometry for right-swipe Duplicate droplet (starts tucked inside card's left edge!)
    val rightBudP = if (showDeepRightBud) {
        ((off - rightBudStart) / (deepRightThresh - rightBudStart).coerceAtLeast(1f)).coerceIn(0f, 1f)
    } else {
        0f
    }
    val rightBudE = rightBudP * rightBudP * (3f - 2f * rightBudP)
    val rightTuckX = off + rPx * 0.35f
    val rightSep = gapPx * (0.15f + 0.85f * rightBudE + 0.45f * deepRightSnap)
    val rightPillLeft = if (showDeepRightBud) {
        flerp(rightTuckX, 0f, (rightBudP * 1.45f).coerceIn(0f, 1f))
    } else {
        0f
    }
    val rightPillRight = if (showDeepRightBud) {
        maxOf(
            rightPillLeft + 2f,
            flerp(rightTuckX + 1f, (off - rightSep).coerceAtLeast(2f), rightBudE),
        )
    } else {
        0f
    }
    val rightPillW = (rightPillRight - rightPillLeft).coerceAtLeast(0f)

    val slid = { swipeShownAt(off, false) }
    val pillShape = SmoothRoundedCornerShape(ListCorner)
    val neutralPillCol = if (isLight) Color(0x942C2E36) else Color(0x7830333D)
    val dangerPillCol = SwipeDelete.copy(alpha = 0.84f)

    Box(
        Modifier
            .clipToBounds()
            .onGloballyPositioned { c ->
                val p = c.positionInWindow()
                onBoundsChanged?.invoke(Rect(p.x, p.y, p.x + c.size.width, p.y + c.size.height))
            }
            .onSizeChanged { width = it.width },
    ) {
        // 1. Unified Metaball Liquid Glass Split Surface (Card + emerging Pill(s) as ONE splitting liquid body)
        if (useUnifiedGooey && splitShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Box(
                Modifier
                    .matchParentSize()
                    .drawBehind {
                        val w = size.width
                        val h = size.height
                        if (w <= 4f || h <= 4f) return@drawBehind
                        val localR = ListCorner.toPx()

                        // Box0 = layer card itself
                        val cL = off
                        val cR = w + off

                        var b1L = 0f; var b1R = 0f; var b1On = 0f
                        var b2L = 0f; var b2R = 0f; var b2On = 0f
                        var b3L = 0f; var b3R = 0f; var b3On = 0f
                        var c1 = neutralPillCol
                        var c2 = neutralPillCol
                        var c3 = dangerPillCol
                        var smoothK = 0f

                        if (off < -0.75f) {
                            val n = buttons.coerceIn(2, 3)
                            val clampedReveal = leftRevealW.coerceAtMost(reach)
                            val openSep = gapPx * (0.20f + 0.80f * leftRevealFrac)
                            val innerGap = gapPx * (0.35f + 0.65f * leftRevealFrac)
                            val span = (clampedReveal - openSep).coerceAtLeast(2f)
                            val eachW = ((span - innerGap * (n - 1)) / n).coerceAtLeast(2f)
                            val deepSep = gapPx * (0.35f + 0.65f * deepLeftSnap)
                            val absorbColT = (expandE * 1.45f).coerceIn(0f, 1f)
                            val targetDelCol = SwipeDelete.copy(alpha = flerp(0.84f, 0.90f, expandE))

                            if (n == 2) {
                                val base2L = (w - eachW).coerceAtLeast(0f)
                                val base1R = (base2L - innerGap).coerceAtLeast(2f)
                                val base1L = (base1R - eachW).coerceAtLeast(0f)

                                b1L = flerp(base1L, w - eachW * 0.55f, expandE)
                                b1R = flerp(base1R, w - eachW * 0.15f, expandE)
                                b1On = if (expandE < 0.98f) 1f else 0f
                                c1 = androidx.compose.ui.graphics.lerp(neutralPillCol, targetDelCol, absorbColT)

                                b2L = flerp(base2L, (cR + deepSep).coerceIn(0f, w - 2f), expandE)
                                b2R = w
                                b2On = 1f
                                c2 = targetDelCol
                            } else {
                                val base3L = (w - eachW).coerceAtLeast(0f)
                                val base2R = (base3L - innerGap).coerceAtLeast(2f)
                                val base2L = (base2R - eachW).coerceAtLeast(0f)
                                val base1R = (base2L - innerGap).coerceAtLeast(2f)
                                val base1L = (base1R - eachW).coerceAtLeast(0f)

                                b1L = flerp(base1L, w - eachW * 0.72f, expandE)
                                b1R = flerp(base1R, w - eachW * 0.22f, expandE)
                                b1On = if (expandE < 0.98f) 1f else 0f
                                c1 = androidx.compose.ui.graphics.lerp(neutralPillCol, targetDelCol, absorbColT)

                                b2L = flerp(base2L, w - eachW * 0.65f, expandE)
                                b2R = flerp(base2R, w - eachW * 0.15f, expandE)
                                b2On = if (expandE < 0.98f) 1f else 0f
                                c2 = androidx.compose.ui.graphics.lerp(neutralPillCol, targetDelCol, absorbColT)

                                b3L = flerp(base3L, (cR + deepSep).coerceIn(0f, w - 2f), expandE)
                                b3R = w
                                b3On = 1f
                                c3 = targetDelCol
                            }

                            smoothK = if (leftExpandT > 0.001f) {
                                // Swells during absorption so Lock & Duplicate fuse seamlessly into the expanding red pill
                                val absorbWave = kotlin.math.sin((expandE * kotlin.math.PI).toDouble()).toFloat()
                                (22.dp.toPx() * absorbWave * (1f - deepLeftSnap * 0.85f)).coerceAtLeast(0f)
                            } else {
                                val snapOut = ((leftRevealFrac - 0.72f) / 0.24f).coerceIn(0f, 1f)
                                val rampIn = (leftRevealFrac / 0.14f).coerceIn(0f, 1f)
                                21.dp.toPx() * rampIn * (1f - snapOut)
                            }
                        } else if (showDeepRightBud) {
                            // Continuous mitosis: starts hidden inside cardColor, stretches left, turns blue, then snaps free
                            b1L = rightPillLeft
                            b1R = rightPillRight
                            b1On = 1f
                            val rightColT = ((rightBudP - 0.04f) / 0.50f).coerceIn(0f, 1f)
                            val targetDupCol = Pc.Accent.copy(alpha = if (deepRightArmed) 0.88f else 0.82f)
                            c1 = androidx.compose.ui.graphics.lerp(cardColor, targetDupCol, rightColT)
                            val budWave = kotlin.math.sin((rightBudP * kotlin.math.PI).toDouble()).toFloat()
                            smoothK = (24.dp.toPx() * (0.35f * rightBudE + 0.65f * budWave) * (1f - deepRightSnap)).coerceAtLeast(0f)
                        }

                        splitShader.setFloatUniform("uSize", w, h)
                        splitShader.setFloatUniform("uBox0", cL, cR, localR, 1f)
                        splitShader.setFloatUniform("uBox1", b1L, b1R, localR, b1On)
                        splitShader.setFloatUniform("uBox2", b2L, b2R, localR, b2On)
                        splitShader.setFloatUniform("uBox3", b3L, b3R, localR, b3On)
                        splitShader.setFloatUniform("uCol0", cardColor.red, cardColor.green, cardColor.blue, cardColor.alpha)
                        splitShader.setFloatUniform("uCol1", c1.red, c1.green, c1.blue, c1.alpha)
                        splitShader.setFloatUniform("uCol2", c2.red, c2.green, c2.blue, c2.alpha)
                        splitShader.setFloatUniform("uCol3", c3.red, c3.green, c3.blue, c3.alpha)
                        splitShader.setFloatUniform("uSmoothK", smoothK)
                        splitShader.setFloatUniform("uDensity", density)
                        splitShader.setFloatUniform("uIsLight", if (isLight) 1f else 0f)
                        splitPaint.shader = splitShader
                        drawIntoCanvas { c -> c.nativeCanvas.drawRect(0f, 0f, w, h, splitPaint) }
                    },
            )
        }

        // 2. Right-swipe Duplicate label overlay (matchParentSize gives tight row height for dead-center text)
        if (showDeepRightBud) {
            val labelFade = ((rightPillW - with(densityObj) { 62.dp.toPx() }) / with(densityObj) { 28.dp.toPx() }).coerceIn(0f, 1f)
            val labelScale = 0.84f + 0.16f * labelFade
            Box(Modifier.matchParentSize()) {
                if (useUnifiedGooey) {
                    if (labelFade > 0.02f) {
                        Box(
                            Modifier
                                .offset { IntOffset(rightPillLeft.roundToInt(), 0) }
                                .width(with(densityObj) { rightPillW.toDp() })
                                .fillMaxHeight()
                                .graphicsLayer {
                                    alpha = labelFade
                                    scaleX = labelScale
                                    scaleY = labelScale
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                deepRightLabel,
                                color = Color.White.copy(alpha = if (deepRightArmed) 1f else 0.92f),
                                fontSize = 14.5.sp,
                                fontWeight = if (deepRightArmed) FontWeight.Bold else FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                } else {
                    val dupAlpha = if (deepRightArmed) 1f else 0.78f
                    Box(
                        Modifier
                            .offset { IntOffset(rightPillLeft.roundToInt(), 0) }
                            .width(with(densityObj) { rightPillW.toDp() })
                            .fillMaxHeight()
                            .clip(pillShape)
                            .background(Pc.Accent.copy(alpha = dupAlpha)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (labelFade > 0.05f) {
                            Text(
                                deepRightLabel,
                                color = Color.White.copy(alpha = labelFade),
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }

        // 3. Left-swipe foreground labels & hitboxes (matchParentSize keeps full-height hitboxes & centering)
        if (off < -0.75f && useUnifiedGooey) {
            val clampedReveal = leftRevealW.coerceAtMost(reach)
            val spanPx = (clampedReveal - gapPx * (0.20f + 0.80f * leftRevealFrac)).coerceAtLeast(1f)
            val innerGapDp = SwipeGap * (0.35f + 0.65f * leftRevealFrac)
            Box(Modifier.matchParentSize()) {
                if (expandE < 0.88f) {
                    CompositionLocalProvider(
                        LocalGooeySwipeActive provides true,
                        LocalSwipeLabelAlpha provides otherPillAlpha,
                        LocalHideDangerLabel provides (onDeepLeft != null),
                    ) {
                        Row(
                            Modifier
                                .align(Alignment.CenterEnd)
                                .width(with(densityObj) { spanPx.toDp() })
                                .fillMaxHeight(),
                            horizontalArrangement = Arrangement.spacedBy(innerGapDp),
                            content = actions,
                        )
                    }
                }
                // Single persistent Delete label that stays cleanly right-anchored as the red pill swallows Lock & Duplicate
                if (onDeepLeft != null && leftPillAlpha > 0.02f) {
                    val delScale = 1f + 0.06f * deepLeftSnap
                    Box(
                        Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 18.dp)
                            .graphicsLayer {
                                alpha = leftPillAlpha
                                scaleX = delScale
                                scaleY = delScale
                            },
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Text(
                            deepLeftLabel,
                            color = Color.White,
                            fontSize = 14.5.sp,
                            fontWeight = if (deepLeftArmed) FontWeight.Bold else FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        } else if (onDeepLeft != null && leftExpandT > 0.05f) {
            val availW = (leftRevealW - gapPx).coerceAtLeast(1f)
            Box(Modifier.matchParentSize()) {
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .width(with(densityObj) { availW.toDp() })
                        .fillMaxHeight()
                        .clip(pillShape)
                        .background(SwipeDelete)
                        .padding(horizontal = 18.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Text(
                        deepLeftLabel,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
        } else if (swipeButtonsFrom(slid(), width) != null) {
            Row(
                Modifier
                    .matchParentSize()
                    .drawWithContent {
                        val from = swipeButtonsFrom(slid(), size.width.roundToInt()) ?: return@drawWithContent
                        clipRect(left = from.toFloat()) { this@drawWithContent.drawContent() }
                    },
                horizontalArrangement = Arrangement.spacedBy(SwipeGap, Alignment.End),
                content = actions,
            )
        }

        // 4. Sliding layer card foreground (suppresses its own bg/border while unified metaball is drawing it)
        Box(
            Modifier
                .offset { IntOffset(off.roundToInt(), 0) }
                .pointerInput(
                    key, open, enabled, reach, width, onDeepLeft != null, onDeepRight != null,
                ) {
                    if (!enabled) return@pointerInput
                    var start = 0f
                    var wasDeepLeft = false
                    var wasDeepRight = false
                    val minX = if (onDeepLeft != null) -deepLeftMax else -reach
                    val maxX = if (open) 0f else if (onDeepRight != null) deepRightMax else pickReach
                    detectRowSwipe(
                        onDragStart = {
                            start = offset.value
                            wasDeepLeft = false
                            wasDeepRight = false
                        },
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            val cur = offset.value
                            val resistance = when {
                                onDeepLeft != null && cur < -reach && amount < 0f && cur > -deepLeftThresh -> 0.58f
                                onDeepRight != null && !open && cur > pickReach && amount > 0f && cur < deepRightThresh -> 0.72f
                                else -> 1f
                            }
                            val next = (cur + amount * resistance).coerceIn(minX, maxX)
                            val isDeepL = onDeepLeft != null && next <= -deepLeftThresh
                            val isDeepR = onDeepRight != null && !open && next >= deepRightThresh
                            if ((isDeepL && !wasDeepLeft) || (isDeepR && !wasDeepRight)) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                            wasDeepLeft = isDeepL
                            wasDeepRight = isDeepR
                            scope.launch { offset.snapTo(next) }
                        },
                        onDragEnd = {
                            val cur = offset.value
                            if (onDeepLeft != null && cur <= -deepLeftThresh) {
                                onOffsetChanged?.invoke(cur)
                                onDeepLeft()
                                scope.launch { offset.snapTo(0f) }
                                return@detectRowSwipe
                            }
                            if (onDeepRight != null && !open && cur >= deepRightThresh) {
                                onDeepRight()
                                scope.launch { offset.animateTo(0f, Motion.swipeSettle()) }
                                return@detectRowSwipe
                            }
                            if (cur > pickReach / 2f) {
                                onPick()
                                scope.launch { offset.animateTo(0f, Motion.swipeSettle()) }
                                return@detectRowSwipe
                            }
                            val moved = layerSwipeMoved(cur, start, RowSwipeSlop.toPx(), density)
                            val opened = opens(moved, open)
                            if (opened == open) scope.launch { offset.animateTo(if (open) -reach else 0f, Motion.swipeSettle()) } else onOpen(opened)
                        },
                        onDragCancel = { scope.launch { offset.animateTo(if (open) -reach else 0f, Motion.swipeSettle()) } },
                    )
                },
        ) {
            CompositionLocalProvider(LocalSuppressLayerCardBg provides useUnifiedGooey) {
                content()
            }
        }
    }
}

/**
 * How far (points, left negative) the finger went across a layer's row that lay at [start] and slid to [at]
 * (pixels, [density] a point): the drag's moves leave out its slop ([slop] pixels, [RowSwipeSlop]), added back here, so the
 * core's slight swipe (`layerRowOpens`) is the finger's whole way.
 */
internal fun layerSwipeMoved(at: Float, start: Float, slop: Float, density: Float): Float {
    val slid = at - start
    return (slid + Math.copySign(slop, slid)) / density
}

@Composable
private fun RowScope.SwipeAction(label: String, fill: Color, ink: Color, isDanger: Boolean = false, onClick: () -> Unit) {
    val inGooey = LocalGooeySwipeActive.current
    if (inGooey) {
        val hideDanger = LocalHideDangerLabel.current && isDanger
        val labelAlpha = LocalSwipeLabelAlpha.current
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            if (!hideDanger && labelAlpha > 0.02f) {
                Text(
                    label,
                    color = (if (isDanger) Color.White else Color(0xF0FFFFFF)).copy(alpha = labelAlpha),
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        return
    }
    val shape = SmoothRoundedCornerShape(ListCorner)
    val glassOn = !Pc.disableLiquidGlass
    val isLight = Pc.light
    val mod = if (!glassOn) {
        Modifier.width(SwipeButton).fillMaxHeight().clip(shape).background(fill)
    } else if (isDanger) {
        Modifier
            .width(SwipeButton)
            .fillMaxHeight()
            .clip(shape)
            .background(SwipeDelete.copy(alpha = 0.84f))
            .glassCornerHighlights(ListCorner, selected = true)
    } else {
        Modifier
            .width(SwipeButton)
            .fillMaxHeight()
            .clip(shape)
            .background(if (isLight) Color(0x942C2E36) else Color(0x7830333D))
            .glassCornerHighlights(ListCorner)
    }
    Box(
        mod.clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (glassOn && !isDanger) Color(0xF0FFFFFF) else ink,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

/** A panel's title row, [height] tall: the title [start] in, its menu chevron, and [action] [end] from the right. */
@Composable
internal fun PanelHeader(
    title: String,
    start: Dp = 24.dp,
    end: Dp = 18.dp,
    height: Dp = 64.dp,
    chevron: Boolean = true,
    chevronOn: Boolean = false,
    onTitle: (() -> Unit)? = null,
    menu: @Composable () -> Unit = {},
    action: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxWidth().height(height)) {
        Row(
            Modifier.align(Alignment.TopStart).padding(start = start, top = 19.dp)
                .then(if (onTitle != null) Modifier.clickable(interactionSource = null, indication = null, onClick = onTitle) else Modifier),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, color = Pc.PanelTitle, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            menu()
            if (chevron) {
                Box(
                    Modifier.padding(start = 10.dp).offset(y = (-1.5).dp).size(17.dp).clip(CircleShape)
                        .background(if (chevronOn) Pc.RowSelected else Pc.ChevronDisc),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(PcIcons.ChevronDown, contentDescription = null, tint = Pc.ChevronGlyph, modifier = Modifier.size(13.dp))
                }
            }
        }
        Box(Modifier.align(Alignment.TopEnd).padding(end = end)) { action() }
    }
}

/** A row's name, where it always is; locked, a small padlock in the gap before it. */
@Composable
private fun LockedName(l: LayerInfo, ink: Color, name: @Composable (Color, Modifier) -> Unit, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.CenterStart) {
        // the padlock's glyph ends 12 short of the name
        if (l.locked) Icon(PcIcons.LockRow, contentDescription = tr("Locked"), tint = ink, modifier = Modifier.offset(x = 3.dp).size(17.dp))
        name(ink, Modifier.padding(start = 29.dp, end = 6.dp))
    }
}

/**
 * A group's row: where a thumbnail would be, a line while it is open or, closed (the row taller),
 * a window on its layers' rows drawn small; its name, its open or closed arrow and its box. Held
 * over by a dragged row long enough to take it ([held]), the line or window is outlined.
 */
@Composable
private fun GroupRow(
    vm: CanvasViewModel,
    l: LayerInfo,
    shape: Shape,
    name: @Composable (Color, Modifier) -> Unit,
    onTap: () -> Unit,
    onBlend: () -> Unit,
    blendCode: String,
    indent: Dp,
    held: Boolean,
    elevated: Boolean = false,
    onToggle: () -> Unit,
) {
    val height by androidx.compose.animation.core.animateDpAsState(
        if (l.collapsed) GroupClosedHeight else GroupHeight,
        androidx.compose.animation.core.tween(GROUP_TURN_MS, easing = androidx.compose.animation.core.LinearEasing),
        label = tr("group row"),
    )
    // 0 open, 1 closed: the line's 20 above and below become 4, the line the window between
    val closed = ((height - GroupHeight) / (GroupClosedHeight - GroupHeight)).coerceIn(0f, 1f)
    val inset = androidx.compose.ui.unit.lerp(GroupLineInset, GroupWindowInset, closed)
    val window = SmoothRoundedCornerShape(androidx.compose.ui.unit.lerp(2.dp, 4.dp, closed))
    Row(
        Modifier.fillMaxWidth().height(height)
            .layerGlassCard(shape, selected = l.current, picked = l.picked, owner = false, elevated = elevated)
            .labelled(l)
            .clickable(onClick = onTap)
            .padding(start = indent + GroupIndent * l.depth.toInt()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = if (l.current || l.picked) Color.White else Pc.PanelTitle
        val thumbBg = androidx.compose.ui.graphics.lerp(GroupLine, Pc.ThumbBackground, closed)
        Box(
            Modifier.padding(start = 4.dp).size(93.dp, height - inset * 2).clip(window).background(thumbBg)
                .then(if (held) Modifier.border(2.dp, HeldOutline, window) else Modifier),
        ) {
            if (closed > 0f) GroupContents(vm, l)
        }
        LockedName(l, ink, name, Modifier.weight(1f))
        Box(Modifier.size(34.dp, GroupHeight).clickable(onClick = onToggle), contentAlignment = Alignment.Center) {
            Icon(if (l.collapsed) PcIcons.ChevronRight else PcIcons.ChevronDown, contentDescription = if (l.collapsed) tr("Open") else tr("Close"), tint = ink, modifier = Modifier.size(16.dp))
        }
        Box(Modifier.offset(x = 4.dp).size(36.dp, GroupHeight).clickable(onClick = onBlend), contentAlignment = Alignment.Center) {
            val letter = if (l.locked && !l.current && !l.picked) LockedLetter else ink
            Text(blendCode, color = letter, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        Box(Modifier.size(44.dp, GroupHeight).visibilityTouch(vm, l), contentAlignment = Alignment.Center) {
            CheckBox(l.visible && !l.soloedOut, if (l.current || l.picked) Color.White else Pc.CheckFill)
        }
        Spacer(Modifier.width(8.dp))
    }
}

/**
 * A closed group's layers' rows as the panel would list them open, drawn small to fit its window's
 * width less 1 on each side, from its top: their fills, thumbnails, names, blend letters and boxes.
 */
@Composable
private fun GroupContents(vm: CanvasViewModel, group: LayerInfo) {
    // Preview composite full-canvas dari Rust (seluruh isi group sejajar dengan dimensi kanvas)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        vm.thumbnails[group.id]?.let { bmp ->
            Image(
                bmp,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.Low,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** A row of a closed group's window, as its row in the list looks, without its controls. */
@Composable
private fun MiniRow(vm: CanvasViewModel, l: LayerInfo, depth: Int) {
    val mask = l.kind == LayerType.MASK
    val masked = vm.hasMask(l)
    val group = l.kind == LayerType.GROUP
    val ink = if (l.current || l.picked) Color.White else Pc.PanelTitle
    Row(
        Modifier.fillMaxWidth().height(if (group) GroupHeight else if (mask || masked) MaskedRowHeight else RowHeight)
            .background(if (l.current) Pc.RowSelected else if (l.picked) PickedRow else Pc.LayerRow)
            .labelled(l)
            .padding(start = GroupIndent * depth),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (group) {
            Box(Modifier.padding(start = 4.dp).size(93.dp, 4.dp).clip(SmoothRoundedCornerShape(2.dp)).background(GroupLine))
        } else {
            val corner = 4.dp
            val thumbShape = when {
                mask -> SmoothRoundedCornerShape(topStart = corner, topEnd = corner)
                masked -> SmoothRoundedCornerShape(bottomStart = corner, bottomEnd = corner)
                else -> SmoothRoundedCornerShape(corner)
            }
            Box(Modifier.padding(start = 4.dp).offset(y = if (mask) 2.dp else if (masked) (-2).dp else 0.dp)) { Thumb(vm, l, thumbShape) }
        }
        Text(l.name, color = ink, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 29.dp, end = 6.dp))
        if (group) {
            Box(Modifier.offset(x = 8.dp).size(44.dp, GroupHeight), contentAlignment = Alignment.Center) {
                Icon(if (l.collapsed) PcIcons.ChevronRight else PcIcons.ChevronDown, contentDescription = null, tint = ink, modifier = Modifier.size(16.dp))
            }
        } else if (mask) {
            Spacer(Modifier.width(36.dp))
        } else {
            Box(Modifier.offset(x = 8.dp).size(44.dp, 47.dp), contentAlignment = Alignment.Center) {
                Text(vm.blendModeList.firstOrNull { it.id == l.blend }?.name?.take(1)?.uppercase() ?: "N", color = if (l.locked && !l.current && !l.picked) LockedLetter else ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Box(Modifier.size(44.dp, 47.dp), contentAlignment = Alignment.Center) {
            CheckBox(l.visible && !l.soloedOut, if (l.current || l.picked) Color.White else Pc.CheckFill)
        }
        Spacer(Modifier.width(8.dp))
    }
}

@Composable
private fun LayerRow(
    vm: CanvasViewModel,
    l: LayerInfo,
    shape: Shape,
    name: @Composable (Color, Modifier) -> Unit,
    owner: Boolean,
    onTap: () -> Unit,
    onBlend: () -> Unit,
    blendCode: String,
    indent: Dp = 0.dp,
    subtitle: String? = null,
    onCube: (() -> Unit)? = null,
    cubeLit: Boolean = false,
    selected: Boolean = l.current,
    held: Boolean = false,
    showFxChevron: Boolean = false,
    fxOpen: Boolean = false,
    onToggleFx: (() -> Unit)? = null,
    elevated: Boolean = false,
) {
    val mask = l.kind == LayerType.MASK
    val masked = vm.hasMask(l)
    val holdDrag = LocalHoldDragMenu.current
    val dragLayerId = "layer_${l.id}"
    val dragHovered = holdDrag?.isHovered(dragLayerId) == true
    Row(
        Modifier.fillMaxWidth().height(if (mask || masked) MaskedRowHeight else RowHeight)
            // rounded Liquid Glass card per layer (transparent specular sheen + frosted depth)
            .layerGlassCard(shape, selected = selected || dragHovered, picked = l.picked, owner = owner, elevated = elevated)
            .holdDragItem(dragLayerId, "panel_layers", closeOnCommit = true, onSelect = onTap)
            .labelled(l)
            .clickable(onClick = onTap)
            .padding(start = indent + (if (l.clipped) 18.dp else 0.dp) + GroupIndent * l.depth.toInt()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = if (selected || dragHovered || l.picked) Color.White else Pc.PanelTitle
        if (l.clipped) Icon(PcIcons.Clip, contentDescription = tr("Clipped"), tint = ink, modifier = Modifier.size(16.dp))
        // rounded thumbnail corners matching the 15dp Liquid Glass layer card
        val corner = 9.dp
        val thumbShape = when {
            mask -> SmoothRoundedCornerShape(topStart = corner, topEnd = corner)
            masked -> SmoothRoundedCornerShape(bottomStart = corner, bottomEnd = corner)
            else -> SmoothRoundedCornerShape(corner)
        }
        val shift = when {
            mask -> 2.dp
            masked -> (-2).dp
            else -> 0.dp
        }
        Box(Modifier.padding(start = 4.dp).offset(y = shift)) { Thumb(vm, l, thumbShape, held) }
        // what the layer is, under its name (which stays in the middle): the reference layer, one
        // drawing assist is on for, a private one, a model's layer shared by its texture set's meshes
        val tag = when {
            l.reference && l.assisted -> tr("Assisted Reference")
            l.reference && subtitle != null -> tr("Shared Reference")
            l.reference -> tr("Reference layer")
            subtitle != null -> subtitle
            (l.kind == LayerType.ADJUSTMENT || l.adjustmentItems.isNotEmpty()) && !l.filter.isNullOrEmpty() -> l.filter
            l.assisted -> tr("Assisted")
            l.private -> tr("Private")
            else -> null
        }
        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
            LockedName(l, ink, name, Modifier)
            if (tag != null) {
                Text(tag, color = ink, fontSize = 13.sp, maxLines = 1, modifier = Modifier.offset(y = 17.5.dp).padding(start = 29.dp))
            }
        }
        // a model's layer: the button that shows its channels, blue while one of them is painted;
        // laid out narrower than it is touched (36 from the blend letter, as before), so the name
        // keeps its room up to the icon
        if (onCube != null) {
            Spacer(Modifier.width(10.dp))
            Box(Modifier.width(12.dp).height(47.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.requiredSize(44.dp, 47.dp).clickable(onClick = onCube), contentAlignment = Alignment.Center) {
                    Icon(PcIcons.Tab3D, contentDescription = tr("Channels"), tint = if (cubeLit) Pc.Accent else ink, modifier = Modifier.requiredSize(48.dp))
                }
            }
        }
        if (l.kind == LayerType.ADJUSTMENT) {
            Box(Modifier.size(30.dp, 47.dp).clickable { vm.toggleCollapsed(l) }, contentAlignment = Alignment.Center) {
                Icon(
                    if (l.collapsed) PcIcons.ChevronRight else PcIcons.ChevronDown,
                    contentDescription = if (l.collapsed) tr("Open") else tr("Close"),
                    tint = ink,
                    modifier = Modifier.size(14.dp),
                )
            }
        } else if (showFxChevron && onToggleFx != null) {
            Box(
                Modifier
                    .offset(x = 8.dp)
                    .size(34.dp, 47.dp)
                    .clickable(onClick = onToggleFx),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (fxOpen) PcIcons.ChevronDown else PcIcons.ChevronRight,
                    contentDescription = if (fxOpen) tr("Close") else tr("Open"),
                    tint = ink,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        // the blend and visibility buttons overlap by 8, as measured; a mask has no blend
        if (mask) {
            Spacer(Modifier.width(36.dp))
        } else {
            Box(Modifier.offset(x = 8.dp).size(44.dp, 47.dp).clickable(onClick = onBlend), contentAlignment = Alignment.Center) {
                // a locked layer's mode is greyed
                val letter = if (l.locked && !l.current && !l.picked) LockedLetter else ink
                Text(blendCode, color = letter, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Box(Modifier.size(44.dp, 47.dp).visibilityTouch(vm, l), contentAlignment = Alignment.Center) {
            CheckBox(l.visible && !l.soloedOut, if (selected || l.picked) Color.White else Pc.CheckFill)
        }
        Spacer(Modifier.width(8.dp))
    }
}

private val TrayFill = Color(0xFF303032)
private val TileFill = Color(0xFF3B3B3D)

/**
 * A model's layer's channels under its row: Color, Roughness and Metallic, each its picture of
 * the layer; the one painted on (of the current layer) blue. A tap paints on it.
 */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun ChannelTray(vm: CanvasViewModel, l: LayerInfo) {
    Row(Modifier.fillMaxWidth().height(159.dp).background(TrayFill).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(tr("Color"), tr("Roughness"), tr("Metallic")).forEachIndexed { c, label ->
            val chosen = l.current && vm.channelTileChosen && vm.modelChannel == c
            // held, a picture replaces what the channel holds
            val replace = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia(),
            ) { uri -> uri?.let { vm.replaceMaterialMap(l, c, it) } }
            Column(
                Modifier.weight(1f).fillMaxHeight().clip(SmoothRoundedCornerShape(6.dp)).background(if (chosen) Pc.Accent else TileFill)
                    .combinedClickable(
                        onLongClick = {
                            val images = androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly
                            replace.launch(androidx.activity.result.PickVisualMediaRequest(images))
                        },
                    ) {
                        if (!l.current) vm.selectLayer(l.id)
                        vm.chooseChannelTile(c)
                    }
                    .padding(6.dp),
            ) {
                Box(Modifier.fillMaxWidth().height(102.dp).clip(SmoothRoundedCornerShape(3.dp)).background(Pc.ThumbBackground)) {
                    vm.channelThumbnails[c to l.id]?.let { Image(it, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                }
                Text(label, color = if (chosen) Color.White else Pc.PanelTitle, fontSize = 15.sp, maxLines = 1, modifier = Modifier.padding(start = 2.dp, top = 9.dp))
            }
        }
    }
}

/** A layer's visibility box: filled with a check when shown, an outline when hidden. */
@Composable
private fun CheckBox(checked: Boolean, fill: Color) {
    val shape = SmoothRoundedCornerShape(5.dp)
    val tickTint = if (fill == Color.White) Pc.RowSelected else Pc.LayerRow
    Box(
        Modifier.size(18.dp)
            .clip(shape)
            .then(if (checked) Modifier.background(fill) else Modifier.border(1.5.dp, fill, shape)),
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Icon(PcIcons.Tick, contentDescription = null, tint = tickTint, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun Thumb(vm: CanvasViewModel, l: LayerInfo, shape: Shape, held: Boolean = false) {
    Box(
        Modifier.size(width = 93.dp, height = 61.dp).clip(shape)
            // held over by a dragged row long enough to take it
            .then(if (held) Modifier.border(2.dp, HeldOutline, shape) else Modifier)
            // a mask's thumbnail sits on white
            .then(
                when {
                    l.alphaLock -> Modifier.drawBehind { checker() }
                    l.kind == LayerType.MASK -> Modifier.background(Color.White)
                    else -> Modifier.background(Pc.ThumbBackground)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        // the thumbnail is what is drawn, fitted; small drawings show their pixels; a text layer's
        // is its glyph
        if (l.text) {
            Icon(PcIcons.TextLayer, contentDescription = null, tint = Pc.TextLayerGlyph, modifier = Modifier.fillMaxSize())
        } else if (l.kind == LayerType.ADJUSTMENT) {
            Icon(PcIcons.Adjustments, contentDescription = null, tint = Pc.PanelGlyph, modifier = Modifier.size(30.dp))
        } else {
            vm.thumbnails[l.id]?.let {
                Image(it, contentDescription = null, contentScale = ContentScale.Fit, filterQuality = FilterQuality.None, modifier = Modifier.fillMaxSize())
            }
        }
        // a plugin's layer: its kind's badge in its corner, as its manifest draws it
        l.pluginBadge?.let { ThumbnailBadge(it) }
    }
}

/** The transparency checkerboard behind thumbnails. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.checker() {
    val cell = 6.dp.toPx()
    drawRect(Color(0xFFFFFFFF))
    var y = 0
    while (y * cell < size.height) {
        var x = 0
        while (x * cell < size.width) {
            if ((x + y) % 2 == 1) drawRect(Color(0xFFD6D6D6), Offset(x * cell, y * cell), Size(cell, cell))
            x++
        }
        y++
    }
}

private val TWO_LETTER_BLENDS = setOf("Darken", "Shade", "Lighten", "Subtract", "Divide", "Saturation")

@Composable
private fun BlendEditor(vm: CanvasViewModel, l: LayerInfo, open: Boolean) {
    var opacity by remember(l.id) { mutableFloatStateOf(l.opacity) }
    Column(Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 15.dp)) {
        Row(Modifier.padding(horizontal = 13.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Opacity"), color = Pc.PanelTitle, fontSize = 17.sp, modifier = Modifier.weight(1f))
            Text(if (opacity >= 0.995f) tr("Max") else "${(opacity * 100).roundToInt()}%", color = Pc.PanelTitle, fontSize = 17.sp)
        }
        OpacitySlider(
            opacity,
            onChange = {
                opacity = it
                vm.setLayerOpacity(l, it, done = false)
            },
            onDone = { vm.setLayerOpacity(l, opacity, done = true) },
        )
        // a picker: the rows slide under a band fixed in the middle, the row there the layer's mode
        // as it moves (one undo step a movement); let go, the list slows straight onto a row; a
        // tap on another row makes it the mode at once and scrolls it to the band, untouchable
        val modes = vm.blendModeList
        val owner = vm.session
        var shownMode by remember(owner, l.id) { mutableStateOf(l.blend) }
        var tapping by remember(owner, l.id) { mutableStateOf(false) }
        val list = rememberLazyListState(modes.indexOfFirst { it.id == l.blend }.coerceAtLeast(0))
        val scope = rememberCoroutineScope()
        val density = LocalDensity.current.density
        val (rowPx, before, after) = with(LocalDensity.current) {
            val height = BlendRow.roundToPx()
            val padding = BlendListHeight.roundToPx() - height
            // Divide the padding in pixels so the last row can center at every density.
            Triple(height, (padding / 2).toDp(), (padding - padding / 2).toDp())
        }
        val bandTop = with(LocalDensity.current) { before.roundToPx() }
        val position by remember(list, rowPx) {
            derivedStateOf { list.firstVisibleItemIndex * rowPx + list.firstVisibleItemScrollOffset }
        }
        val centered by remember(rowPx) { derivedStateOf { (position + rowPx / 2) / rowPx } }
        val fling = remember(rowPx, density, modes.size) { BlendFling(rowPx, density, modes.size) { position } }

        fun preview(index: Int) {
            val mode = modes.getOrNull(index) ?: return
            if (tapping || mode.id == shownMode) return
            shownMode = mode.id
            vm.previewBlend(owner, l.id, mode.id)
        }

        LaunchedEffect(open, owner, list, modes, rowPx) {
            if (!open) return@LaunchedEffect
            // the mode under the band as the list moves, by finger or by itself
            launch { snapshotFlow { centered }.collect { preview(it) } }
            snapshotFlow { if (list.isScrollInProgress) null else position }.collect { idlePosition ->
                if (idlePosition == null) return@collect
                // Give a fling starting as the drag ends a frame to take over the list.
                withFrameNanos { }
                if (list.isScrollInProgress || position != idlePosition || tapping) return@collect
                if (position % rowPx != 0) {
                    // stopped between rows (a touch caught it moving): onto the nearest
                    val coast = blendCoast(position / density, 0f, rowPx / density, modes.size.toUInt())
                    coroutineScope { launch { list.scroll { followBlend(rowPx, density, { position }) { blendCoastAt(coast, it) } } } }
                } else {
                    preview(centered)
                    vm.finishBlend(owner)
                }
            }
        }
        DisposableEffect(open, owner, l.id) {
            onDispose { if (open) vm.finishBlend(owner) }
        }
        LaunchedEffect(open, l.blend, rowPx) {
            if (!open || l.blend == shownMode) return@LaunchedEffect
            // Undo and redo can change the mode while the picker is open.
            shownMode = l.blend
            val index = modes.indexOfFirst { it.id == l.blend }
            if (index >= 0) list.scrollToItem(index)
        }

        val highlight = Pc.RowSelected
        Box(
            Modifier.padding(top = 11.dp).fillMaxWidth().height(BlendListHeight)
                .clip(SmoothRoundedCornerShape(12.dp)).background(Pc.LayerRow)
                .drawBehind { drawRect(highlight, Offset(0f, bandTop.toFloat()), Size(size.width, rowPx.toFloat())) },
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                state = list,
                contentPadding = PaddingValues(top = before, bottom = after),
                flingBehavior = fling,
                userScrollEnabled = !tapping,
                overscrollEffect = rememberScrollEdges(),
            ) {
                itemsIndexed(modes) { i, m ->
                    Box(
                        Modifier.fillMaxWidth().height(BlendRow)
                            .clickable(enabled = !tapping) {
                                val from = position / density
                                val to = blendTap(i.toUInt(), from, rowPx / density, modes.size.toUInt()) ?: return@clickable
                                shownMode = m.id
                                vm.setBlend(l, m.id)
                                tapping = true
                                scope.launch {
                                    try {
                                        list.scroll(MutatePriority.PreventUserInput) {
                                            followBlend(rowPx, density, { position }) { blendTapAt(from, to, it) }
                                        }
                                    } finally {
                                        tapping = false
                                    }
                                }
                            },
                    ) {
                        // grey outside the band and white inside it: a name half under it is half and half
                        BlendLabel(
                            m.name, m.label, Pc.PanelTitle, BlendGlyphInk,
                            Modifier.drawWithContent {
                                val (top, bottom) = blendBandInRow(position, i, rowPx)
                                clipRect(top = top, bottom = bottom, clipOp = ClipOp.Difference) { this@drawWithContent.drawContent() }
                            },
                        )
                        BlendLabel(
                            m.name, m.label, Color.White, Color.White,
                            // (read out once, from the grey copy)
                            Modifier.clearAndSetSemantics { }.drawWithContent {
                                val (top, bottom) = blendBandInRow(position, i, rowPx)
                                clipRect(top = top, bottom = bottom) { this@drawWithContent.drawContent() }
                            },
                        )
                    }
                }
            }
        }
    }
}

/** A blend mode's name and glyph, in [ink] and [glyphInk]. */
@Composable
private fun BlendLabel(name: String, label: String, ink: Color, glyphInk: Color, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxSize().padding(start = 12.dp, end = 18.5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = ink, fontSize = 17.sp, maxLines = 1, modifier = Modifier.weight(1f))
        PcIcons.BlendGlyphs[name]?.let { Icon(it, contentDescription = null, tint = glyphInk, modifier = Modifier.size(26.dp)) }
    }
}

/** The layer's blend list: nine rows of [BlendRow] showing; its glyphs a darker grey than its names. */
private val BlendRow = 38.8.dp
private val BlendListHeight = 349.dp
private val BlendGlyphInk = Color(0xFF808080)

/** A thin blue slider with a white knob, set by dragging anywhere along it. */
@Composable
internal fun OpacitySlider(value: Float, onChange: (Float) -> Unit, onDone: () -> Unit) {
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    var pressed by remember { mutableStateOf(false) }
    val glass = rememberIos26Glass(pressed)
    Box(
        Modifier.padding(horizontal = 13.dp, vertical = 2.dp).fillMaxWidth().height(18.dp)
            .trackGlassPress(true) { pressed = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    try {
                        change((down.position.x / size.width).coerceIn(0f, 1f))
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            change((c.position.x / size.width).coerceIn(0f, 1f))
                            c.consume()
                        }
                    } finally {
                        done()
                    }
                }
            }
            .drawBehind {
                val y = size.height / 2f
                val h = 3.dp.toPx()
                drawRoundRect(Pc.SliderRest, Offset(0f, y - h / 2f), Size(size.width, h), CornerRadius(h / 2f))
                drawRoundRect(Pc.Accent, Offset(0f, y - h / 2f), Size(size.width * value, h), CornerRadius(h / 2f))
                val kw = 26.dp.toPx()
                val kh = 15.dp.toPx()
                val x = (size.width * value).coerceIn(kw / 2f, (size.width - kw / 2f).coerceAtLeast(kw / 2f))
                drawIos26GlassSliderKnob(
                    center = Offset(x, y),
                    baseWidth = kw,
                    baseHeight = kh,
                    glass = glass,
                    accentColor = Pc.Accent,
                    trackColor = Pc.SliderRest,
                    trackHeight = h,
                )
            },
    )
}
/**
 * The current layer's options, left of the panel and centred on its row. What doesn't apply to
 * it is left out; lock, duplicate and delete are on the row's swipe.
 */
@Composable
private fun LayerOptions(open: Boolean, vm: CanvasViewModel, l: LayerInfo, rowY: Float, onRename: () -> Unit, onDone: () -> Unit) {
    val density = LocalDensity.current
    val place = remember(rowY, density) {
        with(density) { OptionsPlace((-183).dp.roundToPx(), rowY, OptionsTop.roundToPx(), OptionsShadowRoom.roundToPx()) }
    }
    MenuPresence(open, androidx.compose.ui.graphics.TransformOrigin(1f, 0.5f), corner = 24.dp, clampToTarget = false) { look ->
        val settled = LocalLiquidMorph.current?.isSettled != false
        PcPopup(textScale = MATCHED_POPUP_TEXT, popupPositionProvider = place, onDismissRequest = onDone, properties = PopupProperties(focusable = true)) {
            // frosted over the canvas, as the library's menus are; empty (a locked group's or
            // mask's), as measured, a pill 64 tall with the frost alone, untinted
            val rows = vm.layerOptions(l)
            // a plugin's actions for the layer, after the app's own
            val actions = remember { vm.plugins.actionsIn(io.github.artcraftandroid.procraft.core.PluginPlace.LAYER) }
            val tint = if (rows.isEmpty() && actions.isEmpty()) Color.Transparent else Pc.GlassMenu
            val room = with(density) { OptionsShadowRoom.toPx() }
            // the room round it for its shadow: a tap there closes it, as one further out does
            Box(
                Modifier.pointerInput(Unit) {
                    detectTapGestures { p ->
                        if (p.x < room || p.y < room || p.x > size.width - room || p.y > size.height - room) onDone()
                    }
                }.padding(OptionsShadowRoom).drawBehind { if (settled) optionsShadow() },
            ) {
            Column(look.width(194.dp).heightIn(min = 64.dp).clip(SmoothRoundedCornerShape(24.dp)).then(rememberFrost(24.dp)).background(tint).padding(vertical = 7.dp)) {
                // the core's rows: each closes the menu, a switch's too (it shows ticked next time)
                for (r in rows) {
                    val act: () -> Unit = when (r.option) {
                        LayerOption.RENAME -> onRename
                        LayerOption.UNGROUP -> { { vm.ungroup(l) } }
                        LayerOption.FLATTEN -> { { vm.flattenGroup(l) } }
                        LayerOption.SELECT -> { { vm.selectLayerContents(l) } }
                        LayerOption.COPY -> { { vm.copyLayerContents(l) } }
                        LayerOption.FILL -> { { vm.fillLayer(l) } }
                        LayerOption.CLEAR -> { { vm.clear(l) } }
                        LayerOption.ALPHA_LOCK -> { { vm.toggleAlphaLock(l) } }
                        LayerOption.MASK -> { { vm.addMask(l) } }
                        LayerOption.CLIPPING_MASK -> { { vm.toggleClipped(l) } }
                        LayerOption.DRAWING_ASSIST -> { { vm.setGuideAssisted(!l.assisted) } }
                        LayerOption.INVERT -> { { vm.invertLayer(l) } }
                        LayerOption.REFERENCE -> { { vm.toggleReference(l) } }
                        LayerOption.EDIT_TEXT -> { { vm.editText(l) } }
                        LayerOption.FILTER_SETTINGS -> { { vm.startFilterLayerSettings(l) } }
                        LayerOption.BAKE_FILTER -> { { vm.bakeFilter(l) } }
                        LayerOption.RASTERIZE -> { { vm.rasterize(l) } }
                        LayerOption.RECOLOUR -> { { vm.restyleStrokes(l, colour = true) } }
                        LayerOption.APPLY_BRUSH -> { { vm.restyleStrokes(l, colour = false) } }
                        LayerOption.MERGE_DOWN -> { { vm.mergeDown(l) } }
                        LayerOption.COMBINE_DOWN -> { { vm.combineDown(l) } }
                        LayerOption.MERGE_MASK -> { { vm.mergeMask(l) } }
                    }
                    Option(r.label, checked = r.switchOn, enabled = r.enabled, onClick = { act(); onDone() })
                }
                if (!l.locked && io.github.artcraftandroid.procraft.core.LayerType.GROUP != l.kind && !l.text) {
                    Option("Parts Separation", checked = false, enabled = true, onClick = {
                        vm.openPartsSeparation(l.id)
                        onDone()
                    })
                    Option("Remove Background 2.0", checked = false, enabled = true, onClick = {
                        vm.removeBgLayerId = l.id
                        onDone()
                    })
                    Option("AI Enhance", checked = false, enabled = true, onClick = {
                        vm.openLayerAiEnhance(l.id)
                        onDone()
                    })
                }
                for (action in actions) {
                    Option(action.label, onClick = { onDone(); vm.runPluginAction(action.key) })
                }
            }
            }
        }
    }
}

/** Room round the options for their shadow, which has faded out by then. */
private val OptionsShadowRoom = 52.dp

/**
 * The options' shadow round this (their size), as measured: black at 14%, blurred by 15 (its
 * sigma) and 6 lower. None of it under them: they show the frost alone when empty.
 */
private fun DrawScope.optionsShadow() {
    val outline = Path().apply {
        addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(24.dp.toPx())))
    }
    val shadow = Path().apply {
        addRoundRect(RoundRect(0f, 6.dp.toPx(), size.width, size.height + 6.dp.toPx(), CornerRadius(24.dp.toPx())))
    }
    // the blur's radius for that sigma, as the platform's blur takes it
    val radius = (15.dp.toPx() - 0.5f) / 0.57735f
    drawIntoCanvas { canvas ->
        val paint = androidx.compose.ui.graphics.Paint().apply {
            color = Color.Transparent
            asFrameworkPaint().maskFilter = null
        }
        canvas.save()
        canvas.clipPath(outline, ClipOp.Difference)
        canvas.drawPath(shadow, paint)
        canvas.restore()
    }
}

/**
 * Puts the options left of the panel, centred on the row tapped and kept below the top bar; the
 * popup is [room] bigger all round for their shadow.
 */
private class OptionsPlace(private val left: Int, private val rowY: Float, private val top: Int, private val room: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val bottom = (windowSize.height - popupContentSize.height + room).coerceAtLeast(top - room)
        val y = (rowY - popupContentSize.height / 2f).roundToInt().coerceIn(top - room, bottom)
        return IntOffset(anchorBounds.left + left - room, y)
    }
}

@Composable
private fun Option(label: String, checked: Boolean? = null, enabled: Boolean = true, destructive: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(38.dp).clickable(enabled = enabled, onClick = onClick).padding(start = 19.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val color = when {
            !enabled -> Pc.MenuDisabled
            destructive -> Color(0xFFFF453A)
            else -> Pc.MenuInk
        }
        Text(
            label, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 17.sp),
            modifier = Modifier.weight(1f),
        )
        if (checked == true) Icon(PcIcons.Tick, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
    }
}
/** A model's texture set's name, heading its meshes: 41 tall, 16 under the set before it. */
@Composable
private fun SetHeader(name: String, first: Boolean) {
    Column {
        if (!first) Spacer(Modifier.height(16.dp))
        Box(Modifier.fillMaxWidth().height(41.dp), contentAlignment = Alignment.TopStart) {
            Text(name, color = Pc.PanelTitle, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(start = 16.dp, top = 12.dp))
        }
    }
}

/** A model's mesh opened in the layers panel: its row darkened blue. */
private val SubmeshOpen = Color(0xFF25344A)
private val SubmeshTile = Color(0xFF434246)

/**
 * One of a model's meshes: its picture, its name, the arrow that opens it (its texture set's
 * layers under it) and its box (shown or hidden). A tap anywhere but the box opens or closes it.
 */
@Composable
private fun SubmeshRow(vm: CanvasViewModel, index: Int, name: String, open: Boolean, shape: Shape) {
    val hidden = vm.submeshesHidden.getOrNull(index) == true
    val locked = vm.submeshesLocked.getOrNull(index) == true
    val picked = index in vm.activeSubmeshes
    // slid left it shows Lock (or Unlock); a little right, it joins the meshes picked
    LockSlideRow(index, if (locked) tr("Unlock") else tr("Lock"), onLock = { vm.toggleSubmeshLocked(index) }, onPickMore = { vm.pickMoreSubmeshes(index) }) { slide ->
        Row(
            slide
                .fillMaxWidth().height(RowHeight).clip(shape).background(if (open || picked) SubmeshOpen else Pc.LayerRow)
                .clickable { vm.openSubmesh(index) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.padding(start = 4.dp).size(93.dp, 61.dp).clip(SmoothRoundedCornerShape(4.dp)).background(SubmeshTile), contentAlignment = Alignment.Center) {
                vm.submeshThumbnails[index]?.let { Image(it, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(4.dp)) }
            }
            Text(name, color = Pc.PanelTitle, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 29.dp, end = 6.dp))
            if (locked) Icon(PcIcons.PageLocked, contentDescription = tr("Locked"), tint = Pc.PanelTitle, modifier = Modifier.size(16.dp))
            Box(Modifier.offset(x = 8.dp).size(44.dp, 51.dp).clickable { vm.openSubmesh(index) }, contentAlignment = Alignment.Center) {
                Icon(if (open) PcIcons.ChevronDown else PcIcons.ChevronRight, contentDescription = if (open) tr("Close") else tr("Open"), tint = Pc.PanelTitle, modifier = Modifier.size(16.dp))
            }
            Box(Modifier.size(44.dp, 47.dp).clickable { vm.toggleSubmeshHidden(index) }, contentAlignment = Alignment.Center) {
                CheckBox(!hidden, Pc.CheckFill)
            }
            Spacer(Modifier.width(8.dp))
        }
    }
}

/**
 * A row ([key]) that slides left to show one button, [lockLabel] ([onLock], closing it again), or a little right
 * to be picked with the others ([onPickMore]), springing back; let go past half the button it stays open. [row] is
 * the row itself, [Modifier] first: its slide and its drag, told from the list's scroll as the brushes' are
 * ([detectRowSwipe]).
 */
@Composable
internal fun LockSlideRow(key: Any, lockLabel: String, onLock: () -> Unit, onPickMore: () -> Unit, row: @Composable (Modifier) -> Unit) {
    val reach = with(LocalDensity.current) { (SwipeButton + 6.dp).toPx() }
    val pickReach = with(LocalDensity.current) { PickReach.toPx() }
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var opened by remember { mutableStateOf(false) }
    Box(Modifier.clipToBounds()) {
        if (offset.value < 0f) {
            Row(Modifier.matchParentSize(), horizontalArrangement = Arrangement.End) {
                SwipeAction(lockLabel, SwipeFill, SwipeInk) {
                    onLock()
                    opened = false
                    scope.launch { offset.animateTo(0f, Motion.swipeSettle()) }
                }
            }
        }
        row(
            Modifier.offset { IntOffset(offset.value.roundToInt(), 0) }
                .pointerInput(key, opened, reach) {
                    detectRowSwipe(
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            scope.launch { offset.snapTo((offset.value + amount).coerceIn(-reach, if (opened) 0f else pickReach)) }
                        },
                        onDragEnd = {
                            if (offset.value > pickReach / 2f) {
                                onPickMore()
                                opened = false
                            } else {
                                opened = offset.value < -reach / 2f
                            }
                            scope.launch { offset.animateTo(if (opened) -reach else 0f, Motion.swipeSettle()) }
                        },
                        onDragCancel = { scope.launch { offset.animateTo(if (opened) -reach else 0f, Motion.swipeSettle()) } },
                    )
                },
        )
    }
}

@Composable
private fun BackgroundRow(vm: CanvasViewModel) {
    val bg = vm.background
    val bgShape = SmoothRoundedCornerShape(ListCorner)
    Row(
        Modifier.fillMaxWidth().height(52.dp)
            .layerGlassCard(bgShape, selected = false, picked = false, owner = false, isBgRow = true),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f).fillMaxHeight().clickable { vm.pickBackground() }, verticalAlignment = Alignment.CenterVertically) {
            // hidden, the swatch shows no colour: a faint white over the row
            val swatch = if (bg.visible) Color(bg.r, bg.g, bg.b) else Color.White.copy(alpha = 0.06f)
            Box(Modifier.padding(start = 5.dp).size(92.dp, 42.dp).clip(SmoothRoundedCornerShape(10.dp)).background(swatch))
            Text(tr("Background color"), color = Pc.PanelTitle, fontSize = 17.sp, maxLines = 1, modifier = Modifier.weight(1f).padding(start = 14.dp))
        }
        Box(Modifier.size(44.dp, 41.dp).clickable { vm.toggleBackground() }, contentAlignment = Alignment.Center) {
            CheckBox(bg.visible, Pc.CheckFill)
        }
        Spacer(Modifier.width(8.dp))
    }
}

/**
 * The actions the plugins that are on put in the Layers panel, under the background's row: a row
 * each, by its label, as the background's is drawn. A tap runs it, as one in the Canvas tab does.
 */
@Composable
private fun PluginLayersRows(vm: CanvasViewModel) {
    val actions = remember(vm.pluginList) { vm.plugins.actionsIn(io.github.artcraftandroid.procraft.core.PluginPlace.LAYERS) }
    for (action in actions) {
        Row(
            Modifier.padding(top = 10.dp).fillMaxWidth().height(50.dp).clip(SmoothRoundedCornerShape(17.dp)).background(Pc.BackgroundRow)
                .clickable { vm.runPluginAction(action.key) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(action.label, color = Pc.PanelTitle, fontSize = 17.sp, maxLines = 1, modifier = Modifier.weight(1f).padding(start = 18.dp, end = 18.dp))
        }
    }
}

/** A layer's visibility box: tapped, shown or hidden (or, with a layer shown alone, every layer again); held, shown alone (or every layer again). */
private fun Modifier.visibilityTouch(vm: CanvasViewModel, l: LayerInfo): Modifier = composed {
    val currentL by rememberUpdatedState(l)
    pointerInput(l.id) { detectTapGestures(onTap = { vm.toggleVisible(currentL) }, onLongPress = { vm.toggleSolo(currentL) }) }
}

/**
 * Two fingers on a row: tapping (down and up together, still) do [onTap], swiped right together do
 * [onSwipeRight], held still do [onHold]. One finger's touches go on to the rest as they are; once
 * a second is down they are the two fingers' alone.
 */
private fun Modifier.twoFingers(enabled: Boolean, onTap: () -> Unit, onSwipeRight: () -> Unit, onHold: () -> Unit): Modifier =
    if (!enabled) this else pointerInput(Unit) {
        awaitEachGesture {
            val first = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            var two: Long? = null
            var middle: Offset? = null
            var moved = false
            var done = false
            while (true) {
                val e = withTimeoutOrNull(TWO_FINGER_HOLD_MS / 4) {
                    awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                }
                // the touches' clock (uptime), also while no event comes
                val now = e?.changes?.maxOfOrNull { it.uptimeMillis } ?: android.os.SystemClock.uptimeMillis()
                if (e != null) {
                    val fingers = e.changes.filter { it.pressed }
                    if (fingers.size >= 2) {
                        val between = (fingers[0].position + fingers[1].position) / 2f
                        val start = middle ?: between.also { middle = it }
                        if (two == null) two = now
                        e.changes.forEach { it.consume() }
                        val d = between - start
                        if (d.getDistance() > viewConfiguration.touchSlop) moved = true
                        if (!done && d.x > TWO_FINGER_SWIPE.toPx() && d.x > 2f * kotlin.math.abs(d.y)) {
                            done = true
                            onSwipeRight()
                        }
                    } else if (two == null) {
                        e.changes.firstOrNull { it.id == first.id }?.let {
                            if ((it.position - first.position).getDistance() > viewConfiguration.touchSlop) moved = true
                        }
                    }
                    if (e.changes.none { it.pressed }) {
                        val since = two
                        if (!done && since != null && !moved && now - first.uptimeMillis <= TWO_FINGER_TAP_MS) onTap()
                        break
                    }
                }
                // two fingers kept still long enough: held
                val since = two
                if (!done && !moved && since != null && now - since >= TWO_FINGER_HOLD_MS) {
                    done = true
                    onHold()
                }
            }
        }
    }

/** How long two fingers may stay down and still tap, milliseconds. */
private const val TWO_FINGER_TAP_MS = 400L

/** How long two fingers kept still on a row hold it, milliseconds. */
private const val TWO_FINGER_HOLD_MS = 500L

/** How far two fingers go right together to swipe a row. */
private val TWO_FINGER_SWIPE = 40.dp

/** Two rows being pinched: each moved a share of its finger's way ([SQUEEZE_FOLLOW]), the upper on top. */
private class Squeeze(val upper: ULong, val lower: ULong, val upperBy: Float, val lowerBy: Float) {
    fun offset(id: ULong): Float? = when (id) {
        upper -> upperBy * SQUEEZE_FOLLOW
        lower -> lowerBy * SQUEEZE_FOLLOW
        else -> null
    }

    fun above(id: ULong): Float? = if (id == upper) 1f else null
}

/**
 * Two fingers put on two rows of the list (their layers by [rowAt], from a window y; [origin] the
 * list's place in the window) and pinched together to [PINCH_MERGE] of how far apart they were:
 * the list stays put from then, and as a finger lets go [onPinched] gets the two layers. Meanwhile
 * [onSqueeze] follows the two rows' fingers (none once they let go).
 */
private fun Modifier.pinchRows(
    origin: () -> Offset,
    rowAt: (Float) -> ULong?,
    onSqueeze: (Squeeze?) -> Unit,
    onPinched: (ULong, ULong) -> Unit,
): Modifier = this.pointerInput(Unit) {
    val initial = androidx.compose.ui.input.pointer.PointerEventPass.Initial
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = initial)
        var ends: Pair<ULong, ULong>? = null
        // the fingers on the upper and lower rows, and where they went down
        var fingers: Pair<androidx.compose.ui.input.pointer.PointerId, androidx.compose.ui.input.pointer.PointerId>? = null
        var starts = 0f to 0f
        var apart = 0f
        var pinched = false
        while (true) {
            val e = awaitPointerEvent(initial)
            val down = e.changes.filter { it.pressed }
            if (ends == null && down.size == 2) {
                val (a, b) = down.sortedBy { it.position.y }
                val ra = rowAt(origin().y + a.position.y)
                val rb = rowAt(origin().y + b.position.y)
                if (ra != null && rb != null && ra != rb) {
                    ends = ra to rb
                    fingers = a.id to b.id
                    starts = a.position.y to b.position.y
                    apart = b.position.y - a.position.y
                }
            }
            val pair = ends
            val ids = fingers
            if (pair != null && ids != null && down.size >= 2) {
                val upper = down.firstOrNull { it.id == ids.first }?.position?.y ?: starts.first
                val lower = down.firstOrNull { it.id == ids.second }?.position?.y ?: starts.second
                if (kotlin.math.abs(lower - upper) <= apart * PINCH_MERGE) pinched = true
                if (pinched) e.changes.forEach { it.consume() }
                onSqueeze(Squeeze(pair.first, pair.second, upper - starts.first, lower - starts.second))
            }
            if (pair != null && down.size < 2) {
                onSqueeze(null)
                if (pinched) onPinched(pair.first, pair.second)
                break
            }
            if (down.isEmpty()) {
                onSqueeze(null)
                break
            }
        }
    }
}

/** How much of its finger's way a pinched row moves (as measured, about a quarter to a third). */
private const val SQUEEZE_FOLLOW = 0.3f

/** Two rows pinched to this share of how far apart they were merge (as measured: a pinch a third closed merges, opened again or not). */
private const val PINCH_MERGE = 0.65f


@Composable
private fun AdjustmentStackRows(vm: CanvasViewModel, l: LayerInfo, indent: Dp) {
    val items = l.adjustmentItems.reversed()
    val gutterPad = indent + GroupIndent * l.depth.toInt() + 10.dp
    val cardStartPad = gutterPad + 18.dp
    Column(
        Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        items.forEachIndexed { displayIdx, item ->
            val canUp = displayIdx > 0
            val canDown = displayIdx < items.lastIndex
            val rowAlpha = if (item.enabled) 0.78f else 0.44f
            val ink = if (item.enabled) Pc.PanelTitle else Pc.PanelTitle.copy(alpha = 0.5f)
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = gutterPad, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(18.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        PcIcons.FxBranch,
                        contentDescription = null,
                        tint = Pc.PanelTitle.copy(alpha = if (item.enabled) 0.72f else 0.35f),
                        modifier = Modifier.size(16.dp),
                    )
                }
                Row(
                    Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(SmoothRoundedCornerShape(8.dp))
                        .background(Pc.LayerRow.copy(alpha = rowAlpha))
                        .clickable(enabled = !l.locked) { vm.editAdjustmentItem(l, item.id) }
                        .padding(start = 10.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        item.label,
                        color = ink,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (!l.locked && items.size > 1) {
                        AdjMiniGlyph(AdjGlyph.UP, ink.copy(alpha = if (canUp) 0.9f else 0.25f), canUp) {
                            vm.moveAdjustmentItem(l, item.id, towardTop = true)
                        }
                        AdjMiniGlyph(AdjGlyph.DOWN, ink.copy(alpha = if (canDown) 0.9f else 0.25f), canDown) {
                            vm.moveAdjustmentItem(l, item.id, towardTop = false)
                        }
                    }
                    if (!l.locked) {
                        AdjMiniGlyph(AdjGlyph.CLOSE, ink.copy(alpha = 0.75f), true) {
                            vm.removeAdjustmentItem(l, item.id)
                        }
                    }
                    Box(
                        Modifier.size(34.dp, 36.dp).clickable(enabled = !l.locked) { vm.toggleAdjustmentItem(l, item.id) },
                        contentAlignment = Alignment.Center,
                    ) {
                        CheckBox(item.enabled, Pc.CheckFill)
                    }
                }
            }
        }
        if (!l.locked) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(30.dp)
                    .padding(start = cardStartPad, end = 4.dp)
                    .clip(SmoothRoundedCornerShape(8.dp))
                    .background(Pc.LayerRow.copy(alpha = 0.50f))
                    .clickable { vm.addFilterToAdjustmentLayer(l) }
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                androidx.compose.foundation.Canvas(Modifier.size(11.dp)) {
                    val sw = 1.5.dp.toPx()
                    val c = Pc.Accent
                    drawLine(c, androidx.compose.ui.geometry.Offset(size.width / 2f, 0f), androidx.compose.ui.geometry.Offset(size.width / 2f, size.height), strokeWidth = sw, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                    drawLine(c, androidx.compose.ui.geometry.Offset(0f, size.height / 2f), androidx.compose.ui.geometry.Offset(size.width, size.height / 2f), strokeWidth = sw, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                }
                Text(tr("Add Filter"), color = Pc.Accent, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

private enum class AdjGlyph { UP, DOWN, CLOSE }

@Composable
private fun AdjMiniGlyph(kind: AdjGlyph, color: Color, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(28.dp, 32.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.foundation.Canvas(Modifier.size(11.dp)) {
            val sw = 1.5.dp.toPx()
            val stroke = androidx.compose.ui.graphics.drawscope.Stroke(
                width = sw,
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
                join = androidx.compose.ui.graphics.StrokeJoin.Round,
            )
            when (kind) {
                AdjGlyph.UP -> {
                    val p = androidx.compose.ui.graphics.Path().apply {
                        moveTo(size.width * 0.15f, size.height * 0.68f)
                        lineTo(size.width * 0.50f, size.height * 0.30f)
                        lineTo(size.width * 0.85f, size.height * 0.68f)
                    }
                    drawPath(p, color = color, style = stroke)
                }
                AdjGlyph.DOWN -> {
                    val p = androidx.compose.ui.graphics.Path().apply {
                        moveTo(size.width * 0.15f, size.height * 0.32f)
                        lineTo(size.width * 0.50f, size.height * 0.70f)
                        lineTo(size.width * 0.85f, size.height * 0.32f)
                    }
                    drawPath(p, color = color, style = stroke)
                }
                AdjGlyph.CLOSE -> {
                    drawLine(color, androidx.compose.ui.geometry.Offset(size.width * 0.2f, size.height * 0.2f), androidx.compose.ui.geometry.Offset(size.width * 0.8f, size.height * 0.8f), strokeWidth = sw, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                    drawLine(color, androidx.compose.ui.geometry.Offset(size.width * 0.8f, size.height * 0.2f), androidx.compose.ui.geometry.Offset(size.width * 0.2f, size.height * 0.8f), strokeWidth = sw, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                }
            }
        }
    }
}
// =========================================================================
// Per-Layer Liquid Glass Card, Gooey Swipe AGSL & HarmonyOS 7 Particle Dissolve
// =========================================================================

internal class LayerDissolveTrigger {
    var handler: ((() -> Unit) -> Unit)? = null
    fun fire(action: () -> Unit) {
        val h = handler
        if (h != null) h(action) else action()
    }
}

private data class DissolveGhost(
    val id: ULong,
    val info: LayerInfo,
    val index: Int,
    val heightPx: Int,
)

private data class LayerDissolveItem(
    val id: Int,
    val bitmap: android.graphics.Bitmap,
    val localRect: Rect,
    val upwardPlume: Boolean = false,
    val startDelayMs: Long = 0L,
)

private val LocalSuppressLayerCardBg = compositionLocalOf { false }
private val LocalGooeySwipeActive = compositionLocalOf { false }
private val LocalSwipeLabelAlpha = compositionLocalOf { 1f }
private val LocalHideDangerLabel = compositionLocalOf { false }

private fun flerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/**
 * Corner-only glassy specular highlights (top-left key catchlight, bottom-right bounce, subtle whisper on
 * opposing corners) with ZERO outline along straight edges and ZERO vertical fill gradient.
 */
@Composable
private fun Modifier.glassCornerHighlights(
    corner: Dp,
    isCircle: Boolean = false,
    selected: Boolean = false,
): Modifier {
    if (Pc.disableLiquidGlass) return this
    val isLight = Pc.light
    val tlAlpha = when {
        selected -> if (isLight) 0.56f else 0.42f
        isLight -> 0.82f
        else -> 0.36f
    }
    val brAlpha = when {
        selected -> if (isLight) 0.34f else 0.24f
        isLight -> 0.52f
        else -> 0.22f
    }
    val subAlpha = when {
        selected -> if (isLight) 0.14f else 0.10f
        isLight -> 0.24f
        else -> 0.09f
    }
    return this.drawWithContent {
        drawContent()
        val w = size.width
        val h = size.height
        if (w <= 2f || h <= 2f) return@drawWithContent
        val sw = 1.15.dp.toPx()
        val inset = sw * 0.5f
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = sw)
        if (isCircle) {
            val rad = (minOf(w, h) * 0.5f - inset).coerceAtLeast(1f)
            val c = Offset(w * 0.5f, h * 0.5f)
            val rTL = minOf(w, h) * 0.56f
            val rBR = minOf(w, h) * 0.48f
            drawCircle(
                brush = androidx.compose.ui.graphics.Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = tlAlpha), Color.White.copy(alpha = tlAlpha * 0.28f), Color.Transparent),
                    center = Offset(w * 0.14f, h * 0.14f),
                    radius = rTL,
                ),
                radius = rad,
                center = c,
                style = stroke,
            )
            drawCircle(
                brush = androidx.compose.ui.graphics.Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = brAlpha), Color.White.copy(alpha = brAlpha * 0.24f), Color.Transparent),
                    center = Offset(w * 0.86f, h * 0.86f),
                    radius = rBR,
                ),
                radius = rad,
                center = c,
                style = stroke,
            )
        } else {
            val r = corner.toPx().coerceAtMost(minOf(w, h) * 0.5f)
            val topLeft = Offset(inset, inset)
            val rectSize = Size((w - sw).coerceAtLeast(1f), (h - sw).coerceAtLeast(1f))
            val cr = CornerRadius((r - inset).coerceAtLeast(0f))
            val rMain = (r * 1.85f).coerceAtLeast(14f)
            val rSub = (r * 1.35f).coerceAtLeast(10f)
            // Top-Left corner key highlight
            drawRoundRect(
                brush = androidx.compose.ui.graphics.Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = tlAlpha), Color.White.copy(alpha = tlAlpha * 0.26f), Color.Transparent),
                    center = Offset(inset + r * 0.15f, inset + r * 0.15f),
                    radius = rMain,
                ),
                topLeft = topLeft,
                size = rectSize,
                cornerRadius = cr,
                style = stroke,
            )
            // Bottom-Right corner bounce highlight
            drawRoundRect(
                brush = androidx.compose.ui.graphics.Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = brAlpha), Color.White.copy(alpha = brAlpha * 0.22f), Color.Transparent),
                    center = Offset(w - inset - r * 0.15f, h - inset - r * 0.15f),
                    radius = rMain,
                ),
                topLeft = topLeft,
                size = rectSize,
                cornerRadius = cr,
                style = stroke,
            )
            // Delicate whisper gleam on Top-Right & Bottom-Left corners
            drawRoundRect(
                brush = androidx.compose.ui.graphics.Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = subAlpha), Color.Transparent),
                    center = Offset(w - inset - r * 0.15f, inset + r * 0.15f),
                    radius = rSub,
                ),
                topLeft = topLeft,
                size = rectSize,
                cornerRadius = cr,
                style = stroke,
            )
            drawRoundRect(
                brush = androidx.compose.ui.graphics.Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = subAlpha), Color.Transparent),
                    center = Offset(inset + r * 0.15f, h - inset - r * 0.15f),
                    radius = rSub,
                ),
                topLeft = topLeft,
                size = rectSize,
                cornerRadius = cr,
                style = stroke,
            )
        }
    }
}

@Composable
private fun Modifier.layerGlassCard(
    shape: Shape,
    selected: Boolean,
    picked: Boolean,
    owner: Boolean,
    elevated: Boolean = false,
    isBgRow: Boolean = false,
): Modifier {
    if (Pc.disableLiquidGlass) {
        val solid = when {
            isBgRow -> Pc.BackgroundRow
            selected -> Pc.RowSelected
            picked -> PickedRow
            owner -> MaskOwnerRow
            else -> Pc.LayerRow
        }
        return this.clip(shape).background(solid)
    }
    // When dragged OR actively splitting via unified metaball shader, skip own fill/rim so only foreground draws
    if (elevated || LocalSuppressLayerCardBg.current) return this.clip(shape)
    val isLight = Pc.light
    // Pure flat translucent glass (zero vertical gradient, zero uniform outline — corner highlights only)
    val fillColor = when {
        selected -> Pc.RowSelected.copy(alpha = if (isLight) 0.86f else 0.78f)
        picked -> PickedRow.copy(alpha = if (isLight) 0.82f else 0.72f)
        owner -> MaskOwnerRow.copy(alpha = if (isLight) 0.76f else 0.66f)
        isBgRow && isLight -> Color(0x52FFFFFF)
        isBgRow -> Color(0x2416181E)
        isLight -> Color(0x64FFFFFF)
        else -> Color(0x2A181A20)
    }
    return this
        .clip(shape)
        .background(fillColor)
        .glassCornerHighlights(corner = ListCorner, selected = selected || picked || owner)
}

@Composable
private fun Modifier.layerGlassSpecularRim(corner: Dp, tint: Color): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return this
    val shader = remember { RuntimeShader(LAYER_GLASS_RIM_AGSL) }
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val isLight = Pc.light
    return this.drawBehind {
        val w = size.width
        val h = size.height
        if (w <= 2f || h <= 2f) return@drawBehind
        shader.setFloatUniform("uSize", w, h)
        shader.setFloatUniform("uRadius", corner.toPx())
        shader.setFloatUniform("uDensity", density)
        shader.setFloatUniform("uIsLight", if (isLight) 1f else 0f)
        shader.setFloatUniform("uTint", tint.red, tint.green, tint.blue, tint.alpha)
        paint.shader = shader
        drawIntoCanvas { c -> c.nativeCanvas.drawRect(0f, 0f, w, h, paint) }
    }
}

private const val LAYER_GOOEY_SPLIT_AGSL = """
uniform float2 uSize;
uniform float4 uBox0;
uniform float4 uBox1;
uniform float4 uBox2;
uniform float4 uBox3;
uniform float4 uCol0;
uniform float4 uCol1;
uniform float4 uCol2;
uniform float4 uCol3;
uniform float uSmoothK;
uniform float uDensity;
uniform float uIsLight;

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}

float evalBox(float2 frag, float4 box, float halfH) {
    if (box.w < 0.5) return 1e5;
    float w = max((box.y - box.x) * 0.5, 0.5);
    float cx = (box.x + box.y) * 0.5;
    float r = min(box.z, min(w, halfH));
    return sdRoundBox(frag - float2(cx, halfH), float2(w, max(halfH - 0.5, 1.0)), r);
}

float2 sminBlend(float a, float b, float k) {
    if (k <= 0.01) {
        return a <= b ? float2(a, 0.0) : float2(b, 1.0);
    }
    float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
    float d = mix(b, a, h) - k * h * (1.0 - h);
    return float2(d, 1.0 - h);
}

float sceneDist(float2 frag, float halfH) {
    float d = evalBox(frag, uBox0, halfH);
    if (uBox1.w > 0.5) d = sminBlend(d, evalBox(frag, uBox1, halfH), uSmoothK).x;
    if (uBox2.w > 0.5) d = sminBlend(d, evalBox(frag, uBox2, halfH), uSmoothK).x;
    if (uBox3.w > 0.5) d = sminBlend(d, evalBox(frag, uBox3, halfH), uSmoothK).x;
    return d;
}

half4 main(float2 fragCoord) {
    float halfH = max(uSize.y * 0.5, 1.0);

    float d = evalBox(fragCoord, uBox0, halfH);
    float4 col = uCol0;

    if (uBox1.w > 0.5) {
        float d1 = evalBox(fragCoord, uBox1, halfH);
        float2 res = sminBlend(d, d1, uSmoothK);
        d = res.x;
        col = mix(col, uCol1, res.y);
    }
    if (uBox2.w > 0.5) {
        float d2 = evalBox(fragCoord, uBox2, halfH);
        float2 res = sminBlend(d, d2, uSmoothK);
        d = res.x;
        col = mix(col, uCol2, res.y);
    }
    if (uBox3.w > 0.5) {
        float d3 = evalBox(fragCoord, uBox3, halfH);
        float2 res = sminBlend(d, d3, uSmoothK);
        d = res.x;
        col = mix(col, uCol3, res.y);
    }

    float aa = max(0.85, uDensity * 0.65);
    float cov = 1.0 - smoothstep(-aa, aa, d);
    if (cov <= 0.001) {
        return half4(0.0);
    }

    float eps = max(1.1, uDensity * 0.65);
    float2 grad = float2(
        sceneDist(fragCoord + float2(eps, 0.0), halfH) - sceneDist(fragCoord - float2(eps, 0.0), halfH),
        sceneDist(fragCoord + float2(0.0, eps), halfH) - sceneDist(fragCoord - float2(0.0, eps), halfH)
    );
    float gLen = length(grad);
    float2 n = gLen > 0.0001 ? (grad / gLen) : float2(0.0, -1.0);

    float rimW = max(1.45 * uDensity, 1.35);
    float rimBand = 1.0 - clamp(-d / rimW, 0.0, 1.0);
    float rimCurve = rimBand * rimBand * smoothstep(0.0, max(0.75 * uDensity, 0.7), -d);

    // Strictly diagonal corner catchlights (0.0 on flat horizontal/vertical edges!)
    float2 dirTL = float2(-0.7071, -0.7071);
    float2 dirBR = float2(0.7071, 0.7071);
    float2 dirTR = float2(0.7071, -0.7071);
    float2 dirBL = float2(-0.7071, 0.7071);

    float cTL = smoothstep(0.73, 0.99, dot(n, dirTL));
    float cBR = smoothstep(0.74, 0.99, dot(n, dirBR));
    float cSub = max(smoothstep(0.78, 0.99, dot(n, dirTR)), smoothstep(0.78, 0.99, dot(n, dirBL)));

    float cornerSpec = cTL * mix(0.42, 0.72, uIsLight)
        + cBR * mix(0.24, 0.42, uIsLight)
        + cSub * mix(0.11, 0.20, uIsLight);

    float spec = cornerSpec * rimCurve;
    float3 outRgb = clamp(col.rgb + float3(spec), float3(0.0), float3(1.0));
    float outA = clamp(col.a + spec * 0.55, 0.0, 0.96) * cov;
    return half4(half3(outRgb * outA), half(outA));
}
"""

private const val LAYER_GLASS_RIM_AGSL = """
uniform float2 uSize;
uniform float uRadius;
uniform float uDensity;
uniform float uIsLight;
uniform float4 uTint;

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}

half4 main(float2 fragCoord) {
    float2 halfSize = uSize * 0.5;
    float2 p = fragCoord - halfSize;
    float r = min(uRadius, min(halfSize.x, halfSize.y));
    float d = sdRoundBox(p, halfSize - float2(0.5), r);
    float aa = max(0.85 * uDensity, 0.85);
    float cov = 1.0 - smoothstep(-aa, aa, d);
    if (cov <= 0.001) return half4(0.0);

    float eps = 1.5;
    float2 grad = float2(
        sdRoundBox(p + float2(eps, 0.0), halfSize - float2(0.5), r) - sdRoundBox(p - float2(eps, 0.0), halfSize - float2(0.5), r),
        sdRoundBox(p + float2(0.0, eps), halfSize - float2(0.5), r) - sdRoundBox(p - float2(0.0, eps), halfSize - float2(0.5), r)
    );
    float2 n2d = grad / max(length(grad), 0.0001);

    float rimW = max(2.4 * uDensity, 2.0);
    float rimT = 1.0 - clamp(-d / rimW, 0.0, 1.0);
    float crispRim = rimT * rimT;

    float2 keyDir = normalize(float2(-0.5, -0.86));
    float2 bounceDir = normalize(float2(0.5, 0.86));
    float dKey = max(dot(n2d, keyDir), 0.0);
    float dBounce = max(dot(n2d, bounceDir), 0.0);

    float topGrad = clamp(1.0 - (fragCoord.y / max(uSize.y, 1.0)), 0.0, 1.0);
    float dome = topGrad * topGrad * mix(0.08, 0.16, uIsLight);

    float spec = (dKey * dKey * 0.55 + dBounce * dBounce * 0.25 + mix(0.20, 0.34, uIsLight)) * crispRim + dome;
    float3 col = clamp(uTint.rgb + float3(spec), float3(0.0), float3(1.0));
    float alpha = clamp(uTint.a + spec * 0.62, 0.0, 0.92) * cov;
    return half4(half3(col * alpha), half(alpha));
}
"""

private const val DRAG_LAYER_LIQUID_GLASS_AGSL = """
uniform shader content;
uniform float2 uCardSize;
uniform float uPad;
uniform float uRadius;
uniform float uDensity;
uniform float uIsLight;
uniform float4 uTint;

float sdRoundedBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}

float2 liquidNormal(float2 p, float2 b, float r) {
    float eps = 1.35;
    float dx = sdRoundedBox(p + float2(eps, 0.0), b, r) - sdRoundedBox(p - float2(eps, 0.0), b, r);
    float dy = sdRoundedBox(p + float2(0.0, eps), b, r) - sdRoundedBox(p - float2(0.0, eps), b, r);
    float2 g = float2(dx, dy);
    float len = length(g);
    return len > 1e-4 ? (g / len) : float2(0.0);
}

half4 main(float2 fragCoord) {
    float2 localPos = fragCoord - float2(uPad, uPad);
    float2 halfSize = max(uCardSize * 0.5, float2(1.0));
    float minHalf = max(min(halfSize.x, halfSize.y), 1.0);
    float radius = clamp(uRadius, 0.0, minHalf);
    float2 p = localPos - halfSize;
    float d = sdRoundedBox(p, halfSize, radius);

    float cov = 1.0 - smoothstep(-0.75, 0.75, d);
    if (cov <= 0.001) {
        return half4(0.0);
    }

    float2 nodeSize = uCardSize + float2(uPad * 2.0, uPad * 2.0);
    float bezel = max(min(17.5 * uDensity, minHalf * 0.78), 5.5 * uDensity);
    float t = clamp(-d / bezel, 0.0, 1.0);
    float uEdge = 1.0 - t;

    float2 samplePos = fragCoord;
    float2 n2d = float2(0.0);
    float refractPx = 0.0;
    float highlight = 0.0;

    if (uEdge > 0.001) {
        n2d = liquidNormal(p, halfSize, radius);
        float u2 = uEdge * uEdge;
        float uCurve = uEdge * sqrt(max(uEdge, 0.0));
        float bend = (uCurve * 1.25) / sqrt(max(1.0 - u2 * 0.92, 0.08));
        float refractAmp = min(19.0 * uDensity, minHalf * 0.85);
        refractPx = refractAmp * clamp(bend, 0.0, 2.8);
        samplePos = clamp(fragCoord - n2d * refractPx, float2(1.0), max(nodeSize - float2(1.0), float2(1.0)));

        float rimW = max(2.6 * uDensity, 2.2);
        float rimT = 1.0 - clamp(-d / rimW, 0.0, 1.0);
        float crispRim = (rimT * rimT) * smoothstep(0.0, max(0.85 * uDensity, 0.8), -d);
        float wideSheen = (u2 * uEdge) * smoothstep(0.0, max(1.2 * uDensity, 1.0), -d);

        float2 keyDir = normalize(float2(-0.48, -0.88));
        float2 bounceDir = normalize(float2(0.48, 0.88));
        float dKey = max(dot(n2d, keyDir), 0.0);
        float dBounce = max(dot(n2d, bounceDir), 0.0);
        float dirSpec = dKey * dKey * mix(0.42, 0.40, uIsLight)
            + dBounce * dBounce * sqrt(max(dBounce, 0.0)) * mix(0.20, 0.20, uIsLight);
        float fresnelRing = mix(0.14, 0.22, uIsLight);
        highlight = (dirSpec + fresnelRing) * crispRim + (dirSpec * 0.20 + mix(0.02, 0.04, uIsLight)) * wideSheen;
    }

    // Subtle chromatic lens dispersion at curved edges
    float2 posR = clamp(fragCoord - n2d * (refractPx * 1.07), float2(1.0), max(nodeSize - float2(1.0), float2(1.0)));
    float2 posB = clamp(fragCoord - n2d * (refractPx * 0.93), float2(1.0), max(nodeSize - float2(1.0), float2(1.0)));
    half4 cR = content.eval(posR);
    half4 cG = content.eval(samplePos);
    half4 cB = content.eval(posB);

    float bgA = clamp(float(cG.a), 0.0, 1.0);
    float3 bgPremul = float3(float(cR.r), float(cG.g), float(cB.b));
    if (bgA > 0.01) {
        float3 bgUn = clamp(bgPremul / bgA, float3(0.0), float3(1.0));
        float lum = dot(bgUn, float3(0.2126, 0.7152, 0.0722));
        bgUn = clamp(mix(float3(lum), bgUn, 1.18), float3(0.0), float3(1.0));
        bgPremul = bgUn * bgA;
    }

    // Composite clean flat glass tint over blurred+refracted underlying rows (no glossy dome gradient)
    float ta = clamp(uTint.a, 0.0, 1.0);
    float3 overRgb = uTint.rgb * ta + bgPremul * (1.0 - ta);
    float overA = ta + bgA * (1.0 - ta);

    float specAdd = highlight;
    float3 finalRgb = clamp(overRgb + float3(specAdd), float3(0.0), float3(1.0));
    float finalA = clamp(overA + specAdd * 0.72, 0.0, 1.0);

    return half4(half3(finalRgb * cov), half(finalA * cov));
}
"""

/**
 * Deterministic <1ms software snapshot of a layer row card (glass card, thumbnail, name, blend code,
 * visibility box) so HarmonyOS 7 particle dissolve works 100% reliably on every Android device/color space.
 */
private fun renderLayerCardSnapshot(
    l: LayerInfo,
    thumb: android.graphics.Bitmap?,
    blendCode: String,
    widthPx: Int,
    heightPx: Int,
    density: Float,
    selected: Boolean,
    picked: Boolean,
    owner: Boolean,
    isLight: Boolean,
    swipeOffsetPx: Float = 0f,
    buttons: Int = 3,
    deleteLabel: String = "Delete",
    lockLabel: String = "Lock",
    duplicateLabel: String = "Duplicate",
): android.graphics.Bitmap {
    val w = widthPx.coerceIn(64, 2400)
    val h = heightPx.coerceIn(32, 600)
    val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val dp = density.coerceAtLeast(1f)
    val corner = 15f * dp
    val wf = w.toFloat()
    val hf = h.toFloat()

    // 1. If swiped left, render the exposed red Delete pill (or 2/3 action pills) in their exact live position
    if (swipeOffsetPx < -1f) {
        val revealW = (-swipeOffsetPx).coerceIn(1f, wf)
        val reachPx = (82f * buttons + 2f * (buttons - 1) + 6f) * dp
        val isDeepBanner = swipeOffsetPx < -(reachPx + 10f * dp)
        val btnTextPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 15f * dp
            isFakeBoldText = true
        }
        val bfm = btnTextPaint.fontMetrics
        val btnBaseY = hf * 0.5f - (bfm.ascent + bfm.descent) * 0.5f
        val glassRimPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = 0f
            color = 0x00000000
        }

        if (isDeepBanner) {
            val pillL = (wf - revealW + 5f * dp).coerceIn(0f, wf - 4f)
            val pillRect = android.graphics.RectF(pillL + 0.5f, 0.5f, wf - 0.5f, hf - 0.5f)
            val delPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = SwipeDelete.copy(alpha = 0.86f).toArgb()
            }
            canvas.drawRoundRect(pillRect, corner, corner, delPaint)
            canvas.drawRoundRect(pillRect, corner, corner, glassRimPaint)
            btnTextPaint.textAlign = android.graphics.Paint.Align.RIGHT
            canvas.drawText(deleteLabel, wf - 18f * dp, btnBaseY, btnTextPaint)
        } else {
            val clipLeft = (wf - revealW).coerceAtLeast(0f)
            canvas.save()
            canvas.clipRect(clipLeft, 0f, wf, hf)
            val btnW = 82f * dp
            val gap = 2f * dp
            val pills = buildList {
                add(Triple(lockLabel, false, 0))
                if (buttons >= 3) add(Triple(duplicateLabel, false, 1))
                add(Triple(deleteLabel, true, buttons - 1))
            }
            btnTextPaint.textAlign = android.graphics.Paint.Align.CENTER
            var rightX = wf
            for ((lbl, isDanger, _) in pills.asReversed()) {
                val leftX = rightX - btnW
                val r = android.graphics.RectF(leftX + 0.5f, 0.5f, rightX - 0.5f, hf - 0.5f)
                val pFill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = when {
                        isDanger -> SwipeDelete.copy(alpha = 0.82f).toArgb()
                        isLight -> 0x942C2E36.toInt()
                        else -> 0x7830333D.toInt()
                    }
                }
                canvas.drawRoundRect(r, corner, corner, pFill)
                canvas.drawRoundRect(r, corner, corner, glassRimPaint)
                canvas.drawText(lbl, r.centerX(), btnBaseY, btnTextPaint)
                rightX = leftX - gap
            }
            canvas.restore()
        }
    }

    // 2. Render the layer card itself at its exact live horizontal swipe offset (clipped cleanly to 0..w)
    if (wf + swipeOffsetPx > 1f) {
        canvas.save()
        canvas.clipRect(0f, 0f, wf, hf)
        canvas.translate(swipeOffsetPx, 0f)

        val rect = android.graphics.RectF(0.5f, 0.5f, wf - 0.5f, hf - 0.5f)
        val flatCol = when {
            selected -> Pc.RowSelected.copy(alpha = if (isLight) 0.86f else 0.78f).toArgb()
            picked -> PickedRow.copy(alpha = if (isLight) 0.82f else 0.72f).toArgb()
            owner -> MaskOwnerRow.copy(alpha = if (isLight) 0.76f else 0.66f).toArgb()
            isLight -> 0x64FFFFFF.toInt()
            else -> 0x2A181A20.toInt()
        }
        val bgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = flatCol
        }
        canvas.drawRoundRect(rect, corner, corner, bgPaint)

        val rimPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = 0f
            color = 0x00000000
        }
        canvas.drawRoundRect(rect, corner, corner, rimPaint)

        // Thumbnail
        val indentPx = ((if (l.clipped) 18f else 0f) + 21f * l.depth.toInt()) * dp
        val thumbL = indentPx + 4f * dp
        val thumbW = 93f * dp
        val thumbPadY = 4f * dp
        val thumbRect = android.graphics.RectF(thumbL, thumbPadY, (thumbL + thumbW).coerceAtMost(wf * 0.45f), hf - thumbPadY)
        val thumbCorner = 9f * dp
        val thumbBgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Pc.ThumbBackground.toArgb()
        }
        canvas.drawRoundRect(thumbRect, thumbCorner, thumbCorner, thumbBgPaint)
        if (thumb != null && !thumb.isRecycled && thumb.width > 0 && thumb.height > 0) {
            val clipP = android.graphics.Path().apply { addRoundRect(thumbRect, thumbCorner, thumbCorner, android.graphics.Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(clipP)
            val scale = minOf(thumbRect.width() / thumb.width.toFloat(), thumbRect.height() / thumb.height.toFloat())
            val dw = thumb.width * scale
            val dh = thumb.height * scale
            val dl = thumbRect.centerX() - dw * 0.5f
            val dt = thumbRect.centerY() - dh * 0.5f
            canvas.drawBitmap(thumb, null, android.graphics.RectF(dl, dt, dl + dw, dt + dh), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
            canvas.restore()
        }

        // Layer name + blend code + checkbox
        val inkArgb = (if (selected || picked) Color.White else Pc.PanelTitle).toArgb()
        val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = inkArgb
            textSize = 17f * dp
        }
        val textX = thumbRect.right + 29f * dp
        val rightControlsX = wf - 92f * dp
        val maxTextW = (rightControlsX - textX).coerceAtLeast(20f)
        val trimmed = android.text.TextUtils.ellipsize(
            l.name,
            android.text.TextPaint(textPaint),
            maxTextW,
            android.text.TextUtils.TruncateAt.END,
        ).toString()
        val fm = textPaint.fontMetrics
        val baselineY = hf * 0.5f - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(trimmed, textX, baselineY, textPaint)

        val blendPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = inkArgb
            textSize = 14f * dp
            isFakeBoldText = true
            textAlign = android.graphics.Paint.Align.CENTER
        }
        val bfm = blendPaint.fontMetrics
        canvas.drawText(blendCode, wf - 64f * dp, hf * 0.5f - (bfm.ascent + bfm.descent) * 0.5f, blendPaint)

        val cbSize = 21f * dp
        val cbCx = wf - 30f * dp
        val cbCy = hf * 0.5f
        val cbRect = android.graphics.RectF(cbCx - cbSize * 0.5f, cbCy - cbSize * 0.5f, cbCx + cbSize * 0.5f, cbCy + cbSize * 0.5f)
        val cbPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = (if (selected || picked) Color.White else Pc.CheckFill).toArgb()
            style = if (l.visible) android.graphics.Paint.Style.FILL else android.graphics.Paint.Style.STROKE
            strokeWidth = 2f * dp
        }
        canvas.drawRoundRect(cbRect, 5f * dp, 5f * dp, cbPaint)
        canvas.restore()
    }
    return bmp
}

private const val HARMONY_PARTICLE_DISSOLVE_AGSL = """
uniform shader uImg;
uniform float2 uImgSize;
uniform float2 uImgOffset;
uniform float uProgress;
uniform float uDensity;
uniform float uMode;

float hash21(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float2 hash22(float2 p) {
    float n = hash21(p);
    return float2(n, hash21(p + float2(17.13, 31.77)));
}

float valueNoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    return mix(
        mix(hash21(i), hash21(i + float2(1.0, 0.0)), u.x),
        mix(hash21(i + float2(0.0, 1.0)), hash21(i + float2(1.0, 1.0)), u.x),
        u.y
    );
}

half4 main(float2 fragCoord) {
    float2 p = fragCoord - uImgOffset;
    float2 uv = p / max(uImgSize, float2(1.0));
    float t = clamp(uProgress, 0.0, 1.0);
    float activeT = smoothstep(0.0, 0.05, t);
    bool upward = uMode > 0.5;

    float waveNoise;
    float waveFront;
    float signedDist;
    if (upward) {
        // Multi-layer HarmonyOS 7 wave: sweeps bottom -> top with billowing organic plumes
        waveNoise = valueNoise(uv * float2(3.6, 5.2)) * 0.24
            + valueNoise(uv * float2(9.5, 13.0)) * 0.11
            + valueNoise(uv * float2(22.0, 26.0)) * 0.05;
        waveFront = mix(1.36, -0.46, t);
        signedDist = (uv.y + waveNoise - 0.18) - waveFront;
    } else {
        // Single-row swipe dissolve: sweeps right -> left
        waveNoise = valueNoise(uv * float2(4.6, 3.0)) * 0.22
            + valueNoise(uv * float2(11.5, 7.2)) * 0.10
            + valueNoise(uv * float2(24.0, 16.0)) * 0.04;
        waveFront = mix(1.24, -0.44, t);
        signedDist = (uv.x + waveNoise - 0.18) - waveFront;
    }

    float4 accum = float4(0.0);

    // 1. Intact card behind wave + luminous crystalline edge shimmer
    if (p.x >= 0.0 && p.x <= uImgSize.x && p.y >= 0.0 && p.y <= uImgSize.y && signedDist < 0.06) {
        float intactMask = 1.0 - smoothstep(-0.055, 0.018, signedDist);
        half4 base = uImg.eval(p);
        float baseA = float(base.a);
        float3 baseRgb = float3(base.rgb) / max(baseA, 0.001);
        float edgeGlow = exp(-(signedDist * signedDist) / 0.0020) * (1.0 - t * 0.45) * baseA * activeT;
        float3 col = clamp(baseRgb + float3(0.95, 0.97, 1.0) * edgeGlow * 0.85, float3(0.0), float3(1.0));
        float outA = clamp(baseA * intactMask + edgeGlow * 0.55, 0.0, 1.0);
        accum = float4(col * outA, outA);
    }

    if (activeT <= 0.001) {
        return half4(half3(clamp(accum.rgb, float3(0.0), float3(1.0))), half(clamp(accum.a, 0.0, 1.0)));
    }

    // 2. Five dense multi-scale HarmonyOS 7 sparkling sand/glass particle clouds
    for (int layer = 0; layer < 5; layer++) {
        float fl = float(layer);
        float cellPx = (upward ? (1.55 + fl * 0.88) : (1.65 + fl * 0.92)) * max(uDensity, 1.0);
        float speedMul = 0.65 + fl * 0.30;
        float burst = t * (0.48 + 0.52 * t);

        float2 sampleP;
        if (upward) {
            // Particles lift & soar UPWARD (+Y in inverse lookup = negative screen Y motion) with wind curl
            float liftY = (54.0 + fl * 38.0) * uDensity * burst * speedMul;
            float swirlX = (15.0 + fl * 10.5) * uDensity * burst * sin(uv.y * 7.2 + uv.x * 4.5 + fl * 2.1 + t * 5.2);
            sampleP = p + float2(swirlX, liftY);
        } else {
            float driftX = (22.0 + fl * 19.0) * uDensity * burst * speedMul;
            float swirlY = (10.0 + fl * 8.5) * uDensity * burst * sin(uv.x * 8.5 + fl * 1.9 + t * 4.0)
                + (12.0 + fl * 6.0) * uDensity * burst;
            sampleP = p + float2(driftX, swirlY);
        }

        float2 cellId = floor(sampleP / cellPx);
        float2 cellUv = fract(sampleP / cellPx) - float2(0.5);
        float2 rnd = hash22(cellId + float2(fl * 53.7, fl * 29.3));

        float2 originP = (cellId + float2(0.5)) * cellPx;
        if (originP.x >= 0.0 && originP.x <= uImgSize.x && originP.y >= 0.0 && originP.y <= uImgSize.y) {
            float2 oUv = originP / max(uImgSize, float2(1.0));
            float oWave;
            float age;
            if (upward) {
                oWave = valueNoise(oUv * float2(3.6, 5.2)) * 0.24
                    + valueNoise(oUv * float2(9.5, 13.0)) * 0.11
                    + valueNoise(oUv * float2(22.0, 26.0)) * 0.05;
                age = ((oUv.y + oWave - 0.18) - waveFront) * 1.32 - rnd.x * 0.18;
            } else {
                oWave = valueNoise(oUv * float2(4.6, 3.0)) * 0.22
                    + valueNoise(oUv * float2(11.5, 7.2)) * 0.10
                    + valueNoise(oUv * float2(24.0, 16.0)) * 0.04;
                age = ((oUv.x + oWave - 0.18) - waveFront) * 1.38 - rnd.x * 0.16;
            }

            if (age > -0.02 && age < 1.08) {
                float aNorm = clamp((age + 0.02) / 1.10, 0.0, 1.0);
                float2 jitter = upward
                    ? ((rnd - float2(0.5)) * 0.65 + float2((rnd.x - 0.5) * aNorm * 1.25, -aNorm * 0.68 * (0.45 + rnd.y)))
                    : ((rnd - float2(0.5)) * 0.62 + float2(-aNorm * 0.45 * (0.4 + rnd.x), (rnd.y - 0.5) * aNorm * 1.15));
                float dist = length(cellUv - jitter);
                float radius = mix(upward ? 0.49 : 0.46, 0.09, aNorm) * (0.72 + 0.48 * rnd.y);
                float dotMask = 1.0 - smoothstep(radius * 0.34, radius, dist);

                if (dotMask > 0.01) {
                    half4 src = uImg.eval(originP);
                    float srcA = float(src.a);
                    if (srcA > 0.04) {
                        float lifeFade = sin(aNorm * 3.14159) * (1.0 - t * (upward ? 0.28 : 0.35));
                        float sparkle = 0.50 + 0.50 * sin(t * 28.0 + rnd.x * 41.0 + fl * 3.7);
                        float3 srcCol = float3(src.rgb) / max(srcA, 0.04);
                        // Bright silvery-white HarmonyOS sand sparkle rising off the layers
                        float whiteMix = upward ? (0.40 + 0.48 * sparkle) : (0.24 + 0.40 * sparkle);
                        float3 pCol = mix(srcCol, float3(0.98, 0.99, 1.0), whiteMix);
                        float pAlpha = clamp(dotMask * lifeFade * srcA * (1.08 - fl * 0.09), 0.0, 1.0);
                        accum.rgb = accum.rgb + pCol * pAlpha * (1.0 - accum.a * 0.36);
                        accum.a = clamp(accum.a + pAlpha * (1.0 - accum.a * 0.52), 0.0, 1.0);
                    }
                }
            }
        }
    }

    return half4(half3(clamp(accum.rgb, float3(0.0), float3(1.0))), half(clamp(accum.a, 0.0, 1.0)));
}
"""

@Composable
private fun HarmonyLayerDissolveOverlay(
    item: LayerDissolveItem,
    modifier: Modifier = Modifier,
    onFinished: () -> Unit,
) {
    val progress = remember(item.id) { Animatable(0f) }
    LaunchedEffect(item.id) {
        if (item.startDelayMs > 0L) {
            kotlinx.coroutines.delay(item.startDelayMs)
        }
        val durMs = if (item.upwardPlume) 680 else 560
        progress.animateTo(1f, tween(durMs, easing = LinearEasing))
        onFinished()
    }
    if (item.bitmap.isRecycled) return

    val densityObj = LocalDensity.current
    val padX = with(densityObj) { (if (item.upwardPlume) 64.dp else 56.dp).toPx() }
    val padTop = with(densityObj) { (if (item.upwardPlume) 168.dp else 34.dp).toPx() }
    val padBot = with(densityObj) { 34.dp.toPx() }
    val shader = remember(item.id) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(HARMONY_PARTICLE_DISSOLVE_AGSL) }.getOrNull()
        } else {
            null
        }
    }
    val imgShader = remember(item.id) {
        BitmapShader(item.bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }
    val paint = remember(item.id) { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }

    // Draws directly in the parent Box's coordinate space (matchParentSize) so upward plumes & edges never clip!
    Box(
        modifier
            .zIndex(8f)
            .drawBehind {
                if (item.bitmap.isRecycled) return@drawBehind
                val ox = item.localRect.left
                val oy = item.localRect.top
                val rx0 = ox - padX
                val ry0 = oy - padTop
                val rx1 = ox + item.bitmap.width + padX
                val ry1 = oy + item.bitmap.height + padBot
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && shader != null) {
                    shader.setInputShader("uImg", imgShader)
                    shader.setFloatUniform("uImgSize", item.bitmap.width.toFloat(), item.bitmap.height.toFloat())
                    shader.setFloatUniform("uImgOffset", ox, oy)
                    shader.setFloatUniform("uProgress", progress.value)
                    shader.setFloatUniform("uDensity", density)
                    shader.setFloatUniform("uMode", if (item.upwardPlume) 1f else 0f)
                    paint.shader = shader
                    drawIntoCanvas { c -> c.nativeCanvas.drawRect(rx0, ry0, rx1, ry1, paint) }
                } else {
                    val t = progress.value
                    paint.shader = null
                    paint.alpha = ((1f - t) * 255f).roundToInt().coerceIn(0, 255)
                    val dx = if (item.upwardPlume) 0f else -t * 32.dp.toPx()
                    val dy = if (item.upwardPlume) -t * 64.dp.toPx() else -t * 12.dp.toPx()
                    drawIntoCanvas { c ->
                        c.nativeCanvas.drawBitmap(item.bitmap, ox + dx, oy + dy, paint)
                    }
                }
            },
    )
}

/**
 * Floating Solid Layer color picker flyout matching Text Style's HSV picker UI,
 * with an "Add Layer" action button underneath.
 */
@Composable
private fun SolidLayerColorFlyout(
    color: Color,
    modifier: Modifier = Modifier,
    onColorChange: (Color) -> Unit,
    onAddLayer: (Color) -> Unit,
    onClose: () -> Unit,
) {
    val initHsv = remember {
        FloatArray(3).also { android.graphics.Color.colorToHSV(color.toArgb(), it) }
    }
    var hue by remember { mutableFloatStateOf(initHsv[0]) }
    var sat by remember { mutableFloatStateOf(initHsv[1]) }
    var bri by remember { mutableFloatStateOf(initHsv[2]) }

    fun emitColor(h: Float, s: Float, v: Float) {
        val argb = android.graphics.Color.HSVToColor(floatArrayOf(h.coerceIn(0f, 360f), s.coerceIn(0f, 1f), v.coerceIn(0f, 1f)))
        onColorChange(Color(argb))
    }

    val currentColor = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, bri)))
    val hexText = remember(currentColor) {
        String.format(
            "#%02X%02X%02X",
            (currentColor.red * 255f).roundToInt(),
            (currentColor.green * 255f).roundToInt(),
            (currentColor.blue * 255f).roundToInt(),
        )
    }
    val ink = Pc.MenuInk
    val quickSwatches = remember {
        listOf(
            Color(0xFF000000), Color(0xFFFFFFFF), Color(0xFFFF3B30), Color(0xFFFF9500),
            Color(0xFFFFCC00), Color(0xFF34C759), Color(0xFF007AFF), Color(0xFFAF52DE),
        )
    }

    Column(
        modifier
            .liquidGlassMenu(20.dp, overPanel = true)
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Header: swatch + title + hex + close
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(currentColor)
                    .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape),
            )
            Spacer(Modifier.width(8.dp))
            Text(tr("Solid Color"), color = ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(hexText, color = ink.copy(alpha = 0.65f), fontSize = 11.sp, modifier = Modifier.padding(end = 8.dp))
            Box(
                Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(ink.copy(alpha = 0.10f))
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Text("✕", color = ink, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }

        // 2D Saturation-Value area
        val huePure = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))
        Box(
            Modifier
                .fillMaxWidth()
                .height(132.dp)
                .clip(SmoothRoundedCornerShape(12.dp))
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        sat = (down.position.x / size.width).coerceIn(0f, 1f)
                        bri = (1f - down.position.y / size.height).coerceIn(0f, 1f)
                        emitColor(hue, sat, bri)
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            sat = (c.position.x / size.width).coerceIn(0f, 1f)
                            bri = (1f - c.position.y / size.height).coerceIn(0f, 1f)
                            emitColor(hue, sat, bri)
                            c.consume()
                        }
                    }
                },
        ) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                drawRect(brush = androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.White, huePure)))
                drawRect(brush = androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                val cx = sat * size.width
                val cy = (1f - bri) * size.height
                drawCircle(
                    Color.Black.copy(alpha = 0.55f),
                    radius = 8.dp.toPx(),
                    center = Offset(cx, cy),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx()),
                )
                drawCircle(
                    Color.White,
                    radius = 6.5.dp.toPx(),
                    center = Offset(cx, cy),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()),
                )
            }
        }

        // Hue rainbow bar
        val rainbow = remember {
            listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(22.dp)
                .clip(CircleShape)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        hue = ((down.position.x / size.width).coerceIn(0f, 1f)) * 360f
                        emitColor(hue, sat, bri)
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            hue = ((c.position.x / size.width).coerceIn(0f, 1f)) * 360f
                            emitColor(hue, sat, bri)
                            c.consume()
                        }
                    }
                },
        ) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                drawRoundRect(
                    brush = androidx.compose.ui.graphics.Brush.horizontalGradient(rainbow),
                    cornerRadius = CornerRadius(size.height / 2f),
                )
                val hx = ((hue / 360f).coerceIn(0f, 1f)) * size.width
                drawCircle(Color.White, radius = 9.dp.toPx(), center = Offset(hx, size.height / 2f))
                drawCircle(huePure, radius = 6.5.dp.toPx(), center = Offset(hx, size.height / 2f))
            }
        }

        // Quick swatches
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (sw in quickSwatches) {
                Box(
                    Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(sw)
                        .border(1.dp, ink.copy(alpha = 0.25f), CircleShape)
                        .clickable {
                            val arr = FloatArray(3)
                            android.graphics.Color.colorToHSV(sw.toArgb(), arr)
                            hue = arr[0]
                            sat = arr[1]
                            bri = arr[2]
                            onColorChange(sw)
                        },
                )
            }
        }

        // Add Layer button
        Box(
            Modifier
                .fillMaxWidth()
                .height(38.dp)
                .clip(SmoothRoundedCornerShape(12.dp))
                .background(Pc.Accent)
                .clickable { onAddLayer(currentColor) },
            contentAlignment = Alignment.Center,
        ) {
            Text(tr("Add Layer"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
