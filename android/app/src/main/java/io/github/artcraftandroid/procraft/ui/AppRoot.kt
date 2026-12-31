package io.github.artcraftandroid.procraft.ui
import androidx.compose.ui.unit.Dp

import io.github.artcraftandroid.procraft.tr
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.runtime.setValue

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.layout.layout
import androidx.compose.ui.viewinterop.AndroidView
import io.github.artcraftandroid.procraft.core.Adjustment
import io.github.artcraftandroid.procraft.canvas.CanvasSurfaceView
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.Panel
import io.github.artcraftandroid.procraft.canvas.Screen
import io.github.artcraftandroid.procraft.canvas.SelectionPopup
import io.github.artcraftandroid.procraft.canvas.TransformPopup
import io.github.artcraftandroid.procraft.canvas.joinsCanvasTouches
import io.github.artcraftandroid.procraft.core.LayerInfo
import io.github.artcraftandroid.procraft.core.ToolKind
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import io.github.artcraftandroid.procraft.canvas.BottomTopPanel

/** The canvas screen: the canvas, the bars over it, and the panel that is open. */
@Composable
fun AppRoot(vm: CanvasViewModel) {
    // inside the status bar and the camera's cutout, while a plugin asks
    val keptClear = clearance(vm.plugins, vm.pluginList)
    val interfaceSize = fittedInterfaceSize(vm.plugins, vm.pluginList, keptClear)
    androidx.compose.runtime.SideEffect { vm.interfaceShownAt(interfaceSize) }
    ProCraftTheme(interfaceSize, keptClear) {
        // layers lifted out of the panel stay held across the gallery and into another artwork
        HoldingLayers(vm) { Screens(vm, keptClear) }
    }
}

/** The gallery, or the open artwork's canvas with the bars and panels over it. */
@Composable
private fun Screens(vm: CanvasViewModel, keptClear: Clearance) {
    // (while a plugin lays the panels out, windows lie over the bars and each other: the panels nearly solid)
    androidx.compose.runtime.CompositionLocalProvider(LocalSolidPanels provides vm.layoutLook.on) { ScreensShown(vm, keptClear) }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun ScreensShown(vm: CanvasViewModel, keptClear: Clearance) {
    val galleryBackdrop = rememberGalleryBackdropLayers()
    Box(Modifier.fillMaxSize()) {
        // Keep GalleryHostForZoom mounted (warm) so rapid open/close never recomposes GalleryScreen from scratch;
        // while on CANVAS it skips drawing & blur (0 GPU cost) and appears instantaneously on Frame 0 of close.
        GalleryHostForZoom(vm, galleryBackdrop)
        if (vm.screen == Screen.GALLERY) {
            // a share from the gallery shows its card there, and a file brought in its own
            ExportProgress(vm.exportShown, vm::cancelExport)
            ImportProgress(vm.importShown, vm::cancelImport)
            PluginOfferAlert(vm)
            WrongBuildAlert(vm)
        } else {
            CanvasScreenContent(vm, keptClear)
        }
        ZoomOverlay(vm, galleryBackdrop)
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun CanvasScreenContent(vm: CanvasViewModel, keptClear: Clearance) {
    // back closes an open panel first, then leaves the artwork for the gallery
    BackHandler {
        if (vm.partsSeparationBusy) return@BackHandler
        if (vm.partsSeparationLayerId != null) {
            vm.closePartsSeparation()
            return@BackHandler
        }
        if (vm.repeaterNumeric != null) {
            vm.closeRepeaterNumeric()
            return@BackHandler
        }
        when {
            vm.guideEditing -> vm.closeGuideEditor(keep = false)
            vm.cropRect != null -> vm.endCrop(false)
            vm.lightingStudioOpen -> vm.closeLightingStudio(keep = false)
            vm.studioOpen -> vm.closeStudio(keep = false)
            vm.transformPopup != TransformPopup.NONE -> vm.transformPopup = TransformPopup.NONE
            vm.selectionPopup != SelectionPopup.NONE -> vm.selectionPopup = SelectionPopup.NONE
            vm.selecting -> vm.closeSelecting()
            vm.adjustment != null -> vm.endAdjustment(true)
            vm.transforming -> vm.endTransform(true)
            vm.bottomTopPanel != BottomTopPanel.NONE -> vm.bottomTopPanel = BottomTopPanel.NONE
            vm.panel != Panel.NONE -> vm.closePanels()
            else -> vm.closeArtwork()
        }
    }
    // panels over the canvas are frosted (where it is on the screen: the corner of the window's
    // content, this view's, and in from it by what the interface keeps clear of; see canvasCorner)
    val content = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(content, keptClear) {
        vm.backdrops.canvasOnScreen = {
            val at = IntArray(2).also(content::getLocationOnScreen)
            canvasCorner(androidx.compose.ui.geometry.Offset(at[0].toFloat(), at[1].toFloat()), keptClear)
        }
        onDispose { vm.backdrops.canvasOnScreen = { androidx.compose.ui.geometry.Offset.Zero } }
    }
    // the menus panels draw in this window, over everything (see MenuLayer)
    val menuLayer = androidx.compose.runtime.remember { MenuLayer() }
    val morphHost = androidx.compose.runtime.remember { LiquidMorphHost() }
    val holdDragMenu = androidx.compose.runtime.remember { HoldDragMenuController() }
    val adaptiveGlass = rememberAdaptiveGlassController(vm)
    val composeBackdrop = rememberComposeBackdropHost()
    CompositionLocalProvider(LocalBackdrops provides vm.backdrops, LocalMenuLayer provides menuLayer, LocalLiquidMorphHost provides morphHost, LocalHoldDragMenu provides holdDragMenu, LocalAdaptiveGlass provides adaptiveGlass, LocalComposeBackdrop provides composeBackdrop) {
        // files dragged in from another app: pictures as layers, brushes into the library
        val activity = androidx.compose.ui.platform.LocalContext.current.activity()
        val dropped = androidx.compose.runtime.remember(vm) {
            object : androidx.compose.ui.draganddrop.DragAndDropTarget {
                override fun onDrop(event: androidx.compose.ui.draganddrop.DragAndDropEvent): Boolean {
                    val uris = event.droppedFiles(activity)
                    vm.dropOnCanvas(uris)
                    return uris.isNotEmpty()
                }
            }
        }
        // where this box is on the window, for touches on it to be told from the side bar's
        val boxAt = androidx.compose.runtime.remember { floatArrayOf(0f, 0f) }
        BoxWithConstraints(
            Modifier.fillMaxSize().background(Pc.Surround).dragAndDropTarget(
                shouldStartDragAndDrop = { it.fromElsewhere() },
                target = dropped,
            )
                .onGloballyPositioned { it.positionInWindow().let { at -> boxAt[0] = at.x; boxAt[1] = at.y } }
                // a slider's panel stays up after its slider is let go, and goes with the next
                // touch anywhere but on it and the side bar; that touch goes on to do what it
                // does there (a stroke on the canvas is drawn), so it is only seen here
                .pointerInput(vm) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                            if (vm.sliderPanel == null) continue
                            val off = event.changes.any { c ->
                                c.changedToDownIgnoreConsumed() &&
                                    !vm.keepsSliderPanel(androidx.compose.ui.geometry.Offset(boxAt[0] + c.position.x, boxAt[1] + c.position.y))
                            }
                            if (off) {
                                vm.sliderPanel = null
                                vm.sliderPanelFading = false
                            }
                        }
                    }
                },
        ) {
            // the screen's cutouts (a camera's): the canvas runs under them, edge to edge, and the bars
            // keep their buttons out of them, the top bar's under them and the side bar beside them
            // (while a plugin keeps the whole interface clear of them, there are none to keep out of)
            val cutouts = rememberCutouts(keptClear)
            val clearOfCutouts = cutoutsClear(
                cutouts,
                maxWidth.value,
                maxHeight.value,
                barScale = Pc.partScale(io.github.artcraftandroid.procraft.core.InterfacePart.TOP_BAR),
                sideScale = Pc.partScale(io.github.artcraftandroid.procraft.core.InterfacePart.SIDE_BAR),
                barInPlace = vm.barMoved(io.github.artcraftandroid.procraft.core.LayoutBar.TOP_LEFT) == null &&
                    vm.barMoved(io.github.artcraftandroid.procraft.core.LayoutBar.TOP_RIGHT) == null,
                sideInPlace = vm.barMoved(io.github.artcraftandroid.procraft.core.LayoutBar.SIDE_BAR) == null,
                sideOnLeft = !vm.rightHanded,
            )
            // (set before anything here reads how far down the top bar reaches, or how far in the side bar does)
            if (Pc.barDrop.value != clearOfCutouts.barDrop) Pc.barDrop = clearOfCutouts.barDrop.dp
            if (Pc.sideBarShift.value != clearOfCutouts.sideShift) Pc.sideBarShift = clearOfCutouts.sideShift.dp
            // fitting the canvas inside the interface keeps clear of the bars where they now are
            androidx.compose.runtime.LaunchedEffect(clearOfCutouts) { vm.applyFitInsets() }
            // a touch the canvas joins late (the modify button held, then the canvas touched) never
            // comes through the view holding it: the canvas takes its part from here (a touch that
            // begins on the canvas goes on coming through that view)
            if (vm.collectionSurfaceActive) {
                androidx.compose.runtime.key(vm.sessionEpoch) {
                    AndroidView(
                        factory = { CanvasSurfaceView(it, vm).also(adaptiveGlass::attachSurface) },
                        modifier = Modifier.fillMaxSize().joinsCanvasTouches { e -> vm.canvasJoined?.invoke(e) },
                    )
                }
            }
            CompositionLocalProvider(LocalInsideHudCapture provides true) {
            BoxWithConstraints(Modifier.fillMaxSize().recordComposeBackdrop(composeBackdrop)) {
            CanvasCollectionOverlay(vm)
            // the drawing guide is the canvas's: under every bar and panel
            GuideOverlay(vm)
            if (vm.transforming) TransformOverlay(vm)
            if (vm.selecting) SelectionOverlay(vm, Pc.barShown)
            vm.picking?.let { pick ->
                val pickingZ = if (pick.fromReference) 1f else 0f
                Loupe(pick, CanvasSpace.color(vm.colorRgb()), Modifier.zIndex(pickingZ))
                if (!vm.barsHidden) PickingBar(Modifier.offset(y = Pc.barShown).zIndex(pickingZ), pick.fromReference)
            }
            // the bars fade out as the interface hides, and back
            val barsShown = androidx.compose.animation.core.animateFloatAsState(if (vm.barsHidden) 0f else 1f, Motion.bars(), label = "bars").value
            // with the interface hidden, a button in the top left brings it back
            if (barsShown < 1f) {
                val showBarsInk = rememberAdaptiveGlassInk(GlassZone.SHOW_BARS_BTN, fallbackGlyph = Pc.SideGlyph)
                Box(
                    Modifier.offset(x = 20.dp, y = clearOfCutouts.showButtonDrop.dp).size(44.dp).trackGlassZone(GlassZone.SHOW_BARS_BTN).graphicsLayer { alpha = 1f - barsShown }
                        .pointerInput(Unit) { detectTapGestures { if (vm.barsHidden) vm.toggleBars() } },
                    contentAlignment = Alignment.Center,
                ) {
                    // its glyph is drawn wider than it is tall: 50 units shown 36.7 by 32
                    androidx.compose.foundation.Image(
                        androidx.compose.ui.graphics.vector.rememberVectorPainter(PcIcons.FullScreen),
                        contentDescription = tr("Show the interface"),
                        contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
                        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(showBarsInk.glyph),
                        modifier = Modifier.offset(y = 0.3.dp).requiredSize(36.7.dp, 32.dp),
                    )
                }
            }
            if (vm.bottomInterface && vm.bottomTopPanel != BottomTopPanel.NONE) {
                // Intercepts taps anywhere on the canvas to dismiss top-right popovers cleanly without painting
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                down.consume()
                                vm.bottomTopPanel = BottomTopPanel.NONE
                            }
                        },
                )
            }
            val hudRevealed by androidx.compose.runtime.remember {
                androidx.compose.runtime.derivedStateOf { vm.canvasUiReveal > 0.001f }
            }
            if (barsShown > 0f && hudRevealed) {
                // TopBar & SideBar emerge smoothly outward from behind the artwork (layer-only read: 0 recompositions)
                val fade = Modifier.graphicsLayer {
                    val uiIntro = vm.canvasUiReveal.coerceIn(0f, 1f)
                    val uiAlpha = (uiIntro / 0.72f).coerceIn(0f, 1f)
                    val uiScale = 0.90f + 0.10f * uiIntro
                    alpha = barsShown * uiAlpha
                    scaleX = uiScale
                    scaleY = uiScale
                }
                val up = Modifier.graphicsLayer {
                    val uiIntro = vm.canvasUiReveal.coerceIn(0f, 1f)
                    val hideY = -size.height * (1f - barsShown)
                    val emergeY = (44.dp.toPx()) * (1f - uiIntro)
                    translationY = hideY + emergeY
                }
                val aside = Modifier.graphicsLayer {
                    val uiIntro = vm.canvasUiReveal.coerceIn(0f, 1f)
                    val dir = if (vm.rightHanded) 1f else -1f
                    val hideX = size.width * (1f - barsShown) * dir
                    val emergeX = (-56.dp.toPx()) * (1f - uiIntro) * dir
                    translationX = hideX + emergeX
                }
                if (vm.bottomInterface) {
                    val down = Modifier.graphicsLayer {
                        val uiIntro = vm.canvasUiReveal.coerceIn(0f, 1f)
                        val hideY = size.height * (1f - barsShown)
                        val emergeY = (44.dp.toPx()) * (1f - uiIntro)
                        translationY = hideY + emergeY
                    }
                    val railCover = androidx.compose.runtime.remember { Any() }
                    val dockCover = androidx.compose.runtime.remember { Any() }
                    val topRightCover = androidx.compose.runtime.remember { Any() }
                    DisposableEffect(Unit) {
                        onDispose {
                            vm.covers(railCover, null)
                            vm.covers(dockCover, null)
                            vm.covers(topRightCover, null)
                            vm.sideBarBounds = null
                        }
                    }
                    // Top-right pill: Drawing Guides | QuickMenu | Pressure | Guides | Shapes (right-to-left)
                    BottomTopRightBar(
                        vm = vm,
                        shown = barsShown,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = Pc.barDrop + 6.dp, end = 16.dp)
                            .then(up)
                            .then(fade)
                            .onGloballyPositioned { vm.covers(topRightCover, it.boundsInRoot().translate(-keptClear.corner)) },
                    )
                    // Left (or right if right-handed) vertical tool rail
                    BottomToolRail(
                        vm = vm,
                        maxHeight = maxHeight,
                        right = vm.rightHanded,
                        shown = barsShown,
                        modifier = Modifier
                            .align(if (vm.rightHanded) Alignment.CenterEnd else Alignment.CenterStart)
                            .then(aside)
                            .then(fade)
                            .onGloballyPositioned { vm.covers(railCover, it.boundsInRoot().translate(-keptClear.corner)) },
                    )
                    // Unified bottom glass: horizontal rotated BrushSliders + Switch/Sizer/Color/Fullscreen/Undo/Redo/Layers/Gallery
                    val showSliders = vm.showSideBar && !vm.transforming && !vm.guideEditing &&
                        !vm.lightingStudioOpen && vm.cropRect == null && vm.textInfo == null &&
                        vm.opacityLayer == null && (vm.adjustment == null || vm.adjustPencil)
                    BottomUnifiedBar(
                        vm = vm,
                        maxWidth = maxWidth,
                        showSliders = showSliders,
                        shown = barsShown,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .then(down)
                            .then(fade)
                            .onGloballyPositioned {
                                val b = it.boundsInRoot().translate(-keptClear.corner)
                                vm.sideBarBounds = b
                                vm.covers(dockCover, b)
                            },
                    )
                } else {
                // the top bar and the side bar each at the size a plugin may give them
                // the top bar's halves, where they always are, told to Edit layout to move them from
                val barK = Pc.partScale(io.github.artcraftandroid.procraft.core.InterfacePart.TOP_BAR)
                val barWidth = maxWidth / barK
                val halfEnd = (Pc.barFit(barWidth).margin - TopBarHalfEnd) * barK
                val leftLength = topBarHalfLength(true, barWidth) * barK
                val rightLength = topBarHalfLength(false, barWidth) * barK
                val thick = Pc.BarHeight * barK
                // (its buttons below a cutout over them, its glass up over the cutout)
                val drop = Pc.barDrop
                androidx.compose.runtime.SideEffect {
                    vm.tellBar(maxWidth.value, maxHeight.value, io.github.artcraftandroid.procraft.core.LayoutBar.TOP_LEFT, io.github.artcraftandroid.procraft.core.BarPlace(halfEnd.value, drop.value, false), leftLength.value, thick.value)
                    vm.tellBar(maxWidth.value, maxHeight.value, io.github.artcraftandroid.procraft.core.LayoutBar.TOP_RIGHT, io.github.artcraftandroid.procraft.core.BarPlace((maxWidth - halfEnd - rightLength).value, drop.value, false), rightLength.value, thick.value)
                }
                // (each half on glass of its own while moved, or sliding into its side or out: Collapse to edge)
                val halfSlides = listOf(io.github.artcraftandroid.procraft.core.LayoutBar.TOP_LEFT, io.github.artcraftandroid.procraft.core.LayoutBar.TOP_RIGHT).map { collapseSlide(vm.barCollapsed(it) != null) }
                val halvesMoved = vm.barMoved(io.github.artcraftandroid.procraft.core.LayoutBar.TOP_LEFT) != null || vm.barMoved(io.github.artcraftandroid.procraft.core.LayoutBar.TOP_RIGHT) != null ||
                    halfSlides.any { it > 0f }
                val rootDensity = androidx.compose.ui.platform.LocalDensity.current.density
                PartScaled(io.github.artcraftandroid.procraft.core.InterfacePart.TOP_BAR) {
                    if (!halvesMoved) {
                        // (at the bar's size: the drop is the interface's)
                        val barDrop = drop / barK
                        TopBar(vm, Modifier.align(Alignment.TopCenter).then(up).then(fade), drop = barDrop)
                    } else {
                        // moved by Edit layout: each half on glass of its own where it was left
                        for ((bar, left) in listOf(io.github.artcraftandroid.procraft.core.LayoutBar.TOP_LEFT to true, io.github.artcraftandroid.procraft.core.LayoutBar.TOP_RIGHT to false)) {
                            val at = vm.barShown(bar) ?: continue
                            // gone into its side: its tab shows there instead
                            val slide = halfSlides[if (left) 0 else 1]
                            if (slide >= 1f && vm.barCollapsed(bar) != null) continue
                            androidx.compose.runtime.key(bar) {
                                // square only on its sides against the window's edges
                                val edges = vm.barTouching(bar)
                                TopBarHalf(
                                    vm,
                                    left,
                                    at.vertical,
                                    barWidth,
                                    Modifier.offset { androidx.compose.ui.unit.IntOffset((at.x * rootDensity).roundToInt(), (at.y * rootDensity).roundToInt()) }
                                        .collapseSlid(vm.barCollapsePlace(bar), slide, rootDensity)
                                        .then(rememberFrost(Pc.BarHeight / 2, pastEdges(edges, Pc.BarHeight / 2, BarGlass()))).then(fade),
                                    edges,
                                )
                            }
                        }
                    }
                }
                val side = Pc.partScale(io.github.artcraftandroid.procraft.core.InterfacePart.SIDE_BAR)
                // the window as the side bar measures it, at its kept place (its modify button
                // dragged, it follows the finger up or down stretching a little toward it, and let
                // go settles back to its width)
                vm.sideBarRoom = floatArrayOf(maxHeight.value / side, Pc.barShown.value / side)
                val sideBar = io.github.artcraftandroid.procraft.core.sideBarFit(maxHeight.value / side, Pc.barShown.value / side, vm.sideBarCentre)
                val sideTop = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(sideBar.top) }
                val sideStretch = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
                val moving = vm.sideBarMoving
                androidx.compose.runtime.LaunchedEffect(moving, vm.sideBarSettling, sideBar.top) {
                    when {
                        moving != null -> {
                            sideTop.snapTo(moving.top)
                            sideStretch.snapTo(moving.stretch)
                        }
                        vm.sideBarSettling -> {
                            kotlinx.coroutines.coroutineScope {
                                launch { sideStretch.animateTo(0f, Motion.sideBarSettle()) }
                                sideTop.animateTo(sideBar.top, Motion.sideBarSettle())
                            }
                            vm.sideBarSettling = false
                        }
                        else -> {
                            sideTop.snapTo(sideBar.top)
                            sideStretch.snapTo(0f)
                        }
                    }
                }
                // a mode taking the screen slides it off its edge, and back when it ends
                val sideMoved = vm.barMoved(io.github.artcraftandroid.procraft.core.LayoutBar.SIDE_BAR)
                // collapsed into its side (Collapse to edge): sliding there, then gone, its tab there instead
                val sideCollapsed = vm.barCollapsed(io.github.artcraftandroid.procraft.core.LayoutBar.SIDE_BAR) != null
                val sideSlide = collapseSlide(sideCollapsed)
                val sideGone = sideCollapsed && sideSlide >= 1f
                // where it always is, told to Edit layout to move it from
                vm.sideBarBounds?.takeIf { sideMoved == null }?.let { b ->
                    val d = androidx.compose.ui.platform.LocalDensity.current.density
                    androidx.compose.runtime.SideEffect {
                        vm.tellBar(maxWidth.value, maxHeight.value, io.github.artcraftandroid.procraft.core.LayoutBar.SIDE_BAR, io.github.artcraftandroid.procraft.core.BarPlace(b.left / d, b.top / d, true), b.height / d, b.width / d)
                    }
                }
                androidx.compose.animation.AnimatedVisibility(
                    vm.showSideBar && !sideGone && !vm.transforming && !vm.selecting && !vm.guideEditing && !vm.lightingStudioOpen && vm.cropRect == null && vm.textInfo == null &&
                        vm.opacityLayer == null &&
                        (vm.adjustment == null || vm.adjustPencil),
                    if (sideMoved != null) {
                        // moved by Edit layout: where it was left
                        Modifier.align(Alignment.TopStart).offset {
                            androidx.compose.ui.unit.IntOffset((sideMoved.x * density).roundToInt(), (sideMoved.y * density).roundToInt())
                        }
                    } else {
                        Modifier.align(if (vm.rightHanded) Alignment.TopEnd else Alignment.TopStart).offset {
                            val k = side * density
                            val outward = if (vm.rightHanded) -1f else 1f
                            // (stretched, what is on it moves out with its far side; its glass reaches back to the edge;
                            // beside a cutout, it stands in from the edge clear of it)
                            val shift = Pc.sideBarShift.toPx()
                            androidx.compose.ui.unit.IntOffset(((sideStretch.value * k + shift) * outward).roundToInt(), (sideTop.value * k).roundToInt())
                        }
                    },
                    enter = Motion.sideBarIn(vm.rightHanded),
                    exit = Motion.sideBarOut(vm.rightHanded),
                ) {
                    // where it is, for a dragged colour over it
                    DisposableEffect(Unit) { onDispose { vm.sideBarBounds = null } }
                    PartScaled(io.github.artcraftandroid.procraft.core.InterfacePart.SIDE_BAR) {
                        // lying down where Edit layout moved it: turned a quarter about its top-left, then down by its width
                        val lying = if (sideMoved?.vertical == false) {
                            Modifier.graphicsLayer {
                                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                                rotationZ = -90f
                                translationY = Pc.SideBarWidth.toPx()
                            }
                        } else {
                            Modifier
                        }
                        SideBar(
                            vm,
                            // (a press on its glass never the canvas's, wherever it is and however it is turned)
                            Modifier.then(aside).then(fade).keepsItsTouches()
                                .onGloballyPositioned {
                                    val b = it.boundsInRoot().translate(-keptClear.corner)
                                    vm.sideBarBounds = b
                                    // back where it always is (Reset): its handle follows as it lands there
                                    if (sideMoved == null && sideSlide == 0f && barsShown >= 1f && sideStretch.value == 0f) {
                                        val d = rootDensity
                                        vm.tellBar(maxWidth.value, maxHeight.value, io.github.artcraftandroid.procraft.core.LayoutBar.SIDE_BAR, io.github.artcraftandroid.procraft.core.BarPlace(b.left / d, b.top / d, true), b.height / d, b.width / d)
                                    }
                                },
                            // (sliding into its side, or lying down: its glass with it, where it is drawn, not standing
                            // where it is laid out with its foot off the screen's bottom)
                            turn = Modifier.collapseSlid(vm.barCollapsePlace(io.github.artcraftandroid.procraft.core.LayoutBar.SIDE_BAR), sideSlide, rootDensity)
                                .then(lying),
                            // standing against a side Edit layout took it to: mirrored to that side
                            right = sideMoved?.takeIf { it.vertical }?.let { vm.barTouching(io.github.artcraftandroid.procraft.core.LayoutBar.SIDE_BAR)?.right } ?: vm.rightHanded,
                            trackHeight = sideBar.track.dp,
                            shown = barsShown,
                            stretch = sideStretch.value.dp,
                            // moved: square only on its sides against the window's edges (its own, lying down)
                            edges = sideMoved?.let { at ->
                                vm.barTouching(io.github.artcraftandroid.procraft.core.LayoutBar.SIDE_BAR)?.let { if (at.vertical) it else turnedSides(it) }
                            },
                            glassEdges = sideMoved?.let { vm.barTouching(io.github.artcraftandroid.procraft.core.LayoutBar.SIDE_BAR) },
                        )
                    }
                }
                }
            }
            NoticeBand(vm)
            DropBandUi(vm)
            // a full-screen page covers the timeline, as it covers the canvas; the panels open over it
            val pageOver = vm.canvasInfoOpen || vm.gestureControlsOpen || vm.cropRect != null || vm.timeLapseReplaying ||
                vm.animatedExport != null || vm.modelAnimatedExport != null
            if (!vm.barsHidden && !pageOver) AnimationBar(vm)
            // the bottom toolbars rise from below the screen, and drop away
            FloatableBottom(
                vm,
                io.github.artcraftandroid.procraft.core.LayoutPiece.TRANSFORM,
                vm.transforming && !vm.barsHidden,
                goesWith = { if (vm.transforming && !vm.barsHidden) TransformPopover(vm, maxWidth, maxHeight) },
            ) { TransformToolbar(vm, maxWidth) }
            BrushCursor(vm)
            // the Reference window floats over the bars and the canvas's own marks; the panels,
            // menus and pages opened later come over it
            ReferenceWindow(vm)
            // the colour panel dragged out by its grabber: a window over the canvas until closed,
            // under the panels, which open over it
            FloatingColors(vm, maxWidth, maxHeight)
            // the Layers panel and the brush library torn off into windows of their own, likewise
            FloatingPanels(vm, maxWidth, maxHeight)
            // Collapse to edge's buttons by the bars and the tabs of what went into a side
            if (!vm.barsHidden) CollapseControls(vm)
            // Edit layout: a handle on each bar, Reset and Done
            if (vm.editingLayout && !vm.barsHidden) EditLayoutHandles(vm)
            // each panel hangs from its button: colour, layers, then the tool that opened the library;
            // it grows out of its arrow as it opens and fades as it closes
            PanelPresence(if (vm.studioOpen) Panel.NONE else (if (vm.panel == Panel.ADJUSTMENTS) Panel.NONE else vm.panel), Panel.NONE, fading = vm.panelFading, onFaded = { vm.panelFading = false }) { shown, alpha, scale, origin ->
                val (width, button) = when (shown) {
                    Panel.LAYERS -> (if (vm.backgroundPicking) 376.dp else 384.dp) to 1
                    Panel.COLOR -> 376.dp to 0
                    Panel.BRUSHES -> 440.dp to when (vm.tool) {
                        ToolKind.ERASE -> 3
                        ToolKind.SMUDGE -> 4
                        ToolKind.BLUR -> 5
                        else -> 6
                    }
                    Panel.SPECIAL_PEN -> 260.dp to 2
                        Panel.ACTIONS -> 486.dp to 0
                        Panel.SHAPE_TOOL -> 320.dp to 1
                    Panel.ADJUSTMENTS -> 330.dp to 2
                    Panel.ARTBOARDS -> 356.dp to 5
                    Panel.NONE -> 0.dp to 0
                }
                val fromLeft = shown == Panel.SHAPE_TOOL || shown == Panel.ACTIONS || shown == Panel.ADJUSTMENTS || shown == Panel.ARTBOARDS
                // its button where the top bar shows it, at the bar's size
                val bar = Pc.partScale(io.github.artcraftandroid.procraft.core.InterfacePart.TOP_BAR)
                val buttonX = if (fromLeft) Pc.actionCentre(button, maxWidth / bar) * bar else maxWidth - Pc.toolCentreFromRight(button, maxWidth / bar) * bar
                // panels keep clear of the side bar, on whichever side it is, and of a cutout by either side
                val clear = if (vm.showSideBar) Pc.sideBarShown + Pc.PopoverGap else Pc.PopoverGap
                val cutLeft = cutouts.left.dp + Pc.PopoverGap
                val cutRight = cutouts.right.dp + Pc.PopoverGap
                // placed at the size it shows (the panels' size), and laid out at its own
                val k = Pc.partScale(io.github.artcraftandroid.procraft.core.InterfacePart.PANELS)
                val place = if (vm.rightHanded) {
                    popoverPlace(width * k, buttonX, maxWidth, minLeft = cutLeft, minRight = maxOf(clear, cutRight))
                } else {
                    popoverPlace(width * k, buttonX, maxWidth, maxOf(clear, cutLeft), cutRight)
                }
                // from where Edit layout moved its half of the top bar, if it did: under the button,
                // over it, or beside it (the core works out where)
                val half = if (fromLeft) io.github.artcraftandroid.procraft.core.LayoutBar.TOP_LEFT else io.github.artcraftandroid.procraft.core.LayoutBar.TOP_RIGHT
                val hang = vm.barMoved(half)?.let {
                    val barWidth = maxWidth / bar
                    val fit = Pc.barFit(barWidth)
                    val along = if (fromLeft) {
                        TopBarHalfEnd + Pc.GalleryWidth + fit.actionGap + fit.button / 2 + (fit.button + fit.actionGap) * button
                    } else {
                        topBarHalfLength(false, barWidth) - TopBarHalfEnd - fit.button / 2 - (fit.button + fit.toolGap) * button
                    }
                    vm.barLayout.hang(half, (along * bar).value, (width * k).value, Pc.ArrowShift.value, Pc.PopoverGap.value, (Pc.ArrowHeight * k).value)
                }
                val isBottomDockPanel = vm.bottomInterface && (shown == Panel.COLOR || shown == Panel.LAYERS)
                val isBottomTopRightPanel = vm.bottomInterface && shown == Panel.SHAPE_TOOL
                val isBottomRailPanel = vm.bottomInterface && (
                    shown == Panel.ACTIONS ||
                        shown == Panel.ADJUSTMENTS ||
                        shown == Panel.BRUSHES ||
                        shown == Panel.SPECIAL_PEN ||
                        shown == Panel.ARTBOARDS
                    )
                val railBtnKey = if (isBottomRailPanel) {
                    when (shown) {
                        Panel.ACTIONS -> "ACTIONS"
                        Panel.ADJUSTMENTS -> "ADJUSTMENTS"
                        Panel.ARTBOARDS -> "ARTBOARDS"
                        Panel.SPECIAL_PEN -> "SPECIAL_PEN"
                        Panel.BRUSHES -> when (vm.tool) {
                            ToolKind.BLUR -> "BRUSH_BLUR"
                            ToolKind.SMUDGE -> "BRUSH_SMUDGE"
                            ToolKind.ERASE -> "BRUSH_ERASE"
                            else -> "BRUSH_PAINT"
                        }
                        else -> null
                    }
                } else {
                    null
                }
                val railBtnCenterYPx = railBtnKey?.let { vm.bottomRailButtonCenterY[it] }
                val railClear = 74.dp
                val hangSide = when {
                    isBottomDockPanel -> ArrowSide.BOTTOM
                    vm.bottomInterface -> ArrowSide.TOP
                    else -> when (hang?.side) {
                        null, io.github.artcraftandroid.procraft.core.HangSide.BELOW -> ArrowSide.TOP
                        io.github.artcraftandroid.procraft.core.HangSide.ABOVE -> ArrowSide.BOTTOM
                        io.github.artcraftandroid.procraft.core.HangSide.RIGHT -> ArrowSide.LEFT
                        io.github.artcraftandroid.procraft.core.HangSide.LEFT -> ArrowSide.RIGHT
                    }
                }
                val anchorId = when {
                    Pc.disableLiquidGlass -> null
                    shown == Panel.ADJUSTMENTS -> null
                    vm.bottomInterface -> when (shown) {
                        Panel.SHAPE_TOOL -> "bottom_top_right"
                        Panel.COLOR, Panel.LAYERS -> "bottom_dock"
                        Panel.ACTIONS, Panel.ADJUSTMENTS, Panel.BRUSHES, Panel.SPECIAL_PEN, Panel.ARTBOARDS -> "bottom_rail"
                        Panel.NONE -> null
                    }
                    hang == null -> if (fromLeft) "top_left" else "top_right"
                    else -> null
                }
                val morphHostNow = LocalLiquidMorphHost.current
                val panelLeft = if (vm.bottomInterface) {
                    when {
                        isBottomTopRightPanel -> (maxWidth - width * k - 16.dp).coerceAtLeast(16.dp)
                        shown == Panel.COLOR -> if (vm.rightHanded) 16.dp else railClear
                        shown == Panel.LAYERS -> (maxWidth - width * k - if (vm.rightHanded) railClear else 16.dp).coerceAtLeast(16.dp)
                        // Rail panels replace the rail slot seamlessly when morphing
                        anchorId == "bottom_rail" -> if (vm.rightHanded) (maxWidth - width * k - 14.dp).coerceAtLeast(16.dp) else 14.dp
                        else -> if (vm.rightHanded) (maxWidth - railClear - width * k).coerceAtLeast(16.dp) else railClear
                    }
                } else {
                    hang?.x?.dp ?: place.left
                }
                val panelTop = if (vm.bottomInterface) {
                    when {
                        isBottomDockPanel -> if (anchorId != null) maxHeight - 10.dp else maxHeight - 68.dp
                        isBottomTopRightPanel -> if (anchorId != null) Pc.barDrop + 4.dp else Pc.barShown + 6.dp
                        else -> Pc.barDrop + 10.dp
                    }
                } else {
                    hang?.y?.dp ?: if (anchorId != null) Pc.barDrop + 4.dp else Pc.barShown
                }
                val arrowShown = if (vm.bottomInterface) {
                    when {
                        isBottomTopRightPanel -> (width * k - 28.dp).coerceAtLeast(24.dp)
                        shown == Panel.COLOR -> 108.dp
                        shown == Panel.LAYERS -> (width * k - 104.dp).coerceAtLeast(32.dp)
                        else -> 36.dp
                    }
                } else {
                    hang?.arrow?.dp ?: place.arrowX
                }
                val sideways = hangSide == ArrowSide.LEFT || hangSide == ArrowSide.RIGHT
                val density = androidx.compose.ui.platform.LocalDensity.current
                val pivot = with(density) {
                    val at = if (sideways) {
                        androidx.compose.ui.geometry.Offset((panelLeft + if (hangSide == ArrowSide.RIGHT) width * k else 0.dp).toPx(), (panelTop + arrowShown).toPx())
                    } else {
                        androidx.compose.ui.geometry.Offset((panelLeft + arrowShown).toPx(), panelTop.toPx())
                    }
                    origin + at
                }
                val left = with(density) { panelLeft.roundToPx() }
                val top = with(density) { panelTop.roundToPx() }
                // dragged out by its grabber, it is not seen (nor its blur) until let go, the window floating
                val undocking = when (shown) {
                    Panel.LAYERS -> vm.panelUndocking == io.github.artcraftandroid.procraft.core.FloatingPanel.LAYERS
                    Panel.BRUSHES -> vm.panelUndocking == io.github.artcraftandroid.procraft.core.FloatingPanel.BRUSHES
                    Panel.ACTIONS -> vm.pieceUndocking == io.github.artcraftandroid.procraft.core.LayoutPiece.ACTIONS
                    Panel.ADJUSTMENTS -> vm.pieceUndocking == io.github.artcraftandroid.procraft.core.LayoutPiece.ADJUSTMENTS
                    else -> false
                }
                val seen = if (undocking) 0f else alpha
                // (where it covers the canvas: the pen hovering over it shows no brush cursor)
                val cover = androidx.compose.runtime.remember { Any() }
                DisposableEffect(cover) { onDispose { vm.covers(cover, null) } }
                // hanging over the bar: placed by its bottom
                val above = if (hangSide == ArrowSide.BOTTOM) {
                    Modifier.layout { measurable, constraints ->
                        val p = measurable.measure(constraints)
                        layout(p.width, p.height) { p.place(0, -p.height) }
                    }
                } else {
                    Modifier
                }
                val railAlign = if (isBottomRailPanel && railBtnCenterYPx != null) {
                    val minTopPx = with(density) { (Pc.barDrop + 10.dp).toPx() }
                    val maxBotPx = with(density) { (maxHeight - 76.dp).toPx() }
                    Modifier.layout { measurable, constraints ->
                        val p = measurable.measure(constraints)
                        val clampedY = (railBtnCenterYPx - p.height * 0.5f)
                            .coerceIn(minTopPx, (maxBotPx - p.height).coerceAtLeast(minTopPx))
                        layout(p.width, p.height) { p.place(0, (clampedY - top).roundToInt()) }
                    }
                } else {
                    Modifier
                }
                val railPivotY = if (isBottomRailPanel && railBtnCenterYPx != null && maxHeight.value > 1f) {
                    (railBtnCenterYPx / with(density) { maxHeight.toPx() }).coerceIn(0.12f, 0.88f)
                } else {
                    0.25f
                }
                val growFrom = when {
                    isBottomRailPanel -> androidx.compose.ui.graphics.TransformOrigin(if (vm.rightHanded) 1f else 0f, railPivotY)
                    vm.bottomInterface && !isBottomDockPanel -> androidx.compose.ui.graphics.TransformOrigin(if (vm.rightHanded) 1f else 0f, 0.25f)
                    hangSide == ArrowSide.BOTTOM -> androidx.compose.ui.graphics.TransformOrigin((arrowShown / (width * k)).coerceIn(0f, 1f), 1f)
                    hangSide == ArrowSide.LEFT -> androidx.compose.ui.graphics.TransformOrigin(0f, 0.2f)
                    hangSide == ArrowSide.RIGHT -> androidx.compose.ui.graphics.TransformOrigin(1f, 0.2f)
                    else -> androidx.compose.ui.graphics.TransformOrigin((arrowShown / (width * k)).coerceIn(0f, 1f), 0f)
                }
                val rawMorph = LocalLiquidMorph.current
                val morphActive = rawMorph != null && rawMorph.visible && !undocking
                val curPanelForMorph = if (vm.studioOpen || vm.panel == Panel.ADJUSTMENTS) Panel.NONE else vm.panel
                val itemFading = vm.panelFading && shown != curPanelForMorph
                androidx.compose.runtime.SideEffect {
                    if (morphHostNow != null && anchorId != null) {
                        val pVal = if (itemFading) (rawMorph?.progress ?: 0f) * alpha else (rawMorph?.progress ?: 0f)
                        val isExp = rawMorph?.expanding == true && !itemFading
                        val curAid = if (curPanelForMorph == Panel.NONE || Pc.disableLiquidGlass) null else if (vm.bottomInterface) when (curPanelForMorph) { Panel.SHAPE_TOOL -> "bottom_top_right"; Panel.COLOR, Panel.LAYERS -> "bottom_dock"; else -> "bottom_rail" } else if (curPanelForMorph == Panel.SHAPE_TOOL || curPanelForMorph == Panel.ACTIONS || curPanelForMorph == Panel.ADJUSTMENTS || curPanelForMorph == Panel.ARTBOARDS) "top_left" else "top_right"
                        val canTouchAnchor = isExp || curAid != anchorId
                        if (canTouchAnchor && (anchorId != "bottom_top_right" || (vm.bottomTopPanel == BottomTopPanel.NONE && !vm.guideEditing && !vm.selecting))) {
                            morphHostNow.setMorphActive(anchorId, pVal, morphActive, isExp)
                        }
                    }
                }
                DisposableEffect(morphHostNow, anchorId) {
                    onDispose {
                        val curP = if (vm.studioOpen || vm.panel == Panel.ADJUSTMENTS) Panel.NONE else vm.panel
                        val curAid = if (curP == Panel.NONE || Pc.disableLiquidGlass) null else if (vm.bottomInterface) when (curP) { Panel.SHAPE_TOOL -> "bottom_top_right"; Panel.COLOR, Panel.LAYERS -> "bottom_dock"; else -> "bottom_rail" } else if (curP == Panel.SHAPE_TOOL || curP == Panel.ACTIONS || curP == Panel.ADJUSTMENTS || curP == Panel.ARTBOARDS) "top_left" else "top_right"
                        if (morphHostNow != null && anchorId != null && curAid != anchorId) {
                            if (anchorId != "bottom_top_right" || (vm.bottomTopPanel == BottomTopPanel.NONE && !vm.guideEditing && !vm.selecting)) {
                                morphHostNow.setMorphActive(anchorId, 0f, false)
                            }
                        }
                    }
                }
                val panelMorph = rawMorph?.withContext(
                    anchorId = anchorId,
                    anchor = morphHostNow?.anchorOf(anchorId),
                    origin = growFrom,
                    alphaOverride = if (undocking) 0f else if (itemFading) alpha else 1f,
                )
                val panelLook = if (panelMorph != null) {
                    PanelLook(
                        alpha = if (undocking) 0f else panelMorph.glassAlpha,
                        scale = 1f,
                        pivot = pivot,
                        contentAlpha = panelMorph.contentAlpha,
                        morph = panelMorph,
                    )
                } else {
                    PanelLook(seen, scale, pivot)
                }
                val morphMod = if (panelMorph != null) {
                    Modifier.liquidGlassMorph(
                        morph = panelMorph,
                        corner = if (anchorId != null) 24.dp else Pc.PopoverCorner,
                    )
                } else {
                    Modifier.graphicsLayer {
                        this.alpha = seen
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = growFrom
                    }
                }
                val panelGroupId = when (shown) {
                    Panel.ACTIONS -> "panel_actions"
                    Panel.SHAPE_TOOL -> "panel_shapes"
                    Panel.ADJUSTMENTS -> "panel_adjustments"
                    Panel.SPECIAL_PEN -> "panel_special_pen"
                    Panel.LAYERS -> "panel_layers"
                    Panel.BRUSHES -> "panel_brushes"
                    Panel.COLOR -> "panel_color"
                    Panel.ARTBOARDS -> "panel_artboards"
                    else -> "panel_other"
                }
                val at = Modifier.offset { androidx.compose.ui.unit.IntOffset(left, top) }.jellySkew(panelGroupId, strength = 1.0f, pivotY = if (isBottomRailPanel) railPivotY else 0f).then(above).then(railAlign).then(morphMod)
                    
                    .onGloballyPositioned { vm.covers(cover, it.boundsInRoot().translate(-keptClear.corner)) }
                val room = if (vm.bottomInterface) ((maxHeight - (if (isBottomDockPanel && anchorId != null) 22.dp else 74.dp) - 16.dp).coerceAtLeast(240.dp)) / k + Pc.BarHeight else (hang?.room?.dp ?: (maxHeight - panelTop)) / k + Pc.BarHeight
                val arrowX = arrowShown / k
                PartScaled(io.github.artcraftandroid.procraft.core.InterfacePart.PANELS) {
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalHang provides hang?.let { Hang(hangSide, arrowX) },
                    LocalLiquidMorph provides panelMorph,
                    LocalJellyPanelGroup provides panelGroupId,
                ) {
                ProvidePanelLook(panelLook) {
                    when (shown) {
                        Panel.LAYERS -> if (vm.backgroundPicking) {
                            ColorPanel(vm, arrowX, room, at, background = true)
                            // closed any way at all, the colour is kept
                            androidx.compose.runtime.DisposableEffect(Unit) { onDispose { vm.endBackgroundPick() } }
                        } else {
                            LayersPanel(vm, arrowX, at.heightIn(max = room - Pc.BarHeight - Pc.PopoverGap))
                        }
                        Panel.COLOR -> ColorPanel(vm, arrowX, room, at)
                        Panel.BRUSHES -> BrushLibrary(
                            vm,
                            arrowX,
                            at.height(if (isBottomRailPanel) (room - Pc.BarHeight - 25.dp).coerceAtMost(480.dp) else (room - Pc.BarHeight - 25.dp)),
                        )
                        // ending 25 above the screen's edge, their rows scrolling (as measured)
                        Panel.ACTIONS -> ActionsPanel(vm, arrowX, at.heightIn(max = room - Pc.BarHeight - 25.dp))
                        Panel.SPECIAL_PEN -> SpecialPenPanel(vm, arrowX, at)
                        Panel.ARTBOARDS -> ArtboardsPanel(vm, arrowX, at.heightIn(max = room - Pc.BarHeight - Pc.PopoverGap))
                            Panel.SHAPE_TOOL -> ShapeToolPanel(vm, arrowX, at.heightIn(max = if (vm.bottomInterface) room - Pc.BarHeight - 25.dp else maxHeight - Pc.barShown - 25.dp))
                            Panel.ADJUSTMENTS -> Unit
                        Panel.NONE -> Unit
                    }
                }
                }
                }
                // the Actions panel and the Adjustments menu hanging: a grabber over them tears them off, while a plugin lets them float
                val tearing = when (shown) {
                    Panel.ACTIONS -> io.github.artcraftandroid.procraft.core.LayoutPiece.ACTIONS
                    Panel.ADJUSTMENTS -> io.github.artcraftandroid.procraft.core.LayoutPiece.ADJUSTMENTS
                    else -> null
                }
                if (tearing != null && vm.mayFloat(tearing) && hangSide == ArrowSide.TOP && vm.panel != Panel.NONE) {
                    val grabX = with(density) { (panelLeft + width * k / 2 - 50.dp).roundToPx() }
                    val grabY = with(density) { (panelTop + Pc.ArrowHeight * k).roundToPx() }
                    PieceGrabber(vm, tearing, Modifier.offset { androidx.compose.ui.unit.IntOffset(grabX, grabY) }, density.density)
                }
            }
            if (vm.bottomInterface) {
                PanelPresence(vm.bottomTopPanel, BottomTopPanel.NONE, fading = false, onFaded = {}) { shownBtp, btpAlpha, btpScale, btpOrigin ->
                    val pWidth = when (shownBtp) {
                        BottomTopPanel.GUIDES -> 332.dp
                        BottomTopPanel.PRESSURE -> 376.dp
                        BottomTopPanel.QUICK_MENU -> 356.dp
                        BottomTopPanel.NONE -> 332.dp
                    }
                    val fromRight = when (shownBtp) {
                        BottomTopPanel.GUIDES -> 72.dp
                        BottomTopPanel.PRESSURE -> 116.dp
                        BottomTopPanel.QUICK_MENU -> 160.dp
                        BottomTopPanel.NONE -> 72.dp
                    }
                    val arrowX = (pWidth - fromRight).coerceIn(28.dp, pWidth - 28.dp)
                    val anchorId = if (!Pc.disableLiquidGlass) "bottom_top_right" else null
                    val morphHostNow = LocalLiquidMorphHost.current
                    val rawMorph = LocalLiquidMorph.current
                    val morphActive = rawMorph != null && rawMorph.visible
                    androidx.compose.runtime.SideEffect {
                        if (morphHostNow != null && anchorId != null && vm.panel != Panel.SHAPE_TOOL && !vm.guideEditing && !vm.selecting) {
                            morphHostNow.setMorphActive(anchorId, rawMorph?.progress ?: 0f, morphActive, rawMorph?.expanding == true)
                        }
                    }
                    DisposableEffect(morphHostNow) {
                        onDispose {
                            if (anchorId != null && vm.panel != Panel.SHAPE_TOOL && !vm.guideEditing && !vm.selecting) {
                                morphHostNow?.setMorphActive(anchorId, 0f, false)
                            }
                        }
                    }
                    val pLeft = (maxWidth - pWidth - 16.dp).coerceAtLeast(16.dp)
                    val pTop = if (anchorId != null) Pc.barDrop + 4.dp else Pc.barShown + 6.dp
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val leftPx = with(density) { pLeft.roundToPx() }
                    val topPx = with(density) { pTop.roundToPx() }
                    val pivot = with(density) { btpOrigin + androidx.compose.ui.geometry.Offset((pLeft + arrowX).toPx(), pTop.toPx()) }
                    val growFrom = androidx.compose.ui.graphics.TransformOrigin((arrowX / pWidth).coerceIn(0f, 1f), 0f)
                    val screenCentre = with(density) {
                        androidx.compose.ui.geometry.Offset((maxWidth / 2).toPx(), (maxHeight / 2).toPx())
                    }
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
                        PanelLook(btpAlpha, btpScale, pivot)
                    }
                    val morphMod = if (panelMorph != null) {
                        Modifier.liquidGlassMorph(morph = panelMorph, corner = 24.dp)
                    } else {
                        Modifier.graphicsLayer {
                            alpha = btpAlpha
                            scaleX = btpScale
                            scaleY = btpScale
                            transformOrigin = growFrom
                        }
                    }
                    val btpCover = androidx.compose.runtime.remember { Any() }
                    DisposableEffect(btpCover) { onDispose { vm.covers(btpCover, null) } }
                    val maxPanelH = (maxHeight - pTop - 76.dp).coerceAtLeast(240.dp)
                    val mod = Modifier
                        .offset { androidx.compose.ui.unit.IntOffset(leftPx, topPx) }
                        .then(morphMod)
                        .then(if (vm.bottomTopPanel == BottomTopPanel.NONE) Modifier.takingNoTouches() else Modifier)
                        .onGloballyPositioned { vm.covers(btpCover, it.boundsInRoot().translate(-keptClear.corner)) }
                        .heightIn(max = maxPanelH)
                    androidx.compose.runtime.CompositionLocalProvider(LocalLiquidMorph provides panelMorph) {
                        ProvidePanelLook(panelLook) {
                            when (shownBtp) {
                                BottomTopPanel.GUIDES -> GuidesPopoverPanel(vm, arrowX, mod)
                                BottomTopPanel.PRESSURE -> PressurePopoverPanel(vm, arrowX, mod)
                                BottomTopPanel.QUICK_MENU -> QuickMenuPopoverPanel(vm, arrowX, screenCentre, mod)
                                BottomTopPanel.NONE -> Unit
                            }
                        }
                    }
                }
            }
            // (its popover goes with the Transform toolbar, floating or not)
            if (vm.transforming && !vm.barsHidden) {
                TransformNumeric(vm)
            }
            if (vm.partsSeparationLayerId != null) {
                val bitmap = vm.partsPreviewBitmap
                val rect = vm.partsPreviewRect
                if (bitmap != null && rect != null) {
                    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                        drawIntoCanvas { canvas ->
                            val m = vm.viewMatrix
                            val matrix = android.graphics.Matrix().apply {
                                setValues(floatArrayOf(m[0], m[2], m[4], m[1], m[3], m[5], 0f, 0f, 1f))
                                preTranslate(rect.left, rect.top)
                                preScale(rect.width() / bitmap.width.toFloat(), rect.height() / bitmap.height.toFloat())
                            }
                            val paint = android.graphics.Paint().apply { isFilterBitmap = false }
                            canvas.nativeCanvas.drawBitmap(bitmap, matrix, paint)
                        }
                    }
                }
            }
            SpecialLassoOverlay(vm)
            SliderNumericUi(vm)
            if (vm.repeaterNumeric != null) RepeaterNumericUi(vm)
            TouchCompanion(vm)
            CropOverlay(vm)
            if (vm.textInfo != null) TextEditor(vm)
            RasterizePrompt(vm)
            vm.animatedExport?.let { AnimatedExport(vm, it) }
            vm.modelAnimatedExport?.let { ModelAnimatedExport(vm, it) }
            // full-screen pages slide up over everything, and back down
            androidx.compose.animation.AnimatedVisibility(
                vm.canvasInfoOpen,
                enter = androidx.compose.animation.slideInVertically(Motion.studioIn()) { it },
                exit = androidx.compose.animation.slideOutVertically(Motion.studioOut()) { it },
            ) { Box(Modifier.fillMaxSize()) { CanvasInfo(vm) } }
            if (vm.gestureControlsOpen) {
                GestureControls(vm)
            }
            // a plugin's own panel, while its action keeps it open: a ring where the pen was, or a card
            val ring = vm.pluginPanel?.takeIf { it.ring }
            if (ring != null) {
                PluginRingView(vm, ring)
            } else if (vm.pluginPanel != null) {
                Box(Modifier.fillMaxSize()) {
                    // what its rows don't take stays on the panel, never reaching the canvas under it
                    // (being touched is enough for that). Only a press is taken, as the brush
                    // studio's: taking every move too undid the rows' taps and drags whenever a
                    // move came between press and lift, as it always does from a pen
                    val swallows = Modifier.pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }
                    // floating, at the floating windows' size
                    val box = this
                    val k = Pc.partScale(io.github.artcraftandroid.procraft.core.InterfacePart.FLOATING)
                    PartScaled(io.github.artcraftandroid.procraft.core.InterfacePart.FLOATING) {
                        with(box) { PluginPanelView(vm, Modifier.align(Alignment.TopEnd).padding(top = (Pc.barShown + 12.dp) / k, end = 12.dp / k).then(swallows)) }
                    }
                }
            } else if (vm.drawnPanel != null) {
                // a panel a plugin draws itself, where its panels of rows float
                Box(Modifier.fillMaxSize()) {
                    val swallows = Modifier.pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }
                    val box = this
                    val k = Pc.partScale(io.github.artcraftandroid.procraft.core.InterfacePart.FLOATING)
                    PartScaled(io.github.artcraftandroid.procraft.core.InterfacePart.FLOATING) {
                        with(box) { DrawnPanelView(vm, Modifier.align(Alignment.TopEnd).padding(top = (Pc.barShown + 12.dp) / k, end = 12.dp / k).then(swallows)) }
                    }
                }
            } else if (vm.webPanel != null) {
                // a panel of a plugin's own page, where its panels of rows float (it keeps touches on it
                // from the canvas itself: the WebView must have the page's)
                Box(Modifier.fillMaxSize()) {
                    val box = this
                    val k = Pc.partScale(io.github.artcraftandroid.procraft.core.InterfacePart.FLOATING)
                    PartScaled(io.github.artcraftandroid.procraft.core.InterfacePart.FLOATING) {
                        with(box) { WebPanelView(vm, Modifier.align(Alignment.TopEnd).padding(top = (Pc.barShown + 12.dp) / k, end = 12.dp / k)) }
                    }
                }
            }
            ModelPicture(vm)
            BlockedDialog(vm)
            ModelWarningsAlert(vm)
            ImportTroubleAlert(vm)
            SharedLayerAlert(vm)
            PluginOfferAlert(vm)
            LeaveUnsavedAlert(vm)
            // a fill a plugin is finishing, or a dropped colour's being made: nothing is touched until
            // it is done (the screen goes on drawing)
            if (vm.fillFinishing || vm.dropFilling) {
                Box(
                    Modifier.fillMaxSize().pointerInput(Unit) {
                        awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
                    },
                )
            }
            ExportProgress(vm.exportShown, vm::cancelExport)
            ImportProgress(vm.importShown, vm::cancelImport)
            // a passing message goes in the band under the top bar, as what undo and redo did
            vm.message?.let { text ->
                androidx.compose.runtime.LaunchedEffect(text) {
                    vm.showNotice(text)
                    vm.message = null
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                vm.timeLapseReplaying,
                Modifier.matchParentSize(),
                enter = androidx.compose.animation.fadeIn(Motion.replayFade()),
                exit = androidx.compose.animation.fadeOut(Motion.replayFade()),
            ) { TimeLapseReplay(vm) }
            vm.fxEyedropperSlot?.let { slot ->
                if (vm.adjustment != null) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .pointerInput(slot) {
                                awaitEachGesture {
                                    val down = awaitFirstDown()
                                    down.consume()
                                    val side = (CanvasViewModel.PICK_WINDOW_DP * vm.density).toInt() or 1
                                    vm.fxColorTarget = slot
                                    vm.pickAt(down.position.x, down.position.y, side)
                                    while (true) {
                                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                        if (!c.pressed) {
                                            vm.finishPick()
                                            vm.fxEyedropperSlot = null
                                            break
                                        }
                                        vm.pickAt(c.position.x, c.position.y, side)
                                        c.consume()
                                    }
                                }
                            },
                    )
                }
            }
            if (vm.adjustment == Adjustment.CLONE) ClonePuck(vm)
            if (vm.adjustment == Adjustment.PERSPECTIVE_BLUR) PerspectivePuck(vm)
            if (vm.recoloring) RecolorReticle(vm)
            QuickShapeHandles(vm)
            CopyPastePanel(vm)
            QuickMenu(vm)
            LayerChoice(vm)
            if (!vm.barsHidden) QuickShapeBar(vm, Modifier.offset(y = Pc.barShown))
            if (vm.opacityLayer != null && !vm.barsHidden) LayerOpacityBar(vm, Modifier.offset(y = Pc.barShown))
            if (vm.adjustment != null && !vm.barsHidden) {
                AdjustmentBar(vm, Modifier.offset(y = Pc.barShown))
                AdjustModes(vm, Modifier.align(Alignment.TopCenter).offset(y = Pc.barShown + 52.dp))
                AdjustmentMenu(vm, maxWidth, maxHeight)
            }
            // the adjustment's own panel rises from below the screen, and drops away (Liquify's is a piece of its own)
            val bottomPanel = vm.adjustment?.takeIf { !vm.barsHidden && (it in BottomPanels || it.isFx()) }
            val shownPanel = androidx.compose.runtime.remember { arrayOfNulls<Adjustment>(1) }
            if (bottomPanel != null) shownPanel[0] = bottomPanel
            val bottomPiece = if (shownPanel[0] == Adjustment.LIQUIFY) io.github.artcraftandroid.procraft.core.LayoutPiece.LIQUIFY else io.github.artcraftandroid.procraft.core.LayoutPiece.ADJUSTING
            FloatableBottom(vm, bottomPiece, bottomPanel != null) {
                shownPanel[0]?.let {
                    when (it) {
                        Adjustment.HSB -> HsbPanel(vm, Modifier)
                        Adjustment.BRIGHTNESS_CONTRAST -> BrightnessContrastPanel(vm, Modifier)
                        Adjustment.BLACK_AND_WHITE -> BlackAndWhitePanel(vm, Modifier)
                        Adjustment.COLOR_OFFSET -> ColorOffsetPanel(vm, Modifier)
                        Adjustment.EXPOSURE -> ExposurePanel(vm, Modifier)
                        Adjustment.UNSHARP_MASK -> UnsharpMaskPanel(vm, Modifier)
                        Adjustment.FAST_LENS_BLUR -> FastLensBlurPanel(vm, Modifier)
                        Adjustment.CAMERA_LENS_BLUR -> CameraLensBlurPanel(vm, Modifier)
                        Adjustment.TRITONE -> TritonePanel(vm, Modifier)
                        Adjustment.VIBRANCE -> VibrancePanel(vm, Modifier)
                        Adjustment.DROP_SHADOW -> DropShadowPanel(vm, Modifier)
                        Adjustment.LONG_SHADOW -> LongShadowPanel(vm, Modifier)
                        Adjustment.THRESHOLD -> ThresholdPanel(vm, Modifier)
                        Adjustment.REPEATER -> RepeaterPanel(vm, Modifier)
                        Adjustment.COLOR_BALANCE -> ColorBalancePanel(vm, Modifier)
                        Adjustment.CURVES -> CurvesPanel(vm, Modifier)
                        Adjustment.GRADIENT_MAP -> GradientMapPanel(vm, Modifier)
                        Adjustment.GLITCH -> GlitchPanel(vm, Modifier)
                        Adjustment.NOISE -> NoisePanel(vm, Modifier)
                        Adjustment.BLOOM -> BloomPanel(vm, Modifier)
                        Adjustment.HALFTONE -> HalftonePanel(vm, Modifier)
                        Adjustment.CHROMATIC_ABERRATION -> ChromaticPanel(vm, Modifier)
                        Adjustment.PERSPECTIVE_BLUR -> PerspectivePanel(vm, Modifier)
                        Adjustment.LIQUIFY -> LiquifyPanel(vm, maxWidth, maxHeight, Modifier)
                        Adjustment.PLUGIN -> PluginFilterPanel(vm, Modifier)
                        else -> if (it.isFx()) FxPanel(vm, it, Modifier)
                    }
                }
            }
            // Recolor's panel floats as an adjustment's controls do
            FloatableBottom(vm, io.github.artcraftandroid.procraft.core.LayoutPiece.ADJUSTING, vm.recoloring && !vm.barsHidden) { RecolorPanel(vm, Modifier) }
            androidx.compose.animation.AnimatedVisibility(
                vm.partsSeparationLayerId != null,
                Modifier.align(Alignment.BottomCenter),
                enter = Motion.toolbarIn(),
                exit = Motion.toolbarOut(),
            ) { PartsSeparationPanel(vm, Modifier) }
            FloatableBottom(
                vm,
                io.github.artcraftandroid.procraft.core.LayoutPiece.SELECTION,
                !vm.bottomInterface && vm.selecting && !vm.barsHidden,
                goesWith = { if (!vm.bottomInterface && vm.selecting && !vm.barsHidden) SelectionPopover(vm, maxWidth, maxHeight) },
            ) { SelectionToolbar(vm, maxWidth) }
            if (vm.bottomInterface) {
                CompactSelectionPanel(vm, keptClear.corner)
            }
            GuideEditor(vm)
            LightingStudio(vm)
            BrushStudio(vm)
            PadMenu(vm, maxWidth)
            // a colour dragged out goes over everything
            DropDot(vm)
            }
            }
            // and the panels' menus drawn in the window, as popups would be
            MenuLayerHost(menuLayer)
            AdjustmentsBrowserDialog(vm = vm, open = vm.panel == Panel.ADJUSTMENTS, onDismiss = { vm.closePanels() })
            RemoveBackgroundDialog(vm)
            AiEnhanceStudioOverlay(vm)
            PngExportStudioOverlay(vm)
        }
    }
}

/**
 * The current layer turned a change away (locked, hidden or left out of the picture, or an empty
 * group): Cancel, unlock or show it, or open Layers. What was tried is not done afterwards.
 */
@Composable
private fun BlockedDialog(vm: CanvasViewModel) {
    val last = androidx.compose.runtime.remember { arrayOfNulls<Pair<CanvasViewModel.Blocked, LayerInfo>>(1) }
    vm.blocked?.let { last[0] = it }
    val why = last[0]?.first
    Alert(
        vm.blocked,
        title = { (w, _) ->
            when (w) {
                CanvasViewModel.Blocked.LOCKED -> tr("Layer is locked")
                CanvasViewModel.Blocked.HIDDEN -> tr("Layer is hidden")
                CanvasViewModel.Blocked.EMPTY_GROUP -> tr("Group is empty")
                CanvasViewModel.Blocked.MESH_HIDDEN -> tr("Mesh is hidden")
                CanvasViewModel.Blocked.MESH_LOCKED -> tr("Mesh is locked")
                CanvasViewModel.Blocked.GROUP_HIDDEN -> tr("Group is hidden")
                CanvasViewModel.Blocked.GROUP -> tr("Group is selected")
                CanvasViewModel.Blocked.SEVERAL -> tr("Several layers are chosen")
                CanvasViewModel.Blocked.ALPHA_LOCKED -> tr("Alpha Lock is on")
            }
        },
        message = { (w, l) ->
            when (w) {
                CanvasViewModel.Blocked.LOCKED -> tr("“{0}” can't be changed while it is locked.", l.name)
                CanvasViewModel.Blocked.HIDDEN, CanvasViewModel.Blocked.GROUP_HIDDEN -> hiddenMessage(l.name, vm.blockedBy)
                CanvasViewModel.Blocked.EMPTY_GROUP -> tr("“{0}” holds no layers to change.", l.name)
                CanvasViewModel.Blocked.GROUP -> tr("“{0}” is a group: choose one of the layers in it.", l.name)
                CanvasViewModel.Blocked.SEVERAL -> tr("This works on one layer at a time: choose just one.")
                CanvasViewModel.Blocked.MESH_HIDDEN -> tr("“{0}” can't be painted while it is hidden.", vm.meantMeshName())
                CanvasViewModel.Blocked.MESH_LOCKED -> tr("“{0}” can't be painted while it is locked.", vm.meantMeshName())
                CanvasViewModel.Blocked.ALPHA_LOCKED -> tr("“{0}” can't be liquified while its alpha is locked.", l.name)
            }
        },
        action = tr("Open Layers"),
        onCancel = { vm.answerBlocked(fix = false, openLayers = false) },
        onAction = { vm.answerBlocked(fix = false, openLayers = true) },
        icon = when (why) {
            CanvasViewModel.Blocked.LOCKED, CanvasViewModel.Blocked.MESH_LOCKED, CanvasViewModel.Blocked.ALPHA_LOCKED -> PcIcons.PageLocked
            CanvasViewModel.Blocked.HIDDEN, CanvasViewModel.Blocked.MESH_HIDDEN, CanvasViewModel.Blocked.GROUP_HIDDEN -> PcIcons.EyeStruck
            else -> PcIcons.Folder
        },
        destructive = false,
        extra = when (why) {
            CanvasViewModel.Blocked.LOCKED, CanvasViewModel.Blocked.MESH_LOCKED -> tr("Unlock")
            CanvasViewModel.Blocked.ALPHA_LOCKED -> tr("Turn Off")
            CanvasViewModel.Blocked.HIDDEN, CanvasViewModel.Blocked.MESH_HIDDEN, CanvasViewModel.Blocked.GROUP_HIDDEN -> tr("Show")
            else -> null
        },
        onExtra = { vm.answerBlocked(fix = true, openLayers = false) },
    )
}

/** Why layer or group [name], which would hide a change, takes none, by what hides it ([by]). */
private fun hiddenMessage(name: String, by: io.github.artcraftandroid.procraft.core.HiddenBy?): String =
    when (by) {
        io.github.artcraftandroid.procraft.core.HiddenBy.MASK_LAYER -> tr("\u201C{0}\u201D can't be changed while its layer is hidden.", name)
        io.github.artcraftandroid.procraft.core.HiddenBy.GROUP -> tr("\u201C{0}\u201D can't be changed while its group is hidden.", name)
        io.github.artcraftandroid.procraft.core.HiddenBy.INSIDE -> tr("\u201C{0}\u201D can't be changed while a layer in it is hidden.", name)
        io.github.artcraftandroid.procraft.core.HiddenBy.SOLO -> tr("\u201C{0}\u201D can't be changed while another layer is shown alone.", name)
        io.github.artcraftandroid.procraft.core.HiddenBy.ITSELF, null -> tr("\u201C{0}\u201D can't be changed while it is hidden.", name)
    }

/**
 * The artwork open couldn't be saved to leave it (the storage full, say): Stay, the default (Cancel's
 * place, as a tap beside it or back), or Leave Without Saving, which says what it loses.
 */
@Composable
internal fun LeaveUnsavedAlert(vm: CanvasViewModel) {
    Alert(
        vm.leaveUnsaved,
        title = { it.title },
        message = { it.message },
        action = tr("Leave Without Saving"),
        cancel = tr("Stay"),
        onCancel = { vm.stayUnsaved() },
        onAction = { vm.leaveWithoutSaving() },
    )
}

/** A layer a texture set's meshes share is about to go from all of them. */
@Composable
internal fun SharedLayerAlert(vm: CanvasViewModel) {
    Alert(
        vm.deletingShared,
        title = { tr("Delete shared layer?") },
        message = { tr("“{0}” is on every mesh of this texture set.", it.name) },
        action = tr("Delete"),
        onCancel = { vm.deletingShared = null },
        onAction = {
            vm.deletingShared = null
            vm.delete(it)
        },
    )
}

/** What a model newly opened may not paint well with, said once. */
@Composable
internal fun ModelWarningsAlert(vm: CanvasViewModel) {
    Alert(
        vm.modelWarnings.takeIf { it.isNotEmpty() },
        title = { tr("Unsupported model features") },
        message = { w -> tr("Painting on this model may not go as expected because of:\n") + w.joinToString("\n") },
        action = tr("OK"),
        onCancel = { vm.modelWarnings = emptyList() },
        onAction = { vm.modelWarnings = emptyList() },
        destructive = false,
        alone = true,
    )
}

/**
 * What a plugin's brush engine couldn't do with a brush file (too big for it on this device, too
 * long, unreadable): its brushes came in with the built-in reader, and the plugin is still on.
 */
@Composable
internal fun ImportTroubleAlert(vm: CanvasViewModel) {
    Alert(
        vm.importTrouble,
        title = { it.first },
        message = { it.second },
        action = tr("OK"),
        onCancel = { vm.importTrouble = null },
        onAction = { vm.importTrouble = null },
        destructive = false,
        alone = true,
    )
}

/** The adjustments whose controls are a panel at the bottom of the screen. */
private val BottomPanels = setOf(
    Adjustment.HSB, Adjustment.BRIGHTNESS_CONTRAST, Adjustment.BLACK_AND_WHITE, Adjustment.COLOR_OFFSET, Adjustment.EXPOSURE, Adjustment.UNSHARP_MASK, Adjustment.FAST_LENS_BLUR, Adjustment.CAMERA_LENS_BLUR, Adjustment.TRITONE, Adjustment.VIBRANCE, Adjustment.COLOR_BALANCE, Adjustment.CURVES, Adjustment.GRADIENT_MAP, Adjustment.GLITCH, Adjustment.NOISE,
    Adjustment.BLOOM, Adjustment.HALFTONE, Adjustment.CHROMATIC_ABERRATION, Adjustment.PERSPECTIVE_BLUR, Adjustment.LIQUIFY,
    Adjustment.PLUGIN, Adjustment.DROP_SHADOW, Adjustment.LONG_SHADOW, Adjustment.REPEATER, Adjustment.THRESHOLD,
)

/**
 * What undo or redo did (and other passing messages), in a band across the screen just under the
 * top bar: it slides down from behind the bar, stays a moment and slides back up. A new message
 * takes the place of the one there: down, its text changes in place; moving, the band goes on
 * down from where it is. Either way it stays its full time from the new message.
 */
private val NoticeFill get() = if (Pc.light) Color(0xD9F0F0F0) else Color(0xD91E1E1E)
private val NoticeInk get() = if (Pc.light) Color(0xFF222222) else Color.White

@Composable
private fun NoticeBand(vm: CanvasViewModel) {
    val shown = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
    var text by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    val n = vm.notice
    androidx.compose.runtime.LaunchedEffect(n) {
        if (n == null) return@LaunchedEffect
        text = n.text
        val start = System.nanoTime()
        if (shown.value < 1f) shown.animateTo(1f, Motion.noticeIn())
        val shownFor = if (n.warning) Motion.NOTICE_WARNING_SHOWN_MS else Motion.NOTICE_SHOWN_MS
        kotlinx.coroutines.delay((shownFor - (System.nanoTime() - start) / 1_000_000).coerceAtLeast(0L))
        shown.animateTo(0f, Motion.noticeOut())
        vm.noticeGone(n)
    }
    if (shown.value <= 0f && n == null) return
    val pillCorner = 16.dp
    val slidePx = with(androidx.compose.ui.platform.LocalDensity.current) { 12.dp.toPx() }
    val dy = -(1f - shown.value) * slidePx
    Box(
        Modifier.offset(y = Pc.barShown + 8.dp).fillMaxWidth(),
        contentAlignment = Alignment.TopCenter,
    ) {
        val noticeInk = rememberAdaptiveGlassInk(GlassZone.NOTICE, fallbackGlyph = NoticeInk, fallbackText = NoticeInk)
        val pillMod = if (Pc.disableLiquidGlass) {
            Modifier
                .clip(SmoothRoundedCornerShape(pillCorner))
                .background(NoticeFill)
        } else {
            Modifier
                .then(rememberFrost(pillCorner, BarGlass(shown = shown.value, moved = androidx.compose.ui.geometry.Offset(0f, dy))))
                .clip(SmoothRoundedCornerShape(pillCorner))
                .background(if (Pc.light) Color(0x16FFFFFF) else Color(0x1A000000))
        }
        Box(
            Modifier
                .graphicsLayer {
                    alpha = shown.value
                    translationY = dy
                    val sc = 0.94f + 0.06f * shown.value
                    scaleX = sc
                    scaleY = sc
                }
                .then(pillMod)
                .trackGlassZone(GlassZone.NOTICE)
                .padding(horizontal = 16.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                color = noticeInk.text,
                fontSize = 13.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun ShapeToolPanel(vm: CanvasViewModel, arrowX: Dp, modifier: Modifier) {
    Popover(320.dp, arrowX, modifier) {
        androidx.compose.foundation.layout.Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Shapes",
                color = Pc.PanelTitle,
                fontSize = 20.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                modifier = Modifier.padding(start = 6.dp, bottom = 2.dp),
            )
            val isOff = !vm.shapeToolActive
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(SmoothRoundedCornerShape(10.dp))
                    .background(if (isOff) androidx.compose.ui.graphics.Color(0xFFE53935) else Pc.ActionsGroup)
                    .holdDragHighlight("shape_off", "panel_shapes", 10.dp) { vm.disableShapeTool() }
                    .clickable { vm.disableShapeTool() },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Off",
                    color = if (isOff) androidx.compose.ui.graphics.Color.White else Pc.ActionsRow,
                    fontSize = 14.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
            val shapes = listOf(
                io.github.artcraftandroid.procraft.core.ShapeToolKind.LINE to "Line",
                io.github.artcraftandroid.procraft.core.ShapeToolKind.RECTANGLE to "Rectangle",
                io.github.artcraftandroid.procraft.core.ShapeToolKind.ROUNDED_RECTANGLE to "Rounded",
                io.github.artcraftandroid.procraft.core.ShapeToolKind.ELLIPSE to "Circle",
                io.github.artcraftandroid.procraft.core.ShapeToolKind.TRIANGLE to "Triangle",
                io.github.artcraftandroid.procraft.core.ShapeToolKind.POLYGON to "Polygon",
                io.github.artcraftandroid.procraft.core.ShapeToolKind.STAR to "Star",
                io.github.artcraftandroid.procraft.core.ShapeToolKind.TRAPEZOID to "Trapezoid",
                io.github.artcraftandroid.procraft.core.ShapeToolKind.PARALLELOGRAM to "Parallelogram",
                io.github.artcraftandroid.procraft.core.ShapeToolKind.DIAMOND to "Diamond",
                io.github.artcraftandroid.procraft.core.ShapeToolKind.ARROW to "Arrow",
            )
            for (row in shapes.chunked(2)) {
                androidx.compose.foundation.layout.Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                ) {
                    for ((kind, label) in row) {
                        val selected = vm.shapeToolActive && vm.shapeToolKind == kind
                        Box(
                            Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clip(SmoothRoundedCornerShape(10.dp))
                                .background(if (selected) Pc.Accent else Pc.ActionsGroup)
                                .holdDragHighlight("shape_${kind.name}", "panel_shapes", 10.dp) { vm.selectShapeTool(kind) }
                                .clickable { vm.selectShapeTool(kind) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                color = if (selected) androidx.compose.ui.graphics.Color.White else Pc.ActionsRow,
                                fontSize = 14.sp,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                    if (row.size == 1) {
                        Box(Modifier.weight(1f))
                    }
                }
            }
            if (vm.shapeToolKind == io.github.artcraftandroid.procraft.core.ShapeToolKind.POLYGON ||
                vm.shapeToolKind == io.github.artcraftandroid.procraft.core.ShapeToolKind.STAR
            ) {
                val title = if (vm.shapeToolKind == io.github.artcraftandroid.procraft.core.ShapeToolKind.STAR) "Points" else "Sides"
                androidx.compose.foundation.layout.Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                ) {
                    Text("$title:${vm.shapeToolSides}", color = Pc.ActionsRow, fontSize = 14.sp)
                    androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                        Box(
                            Modifier.size(34.dp).clip(SmoothRoundedCornerShape(8.dp)).background(Pc.ActionsGroup).clickable { vm.changeShapeToolSides(vm.shapeToolSides - 1) },
                            contentAlignment = Alignment.Center,
                        ) { Text("-", color = Pc.ActionsRow, fontSize = 18.sp) }
                        Box(
                            Modifier.size(34.dp).clip(SmoothRoundedCornerShape(8.dp)).background(Pc.ActionsGroup).clickable { vm.changeShapeToolSides(vm.shapeToolSides + 1) },
                            contentAlignment = Alignment.Center,
                        ) { Text("+", color = Pc.ActionsRow, fontSize = 18.sp) }
                    }
                }
            }
            if (vm.shapeToolKind == io.github.artcraftandroid.procraft.core.ShapeToolKind.ROUNDED_RECTANGLE) {
                val pct = (vm.shapeToolCornerRadius * 100f).toInt()
                androidx.compose.foundation.layout.Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                ) {
                    Text("Corner: $pct%", color = Pc.ActionsRow, fontSize = 14.sp)
                    androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                        Box(
                            Modifier.size(34.dp).clip(SmoothRoundedCornerShape(8.dp)).background(Pc.ActionsGroup).clickable { vm.changeShapeToolCornerRadius(vm.shapeToolCornerRadius - 0.1f) },
                            contentAlignment = Alignment.Center,
                        ) { Text("-", color = Pc.ActionsRow, fontSize = 18.sp) }
                        Box(
                            Modifier.size(34.dp).clip(SmoothRoundedCornerShape(8.dp)).background(Pc.ActionsGroup).clickable { vm.changeShapeToolCornerRadius(vm.shapeToolCornerRadius + 0.1f) },
                            contentAlignment = Alignment.Center,
                        ) { Text("+", color = Pc.ActionsRow, fontSize = 18.sp) }
                    }
                }
            }
            if (vm.shapeToolKind == io.github.artcraftandroid.procraft.core.ShapeToolKind.STAR) {
                val pct = (vm.shapeToolInnerRatio * 100f).toInt()
                androidx.compose.foundation.layout.Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                ) {
                    Text("Inner: $pct%", color = Pc.ActionsRow, fontSize = 14.sp)
                    androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                        Box(
                            Modifier.size(34.dp).clip(SmoothRoundedCornerShape(8.dp)).background(Pc.ActionsGroup).clickable { vm.changeShapeToolInnerRatio(vm.shapeToolInnerRatio - 0.05f) },
                            contentAlignment = Alignment.Center,
                        ) { Text("-", color = Pc.ActionsRow, fontSize = 18.sp) }
                        Box(
                            Modifier.size(34.dp).clip(SmoothRoundedCornerShape(8.dp)).background(Pc.ActionsGroup).clickable { vm.changeShapeToolInnerRatio(vm.shapeToolInnerRatio + 0.05f) },
                            contentAlignment = Alignment.Center,
                        ) { Text("+", color = Pc.ActionsRow, fontSize = 18.sp) }
                    }
                }
            }
        }
    }
}

@Composable
fun SpecialPenPanel(vm: CanvasViewModel, arrowX: Dp, modifier: Modifier) {
    Popover(260.dp, arrowX, modifier) {
        androidx.compose.foundation.layout.Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Special Pen",
                color = Pc.PanelTitle,
                fontSize = 20.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                modifier = Modifier.padding(start = 6.dp, bottom = 4.dp),
            )
            val modes = listOf(
                io.github.artcraftandroid.procraft.core.SpecialPenMode.LASSO_FILL to "Lasso Fill",
                io.github.artcraftandroid.procraft.core.SpecialPenMode.LASSO_BUCKET to "Lasso Bucket",
                io.github.artcraftandroid.procraft.core.SpecialPenMode.LASSO_ERASER to "Lasso Eraser",
                io.github.artcraftandroid.procraft.core.SpecialPenMode.BUCKET_ERASER to "Bucket Eraser",
                io.github.artcraftandroid.procraft.core.SpecialPenMode.OVERLAP_FIX to "Fix Overlap",
                io.github.artcraftandroid.procraft.core.SpecialPenMode.TRIM_OVERSHOOT to "Trim Overshoot",
            )
            for ((mode, label) in modes) {
                val selected = vm.specialPenMode == mode
                androidx.compose.foundation.layout.Row(
                    Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .clip(SmoothRoundedCornerShape(12.dp))
                        .background(if (selected) Pc.RowSelected else Pc.SetCell)
                        .holdDragHighlight("spen_${mode.name}", "panel_special_pen", 12.dp) { vm.selectSpecialPenMode(mode) }
                        .clickable { vm.selectSpecialPenMode(mode) }
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label,
                        color = if (selected) androidx.compose.ui.graphics.Color.White else Pc.PanelTitle,
                        fontSize = 16.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                    )
                }
            }

        }
    }
}

@Composable
private fun OverlapGapSlider(value: Float, onValueChange: (Float) -> Unit) {
    val trackBg = Pc.PanelTitle.copy(alpha = 0.18f)
    val fillCol = Pc.RowSelected
    val thumbCol = androidx.compose.ui.graphics.Color.White
    androidx.compose.foundation.Canvas(
        Modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    val pad = 8.dp.toPx()
                    val usable = (size.width.toFloat() - pad * 2f).coerceAtLeast(1f)
                    onValueChange(((pos.x - pad) / usable).coerceIn(0f, 1f) * 6f)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val pad = 8.dp.toPx()
                    val usable = (size.width.toFloat() - pad * 2f).coerceAtLeast(1f)
                    onValueChange(((change.position.x - pad) / usable).coerceIn(0f, 1f) * 6f)
                }
            },
    ) {
        val cy = size.height * 0.5f
        val frac = (value / 6f).coerceIn(0f, 1f)
        val th = 5.dp.toPx()
        val pad = 8.dp.toPx()
        val usable = (size.width - pad * 2f).coerceAtLeast(1f)
        val x = pad + usable * frac
        drawLine(
            color = trackBg,
            start = androidx.compose.ui.geometry.Offset(pad, cy),
            end = androidx.compose.ui.geometry.Offset(size.width - pad, cy),
            strokeWidth = th,
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
        )
        drawLine(
            color = fillCol,
            start = androidx.compose.ui.geometry.Offset(pad, cy),
            end = androidx.compose.ui.geometry.Offset(x, cy),
            strokeWidth = th,
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
        )
        drawCircle(
            color = thumbCol,
            radius = 8.dp.toPx(),
            center = androidx.compose.ui.geometry.Offset(x, cy),
        )
    }
}

@Composable
private fun SpecialLassoOverlay(vm: CanvasViewModel) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val maxW = with(density) { maxWidth.toPx() }
        val maxH = with(density) { maxHeight.toPx() }
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val points = vm.specialPenPath
            if (points.size >= 4) {
                val path = androidx.compose.ui.graphics.Path()
                path.moveTo(points[0], points[1])
                var i = 2
                while (i + 1 < points.size) {
                    path.lineTo(points[i], points[i + 1])
                    i += 2
                }
                path.close()
                val strokeW = 1.35.dp.toPx()
                val dash = 5.dp.toPx()
                drawPath(
                    path,
                    color = androidx.compose.ui.graphics.Color.Black,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokeW),
                    alpha = 0.75f,
                )
                drawPath(
                    path,
                    color = androidx.compose.ui.graphics.Color.White,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = strokeW,
                        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(dash, dash)),
                    ),
                    alpha = 0.9f,
                )
            }
        }
        val swap = vm.lastOverlapSwap
        if (swap != null && swap.canSwap) {
            val pillW = with(density) { 142.dp.toPx() }
            val pillH = with(density) { 38.dp.toPx() }
            val margin = with(density) { 16.dp.toPx() }
            val topSafe = with(density) { 104.dp.toPx() }
            val px = (swap.screenX - pillW * 0.5f).coerceIn(margin, (maxW - pillW - margin).coerceAtLeast(margin))
            val py = (swap.screenY - pillH - margin).let { above ->
                if (above >= topSafe) above else (swap.screenY + margin).coerceIn(topSafe, (maxH - pillH - margin).coerceAtLeast(topSafe))
            }
            androidx.compose.foundation.layout.Row(
                Modifier
                    .offset { androidx.compose.ui.unit.IntOffset(px.roundToInt(), py.roundToInt()) }
                    .height(38.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(Pc.Panel.copy(alpha = 0.94f))
                    .border(1.dp, Pc.PanelTitle.copy(alpha = 0.16f), androidx.compose.foundation.shape.CircleShape)
                    .clickable { vm.swapLastOverlap() }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = if (swap.isSwapped) "Swap Back (${swap.crossings})" else "Swap (${swap.crossings})",
                    color = Pc.PanelTitle,
                    fontSize = 14.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                )
            }
        }
    }
}
