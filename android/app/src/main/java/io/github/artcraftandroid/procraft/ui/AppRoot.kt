package io.github.artcraftandroid.procraft.ui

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
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.viewinterop.AndroidView
import io.github.artcraftandroid.procraft.core.Adjustment
import io.github.artcraftandroid.procraft.canvas.CanvasSurfaceView
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.Panel
import io.github.artcraftandroid.procraft.canvas.Screen
import io.github.artcraftandroid.procraft.canvas.SelectionPopup
import io.github.artcraftandroid.procraft.canvas.TransformPopup
import io.github.artcraftandroid.procraft.core.LayerInfo
import io.github.artcraftandroid.procraft.core.ToolKind

/** The canvas screen: the canvas, the bars over it, and the panel that is open. */
@Composable
fun AppRoot(vm: CanvasViewModel) {
    val interfaceSize = fittedInterfaceSize(vm.plugins, vm.pluginList)
    androidx.compose.runtime.SideEffect { vm.interfaceShownAt(interfaceSize) }
    ProCraftTheme(interfaceSize) {
        if (vm.screen == Screen.GALLERY) {
            ZoomingGallery(vm, overlay = false)
            // a share from the gallery shows its card there, and a file brought in its own
            ExportProgress(vm.exportShown, vm::cancelExport)
            ImportProgress(vm.importShown, vm::cancelImport)
            PluginOfferAlert(vm)
            return@ProCraftTheme
        }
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
                vm.panel != Panel.NONE -> vm.closePanels()
                vm.textInfo != null -> vm.endText(true)
                else -> vm.closeArtwork()
            }
        }
        // panels over the canvas are frosted
        val window = androidx.compose.ui.platform.LocalView.current.rootView
        androidx.compose.runtime.DisposableEffect(window) {
            vm.backdrops.windowOnScreen = {
                val at = IntArray(2).also(window::getLocationOnScreen)
                androidx.compose.ui.geometry.Offset(at[0].toFloat(), at[1].toFloat())
            }
            onDispose { vm.backdrops.windowOnScreen = { androidx.compose.ui.geometry.Offset.Zero } }
        }
        CompositionLocalProvider(LocalBackdrops provides vm.backdrops) {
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
            BoxWithConstraints(
                Modifier.fillMaxSize().background(Pc.Surround).dragAndDropTarget(
                    shouldStartDragAndDrop = { it.fromElsewhere() },
                    target = dropped,
                ),
            ) {
                AndroidView(factory = { CanvasSurfaceView(it, vm) }, modifier = Modifier.fillMaxSize())
                // the drawing guide is the canvas's: under every bar and panel
                GuideOverlay(vm)
                if (vm.transforming) TransformOverlay(vm)
                val topBarHeight = Pc.BarHeight + WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                if (vm.selecting) SelectionOverlay(vm, topBarHeight)
                vm.picking?.let { pick ->
                    val pickingZ = if (pick.fromReference) 1f else 0f
                    Loupe(pick, CanvasSpace.color(vm.colorRgb()), Modifier.zIndex(pickingZ))
                    if (!vm.barsHidden) PickingBar(Modifier.offset(y = topBarHeight).zIndex(pickingZ), pick.fromReference)
                }
                // the bars fade out as the interface hides, and back
                val barsShown = androidx.compose.animation.core.animateFloatAsState(if (vm.barsHidden) 0f else 1f, Motion.bars(), label = "bars").value
                // with the interface hidden, a button in the top left brings it back
                if (barsShown < 1f) {
                    Box(
                        Modifier.offset(x = 20.dp).size(44.dp).graphicsLayer { alpha = 1f - barsShown }
                            .pointerInput(Unit) { detectTapGestures { if (vm.barsHidden) vm.toggleBars() } },
                        contentAlignment = Alignment.Center,
                    ) {
                        // its glyph is drawn wider than it is tall: 50 units shown 36.7 by 32
                        androidx.compose.foundation.Image(
                            androidx.compose.ui.graphics.vector.rememberVectorPainter(PcIcons.FullScreen),
                            contentDescription = "Show the interface",
                            contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
                            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Pc.SideGlyph),
                            modifier = Modifier.offset(y = 0.3.dp).requiredSize(36.7.dp, 32.dp),
                        )
                    }
                }
                // a slider's panel kept up goes with the next touch anywhere else
                if (vm.sliderPanelKept && vm.sliderPanel != null) {
                    Box(
                        Modifier.fillMaxSize().pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown().consume()
                                vm.sliderPanel = null
                                vm.sliderPanelKept = false
                            }
                        },
                    )
                }
                
                CropOverlay(vm)
                if (vm.textInfo != null) {
                    TextEditor(vm)
                }

                if (barsShown > 0f) {
                    // the top bar slides up off the screen and the side bar out to its side as they fade
                    val fade = Modifier.graphicsLayer { alpha = barsShown }
                    val up = Modifier.graphicsLayer { translationY = -size.height * (1f - barsShown) }
                    val aside = Modifier.graphicsLayer { translationX = size.width * (1f - barsShown) * if (vm.rightHanded) 1f else -1f }
                    TopBar(vm, Modifier.align(Alignment.TopCenter).then(up).then(fade))
                    val sideBar = Pc.sideBarFit(maxHeight)
                    // a mode taking the screen slides it off its edge, and back when it ends
                    androidx.compose.animation.AnimatedVisibility(
                        vm.showSideBar && !vm.transforming && !vm.selecting && !vm.guideEditing && !vm.lightingStudioOpen && vm.cropRect == null && vm.textInfo == null &&
                            vm.opacityLayer == null &&
                            (vm.adjustment == null || vm.adjustPencil),
                        Modifier.align(if (vm.rightHanded) Alignment.TopEnd else Alignment.TopStart).offset(y = sideBar.top),
                        enter = Motion.sideBarIn(vm.rightHanded),
                        exit = Motion.sideBarOut(vm.rightHanded),
                    ) {
                        SideBar(vm, aside.then(fade), right = vm.rightHanded, trackHeight = sideBar.track, shown = barsShown)
                    }
                }
                NoticeBand(vm)
                DropBandUi(vm)
                // a full-screen page covers the timeline, as it covers the canvas; the panels open over it
                val pageOver = vm.canvasInfoOpen || vm.gestureControlsOpen || vm.cropRect != null || vm.timeLapseReplaying ||
                    vm.animatedExport != null || vm.modelAnimatedExport != null
                if (!vm.barsHidden && !pageOver) AnimationBar(vm)
                // the bottom toolbars rise from below the screen, and drop away
                androidx.compose.animation.AnimatedVisibility(
                    vm.transforming && !vm.barsHidden,
                    Modifier.align(Alignment.BottomCenter),
                    enter = Motion.toolbarIn(),
                    exit = Motion.toolbarOut(),
                ) { TransformToolbar(vm, maxWidth) }
                BrushCursor(vm)
                // the Reference window floats over the bars and the canvas's own marks; the panels,
                // menus and pages opened later come over it
                ReferenceWindow(vm)
                // each panel hangs from its button: colour, layers, then the tool that opened the library;
                // it grows out of its arrow as it opens and fades as it closes
                PanelPresence(vm.panel, Panel.NONE, fading = vm.panelFading, onFaded = { vm.panelFading = false }) { shown, alpha, scale, origin ->
                    val (width, button) = when (shown) {
                        Panel.LAYERS -> (if (vm.backgroundPicking) 376.dp else 384.dp) to 1
                        Panel.COLOR -> 376.dp to 0
                        Panel.BRUSHES -> 440.dp to when (vm.tool) {
                            ToolKind.ERASE -> 3
                            ToolKind.SMUDGE -> 4
                            ToolKind.BLUR -> 5
                            else -> 6
                        }
                        Panel.SPECIAL_PEN -> 250.dp to 2
                        Panel.SHAPE_TOOL -> 320.dp to 0
                        Panel.ACTIONS -> 390.dp to 1
                        Panel.ADJUSTMENTS -> 330.dp to 2
                        Panel.NONE -> 0.dp to 0
                    }
                    val fromLeft = shown == Panel.SHAPE_TOOL || shown == Panel.ACTIONS || shown == Panel.ADJUSTMENTS
                    val buttonX = if (fromLeft) Pc.actionCentre(button, maxWidth) else maxWidth - Pc.toolCentreFromRight(button, maxWidth)
                    // panels keep clear of the side bar, on whichever side it is
                    val floatPadding = 12.dp
                    val clear = if (vm.showSideBar) Pc.SideBarWidth + floatPadding + Pc.PopoverGap else Pc.PopoverGap
                    val place = if (vm.rightHanded) popoverPlace(width, buttonX, maxWidth, minRight = clear) else popoverPlace(width, buttonX, maxWidth, clear)
                    val pivot = with(androidx.compose.ui.platform.LocalDensity.current) {
                        origin + androidx.compose.ui.geometry.Offset((place.left + place.arrowX).toPx(), topBarHeight.toPx())
                    }
                    val at = Modifier
                        .zIndex(if (shown == Panel.COLOR) 5f else 1f)
                        .offset(x = place.left, y = topBarHeight)
                        .graphicsLayer {
                            this.alpha = alpha
                            scaleX = scale
                            scaleY = scale
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(place.arrowX / width, 0f)
                        }
                        .then(if (vm.panel == Panel.NONE) Modifier.takingNoTouches() else Modifier)
                    ProvidePanelLook(PanelLook(alpha, scale, pivot)) {
                        when (shown) {
                            Panel.LAYERS -> if (vm.backgroundPicking) {
                                ColorPanel(vm, maxHeight, at, background = true)
                                // closed any way at all, the colour is kept
                                androidx.compose.runtime.DisposableEffect(Unit) { onDispose { vm.endBackgroundPick() } }
                            } else {
                                LayersPanel(vm, at.heightIn(max = maxHeight - topBarHeight - Pc.PopoverGap))
                            }
                            Panel.COLOR -> ColorPanel(vm, maxHeight, at)
                            Panel.BRUSHES -> BrushLibrary(vm, at.height(maxHeight - topBarHeight - 25.dp))
                            // ending 25 above the screen's edge, their rows scrolling (as measured)
                            Panel.ACTIONS -> ActionsPanel(vm, at.heightIn(max = maxHeight - topBarHeight - 25.dp))
                            Panel.ADJUSTMENTS -> AdjustmentsPanel(vm, at.heightIn(max = maxHeight - topBarHeight - 25.dp))
                            Panel.SPECIAL_PEN -> SpecialPenPanel(vm, at)
                            Panel.SHAPE_TOOL -> ShapeToolPanel(vm, at.heightIn(max = maxHeight - topBarHeight - 25.dp))
                            Panel.NONE -> Unit
                        }
                    }
                }
                if (vm.partsSeparationLayerId != null) {
            val bitmap = vm.partsPreviewBitmap
            val rect = vm.partsPreviewRect
            if (bitmap != null && rect != null) {
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                    drawIntoCanvas { canvas ->
                        val m = vm.viewMatrix
                        val matrix = android.graphics.Matrix().apply {
                            setValues(floatArrayOf(
                                m[0], m[2], m[4],
                                m[1], m[3], m[5],
                                0f, 0f, 1f
                            ))
                            preTranslate(rect.left, rect.top)
                            preScale(rect.width() / bitmap.width.toFloat(), rect.height() / bitmap.height.toFloat())
                        }
                        val paint = android.graphics.Paint().apply {
                            isFilterBitmap = false // keep it crisp
                        }
                        canvas.nativeCanvas.drawBitmap(bitmap, matrix, paint)
                    }
                }
            }
        }
        if (vm.specialPenPath.isNotEmpty()) {
                    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                        val path = androidx.compose.ui.graphics.Path()
                        val points = vm.specialPenPath
                        if (points.size >= 2) {
                            path.moveTo(points[0], points[1])
                            for (i in 2 until points.size step 2) {
                                path.lineTo(points[i], points[i+1])
                            }
                            path.close()
                            drawPath(path, color = androidx.compose.ui.graphics.Color.Black, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()), alpha = 0.5f)
                            drawPath(path, color = androidx.compose.ui.graphics.Color.White, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 10f))), alpha = 0.5f)
                        }
                    }
                }
                // the colour panel dragged out by its grabber: a window over the canvas until closed
                if (vm.floatingColorsAt != null) {
                    Box(Modifier.fillMaxSize().zIndex(5f)) {
                        FloatingColors(vm, this@BoxWithConstraints.maxWidth, this@BoxWithConstraints.maxHeight)
                    }
                } else {
                    FloatingColors(vm, maxWidth, maxHeight)
                }
                if (vm.transforming && !vm.barsHidden) {
                    TransformPopover(vm, maxWidth, maxHeight)
                    TransformNumeric(vm)
                }
                if (vm.sliderNumeric != null) {
                    SliderNumericUi(vm)
                }
                if (vm.repeaterNumeric != null) {
                    RepeaterNumericUi(vm)
                }
                TouchCompanion(vm)

                RasterizePrompt(vm)
                vm.animatedExport?.let { AnimatedExport(vm, it) }
                vm.modelAnimatedExport?.let { ModelAnimatedExport(vm, it) }
                // full-screen pages slide up over everything, and back down
                androidx.compose.animation.AnimatedVisibility(
                    vm.canvasInfoOpen,
                    enter = androidx.compose.animation.slideInVertically(Motion.studioIn()) { it },
                    exit = androidx.compose.animation.slideOutVertically(Motion.studioOut()) { it },
                ) { Box(Modifier.fillMaxSize()) { CanvasInfo(vm) } }
                androidx.compose.animation.AnimatedVisibility(
                    vm.gestureControlsOpen,
                    enter = androidx.compose.animation.slideInVertically(Motion.studioIn()) { it },
                    exit = androidx.compose.animation.slideOutVertically(Motion.studioOut()) { it },
                ) { Box(Modifier.fillMaxSize()) { GestureControls(vm) } }
                ModelPicture(vm)
                BlockedDialog(vm)
                ModelWarningsAlert(vm)
                SharedLayerAlert(vm)
                PluginOfferAlert(vm)
                // a fill a plugin is finishing: nothing is touched until it is done
                if (vm.fillFinishing || vm.partsSeparationBusy) {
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
                // the gallery zooming into the artwork as it opens, over everything
                ZoomingGallery(vm, overlay = true)
                if (vm.adjustment == Adjustment.CLONE) ClonePuck(vm)
                if (vm.adjustment == Adjustment.PERSPECTIVE_BLUR) PerspectivePuck(vm)
                if (vm.recoloring) RecolorReticle(vm)
                QuickShapeHandles(vm)
                CopyPastePanel(vm)
                QuickMenu(vm)
                LayerChoice(vm)
                if (!vm.barsHidden) QuickShapeBar(vm, Modifier.offset(y = topBarHeight))
                if (vm.opacityLayer != null && !vm.barsHidden) LayerOpacityBar(vm, Modifier.offset(y = topBarHeight))
                if (vm.adjustment != null && !vm.barsHidden) {
                    AdjustmentBar(vm, Modifier.offset(y = topBarHeight))
                    AdjustModes(vm, Modifier.align(Alignment.TopCenter).offset(y = topBarHeight + 52.dp))
                    AdjustmentMenu(vm, maxWidth, maxHeight)
                }
                // the adjustment's own panel rises from below the screen, and drops away
                val bottomPanel = vm.adjustment?.takeIf { !vm.barsHidden && it in BottomPanels }
                val shownPanel = androidx.compose.runtime.remember { arrayOfNulls<Adjustment>(1) }
                if (bottomPanel != null) shownPanel[0] = bottomPanel
                androidx.compose.animation.AnimatedVisibility(
                    bottomPanel != null,
                    Modifier.align(Alignment.BottomCenter),
                    enter = Motion.toolbarIn(),
                    exit = Motion.toolbarOut(),
                ) {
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
                            Adjustment.DROP_SHADOW -> DropShadowPanel(vm, Modifier)
                            Adjustment.LONG_SHADOW -> LongShadowPanel(vm, Modifier)
                            Adjustment.THRESHOLD -> ThresholdPanel(vm, Modifier)
                            Adjustment.REPEATER -> RepeaterPanel(vm, Modifier)
                            else -> Unit
                        }
                    }
                }
                androidx.compose.animation.AnimatedVisibility(
                    vm.recoloring && !vm.barsHidden,
                    Modifier.align(Alignment.BottomCenter),
                    enter = Motion.toolbarIn(),
                    exit = Motion.toolbarOut(),
                ) { RecolorPanel(vm, Modifier) }
                androidx.compose.animation.AnimatedVisibility(
                    vm.partsSeparationLayerId != null,
                    Modifier.align(Alignment.BottomCenter),
                    enter = Motion.toolbarIn(),
                    exit = Motion.toolbarOut(),
                ) { PartsSeparationPanel(vm, Modifier) }
                androidx.compose.animation.AnimatedVisibility(
                    vm.selecting && !vm.barsHidden,
                    Modifier.align(Alignment.BottomCenter),
                    enter = Motion.toolbarIn(),
                    exit = Motion.toolbarOut(),
                ) { SelectionToolbar(vm, maxWidth) }
                if (vm.selecting && !vm.barsHidden) {
                    SelectionPopover(vm, maxWidth, maxHeight)
                }
                GuideEditor(vm)
                LightingStudio(vm)
                BrushStudio(vm)
                PadMenu(vm, maxWidth)
                // a colour dragged out goes over everything
                DropDot(vm)
            }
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
                CanvasViewModel.Blocked.LOCKED -> "Layer is locked"
                CanvasViewModel.Blocked.HIDDEN -> "Layer is hidden"
                CanvasViewModel.Blocked.EMPTY_GROUP -> "Group is empty"
                CanvasViewModel.Blocked.MESH_HIDDEN -> "Mesh is hidden"
                CanvasViewModel.Blocked.MESH_LOCKED -> "Mesh is locked"
                CanvasViewModel.Blocked.GROUP_HIDDEN -> "Group is hidden"
                CanvasViewModel.Blocked.GROUP -> "Group is selected"
            }
        },
        message = { (w, l) ->
            when (w) {
                CanvasViewModel.Blocked.LOCKED -> "“${l.name}” can't be changed while it is locked."
                CanvasViewModel.Blocked.HIDDEN, CanvasViewModel.Blocked.GROUP_HIDDEN -> hiddenMessage(l.name, vm.blockedBy)
                CanvasViewModel.Blocked.EMPTY_GROUP -> "“${l.name}” holds no layers to change."
                CanvasViewModel.Blocked.GROUP -> "“${l.name}” is a group: choose one of its layers to paint on."
                CanvasViewModel.Blocked.MESH_HIDDEN -> "“${vm.meantMeshName()}” can't be painted while it is hidden."
                CanvasViewModel.Blocked.MESH_LOCKED -> "“${vm.meantMeshName()}” can't be painted while it is locked."
            }
        },
        action = "Open Layers",
        onCancel = { vm.answerBlocked(fix = false, openLayers = false) },
        onAction = { vm.answerBlocked(fix = false, openLayers = true) },
        icon = when (why) {
            CanvasViewModel.Blocked.LOCKED, CanvasViewModel.Blocked.MESH_LOCKED -> PcIcons.PageLocked
            CanvasViewModel.Blocked.HIDDEN, CanvasViewModel.Blocked.MESH_HIDDEN, CanvasViewModel.Blocked.GROUP_HIDDEN -> PcIcons.EyeStruck
            else -> PcIcons.Folder
        },
        destructive = false,
        extra = when (why) {
            CanvasViewModel.Blocked.LOCKED, CanvasViewModel.Blocked.MESH_LOCKED -> "Unlock"
            CanvasViewModel.Blocked.HIDDEN, CanvasViewModel.Blocked.MESH_HIDDEN, CanvasViewModel.Blocked.GROUP_HIDDEN -> "Show"
            else -> null
        },
        onExtra = { vm.answerBlocked(fix = true, openLayers = false) },
    )
}

/** Why layer or group [name], which would hide a change, takes none, by what hides it ([by]). */
private fun hiddenMessage(name: String, by: io.github.artcraftandroid.procraft.core.HiddenBy?): String =
    "“$name” can't be changed while " + when (by) {
        io.github.artcraftandroid.procraft.core.HiddenBy.MASK_LAYER -> "its layer is hidden."
        io.github.artcraftandroid.procraft.core.HiddenBy.GROUP -> "its group is hidden."
        io.github.artcraftandroid.procraft.core.HiddenBy.INSIDE -> "a layer in it is hidden."
        io.github.artcraftandroid.procraft.core.HiddenBy.SOLO -> "another layer is shown alone."
        io.github.artcraftandroid.procraft.core.HiddenBy.ITSELF, null -> "it is hidden."
    }

/** A layer a texture set's meshes share is about to go from all of them. */
@Composable
internal fun SharedLayerAlert(vm: CanvasViewModel) {
    Alert(
        vm.deletingShared,
        title = { "Delete shared layer?" },
        message = { "“${it.name}” is on every mesh of this texture set." },
        action = "Delete",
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
        title = { "Unsupported model features" },
        message = { w -> "Painting on this model may not go as expected because of:\n" + w.joinToString("\n") },
        action = "OK",
        onCancel = { vm.modelWarnings = emptyList() },
        onAction = { vm.modelWarnings = emptyList() },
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
    val topBarHeight = Pc.BarHeight + WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(
        Modifier
            .offset(y = topBarHeight)
            .fillMaxWidth()
            .height(24.dp)
            .clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 13.sp,
            maxLines = 1,
            style = androidx.compose.ui.text.TextStyle(
                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                shadow = androidx.compose.ui.graphics.Shadow(
                    color = Color(0xCC000000),
                    offset = androidx.compose.ui.geometry.Offset(0f, 1f),
                    blurRadius = 4f,
                ),
            ),
            modifier = Modifier
                .offset {
                    androidx.compose.ui.unit.IntOffset(
                        0,
                        kotlin.math.round(-(1f - shown.value) * 24.dp.toPx()).toInt(),
                    )
                }
                .graphicsLayer { alpha = shown.value },
        )
    }
}

@Composable
fun SpecialPenPanel(vm: CanvasViewModel, modifier: Modifier) {
    androidx.compose.foundation.layout.Column(
        modifier
            .background(androidx.compose.ui.graphics.Color(0xFF2C2C2E), shape = RoundedCornerShape(12.dp))
            .padding(8.dp)
            .width(234.dp)
    ) {
        val modes = listOf<Pair<io.github.artcraftandroid.procraft.core.SpecialPenMode, String>>(
            io.github.artcraftandroid.procraft.core.SpecialPenMode.LASSO_FILL to "Lasso Fill",
            io.github.artcraftandroid.procraft.core.SpecialPenMode.LASSO_BUCKET to "Lasso Bucket",
            io.github.artcraftandroid.procraft.core.SpecialPenMode.LASSO_ERASER to "Lasso Eraser",
            io.github.artcraftandroid.procraft.core.SpecialPenMode.BUCKET_ERASER to "Bucket Eraser"
        )
        for (item in modes) {
            val mode = item.first
            val label = item.second
            val selected = vm.specialPenMode == mode
            androidx.compose.foundation.layout.Row(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .background(
                        if (selected) androidx.compose.ui.graphics.Color(0xFF007AFF) else androidx.compose.ui.graphics.Color.Transparent,
                        RoundedCornerShape(8.dp)
                    )
                    .clickable { vm.selectSpecialPenMode(mode) }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label, 
                    color = androidx.compose.ui.graphics.Color.White, 
                    fontSize = 17.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium
                )
            }
        }
    }
}

@Composable
fun ShapeToolPanel(vm: CanvasViewModel, modifier: Modifier) {
    Popover(320.dp, modifier) {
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
                        val selected = vm.shapeToolKind == kind
                        Box(
                            Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) Pc.Accent else Pc.ActionsGroup)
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
                            Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(Pc.ActionsGroup).clickable { vm.changeShapeToolSides(vm.shapeToolSides - 1) },
                            contentAlignment = Alignment.Center,
                        ) { Text("-", color = Pc.ActionsRow, fontSize = 18.sp) }
                        Box(
                            Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(Pc.ActionsGroup).clickable { vm.changeShapeToolSides(vm.shapeToolSides + 1) },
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
                            Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(Pc.ActionsGroup).clickable { vm.changeShapeToolCornerRadius(vm.shapeToolCornerRadius - 0.1f) },
                            contentAlignment = Alignment.Center,
                        ) { Text("-", color = Pc.ActionsRow, fontSize = 18.sp) }
                        Box(
                            Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(Pc.ActionsGroup).clickable { vm.changeShapeToolCornerRadius(vm.shapeToolCornerRadius + 0.1f) },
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
                            Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(Pc.ActionsGroup).clickable { vm.changeShapeToolInnerRatio(vm.shapeToolInnerRatio - 0.05f) },
                            contentAlignment = Alignment.Center,
                        ) { Text("-", color = Pc.ActionsRow, fontSize = 18.sp) }
                        Box(
                            Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(Pc.ActionsGroup).clickable { vm.changeShapeToolInnerRatio(vm.shapeToolInnerRatio + 0.05f) },
                            contentAlignment = Alignment.Center,
                        ) { Text("+", color = Pc.ActionsRow, fontSize = 18.sp) }
                    }
                }
            }
        }
    }
}
