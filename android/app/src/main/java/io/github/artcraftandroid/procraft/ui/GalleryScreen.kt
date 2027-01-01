package io.github.artcraftandroid.procraft.ui
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.layout
import io.github.artcraftandroid.procraft.core.RustSidebarSpring
import kotlin.math.abs
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.zIndex
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.Stable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.animation.core.CubicBezierEasing
import android.graphics.RenderEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.nativeCanvas
import java.text.DateFormat
import java.util.Date
import org.json.JSONObject

import androidx.compose.foundation.layout.Spacer

import androidx.core.graphics.createBitmap

import io.github.artcraftandroid.procraft.tr
import androidx.compose.animation.togetherWith
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.activity.compose.BackHandler
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Canvas
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.gallery.Artwork
import io.github.artcraftandroid.procraft.gallery.GalleryEntry
import io.github.artcraftandroid.procraft.gallery.CanvasPreset
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import io.github.artcraftandroid.procraft.core.GalleryAction

/**
 * A gallery cell's sizes: its pitch both ways (the screen's width over the columns, three upright
 * and four on its side, two on a phone: [galleryColumns]), the content's width (40 less) and the
 * thumbnail box's height (82 less).
 */
private data class CellSize(val pitch: Dp, val width: Dp, val thumb: Dp)

private fun cellSize(screenWidth: Dp, columns: Int): CellSize {
    val pitch = screenWidth / columns
    return CellSize(pitch, pitch - 40.dp, pitch - 82.dp)
}

private val LocalCell = androidx.compose.runtime.staticCompositionLocalOf { cellSize(747.dp, 3) }
private val NewCanvasWidth = 347.dp


/** The gallery: every artwork as a thumbnail; + makes a new canvas. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GalleryScreen(vm: CanvasViewModel) {
    if (vm.bottomInterface) {
        IbisCraftShell(vm)
        return
    }
    var newCanvas by remember { mutableStateOf(false) }
    // where each stack's cell is (window pixels), for its artworks to fly out of as it opens
    val stackCellAt = vm.stackCellAt
    var renaming by remember { mutableStateOf<Artwork?>(null) }
    // a stack renamed as an artwork is: its name tapped
    var renamingStack by remember { mutableStateOf<io.github.artcraftandroid.procraft.gallery.Stack?>(null) }
    // the app's name tapped: what it is and its version, over the gallery
    var about by remember { mutableStateOf(false) }
    var defaultSignatureOpen by remember { mutableStateOf(false) }
    var sidebarSection by remember { mutableStateOf<GallerySection>(GallerySection.OnDevice) }
    var searchQuery by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(GallerySortMode.CUSTOM) }
    var sortOpen by remember { mutableStateOf(false) }
    var stackTreeOpen by remember { mutableStateOf(false) }
    var batchTagOpen by remember { mutableStateOf(false) }
    var moveMenuOpen by remember { mutableStateOf(false) }
    var createTagOpen by remember { mutableStateOf(false) }
    var storageRefreshTick by remember { mutableIntStateOf(0) }
    // Gallery Recovery's card: how far its pie has come while it shows, and whether it is done
    var recovery by remember { mutableStateOf<Float?>(null) }
    var recovered by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Artwork?>(null) }
    var deletingTag by remember { mutableStateOf<GalleryTag?>(null) }
    // the artwork (by folder) whose actions a swipe left is showing
    var swiped by remember { mutableStateOf<String?>(null) }
    // a drag in the gallery: the artwork dragged, and the cell it would be stacked onto (by folder);
    // where it can go, and the way back out of a stack lit while it rests there
    var draggingDirs by remember { mutableStateOf<Set<String>>(emptySet()) }
    var dropOnto by remember { mutableStateOf<String?>(null) }
    val dropPlaces = remember { DropPlaces() }
    var backLit by remember { mutableStateOf(false) }
    // Select: the artworks and stacks picked, by folder
    var selecting by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
    var moreOpen by remember { mutableStateOf(false) }
    // Share's formats, open for these artworks
    var sharing by remember { mutableStateOf<GalleryShare?>(null) }
    // artworks waiting for their PDF's quality (several go into one, named as the share says)
    var pdfFor by remember { mutableStateOf<GalleryShare?>(null) }
    // a stack swiped to, asked about deleting
    var deletingStack by remember { mutableStateOf<io.github.artcraftandroid.procraft.gallery.Stack?>(null) }
    // what Select's Delete is asking about
    var deletingSelected by remember { mutableStateOf<io.github.artcraftandroid.procraft.gallery.Pick?>(null) }
    var previewing by remember { mutableStateOf<List<Artwork>?>(null) }
    // which of them Preview starts on
    var previewFrom by remember { mutableIntStateOf(0) }
    // an artwork two fingers are spreading open into Preview
    var opening by remember { mutableStateOf<PinchOpening?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val tagStore = remember(context) { GalleryTagStore(context) }
    BackHandler(enabled = vm.screen == io.github.artcraftandroid.procraft.canvas.Screen.GALLERY && (createTagOpen || stackTreeOpen || batchTagOpen || moveMenuOpen || sortOpen || sidebarSection != GallerySection.OnDevice || searchQuery.isNotEmpty())) {
        when {
            createTagOpen -> createTagOpen = false
            stackTreeOpen -> stackTreeOpen = false
            batchTagOpen -> batchTagOpen = false
            moveMenuOpen -> moveMenuOpen = false
            sortOpen -> sortOpen = false
            searchQuery.isNotEmpty() -> searchQuery = ""
            else -> sidebarSection = GallerySection.OnDevice
        }
    }
    // what Select's actions act on now (the shared core's rules; nested stacking allowed)
    fun picked() = vm.store.pick(vm.galleryEntries, selected, false)

    // several shared as one PDF are named after the stack open, or the one stack picked alone
    fun shareName(p: io.github.artcraftandroid.procraft.gallery.Pick) =
        (p.entries.singleOrNull() as? io.github.artcraftandroid.procraft.gallery.Stack)?.name ?: galleryShareName(vm.openStack?.name)
    fun endSelecting() {
        selecting = false
        selected.clear()
        moreOpen = false
        batchTagOpen = false
        moveMenuOpen = false
    }
    // several at once, as a model's material file and images come with it
    val importFile = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.importFiles(uris)
    }
    val photo = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(vm::newFromPicture)
    }
    if (vm.screen == io.github.artcraftandroid.procraft.canvas.Screen.GALLERY && vm.openStack != null && !selecting) BackHandler { vm.popStack() }
    // the band kept clear of the status bar and camera in the gallery's own colour
    if (vm.screen == io.github.artcraftandroid.procraft.canvas.Screen.GALLERY) ClearBandShows(Pc.GalleryBackground)
    ProvideHoldDragMenu {
    ProvideLiquidMorphHost {
    val galleryLayer = rememberGraphicsLayer()
    val galleryGlassBackdrop = remember(galleryLayer) { GalleryGlassBackdrop(galleryLayer) }
    CompositionLocalProvider(LocalGalleryGlassBackdrop provides galleryGlassBackdrop) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Pc.GalleryBackground).onGloballyPositioned { GalleryCoordSpace.rootRef = java.lang.ref.WeakReference(it) }) {
        val fullWidth = maxWidth
        val fullHeight = maxHeight
        val isTabletLayout = fullWidth >= 680.dp
        val sidebarCtx = androidx.compose.ui.platform.LocalContext.current
        val sidebarPrefs = remember(sidebarCtx) {
            sidebarCtx.getSharedPreferences("gallery_pro6_ui", android.content.Context.MODE_PRIVATE)
        }
        var sidebarOpen by remember(sidebarPrefs) {
            mutableStateOf(
                if (sidebarPrefs.contains("sidebar_open")) {
                    sidebarPrefs.getBoolean("sidebar_open", fullWidth >= 760.dp)
                } else {
                    fullWidth >= 760.dp
                },
            )
        }
        val sidebarAnim = remember { SidebarAnimState(if (sidebarOpen) 1f else 0f) }
        val sidebarSpring = remember { RustSidebarSpring(if (sidebarOpen) 1f else 0f) }
        val sidebarStartPRef = remember { floatArrayOf(if (sidebarOpen) 1f else 0f) }
        val lastGalleryOriginRef = remember { arrayOf(Offset.Zero) }
        fun setSidebarOpen(open: Boolean) {
            if (sidebarOpen == open && sidebarPrefs.contains("sidebar_open")) return
            sidebarStartPRef[0] = sidebarAnim.progress.coerceIn(0f, 1f)
            sidebarAnim.animating = true
            sidebarOpen = open
            sidebarPrefs.edit().putBoolean("sidebar_open", open).commit()
        }
        val sidebarSettled = !sidebarAnim.animating &&
            kotlin.math.abs(sidebarAnim.progress - (if (sidebarOpen) 1f else 0f)) < 0.002f
        LaunchedEffect(sidebarOpen, isTabletLayout) {
            val target = if (sidebarOpen) 1f else 0f
            if (kotlin.math.abs(sidebarSpring.value() - target) < 0.0005f) {
                sidebarAnim.progress = sidebarSpring.snap(target)
                sidebarStartPRef[0] = target
                sidebarAnim.animating = false
                return@LaunchedEffect
            }
            val pace = coroutineContext[androidx.compose.ui.MotionDurationScale]?.scaleFactor ?: 1f
            if (pace <= 0.01f) {
                sidebarAnim.progress = sidebarSpring.snap(target)
                sidebarStartPRef[0] = target
                sidebarAnim.animating = false
                return@LaunchedEffect
            }
            val paceDiv = pace.coerceIn(0.25f, 4f)
            sidebarAnim.animating = true
            var completed = false
            try {
                var lastNs = androidx.compose.runtime.withFrameNanos { it }
                val startNs = lastNs
                var frames = 0
                var maxGapNs = 0L
                while (true) {
                    val nowNs = androidx.compose.runtime.withFrameNanos { it }
                    val gapNs = (nowNs - lastNs).coerceAtLeast(0L)
                    if (gapNs > maxGapNs) maxGapNs = gapNs
                    frames++
                    val rawDt = gapNs / 1_000_000_000f
                    lastNs = nowNs
                    val dt = (rawDt / paceDiv).coerceIn(0.001f, 0.033f)
                    val step = sidebarSpring.step(target, dt)
                    sidebarAnim.progress = step.pos
                    if (step.settled) break
                }
                completed = true
                val totalMs = (lastNs - startNs) / 1_000_000L
                val avgMs = totalMs / frames.coerceAtLeast(1)
                io.github.artcraftandroid.procraft.AppLog.w(
                    "sidebar_perf",
                    "open=$sidebarOpen frames=$frames maxGap=${maxGapNs / 1_000_000L}ms avg=${avgMs}ms total=${totalMs}ms",
                )
            } finally {
                if (completed) {
                    sidebarStartPRef[0] = target
                    sidebarAnim.animating = false
                }
            }
        }
        val deviceLabel = remember(isTabletLayout) { detectDeviceLocationLabel(isTabletLayout) }
        val pushSidebarWidth = if (sidebarOpen && isTabletLayout) PRO6_SIDEBAR_WIDTH else 0.dp
        val screenWidth = (fullWidth - pushSidebarWidth).coerceAtLeast(320.dp)
        val gridLayoutWidth = if (isTabletLayout) fullWidth else screenWidth
        val screenHeight = fullHeight

        val storageItems by produceState<List<ProjectStorageItem>>(
            initialValue = emptyList(),
            vm.galleryVersion,
            vm.diskCacheUsedBytes,
            storageRefreshTick,
        ) {
            value = withContext(Dispatchers.IO) {
                val snapshot = vm.store.list()
                scanProjectStorage(snapshot, vm.diskCacheDir)
            }
        }
        val sizeByFolder = remember(storageItems) { storageItems.associate { it.artwork.dir.name to it.totalBytes } }
        val allArtworkFolders = remember(storageItems) { storageItems.map { it.artwork.dir.name }.toSet() }
        val totalProjectBytes = remember(storageItems) { storageItems.sumOf { it.totalBytes } }
        val allStackNodes by produceState<List<StackTreeNode>>(
            initialValue = emptyList(),
            vm.galleryVersion,
            moveMenuOpen,
        ) {
            value = withContext(Dispatchers.IO) { scanAllStacksTree(vm.store) }
        }
        val tagVer = tagStore.version
        val displayedEntries = remember(vm.galleryEntries, vm.openStack, sidebarSection, searchQuery, sortMode, sizeByFolder, vm.galleryVersion, tagVer) {
            filterAndSortGalleryEntries(
                entries = vm.galleryEntries,
                inStack = vm.openStack != null,
                section = sidebarSection,
                query = searchQuery,
                sortMode = sortMode,
                tagStore = tagStore,
                sizeByFolder = sizeByFolder,
            )
        }
        vm.windowPx = IntSize(constraints.maxWidth, constraints.maxHeight)
        PreviewCache.configure(vm.diskCacheDir, vm.diskCacheEnabled)
        LaunchedEffect(vm.artworks, vm.galleryVersion, vm.diskCacheEnabled) {
            if (!vm.diskCacheEnabled) return@LaunchedEffect
            kotlinx.coroutines.delay(400)
            val list = vm.artworks.take(8)
            for (art in list) {
                if (vm.opening || vm.session != null) break
                if (art.width > 0 && art.height > 0 && maxOf(art.width, art.height) <= 512) continue
                withContext(Dispatchers.IO) {
                    if (!vm.opening && vm.session == null) PreviewCache.readDisk(art)
                }
            }
        }
        // out of focus while an artwork is being renamed
        val blurActive = renaming != null || renamingStack != null || about || previewing != null || opening != null
        val blur by androidx.compose.animation.core.animateDpAsState(
            if (blurActive) 22.dp else 0.dp,
            if (blurActive) tween(260) else tween(160),
            label = "blur",
        )
        // the shared core's columns: by the way the screen is turned, or in a narrow window by its width
        val columns = io.github.artcraftandroid.procraft.core.galleryColumns(gridLayoutWidth.value, gridLayoutWidth > screenHeight).toInt()
        val dropCell = cellSize(gridLayoutWidth, columns)
        // the title row laid out for the window (the shared core's rules): the buttons that fit,
        // the rest under More, and the title on one line, shrunk to fit beside them
        val titleText = vm.openStack?.name ?: tr("ProCraft")
        val titleStyle = androidx.compose.material3.LocalTextStyle.current.merge(androidx.compose.ui.text.TextStyle(fontSize = 36.sp, fontWeight = FontWeight.Bold))
        val titleMeasurer = androidx.compose.ui.text.rememberTextMeasurer()
        val titleSize = remember(titleText, titleStyle) { titleMeasurer.measure(titleText, titleStyle, softWrap = false, maxLines = 1).size }
        val headerDensity = LocalDensity.current
        val headerConfig = androidx.compose.ui.platform.LocalConfiguration.current
        val inStackNow = vm.openStack != null
        val isLandNow = headerConfig.screenWidthDp > headerConfig.screenHeightDp
        val normalFit = remember(screenWidth.value, titleSize.width, headerDensity.density, isLandNow, inStackNow) {
            io.github.artcraftandroid.procraft.core.galleryHeaderFit(
                screenWidth.value,
                if (inStackNow) 60f else 32f,
                with(headerDensity) { titleSize.width.toDp().value },
                false,
                isLandNow,
                inStackNow,
            )
        }
        val selectFit = remember(screenWidth.value, titleSize.width, headerDensity.density, isLandNow, inStackNow) {
            io.github.artcraftandroid.procraft.core.galleryHeaderFit(
                screenWidth.value,
                32f,
                with(headerDensity) { titleSize.width.toDp().value },
                true,
                isLandNow,
                inStackNow,
            )
        }
        val fit = if (selecting) selectFit else normalFit
        val titleHeight = with(headerDensity) { titleSize.height.toDp() }
        // a cutout over the title or the buttons (a camera's, on an upright phone): the title row and all
        // under it go down below it, the menus hanging from the row with it
        val cutouts = rememberCutouts(LocalClearance.current)
        val headerDrop = galleryHeaderDrop(
            cutouts,
            if (vm.openStack != null && !selecting) 60f else 32f,
            minOf(with(headerDensity) { titleSize.width.toDp().value } * fit.titleScale, fit.titleRoom),
            fit.capsuleLeft,
            fit.capsuleWidth,
        ).dp
        // the middle of More in the title row, for its list to hang from
        val moreCentre = fit.capsuleLeft.dp + fit.buttons.takeWhile { it.action != GalleryAction.MORE }.sumOf { it.width.toDouble() }.toFloat().dp +
            (fit.buttons.firstOrNull { it.action == GalleryAction.MORE }?.width ?: 0f).dp / 2
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val headerTop = statusTop + headerDrop
        val gridTopPad = headerTop + 55.dp
        val galleryCoordsRef = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
        var galleryOrigin by remember { mutableStateOf(Offset.Zero) }
        val liveGalleryOrigin: () -> Offset = {
            galleryCoordsRef[0]?.takeIf { it.isAttached }?.positionInWindow() ?: galleryOrigin
        }
        var activeGrid by remember { mutableStateOf(vm.galleryGrid) }
        val scrollTick: () -> Int = {
            val g = activeGrid
            val sp = (sidebarAnim.progress * 1000f).roundToInt()
            (g.firstVisibleItemIndex * 100_000) + g.firstVisibleItemScrollOffset + (vm.galleryVersion * 7) + sp * 31 + (if (sidebarSettled) 1 else 0)
        }
        androidx.compose.runtime.SideEffect {
            galleryGlassBackdrop.originProvider = liveGalleryOrigin
            galleryGlassBackdrop.scrollTickProvider = scrollTick
        }
        val snapUiKey = "$sidebarSection|$sortMode|$searchQuery|${vm.openStack?.dir?.path}|${vm.galleryVersion}|$tagVer|${sidebarOpen && isTabletLayout}"
        androidx.compose.runtime.LaunchedEffect(sidebarSettled, sidebarOpen, isTabletLayout) {
            if (sidebarSettled) {
                GalleryCoordSpace.settledTick++
            }
        }
        androidx.compose.runtime.SideEffect {
            if (sidebarSettled) {
                if (vm.gallerySnapUiKey != snapUiKey) vm.gallerySnapUiKey = snapUiKey
                val liveP = galleryCoordsRef[0]?.takeIf { it.isAttached }?.positionInWindow() ?: lastGalleryOriginRef[0]
                if (galleryOrigin != liveP) galleryOrigin = liveP
            }
        }
        Box(
            Modifier.fillMaxSize()
                .then(if (blur > 0.dp) Modifier.blur(blur) else Modifier)
                .then(
                    Modifier.galleryDrop(
                        dropPlaces, displayedEntries, dropCell,
                        inStack = vm.openStack != null,
                        stacking = true,
                        onBack = { vm.popStack() },
                        onOpen = vm::showStack,
                        onBackLit = { backLit = it },
                        onOver = { dropOnto = it },
                        onEnded = {
                            draggingDirs = emptySet()
                            dropOnto = null
                        },
                        onMove = { movedList, to ->
                            vm.moveEntriesInGallery(movedList, to)
                        },
                        onTakeOut = { takenList ->
                            vm.takeOutOfStack(takenList)
                            if (selecting) selected.removeAll(takenList.map { it.dir.name }.toSet())
                        },
                        onStack = { draggedList, onto ->
                            vm.dropEntriesOnto(draggedList, onto)
                            if (selecting) selected.removeAll(draggedList.map { it.dir.name }.toSet())
                        },
                        onFiles = vm::importFiles,
                    ),
                ),
        ) {
            val galleryBg = Pc.GalleryBackground
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = if (isTabletLayout) sidebarAnim.progress.coerceIn(0f, 1f) else 0f
                        val sideW = PRO6_SIDEBAR_WIDTH.toPx()
                        val fullW = size.width.coerceAtLeast(1f)
                        val pushPx = sideW * p
                        val s = ((fullW - pushPx) / fullW).coerceIn(0.5f, 1f)
                        scaleX = s
                        scaleY = s
                        translationX = pushPx
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                        GalleryCoordSpace.contentScale = s
                    }
                    .then(
                        if (isTabletLayout && (sidebarOpen || sidebarAnim.animating)) {
                            Modifier.layout { measurable, constraints ->
                                val fullW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                                val sideW = PRO6_SIDEBAR_WIDTH.toPx()
                                val minScale = ((fullW - sideW) / fullW).coerceIn(0.5f, 1f)
                                val extH = kotlin.math.ceil(constraints.maxHeight / minScale).toInt().coerceAtLeast(constraints.maxHeight)
                                val placeable = measurable.measure(
                                    constraints.copy(minHeight = extH, maxHeight = extH),
                                )
                                layout(constraints.maxWidth, constraints.maxHeight) {
                                    placeable.placeRelative(0, 0)
                                }
                            }
                        } else {
                            Modifier
                        },
                    )
                    .onGloballyPositioned { coords ->
                        galleryCoordsRef[0] = coords
                        val p = coords.positionInWindow()
                        lastGalleryOriginRef[0] = p
                        if (sidebarSettled && galleryOrigin != p) galleryOrigin = p
                    }
                    .drawWithContent {
                        if (!sidebarSettled) {
                            drawContent()
                        } else {
                            galleryLayer.alpha = 1f
                            galleryLayer.record {
                                drawRect(galleryBg)
                                this@drawWithContent.drawContent()
                            }
                            drawLayer(galleryLayer)
                        }
                    },
            ) {
            // into a stack the gallery goes at once and the stack's artworks fly out of its cell to
            // their places; back out, they fly back into it as the gallery grows back into place
            // under them, fading in
            if (sidebarSection == GallerySection.AppStorage) {
                GalleryAppStorageView(
                    vm = vm,
                    items = storageItems,
                    tagStore = tagStore,
                    topPadding = gridTopPad,
                    onOpenArtwork = { vm.openArtwork(it) },
                    onDeleteArtwork = { deleting = it },
                    onOpenGestureControls = { vm.gestureControlsOpen = true },
                    onOpenDefaultSignature = { defaultSignatureOpen = true },
                    onRefreshStorage = {
                        vm.syncDiskCacheAsync()
                        storageRefreshTick++
                    },
                )
            } else if (sidebarSection == GallerySection.PhotosGallery) {
                GalleryMediaBrowserView(
                    searchQuery = searchQuery,
                    topPadding = gridTopPad,
                    screenWidth = gridLayoutWidth,
                    onPickPhoto = { uri -> vm.newFromPicture(uri) },
                    onPickPhotos = { uris -> if (uris.size == 1) vm.newFromPicture(uris[0]) else vm.importFiles(uris) },
                    onOpenSystemPicker = {
                        photo.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onGridReady = { activeGrid = it },
                )
            } else {
                val prevStackDepthRef = remember { intArrayOf(vm.stackPath.size) }
                val isPushNav = vm.stackPath.size > prevStackDepthRef[0]
                androidx.compose.runtime.SideEffect { prevStackDepthRef[0] = vm.stackPath.size }
                androidx.compose.animation.AnimatedContent(
                targetState = Triple(vm.openStack, vm.stackPath.size, displayedEntries),
                contentKey = { it.first?.dir?.path },
                transitionSpec = {
                    if (targetState.second > initialState.second) {
                        androidx.compose.animation.ContentTransform(
                            androidx.compose.animation.EnterTransition.None,
                            androidx.compose.animation.fadeOut(tween(140, easing = Motion.EaseOut)) +
                                androidx.compose.animation.scaleOut(tween(180, easing = Motion.EaseOut), targetScale = 1.04f),
                            targetContentZIndex = 1f,
                            sizeTransform = null,
                        )
                    } else {
                        androidx.compose.animation.ContentTransform(
                            androidx.compose.animation.fadeIn(Motion.stackPop()) +
                                androidx.compose.animation.scaleIn(Motion.stackPop(), initialScale = Motion.STACK_POP_SCALE),
                            androidx.compose.animation.ExitTransition.KeepUntilTransitionsFinished,
                            targetContentZIndex = -1f,
                            sizeTransform = null,
                        )
                    }
                },
                label = "stack",
            ) { (stack, depth, entries) ->
                // where the stack's cell was, for its artworks to fly out of (and back into)
                val stackKey = stack?.dir?.path
                val stackFrom = remember(stackKey) {
                    if (isPushNav) stack?.let { stackCellAt[it.dir.path] ?: stackCellAt[it.dir.name] } else null
                }
                var allowFlyIn by remember(stackKey) { mutableStateOf(stackFrom != null) }
                LaunchedEffect(stackKey) {
                    if (stackFrom != null) {
                        androidx.compose.runtime.withFrameNanos { }
                        androidx.compose.runtime.withFrameNanos { }
                        allowFlyIn = false
                    }
                }
                val leaving = transition.targetState == androidx.compose.animation.EnterExitState.PostExit
                val poppingOut = leaving && vm.stackPath.size < depth
                val leaveProgress by transition.animateFloat(
                    transitionSpec = { Motion.stackPop() },
                    label = "stackLeave",
                ) { state -> if (state == androidx.compose.animation.EnterExitState.PostExit) 1f else 0f }
                val flyOutTarget = stackFrom ?: stack?.let { stackCellAt[it.dir.path] ?: stackCellAt[it.dir.name] }
                val canMeasureCells = !leaving &&
                    transition.currentState == transition.targetState &&
                    vm.screen == io.github.artcraftandroid.procraft.canvas.Screen.GALLERY &&
                    !vm.hasGalleryFlights &&
                    vm.zoomBgProgress < 0.005f
                val canMeasureLayout = !leaving &&
                    transition.currentState == transition.targetState &&
                    vm.screen == io.github.artcraftandroid.procraft.canvas.Screen.GALLERY &&
                    stack?.dir == vm.openStack?.dir
                if (entries.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        val emptyText = when {
                            searchQuery.isNotBlank() -> "No projects match '$searchQuery'"
                            sidebarSection is GallerySection.Tag -> "No projects tagged ${(sidebarSection as GallerySection.Tag).tag.label}"
                            else -> tr("Tap + to start a new canvas")
                        }
                        Text(emptyText, color = Pc.GallerySize, fontSize = 17.sp)
                    }
                } else {
                    val cell = cellSize(gridLayoutWidth, columns)
                    androidx.compose.runtime.CompositionLocalProvider(LocalCell provides cell) {
                    // the whole screen under the header, so artworks flying in from a stack lower down
                    // aren't clipped by a grid of one short row
                    val grid = if (stack == null) vm.galleryGrid else androidx.compose.foundation.lazy.grid.rememberLazyGridState()
                    androidx.compose.runtime.SideEffect {
                        if (stack?.dir == vm.openStack?.dir) {
                            activeGrid = grid
                            vm.activeGalleryGrid = grid
                        }
                    }
                    LazyVerticalGrid(
                        // the grid showing (not one going) is where drags land
                        modifier = Modifier.fillMaxSize().onGloballyPositioned {
                            if (stack?.dir == vm.openStack?.dir) {
                                dropPlaces.grid = grid
                                dropPlaces.gridAt = it.positionInRoot()
                                dropPlaces.gridHeight = it.size.height.toFloat()
                            }
                        },
                        state = grid,
                        columns = GridCells.Fixed(columns),
                        contentPadding = PaddingValues(top = gridTopPad, bottom = 24.dp),
                        flingBehavior = rememberScrollFling(),
                        overscrollEffect = rememberScrollEdges(),
                    ) {
                        items(entries, key = { it.dir.name }) { entry ->
                            if (entry is io.github.artcraftandroid.procraft.gallery.Stack) {
                                val faint = animateFloatAsState(
                                    if (entry.dir.name in draggingDirs) DRAGGED_ALPHA else 1f, Motion.artworkLift(), label = "dragged",
                                )
                                val view = LocalView.current
                                val density = androidx.compose.ui.platform.LocalDensity.current
                                val open = androidx.compose.animation.core.animateFloatAsState(
                                    if (swiped == entry.dir.name) 1f else 0f, Motion.swipeActions(), label = "swipe",
                                ).value
                                val stackChosen = entry.dir.name in selected
                                val stackLayer = rememberGraphicsLayer()
                                var stackLayerOrigin by remember { mutableStateOf(Offset.Zero) }
                                Box((if (!sidebarSettled) Modifier else Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)).flyIn(stackFrom, Motion.stackPushMove(), enabled = allowFlyIn).flyOutProgress(flyOutTarget, canMeasureCells) { if (poppingOut) leaveProgress else 0f }) {
                                    StackCell(
                                        entry, vm.galleryVersion, chosen = if (selecting) stackChosen else null, wash = dropOnto == entry.dir.name,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .onGloballyPositioned { stackLayerOrigin = it.positionInWindow() }
                                            .drawWithContent {
                                                if (open > 0.001f && !Pc.disableLiquidGlass) {
                                                    stackLayer.record {
                                                        drawRect(galleryBg)
                                                        this@drawWithContent.drawContent()
                                                    }
                                                    drawLayer(stackLayer)
                                                } else {
                                                    drawContent()
                                                }
                                            }
                                            .graphicsLayer { alpha = faint.value * (1f - SWIPED_FADE * open.coerceIn(0f, 1f)) },
                                        onPlaced = { rect ->
                                            if (canMeasureCells || entry.dir.path !in stackCellAt) {
                                                stackCellAt[entry.dir.path] = rect
                                                stackCellAt[entry.dir.name] = rect
                                            }
                                        },
                                        onSwipe = { dx, dy -> swipeOpens(dx, dy, selecting)?.let { opens -> swiped = if (opens) entry.dir.name else null } },
                                        onDrag = { touch ->
                                            val placed = stackCellAt[entry.dir.name]
                                            val top = entry.artworks.firstOrNull()
                                            if (placed != null && top != null) {
                                                val box = with(density) {
                                                    androidx.compose.ui.geometry.Rect(
                                                        placed.center.x - cell.width.toPx() / 2f, placed.top + 39.dp.toPx(),
                                                        placed.center.x + cell.width.toPx() / 2f, placed.top + 39.dp.toPx() + cell.thumb.toPx(),
                                                    )
                                                }
                                                val picture = fitted(box, top)
                                                val held = (touch - picture.topLeft) * Motion.ARTWORK_LIFTED
                                                val w = (picture.width * Motion.ARTWORK_LIFTED).toInt()
                                                val h = (picture.height * Motion.ARTWORK_LIFTED).toInt()
                                                val toDrag = if (selecting) {
                                                    if (entry.dir.name !in selected) selected.add(entry.dir.name)
                                                    entries.filter { it.dir.name in selected }
                                                } else {
                                                    listOf(entry)
                                                }
                                                val started = if (toDrag.size > 1) {
                                                    io.github.artcraftandroid.procraft.gallery.startMultiDrag(view, toDrag, vm.store.root, w, h, android.graphics.Point(held.x.toInt(), held.y.toInt()))
                                                } else {
                                                    io.github.artcraftandroid.procraft.gallery.startStackDrag(view, entry, w, h, android.graphics.Point(held.x.toInt(), held.y.toInt()))
                                                }
                                                if (started) {
                                                    draggingDirs = toDrag.map { it.dir.name }.toSet()
                                                }
                                            }
                                        },
                                        onRename = {
                                            // a tap puts away the actions showing; selecting, it picks the stack
                                            when {
                                                swiped != null -> swiped = null
                                                !selecting -> renamingStack = entry
                                                stackChosen -> selected.remove(entry.dir.name)
                                                else -> selected.add(entry.dir.name)
                                            }
                                        },
                                    ) {
                                        when {
                                            swiped != null -> swiped = null
                                            !selecting -> vm.showStack(entry)
                                            stackChosen -> selected.remove(entry.dir.name)
                                            else -> selected.add(entry.dir.name)
                                        }
                                    }
                                    if (open > 0f) {
                                        // a stack's act on every artwork in it
                                        SwipeActions(
                                            open,
                                            Modifier.align(Alignment.TopCenter).padding(top = 39.dp + cell.thumb / 2 - SwipePillHeight / 2),
                                            onShare = { at -> sharing = GalleryShare(entry.artworks, at, entry.name) },
                                            onDuplicate = {
                                                swiped = null
                                                vm.duplicateStack(entry)
                                            },
                                            onDelete = {
                                                swiped = null
                                                deletingStack = entry
                                            },
                                            backdropLayer = stackLayer,
                                            backdropOrigin = { stackLayerOrigin },
                                            scrollTick = { (open * 1000f).toInt() },
                                        )
                                    }
                                }
                                return@items
                            }
                            val a = entry as Artwork
                            val chosen = a.dir.name in selected
                            val view = LocalView.current
                            // swiped open, it fades back and its actions grow in over it
                            val open = androidx.compose.animation.core.animateFloatAsState(
                                if (swiped == a.dir.name) 1f else 0f, Motion.swipeActions(), label = "swipe",
                            ).value
                            // held, its thumbnail shrinks, then lifts (to be dragged), and settles when let go
                            val lift = remember { androidx.compose.animation.core.Animatable(1f) }
                            val cellScope = rememberCoroutineScope()
                            // dragged, it stays behind faint
                            val faint = androidx.compose.animation.core.animateFloatAsState(
                                if (a.dir.name in draggingDirs) DRAGGED_ALPHA else 1f, Motion.artworkLift(), label = "dragged",
                            )
                            // where the cell is in the window, for where the drag picture is held
                            val cellAt = remember { arrayOf(Offset.Zero) }
                            val cellLayer = rememberGraphicsLayer()
                            var cellLayerOrigin by remember { mutableStateOf(Offset.Zero) }
                            Box((if (!sidebarSettled) Modifier else Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)).flyIn(stackFrom, Motion.stackPushMove(), enabled = allowFlyIn).flyOutProgress(flyOutTarget, canMeasureCells) { if (poppingOut) leaveProgress else 0f }) {
                                // across the whole column, so the thumbnail sits in its middle as a stack's does
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(cell.pitch)
                                        .onGloballyPositioned {
                                            val p = it.positionInWindow()
                                            cellAt[0] = p
                                            cellLayerOrigin = p
                                        }
                                        .drawWithContent {
                                            if (open > 0.001f && !Pc.disableLiquidGlass) {
                                                cellLayer.record {
                                                    drawRect(galleryBg)
                                                    this@drawWithContent.drawContent()
                                                }
                                                drawLayer(cellLayer)
                                            } else {
                                                drawContent()
                                            }
                                        }
                                        .graphicsLayer {
                                        alpha = (1f - SWIPED_FADE * open.coerceIn(0f, 1f)) * faint.value *
                                            (if (opening?.artwork?.dir?.name == a.dir.name) 0f else 1f)
                                    }.pointerInput(a, selecting, chosen) {
                                        // a tap opens it (or picks it), and on its name renames it; swiped left, its
                                        // actions show (right, they go); held and moved, it is dragged: within the
                                        // gallery to move it or stack it, or out to other apps; two fingers spread
                                        // on it open it in Preview
                                        awaitEachGesture {
                                            val down = awaitFirstDown()
                                            // a moment held before it shrinks, so a scroll starting on it leaves it be
                                            val press = cellScope.launch {
                                                kotlinx.coroutines.delay(Motion.ARTWORK_PRESS_DELAY_MS)
                                                lift.animateTo(Motion.ARTWORK_PRESSED, Motion.artworkPress())
                                            }
                                            try {
                                                var up: androidx.compose.ui.input.pointer.PointerInputChange? = null
                                                var moved: Offset? = null
                                                var pinched = false
                                                val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                                    while (up == null && moved == null) {
                                                        val e = awaitPointerEvent()
                                                        if (e.changes.count { it.pressed } >= 2) {
                                                            pinched = true
                                                            break
                                                        }
                                                        val c = e.changes.firstOrNull { it.id == down.id } ?: break
                                                        val d = c.position - down.position
                                                        if (!c.pressed) up = c else if (d.getDistance() > viewConfiguration.touchSlop) moved = d
                                                    }
                                                    false
                                                } ?: true
                                                if (pinched) {
                                                    // the picture comes out of its place and follows the fingers, the
                                                    // gallery darkening behind it; let go, it opens or goes back
                                                    press.cancel()
                                                    val shown = vm.thumbAt[a.dir.name]
                                                    if (selecting || shown == null) return@awaitEachGesture
                                                    val o = PinchOpening(a, shown).also { opening = it }
                                                    var from: Float? = null
                                                    var middle: Offset? = null
                                                    while (true) {
                                                        val e = awaitPointerEvent()
                                                        val fingers = e.changes.filter { it.pressed }
                                                        if (fingers.size < 2) break
                                                        e.changes.forEach { it.consume() }
                                                        val apart = (fingers[0].position - fingers[1].position).getDistance()
                                                        val between = (fingers[0].position + fingers[1].position) / 2f
                                                        val start = from ?: apart.also { from = it }
                                                        val first = middle ?: between.also { middle = it }
                                                        o.scale = (apart / start.coerceAtLeast(1f)).coerceAtLeast(PINCH_LEAST)
                                                        o.moved = between - first
                                                    }
                                                    o.letGo = true
                                                    return@awaitEachGesture
                                                }
                                                val d = moved
                                                if (d != null) {
                                                    swipeOpens(d.x, d.y, selecting)?.let { opens -> swiped = if (opens) a.dir.name else null }
                                                    return@awaitEachGesture
                                                }
                                                if (!held) {
                                                    up?.let {
                                                        it.consume()
                                                        when {
                                                            // a tap puts away the actions showing
                                                            swiped != null -> swiped = null
                                                            !selecting && it.position.y > (39.dp + cell.thumb + 8.dp).toPx() -> renaming = a
                                                            !selecting -> vm.openArtwork(a)
                                                            chosen -> selected.remove(a.dir.name)
                                                            else -> selected.add(a.dir.name)
                                                        }
                                                    }
                                                    return@awaitEachGesture
                                                }
                                                view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                                                cellScope.launch { lift.animateTo(Motion.ARTWORK_LIFTED, Motion.artworkLift()) }
                                                while (true) {
                                                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                                    c.consume()
                                                    if (!c.pressed) break
                                                    if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                                        val shown = vm.thumbAt[a.dir.name]
                                                        val scale = Motion.ARTWORK_LIFTED / lift.value
                                                        val w = ((shown?.width ?: cell.width.toPx()) * scale).toInt()
                                                        val h = ((shown?.height ?: cell.thumb.toPx()) * scale).toInt()
                                                        val touch = cellAt[0] + c.position - (shown?.topLeft ?: cellAt[0])
                                                        val held = android.graphics.Point((touch.x * scale).toInt(), (touch.y * scale).toInt())
                                                        val toDrag = if (selecting) {
                                                            if (a.dir.name !in selected) selected.add(a.dir.name)
                                                            entries.filter { it.dir.name in selected }
                                                        } else {
                                                            listOf(a)
                                                        }
                                                        val started = if (toDrag.size > 1) {
                                                            io.github.artcraftandroid.procraft.gallery.startMultiDrag(view, toDrag, vm.store.root, w, h, held)
                                                        } else {
                                                            io.github.artcraftandroid.procraft.gallery.startArtworkDrag(view, a, vm.store.root, w, h, held)
                                                        }
                                                        if (started) draggingDirs = toDrag.map { it.dir.name }.toSet()
                                                        break
                                                    }
                                                }
                                            } finally {
                                                press.cancel()
                                                cellScope.launch { lift.animateTo(1f, Motion.artworkDrop()) }
                                            }
                                        }
                                    },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    val thumbVisKey = "${stack?.dir?.path.orEmpty()}|${a.dir.name}"
                                    androidx.compose.runtime.DisposableEffect(thumbVisKey) {
                                        vm.visibleThumbKeys.add(thumbVisKey)
                                        onDispose { vm.visibleThumbKeys.remove(thumbVisKey) }
                                    }
                                    Box(
                                        Modifier.padding(top = 39.dp).size(cell.width, cell.thumb)
                                            // the box it is fitted in, unclipped & unscaled, kept live during scroll
                                            .onGloballyPositioned { if (canMeasureLayout || a.dir.name !in vm.thumbBoxAt) vm.thumbBoxAt[a.dir.name] = GalleryCoordSpace.unclippedRect(it) }
                                            .graphicsLayer {
                                                scaleX = lift.value
                                                scaleY = lift.value
                                                alpha = if (vm.isFolderInFlight(a.dir.name)) 0f else 1f
                                            },
                                        contentAlignment = Alignment.BottomCenter,
                                    ) {
                                        // unclipped & unscaled thumbnail rect, kept live during scroll
                                        Thumbnail(a, vm.galleryVersion, if (selecting) chosen else null, wash = dropOnto == a.dir.name) {
                                            if ((canMeasureLayout && lift.value == 1f) || a.dir.name !in vm.thumbAt) vm.thumbAt[a.dir.name] = it
                                        }
                                    }
                                    val artTag = tagStore.tagOf(a.dir.name)
                                    Row(
                                        Modifier.padding(top = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        if (artTag != null) {
                                            Box(Modifier.size(8.dp).clip(CircleShape).background(artTag.color))
                                        }
                                        Text(
                                            a.name,
                                            color = if (selecting && chosen) Color.White else Pc.GalleryText,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(tr("{0} × {1}px", a.width, a.height), color = Pc.GallerySize, fontSize = 10.sp)
                                }
                                if (open > 0f) {
                                    SwipeActions(
                                        open,
                                        Modifier.align(Alignment.TopCenter).padding(top = 39.dp + cell.thumb / 2 - SwipePillHeight / 2),
                                        onShare = { at -> sharing = GalleryShare(listOf(a), at, a.name) },
                                        onDuplicate = {
                                            swiped = null
                                            vm.duplicateArtwork(a)
                                        },
                                        onDelete = {
                                            swiped = null
                                            deleting = a
                                        },
                                        allTags = tagStore.allTags,
                                        activeTag = tagStore.tagOf(a.dir.name),
                                        onPickTag = { pickedTag ->
                                            tagStore.setTag(a.dir.name, pickedTag)
                                            swiped = null
                                        },
                                        backdropLayer = cellLayer,
                                        backdropOrigin = { cellLayerOrigin },
                                        scrollTick = { (open * 1000f).toInt() },
                                    )
                                }
                            }
                        }
                    }
                    }
                }
            }
            }
            }
            // Subtle top fade so status bar & title stay legible while artworks glide behind the glass pills
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(headerTop + 72.dp)
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            0f to Pc.GalleryBackground.copy(alpha = 0.62f),
                            0.50f to Pc.GalleryBackground.copy(alpha = 0.20f),
                            1f to Color.Transparent,
                        ),
                    ),
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .layout { measurable, constraints ->
                        val pushPx = if (isTabletLayout) {
                            (PRO6_SIDEBAR_WIDTH.toPx() * sidebarAnim.progress).roundToInt().coerceIn(0, (constraints.maxWidth - 1).coerceAtLeast(0))
                        } else {
                            0
                        }
                        val availW = (constraints.maxWidth - pushPx).coerceAtLeast(1)
                        val placeable = measurable.measure(
                            constraints.copy(minWidth = availW, maxWidth = availW),
                        )
                        layout(constraints.maxWidth, placeable.height) {
                            placeable.placeRelative(pushPx, 0)
                        }
                    }
                    .padding(top = headerTop),
            ) {
                val gooeyState = remember { GallerySelectGooeyState() }
                val selectMorphP by animateFloatAsState(
                    targetValue = if (selecting) 1f else 0f,
                    animationSpec = if (Pc.disableLiquidGlass) {
                        tween(durationMillis = 200, easing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f))
                    } else {
                        spring(dampingRatio = 0.84f, stiffness = 270f, visibilityThreshold = 0.003f)
                    },
                    label = "gallerySelectMorphP",
                )
                val estNormalMainPx = with(headerDensity) {
                    (8f + 14f + 58f + normalFit.buttons.sumOf { it.width.toDouble() }.toFloat()).dp.toPx()
                }
                val estSelectMainPx = with(headerDensity) {
                    (8f + 12f + 58f + 48f + selectFit.buttons.sumOf { (it.width * 0.92f).coerceAtLeast(52f).toDouble() }.toFloat()).dp.toPx()
                }
                val estSelectAllPx = with(headerDensity) { 104.dp.toPx() }
                gooeyState.progress = selectMorphP
                gooeyState.targetSelecting = selecting
                gooeyState.estNormalMainW = estNormalMainPx
                gooeyState.estSelectMainW = estSelectMainPx
                gooeyState.estSelectAllW = estSelectAllPx
                gooeyState.densityPx = headerDensity.density
                CompositionLocalProvider(LocalGallerySelectGooey provides gooeyState) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(55.dp)
                            .onGloballyPositioned { c ->
                                gooeyState.hostOrigin = c.positionInWindow()
                                gooeyState.hostWidth = c.size.width.toFloat()
                            },
                    ) {
                        // Unified AGSL metaball liquid glass morph & split surface (active from Frame 0!)
                        if (gooeyState.active) {
                            GallerySelectGooeyOverlay(
                                state = gooeyState,
                                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, end = 20.dp).height(45.dp),
                            )
                        }
                        if (!selecting || gooeyState.active) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .zIndex(if (selecting) 0f else 1f)
                                    .then(if (selecting) Modifier.takingNoTouches() else Modifier),
                            ) {
                    val sectionTitle = when (val s = sidebarSection) {
                        GallerySection.OnDevice -> deviceLabel
                        GallerySection.PhotosGallery -> "Photos & Gallery"
                        GallerySection.AppStorage -> "App Storage"
                        is GallerySection.Tag -> s.tag.label
                    }
                    val sectionDot = (sidebarSection as? GallerySection.Tag)?.tag?.color
                    GalleryHeader(
                        stack = vm.openStack?.name,
                        stackDepth = vm.stackPath.size,
                        stackTreeOpen = stackTreeOpen,
                        fit = normalFit,
                        titleHeight = titleHeight,
                        sidebarOpen = sidebarOpen && isTabletLayout,
                        sectionTitle = sectionTitle,
                        sectionDot = sectionDot,
                        sortMode = sortMode,
                        sortOpen = sortOpen,
                        showSortAndActions = sidebarSection != GallerySection.AppStorage && sidebarSection != GallerySection.PhotosGallery,
                        onToggleSidebar = { setSidebarOpen(!sidebarOpen) },
                        onSort = {
                            stackTreeOpen = false
                            sortOpen = !sortOpen
                        },
                        onSetSortOpen = { open ->
                            if (open) stackTreeOpen = false
                            sortOpen = open
                        },
                        onMore = { moreOpen = !moreOpen },
                        backLit = backLit,
                        onBackPlaced = { dropPlaces.back = it },
                        onBack = {
                            if (vm.stackPath.size >= 2) {
                                sortOpen = false
                                stackTreeOpen = !stackTreeOpen
                            } else {
                                stackTreeOpen = false
                                vm.popStack()
                            }
                        },
                        onAbout = { about = true },
                        onSelect = {
                            stackTreeOpen = false
                            sortOpen = false
                            selecting = true
                        },
                        onNew = {
                            stackTreeOpen = false
                            sortOpen = false
                            newCanvas = !newCanvas
                        },
                        newCanvasOpen = newCanvas,
                        onImport = { importFile.launch(arrayOf("*/*")) },
                        onPhoto = {
                            sidebarSection = GallerySection.PhotosGallery
                            selecting = false
                            selected.clear()
                            stackTreeOpen = false
                            vm.showStack(null)
                        },
                        canBackToDevice = sidebarSection != GallerySection.OnDevice,
                        onBackToDevice = { sidebarSection = GallerySection.OnDevice },
                        galleryLayer = galleryLayer,
                        galleryOrigin = liveGalleryOrigin,
                        scrollTick = scrollTick,
                    )
                }
                        }
                        if (selecting || gooeyState.active) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .zIndex(if (selecting) 1f else 0f)
                                    .then(if (!selecting) Modifier.takingNoTouches() else Modifier),
                            ) {
                    val pick = picked()
                    val allShownNames = displayedEntries.map { it.dir.name }
                    val allSelected = allShownNames.isNotEmpty() && allShownNames.all { it in selected }
                    SelectHeader(
                        title = vm.openStack?.name ?: deviceLabel,
                        fit = selectFit,
                        titleHeight = titleHeight,
                        count = pick.entries.size,
                        allSelected = allSelected,
                        canSelectAll = allShownNames.isNotEmpty(),
                        canStack = pick.canStack,
                        moveOpen = moveMenuOpen,
                        tagOpen = batchTagOpen,
                        onSelectAll = {
                            if (allSelected) {
                                selected.clear()
                            } else {
                                selected.clear()
                                selected.addAll(allShownNames)
                            }
                        },
                        onMove = {
                            batchTagOpen = false
                            moreOpen = false
                            moveMenuOpen = !moveMenuOpen
                        },
                        onTag = {
                            moveMenuOpen = false
                            moreOpen = false
                            batchTagOpen = !batchTagOpen
                        },
                        onStack = {
                            vm.stackPicked(picked().entries)
                            endSelecting()
                        },
                        onPreview = {
                            previewFrom = 0
                            previewing = picked().artworks
                        },
                        onShare = { picked().let { p -> sharing = GalleryShare(p.artworks, null, shareName(p)) } },
                        onDuplicate = {
                            vm.duplicateEntries(picked().entries)
                            endSelecting()
                        },
                        onDelete = { deletingSelected = picked() },
                        onMore = {
                            moveMenuOpen = false
                            batchTagOpen = false
                            moreOpen = !moreOpen
                        },
                        onDone = ::endSelecting,
                        galleryLayer = galleryLayer,
                        galleryOrigin = liveGalleryOrigin,
                        scrollTick = scrollTick,
                    )
                }
                        }
                    }
                }
            }
        }

        // Left Procreate-6 Sidebar (warm GPU-translated pure-Rust spring on both tablet & compact)
        if (!isTabletLayout && (sidebarOpen || sidebarAnim.animating)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = sidebarAnim.progress.coerceIn(0f, 1f) }
                    .background(Color(0x55000000))
                    .then(
                        if (sidebarOpen) {
                            Modifier.pointerInput(Unit) { detectTapGestures { setSidebarOpen(false) } }
                        } else {
                            Modifier.takingNoTouches()
                        },
                    ),
            )
        }
        val sidebarDrawerWidth = if (isTabletLayout) PRO6_SIDEBAR_WIDTH else minOf(PRO6_SIDEBAR_WIDTH, fullWidth * 0.84f)
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .width(sidebarDrawerWidth)
                .fillMaxHeight()
                .graphicsLayer {
                    val p = sidebarAnim.progress.coerceIn(0f, 1f)
                    translationX = -size.width * (1f - p)
                    alpha = if (p <= 0.002f) 0f else 1f
                }
                .then(if (!sidebarOpen) Modifier.takingNoTouches() else Modifier)
                .then(if (blur > 0.dp && (sidebarOpen || sidebarAnim.animating)) Modifier.blur(blur, androidx.compose.ui.draw.BlurredEdgeTreatment.Unbounded) else Modifier),
        ) {
            GalleryPro6Sidebar(
                deviceLabel = deviceLabel,
                section = sidebarSection,
                searchQuery = searchQuery,
                onSearchChange = { searchQuery = it },
                onSelectSection = { target ->
                    sidebarSection = target
                    if (!isTabletLayout) setSidebarOpen(false)
                    if (target == GallerySection.AppStorage) {
                        vm.syncDiskCacheAsync()
                        storageRefreshTick++
                        selecting = false
                        selected.clear()
                        vm.showStack(null)
                    } else if (target == GallerySection.PhotosGallery || target is GallerySection.Tag) {
                        selecting = false
                        selected.clear()
                        vm.showStack(null)
                    }
                },
                onToggleSidebar = { setSidebarOpen(false) },
                onAbout = {
                    if (!isTabletLayout) setSidebarOpen(false)
                    about = true
                },
                onCreateTag = {
                    if (!isTabletLayout) setSidebarOpen(false)
                    createTagOpen = true
                },
                onDeleteTag = { doomed ->
                    deletingTag = doomed
                },
                tagStore = tagStore,
                allArtworkFolders = allArtworkFolders,
                totalProjectBytes = totalProjectBytes,
                diskCacheBytes = vm.diskCacheUsedBytes,
                topPadding = statusTop,
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (newCanvas) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { newCanvas = false } })
        // its Clipboard row follows the system's clipboard while it is open
        LaunchedEffect(newCanvas) { vm.newCanvasListShown(newCanvas) }
        // hangs from the + button, 2 dp from the screen's edge, and grows out of its arrow
        // Nested Stack Tree Dropdown (Procreate 6 style: Sketches -> Concepts -> Home)
        if (stackTreeOpen) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { stackTreeOpen = false } })
        val treeLeft = (fullWidth - 20.dp - 44.dp - 12.dp - (fit.capsuleWidth + 64f).dp - 10.dp - 214.dp)
            .coerceIn(pushSidebarWidth + 8.dp, (fullWidth - 222.dp).coerceAtLeast(8.dp))
        MenuPresence(
            stackTreeOpen && vm.stackPath.isNotEmpty(),
            androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f),
            anchorId = "gallery_stack_tree",
            corner = 22.dp,
            clampToTarget = false,
            solidFill = if (Pc.disableLiquidGlass) Pc.LightPanel else null,
        ) { look ->
            StackBreadcrumbTreeMenu(
                stackPath = vm.stackPath,
                homeLabel = "Home",
                galleryLayer = galleryLayer,
                galleryOrigin = liveGalleryOrigin,
                scrollTick = scrollTick,
                modifier = Modifier.offset(x = treeLeft, y = headerTop + 60.dp).then(look),
                onSelectDepth = { depth ->
                    stackTreeOpen = false
                    if (depth < vm.stackPath.size) {
                        vm.navigateToStackDepth(depth)
                    }
                },
            )
        }

        // Select Mode: Batch Tag Picker Popup
        if (batchTagOpen) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { batchTagOpen = false } })
        val batchTagLeft = (fullWidth - 20.dp - 44.dp - 13.dp - 260.dp)
            .coerceIn(pushSidebarWidth + 8.dp, (fullWidth - 240.dp).coerceAtLeast(8.dp))
        MenuPresence(
            batchTagOpen && selecting,
            androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f),
            anchorId = "gallery_select_tag",
            corner = 22.dp,
            clampToTarget = false,
            solidFill = if (Pc.disableLiquidGlass) Pc.LightPanel else null,
        ) { look ->
            val pickNow = picked()
            BatchTagMenu(
                tags = tagStore.allTags,
                selectedCount = pickNow.artworks.size,
                galleryLayer = galleryLayer,
                galleryOrigin = liveGalleryOrigin,
                scrollTick = scrollTick,
                modifier = Modifier.offset(x = batchTagLeft, y = headerTop + 60.dp).then(look),
                onPickTag = { chosenTag ->
                    val folderNames = pickNow.artworks.map { it.dir.name }
                    tagStore.setTagsForMany(folderNames, chosenTag)
                    batchTagOpen = false
                    endSelecting()
                },
                onCreateTag = {
                    batchTagOpen = false
                    createTagOpen = true
                },
            )
        }

        // Select Mode: Move To Existing Stacked Folder Popup
        if (moveMenuOpen) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { moveMenuOpen = false } })
        val moveLeft = (fullWidth - 20.dp - 44.dp - 13.dp - 330.dp)
            .coerceIn(pushSidebarWidth + 8.dp, (fullWidth - 284.dp).coerceAtLeast(8.dp))
        MenuPresence(
            moveMenuOpen && selecting,
            androidx.compose.ui.graphics.TransformOrigin(0.4f, 0f),
            anchorId = "gallery_select_move",
            corner = 22.dp,
            clampToTarget = false,
            solidFill = if (Pc.disableLiquidGlass) Pc.LightPanel else null,
        ) { look ->
            val pickNow = picked()
            val selCanons = pickNow.entries.map { runCatching { it.dir.canonicalPath }.getOrDefault(it.dir.path) }.toSet()
            MoveToStackMenu(
                rootDir = vm.store.root,
                homeLabel = deviceLabel,
                currentDir = vm.openStack?.dir ?: vm.store.root,
                selectedDirs = selCanons,
                stacks = allStackNodes,
                galleryLayer = galleryLayer,
                galleryOrigin = liveGalleryOrigin,
                scrollTick = scrollTick,
                modifier = Modifier.offset(x = moveLeft, y = headerTop + 60.dp).then(look),
                onMoveTo = { targetDir ->
                    moveMenuOpen = false
                    vm.moveEntriesToFolder(pickNow.entries, targetDir)
                    endSelecting()
                },
            )
        }

        if (createTagOpen) {
            CreateCustomTagDialog(
                galleryLayer = galleryLayer,
                galleryOrigin = liveGalleryOrigin,
                scrollTick = scrollTick,
                onCreate = { label, argb ->
                    val created = tagStore.addCustomTag(label, argb)
                    createTagOpen = false
                    if (selecting) {
                        val folderNames = picked().artworks.map { it.dir.name }
                        if (folderNames.isNotEmpty()) {
                            tagStore.setTagsForMany(folderNames, created)
                            endSelecting()
                        }
                    }
                },
                onDismiss = { createTagOpen = false },
            )
        }

        // Sort Dropdown with Liquid Glass Morph from the top-right capsule
        if (sortOpen) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { sortOpen = false } })
        val sortLeft = (fullWidth - 20.dp - 44.dp - 12.dp - 214.dp).coerceIn(pushSidebarWidth + 8.dp, (fullWidth - 222.dp).coerceAtLeast(8.dp))
        MenuPresence(
            sortOpen,
            androidx.compose.ui.graphics.TransformOrigin(0.22f, 0f),
            anchorId = "gallery_sort",
            corner = 22.dp,
            clampToTarget = false,
            solidFill = if (Pc.disableLiquidGlass) Pc.LightPanel else null,
        ) { look ->
            GallerySortMenu(
                current = sortMode,
                galleryLayer = galleryLayer,
                galleryOrigin = liveGalleryOrigin,
                scrollTick = scrollTick,
                modifier = Modifier.offset(x = sortLeft, y = headerTop + 60.dp).jellySkew("gallery_sort", strength = 1.0f, pivotY = 0f).then(look),
                onPick = { pickedSort ->
                    sortMode = pickedSort
                    sortOpen = false
                },
            )
        }

        val newLeft = fullWidth - 2.dp - NewCanvasWidth
        val newArrow = fullWidth - 49.dp - newLeft
        MenuPresence(
            newCanvas,
            androidx.compose.ui.graphics.TransformOrigin(newArrow / NewCanvasWidth, 0f),
            anchorId = "gallery_new",
            corner = 32.dp,
            clampToTarget = false,
            solidFill = if (Pc.disableLiquidGlass) Pc.LightPanel else null,
        ) { look ->
            NewCanvasPanel(
                Modifier.offset(x = newLeft, y = 56.5.dp + headerDrop).then(look), presets = vm.canvasPresets,
                galleryLayer = galleryLayer,
                galleryOrigin = liveGalleryOrigin,
                scrollTick = scrollTick,
                // Custom Canvas opens over the list, which is still there when it closes
                onCustom = { vm.openCustomCanvas() },
                onEdit = { vm.openCustomCanvas(it) },
                onDelete = vm::deletePreset,
                onPick = {
                    newCanvas = false
                    vm.newPresetArtwork(it)
                },
                kinds = vm.plugins.kinds(),
                onKind = { kind, w, h ->
                    newCanvas = false
                    vm.newArtwork(w, h, kind.key)
                },
                clipboard = vm.clipboardPicture,
                onClipboard = {
                    newCanvas = false
                    vm.newFromClipboard()
                },
            ) { w, h ->
                newCanvas = false
                vm.newArtwork(w, h)
            }
        }
        if (moreOpen) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { moreOpen = false } })
        // under More, kept 4 from the screen's edge: what the title row has no room for
        val morePlace = popoverPlace(250.dp, moreCentre, maxWidth, minRight = 4.dp)
        // Share's formats under Select's Share, or under More when Share is in its list
        val shareCentre = if (fit.buttons.any { it.action == GalleryAction.SHARE }) selectShareCentre(maxWidth) else moreCentre
        MenuPresence(moreOpen && fit.more.isNotEmpty(), androidx.compose.ui.graphics.TransformOrigin(morePlace.arrowX / 250.dp, 0f), corner = 24.dp, clampToTarget = false) { look ->
            val place = morePlace
            val pick = picked()
            val any = pick.entries.isNotEmpty()
            val rows = fit.more.map { action ->
                val label = when (action) {
                    GalleryAction.SELECT -> tr("Select")
                    GalleryAction.IMPORT -> tr("Import")
                    GalleryAction.PHOTO -> tr("Photo")
                    GalleryAction.STACK -> tr("Stack")
                    GalleryAction.PREVIEW -> tr("Preview")
                    GalleryAction.SHARE -> "Share"
                    GalleryAction.DUPLICATE -> tr("Duplicate")
                    GalleryAction.DELETE -> tr("Delete")
                    GalleryAction.MORE -> tr("More")
                }
                val enabled = when (action) {
                    GalleryAction.SELECT, GalleryAction.IMPORT, GalleryAction.PHOTO -> true
                    GalleryAction.STACK -> pick.canStack
                    else -> any
                }
                MoreRow(label, enabled) {
                    moreOpen = false
                    when (action) {
                        GalleryAction.SELECT -> selecting = true
                        GalleryAction.IMPORT -> importFile.launch(arrayOf("*/*"))
                        GalleryAction.PHOTO -> {
                            sidebarSection = GallerySection.PhotosGallery
                            selecting = false
                            selected.clear()
                            vm.showStack(null)
                        }
                        GalleryAction.STACK -> {
                            vm.stackPicked(picked().entries)
                            endSelecting()
                        }
                        GalleryAction.PREVIEW -> {
                            previewFrom = 0
                            previewing = picked().artworks
                        }
                        GalleryAction.SHARE -> picked().let { p -> sharing = GalleryShare(p.artworks, null, shareName(p)) }
                        GalleryAction.DUPLICATE -> {
                            vm.duplicateEntries(picked().entries)
                            endSelecting()
                        }
                        GalleryAction.DELETE -> deletingSelected = picked()
                        GalleryAction.MORE -> {}
                    }
                }
            }
            MoreOptions(Modifier.offset(x = pushSidebarWidth + place.left, y = 60.dp + headerDrop).then(look), place.arrowX, rows, galleryLayer, liveGalleryOrigin, scrollTick)
        }
        // Share's formats: beside a swiped artwork's Share, or under Select's
        var shown by remember { mutableStateOf<GalleryShare?>(null) }
        sharing?.let { shown = it }
        if (sharing != null) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { sharing = null } })
        shown?.let { share ->
            val density = LocalDensity.current.density
            val from = share.from?.let { r -> androidx.compose.ui.geometry.Rect(r.left / density, r.top / density, r.right / density, r.bottom / density) }
            val place = formatsPlace(from, maxWidth, maxHeight, shareCentre)
            MenuPresence(sharing != null, place.origin) { look ->
                // (under Select's Share, down with the title row; beside a swiped artwork, where it is)
                val down = if (from == null) headerDrop else 0.dp
                ImageFormats(Modifier.offset(x = place.left, y = place.top + down).then(look), galleryLayer, liveGalleryOrigin, scrollTick) { format ->
                    sharing = null
                    swiped = null
                    val animated = CanvasViewModel.Animated.entries.firstOrNull { it.title == format }
                    if (animated != null) {
                        share.artworks.firstOrNull()?.let { vm.openForAnimatedExport(it, animated) }
                        if (selecting) endSelecting()
                    } else if (format == "PDF") {
                        pdfFor = share
                    } else {
                        // with the export card; a failure is told, a cancel shares nothing
                        vm.viewModelScope.launch {
                            vm.shareFromGallery(share.artworks, format)?.let { (files, mime) -> offerToShare(vm, context, files, mime) }
                        }
                    }
                }
            }
        }
        PdfQualityAlert(pdfFor != null, onCancel = { pdfFor = null }) { quality ->
            val share = pdfFor ?: return@PdfQualityAlert
            pdfFor = null
            vm.viewModelScope.launch {
                vm.shareFromGallery(share.artworks, "PDF", quality.jpeg, share.group)?.let { (files, mime) -> offerToShare(vm, context, files, mime) }
            }
        }
        opening?.let { o ->
            PinchOpeningOverlay(o, vm.galleryVersion) { opened ->
                if (opened) {
                    val all = vm.artworks
                    previewFrom = all.indexOfFirst { it.dir.name == o.artwork.dir.name }.coerceAtLeast(0)
                    previewing = all
                }
                opening = null
            }
        }
        previewing?.let { list -> ArtworkPreview(list, vm.galleryVersion, previewFrom, playing = vm.inFront) { previewing = null } }
        // a sheet sliding up over the gallery, and back down
        androidx.compose.animation.AnimatedVisibility(
            vm.customCanvasOpen,
            enter = androidx.compose.animation.slideInVertically(Motion.studioIn()) { it },
            exit = androidx.compose.animation.slideOutVertically(Motion.studioOut()) { it },
        ) { CustomCanvasScreen(vm) { newCanvas = false } }
        // only a slow artwork (a big one) shows it is being opened; a quick one just zooms in
        var slowOpening by remember { mutableStateOf(false) }
        LaunchedEffect(vm.opening, vm.activeOpeningFlight != null) {
            slowOpening = false
            if (vm.opening && vm.activeOpeningFlight == null) {
                delay(kotlin.time.Duration.parse("PT0.25S"))
                slowOpening = true
            }
        }
        if (vm.opening && slowOpening && vm.activeOpeningFlight == null) {
            Box(Modifier.fillMaxSize().background(Color(0x66000000)), contentAlignment = Alignment.Center) {
                Text(tr("Opening?"), color = Pc.Text, fontSize = 17.sp)
            }
        }
        vm.message?.let { text ->
            LaunchedEffect(text) {
                delay(kotlin.time.Duration.parse("PT3S"))
                vm.message = null
            }
        }
        FadingValue(renaming, Motion.renameFade()) { a, shown ->
            RenameArtwork(a, vm.galleryVersion, vm.thumbAt[a.dir.name], closing = renaming == null, shown = shown) { name ->
                if (name != a.name) vm.renameArtwork(a, name)
                renaming = null
            }
        }
        // a stack: its top artwork shown, under the stack's name
        FadingValue(renamingStack, Motion.renameFade()) { st, shown ->
            val top = st.artworks.firstOrNull()
            if (top == null) {
                renamingStack = null
                return@FadingValue
            }
            RenameArtwork(top.copy(name = st.name), vm.galleryVersion, vm.thumbAt[top.dir.name], closing = renamingStack == null, shown = shown) { name ->
                if (name != st.name) vm.renameStack(st, name)
                renamingStack = null
            }
        }
        FadingValue(vm.message, Motion.message()) { text, shown ->
            if (!Pc.disableLiquidGlass) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(32.dp)
                        .graphicsLayer { alpha = shown },
                ) {
                    GalleryLiquidGlassPill(
                        galleryLayer = galleryLayer,
                        galleryOrigin = liveGalleryOrigin,
                        scrollTick = { scrollTick() + (shown * 1000f).toInt() },
                        glassAlpha = shown,
                    ) {
                        Text(
                            text,
                            color = Pc.GalleryTitle,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        )
                    }
                }
            } else {
                Text(
                    text,
                    color = Pc.Text,
                    modifier = Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = shown }.padding(32.dp).clip(SmoothRoundedCornerShape(10.dp))
                        .background(Pc.Panel).padding(horizontal = 18.dp, vertical = 12.dp),
                )
            }
        }

        if (defaultSignatureOpen) {
            DefaultSignatureDialog(vm) { defaultSignatureOpen = false }
        }
        androidx.compose.animation.AnimatedVisibility(
            vm.gestureControlsOpen && vm.session == null,
            enter = androidx.compose.animation.slideInVertically(Motion.studioIn()) { it },
            exit = androidx.compose.animation.slideOutVertically(Motion.studioOut()) { it },
        ) {
            Box(Modifier.fillMaxSize()) { GestureControls(vm) }
        }
        androidx.compose.animation.AnimatedVisibility(
            about,
            enter = androidx.compose.animation.fadeIn(tween(300)),
            exit = androidx.compose.animation.fadeOut(tween(150)),
        ) {
            AboutApp(
                onRecover = {
                    if (recovery == null) {
                        scope.launch {
                            // the card shows long enough to be read, however quick the search
                            recovery = 0f
                            val pie = launch { androidx.compose.animation.core.animate(0f, 0.95f, animationSpec = tween(RECOVERY_SEARCH_MS)) { v, _ -> recovery = v } }
                            vm.recoverLostArtworks()
                            pie.join()
                            recovered = true
                            kotlinx.coroutines.delay(kotlin.time.Duration.parse("PT0.9S"))
                            recovery = null
                            recovered = false
                            about = false
                        }
                    }
                },
                onShareLog = { shareLog(context, vm.viewModelScope) { vm.message = LOG_NOT_READY } },
            ) { about = false }
        }
        RecoveryProgress(recovery, recovered)

        // deleting what Select picked (a stack with its artworks), or one swiped to
        Alert(
            deletingSelected,
            title = { p -> p.deleteTitle },
            message = { p -> p.deleteMessage },
            action = tr("Delete"),
            icon = PcIcons.Trash,
            onCancel = { deletingSelected = null },
            onAction = { p ->
                vm.deleteEntries(p.entries)
                deletingSelected = null
                endSelecting()
            },
        )
        Alert(
            deletingStack,
            title = { st -> tr("Delete “{0}”?", st.name) },
            message = { st -> tr("Its {0} artworks go with it. This can't be undone.", st.artworks.size) },
            action = tr("Delete"),
            icon = PcIcons.Trash,
            onCancel = { deletingStack = null },
            onAction = { st ->
                vm.deleteStack(st)
                deletingStack = null
            },
        )
        Alert(
            deleting,
            title = { a -> tr("Delete “{0}”?", a.name) },
            message = { tr("This can't be undone.") },
            action = tr("Delete"),
            icon = PcIcons.Trash,
            onCancel = { deleting = null },
            onAction = { a ->
                vm.deleteArtwork(a)
                deleting = null
            },
        )
        Alert(
            deletingTag,
            title = { t -> tr("Delete “{0}”?", t.label) },
            message = { t ->
                val n = tagStore.countOf(t, allArtworkFolders)
                if (n > 0) {
                    tr("It will be removed from {0} artwork(s). Your artworks won't be deleted.", n)
                } else {
                    tr("This tag will be permanently removed.")
                }
            },
            action = tr("Delete"),
            icon = PcIcons.Trash,
            onCancel = { deletingTag = null },
            onAction = { doomed ->
                if ((sidebarSection as? GallerySection.Tag)?.tag?.id == doomed.id) {
                    sidebarSection = GallerySection.OnDevice
                }
                tagStore.deleteCustomTag(doomed.id)
                deletingTag = null
            },
        )
        // an artwork whose opening closed the app last time: opened again only when asked to (it can
        // be shared, duplicated or deleted from the gallery meanwhile); its log (that run's, kept for
        // it) shared from here, with no canvas to open for Help's
        Alert(
            vm.openingEndedApp,
            title = { io.github.artcraftandroid.procraft.core.openingEndedAppTitle() },
            // how that run ended, where Android kept it: short of memory, a crash (the log asked for), or
            // not known (the log asked for too)
            message = { o -> io.github.artcraftandroid.procraft.core.openingEndedAppSaidAfter(o.end) },
            action = tr("Open Anyway"),
            destructive = false,
            extra = tr("Share Log"),
            onExtra = { shareLog(context, vm.viewModelScope) { vm.message = LOG_NOT_READY } },
            onCancel = { vm.openingEndedApp = null },
            onAction = { o ->
                vm.openingEndedApp = null
                vm.openArtwork(o.artwork, anyway = true, then = o.then)
            },
        )
    }
    }
    }
    }
}

/**
 * The title row: the app's name (in a stack, the way back and its name), the capsule of Select,
 * Import and Photo and the new-canvas button, laid out by [fit]: in a narrow window some or all of
 * the buttons go under More ([onMore]) and the title shrinks to fit ([titleHeight] its height at
 * its own size), never wrapping.
 */
@Composable
private fun GalleryHeader(
    stack: String?,
    stackDepth: Int = 0,
    stackTreeOpen: Boolean = false,
    fit: io.github.artcraftandroid.procraft.core.GalleryHeaderFit,
    titleHeight: Dp,
    sidebarOpen: Boolean = false,
    sectionTitle: String = "ProCraft",
    sectionDot: Color? = null,
    sortMode: GallerySortMode = GallerySortMode.CUSTOM,
    sortOpen: Boolean = false,
    showSortAndActions: Boolean = true,
    onToggleSidebar: () -> Unit = {},
    onSort: () -> Unit = {},
    onSetSortOpen: (Boolean) -> Unit = {},
    onMore: () -> Unit,
    backLit: Boolean,
    onBackPlaced: (androidx.compose.ui.geometry.Rect) -> Unit,
    onBack: () -> Unit,
    onAbout: () -> Unit,
    onSelect: () -> Unit,
    onNew: () -> Unit,
    onImport: () -> Unit,
    onPhoto: () -> Unit,
    canBackToDevice: Boolean = false,
    onBackToDevice: () -> Unit = {},
    newCanvasOpen: Boolean = false,
    galleryLayer: GraphicsLayer,
    galleryOrigin: () -> Offset,
    scrollTick: () -> Int,
) {
    val gooey = LocalGallerySelectGooey.current
    androidx.compose.runtime.SideEffect {
        gooey?.galleryLayer = galleryLayer
        gooey?.galleryOriginProvider = galleryOrigin
    }
    Box(Modifier.fillMaxWidth().height(55.dp)) {
        // Top-left: Sidebar toggle + Section Title / ProCraft (rock-solid position, alpha fade only during Select morph)
        Row(
            Modifier.align(Alignment.CenterStart).padding(start = 18.dp).graphicsLayer { alpha = gooey?.normalLeftAlpha ?: 1f },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!sidebarOpen) {
                GalleryLiquidGlassPill(
                    galleryLayer = galleryLayer,
                    galleryOrigin = galleryOrigin,
                    scrollTick = scrollTick,
                    modifier = Modifier.size(40.dp),
                    onClick = onToggleSidebar,
                ) {
                    SidebarToggleGlyph(Pc.GalleryText)
                }
            }
            if (sidebarOpen) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    if (sectionDot != null && stack == null) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(sectionDot))
                    }
                    Text(
                        sectionTitle,
                        color = Pc.GalleryTitle,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else if (canBackToDevice && stack == null) {
                Row(
                    Modifier
                        .height(41.dp)
                        .clickable(
                            remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null,
                            onClick = onBackToDevice,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(PcIcons.ChevronLeft, contentDescription = tr("Back"), tint = Pc.Accent, modifier = Modifier.size(26.dp))
                    if (sectionDot != null) {
                        Box(Modifier.size(11.dp).clip(CircleShape).background(sectionDot))
                    }
                    Text(
                        sectionTitle,
                        color = Pc.GalleryTitle,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Column(
                    modifier = Modifier.clickable(
                        remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                        onClick = onAbout,
                    ),
                ) {
                    Row {
                        Text("Liquid Glass ", color = Pc.GalleryTitle, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text("EDITION", color = Color(0xFFFFD700), fontSize = 6.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(top = 1.dp))
                    }
                    Text(
                        "ProCraft",
                        color = Pc.GalleryTitle,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.offset(y = (-4).dp),
                    )
                }
            }
        }

        if (showSortAndActions) {
        Row(Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            val morphHost = LocalLiquidMorphHost.current

            // Procreate 6 style Stack Close / Tree Pill directly to the LEFT of Sort
            if (stack != null) {
                val density = LocalDensity.current
                val treeProg = morphHost?.progressOf("gallery_stack_tree") ?: 0f
                val treeTaken = stackTreeOpen || morphHost?.isTakenOver("gallery_stack_tree") == true
                val treeGlassAlpha = if (!treeTaken) 1f else (1f - ((treeProg - 0.02f) / 0.14f).coerceIn(0f, 1f))
                val pillInk = if (backLit) Pc.Accent else Pc.GalleryText
                Box(
                    Modifier
                        .padding(end = 10.dp)
                        .graphicsLayer { alpha = gooey?.normalContentAlpha ?: 1f }
                        .onGloballyPositioned {
                            val b = it.boundsInRoot()
                            val pad = with(density) { 10.dp.toPx() }
                            onBackPlaced(androidx.compose.ui.geometry.Rect(b.left - pad, b.top - pad, b.right + pad, b.bottom + pad))
                        },
                ) {
                    LiquidMorphAnchor(
                        anchorId = "gallery_stack_tree",
                        corner = 22.5.dp,
                        active = stackTreeOpen,
                        glassSurface = { Modifier },
                    ) {
                        GalleryLiquidGlassPill(
                            galleryLayer = galleryLayer,
                            galleryOrigin = galleryOrigin,
                            scrollTick = scrollTick,
                            modifier = Modifier.height(45.dp),
                            glassAlpha = treeGlassAlpha,
                            onClick = onBack,
                        ) {
                            Row(
                                Modifier.padding(start = 10.dp, end = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(PcIcons.ChevronLeft, contentDescription = tr("Back"), tint = pillInk, modifier = Modifier.size(20.dp))
                                Text(
                                    stack,
                                    color = pillInk,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 150.dp),
                                )
                                if (stackDepth >= 2) {
                                    Text("▾", color = pillInk.copy(alpha = 0.72f), fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
            val sortProg = morphHost?.progressOf("gallery_sort") ?: 0f
            val sortTaken = sortOpen || morphHost?.isTakenOver("gallery_sort") == true
            val sortGlassAlpha = if (!sortTaken) 1f else (1f - ((sortProg - 0.02f) / 0.14f).coerceIn(0f, 1f))
            LiquidMorphAnchor(
                anchorId = "gallery_sort",
                corner = 22.5.dp,
                active = sortOpen,
                glassSurface = { Modifier },
            ) {
                GalleryLiquidGlassPill(
                    galleryLayer = galleryLayer,
                    galleryOrigin = galleryOrigin,
                    scrollTick = scrollTick,
                    modifier = Modifier.height(45.dp).onSizeChanged { if (it.width > 0) gooey?.normalMainW = it.width.toFloat() },
                    glassAlpha = if (gooey?.active == true) 0f else sortGlassAlpha,
                ) {
                    Row(
                        Modifier
                            .padding(start = 8.dp, end = 14.dp)
                            .graphicsLayer {
                                val a = gooey?.normalContentAlpha ?: 1f
                                alpha = a
                                if (gooey?.active == true) {
                                    translationX = -10.dp.toPx() * (1f - a)
                                    val sc = 0.94f + 0.06f * a
                                    scaleX = sc
                                    scaleY = sc
                                }
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .width(58.dp)
                                .height(45.dp)
                                .jellyButton("btn_gallery_sort")
                                .holdDragTrigger(
                                    triggerId = "btn_gallery_sort",
                                    groupId = "gallery_sort",
                                    onTap = onSort,
                                    onDragOpen = { onSetSortOpen(true) },
                                    onDragDismiss = { onSetSortOpen(false) },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "Sort",
                                color = if (sortMode != GallerySortMode.CUSTOM) Pc.Accent else Pc.GalleryText,
                                fontSize = 16.sp,
                                fontWeight = if (sortMode != GallerySortMode.CUSTOM) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                        for (b in fit.buttons) {
                            val action: () -> Unit = when (b.action) {
                                GalleryAction.IMPORT -> onImport
                                GalleryAction.PHOTO -> onPhoto
                                GalleryAction.MORE -> onMore
                                else -> onSelect
                            }
                            Box(Modifier.width(b.width.dp).height(45.dp).clickable(onClick = action), contentAlignment = Alignment.Center) {
                                CapsuleLabel(b, fit, Pc.GalleryText)
                            }
                        }
                    }
                }
            }
            Box(
                Modifier.padding(start = 12.dp).size(44.dp, 45.dp),
                contentAlignment = Alignment.Center,
            ) {
                val plusProg = morphHost?.progressOf("gallery_new") ?: 0f
                val plusTaken = newCanvasOpen || morphHost?.isTakenOver("gallery_new") == true
                val plusGlassAlpha = if (!plusTaken) 1f else (1f - ((plusProg - 0.02f) / 0.14f).coerceIn(0f, 1f))
                LiquidMorphAnchor(
                    anchorId = "gallery_new",
                    corner = 21.dp,
                    active = newCanvasOpen,
                    glassSurface = { Modifier },
                ) {
                    GalleryLiquidGlassPill(
                        galleryLayer = galleryLayer,
                        galleryOrigin = galleryOrigin,
                        scrollTick = scrollTick,
                        modifier = Modifier.size(42.dp),
                        glassAlpha = if (gooey?.active == true) 0f else plusGlassAlpha,
                        onClick = onNew,
                    ) {
                        Icon(
                            PcIcons.Add,
                            contentDescription = tr("New canvas"),
                            tint = Pc.GalleryText,
                            modifier = Modifier.requiredSize(40.dp).graphicsLayer {
                                val p = gooey?.progress ?: 0f
                                val a = gooey?.normalPlusAlpha ?: 1f
                                alpha = a
                                rotationZ = p * 90f
                                val sc = 0.78f + 0.22f * a
                                scaleX = sc
                                scaleY = sc
                            },
                        )
                    }
                }
            }
        }
        }
    }
}

/** The title's name ([text]), on one line at its size shrunk as [fit] says, cut short if even then too long. */
@Composable
private fun GalleryTitle(text: String, ink: Color, fit: io.github.artcraftandroid.procraft.core.GalleryHeaderFit, modifier: Modifier) {
    Text(
        text,
        color = ink,
        fontSize = 36.sp * fit.titleScale,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = fit.titleRoom.dp).then(modifier),
    )
}

/** A capsule button's face: its name, or, More alone in the capsule, its glyph. */
@Composable
private fun CapsuleLabel(b: io.github.artcraftandroid.procraft.core.GalleryButton, fit: io.github.artcraftandroid.procraft.core.GalleryHeaderFit, ink: Color) {
    if (b.action == GalleryAction.MORE && fit.buttons.size == 1) {
        Icon(PcIcons.More, contentDescription = b.label, tint = ink, modifier = Modifier.size(24.dp))
    } else {
        Text(b.label, color = ink, fontSize = 16.sp)
    }
}

/**
 * Select's title row: upright, Share, Delete and More; on a wide screen Stack, Preview, Share,
 * Duplicate and Delete side by side (in a stack no Stack); in a narrow window More alone, as [fit]
 * lays it out. Each is dimmed until it can act on the [count] picked artworks and stacks (Stack on
 * two or more, [canStack]; More always opens, its rows greyed). Then the blue round button that
 * ends selecting.
 */
@Composable
private fun SelectHeader(
    title: String,
    fit: io.github.artcraftandroid.procraft.core.GalleryHeaderFit,
    titleHeight: Dp,
    count: Int,
    allSelected: Boolean,
    canSelectAll: Boolean,
    canStack: Boolean,
    moveOpen: Boolean,
    tagOpen: Boolean,
    onSelectAll: () -> Unit,
    onMove: () -> Unit,
    onTag: () -> Unit,
    onStack: () -> Unit,
    onPreview: () -> Unit,
    onShare: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onMore: () -> Unit,
    onDone: () -> Unit,
    galleryLayer: GraphicsLayer,
    galleryOrigin: () -> Offset,
    scrollTick: () -> Int,
) {
    val any = count > 0
    val morphHost = LocalLiquidMorphHost.current
    val moveProg = morphHost?.progressOf("gallery_select_move") ?: 0f
    val moveTaken = moveOpen || morphHost?.isTakenOver("gallery_select_move") == true
    val tagProg = morphHost?.progressOf("gallery_select_tag") ?: 0f
    val tagTaken = tagOpen || morphHost?.isTakenOver("gallery_select_tag") == true

    val gooey = LocalGallerySelectGooey.current
    androidx.compose.runtime.SideEffect {
        if (gooey?.galleryLayer == null) {
            gooey?.galleryLayer = galleryLayer
            gooey?.galleryOriginProvider = galleryOrigin
        }
    }
    Box(Modifier.fillMaxWidth().height(55.dp)) {
        Row(
            Modifier.align(Alignment.CenterStart).padding(start = 18.dp).graphicsLayer { alpha = gooey?.selectLeftAlpha ?: 1f },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                if (count > 0) "$count selected" else title,
                color = Pc.GalleryTitle,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 220.dp),
            )
        }
        Row(Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            // Select All / Deselect glass pill (label physically rides inside the splitting gooey droplet!)
            GalleryLiquidGlassPill(
                galleryLayer = galleryLayer,
                galleryOrigin = galleryOrigin,
                scrollTick = scrollTick,
                modifier = Modifier
                    .padding(end = 10.dp)
                    .graphicsLayer {
                        if (gooey?.active == true) {
                            translationX = gooey.selectAllSlidePx()
                        }
                    }
                    .onSizeChanged { if (it.width > 0) gooey?.selectAllW = it.width.toFloat() }
                    .height(45.dp),
                glassAlpha = if (gooey?.active == true) 0f else 1f,
                onClick = if (canSelectAll) onSelectAll else null,
            ) {
                Text(
                    if (allSelected) "Deselect" else "Select All",
                    color = if (!canSelectAll) Pc.GallerySize else if (allSelected) Pc.Accent else Pc.GalleryTitle,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 14.dp).graphicsLayer {
                        val a = gooey?.selectAllLabelAlpha ?: 1f
                        alpha = a
                        val sc = 0.80f + 0.20f * a
                        scaleX = sc
                        scaleY = sc
                    },
                )
            }

            // Main Select Actions glass capsule: Move + Tag + Stack/Preview/Share/Duplicate/Delete/More
            GalleryLiquidGlassPill(
                galleryLayer = galleryLayer,
                galleryOrigin = galleryOrigin,
                scrollTick = scrollTick,
                modifier = Modifier
                    .height(45.dp)
                    .onSizeChanged { if (it.width > 0) gooey?.selectMainW = it.width.toFloat() }
                    .drawWithContent {
                        if (gooey?.active == true) {
                            val liveW = gooey.currentMainWidthPx().coerceIn(1f, size.width.coerceAtLeast(1f))
                            val clipLeft = (size.width - liveW).coerceAtLeast(0f)
                            clipRect(left = clipLeft, top = 0f, right = size.width, bottom = size.height) {
                                this@drawWithContent.drawContent()
                            }
                        } else {
                            drawContent()
                        }
                    },
                glassAlpha = if (gooey?.active == true) 0f else 1f,
            ) {
                Row(
                    Modifier
                        .padding(start = 8.dp, end = 12.dp)
                        .graphicsLayer {
                            val a = gooey?.selectMainContentAlpha ?: 1f
                            alpha = a
                            if (gooey?.active == true) {
                                translationX = 14.dp.toPx() * (1f - a)
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LiquidMorphAnchor(
                        anchorId = "gallery_select_move",
                        corner = 22.5.dp,
                        active = moveOpen,
                        glassSurface = { Modifier },
                    ) {
                        Box(
                            Modifier.width(58.dp).height(45.dp).clickable(enabled = any, onClick = onMove),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "Move",
                                color = if (!any) Pc.GallerySize else if (moveTaken && moveProg > 0.05f) Pc.Accent else Pc.GalleryTitle,
                                fontSize = 15.5.sp,
                            )
                        }
                    }
                    LiquidMorphAnchor(
                        anchorId = "gallery_select_tag",
                        corner = 22.5.dp,
                        active = tagOpen,
                        glassSurface = { Modifier },
                    ) {
                        Box(
                            Modifier.width(48.dp).height(45.dp).clickable(enabled = any, onClick = onTag),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "Tag",
                                color = if (!any) Pc.GallerySize else if (tagTaken && tagProg > 0.05f) Pc.Accent else Pc.GalleryTitle,
                                fontSize = 15.5.sp,
                            )
                        }
                    }
                    for (b in fit.buttons) {
                        val (enabled, action) = when (b.action) {
                            GalleryAction.STACK -> canStack to onStack
                            GalleryAction.PREVIEW -> any to onPreview
                            GalleryAction.SHARE -> any to onShare
                            GalleryAction.DUPLICATE -> any to onDuplicate
                            GalleryAction.DELETE -> any to onDelete
                            else -> true to onMore
                        }
                        val w = (b.width * 0.92f).coerceAtLeast(52f)
                        Box(Modifier.width(w.dp).height(45.dp).clickable(enabled = enabled, onClick = action), contentAlignment = Alignment.Center) {
                            CapsuleLabel(b, fit, if (enabled) Pc.GalleryTitle else Pc.GallerySize)
                        }
                    }
                }
            }
            Box(
                Modifier
                    .padding(start = 12.dp)
                    .size(44.dp, 45.dp)
                    .clip(CircleShape)
                    .background(if (gooey?.active == true) Color.Transparent else Pc.tinted(Color(0xFF0190FF)))
                    .clickable(onClick = onDone),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    PcIcons.DoneTick,
                    contentDescription = tr("Done"),
                    tint = Color.White,
                    modifier = Modifier.requiredSize(40.dp).graphicsLayer {
                        val a = gooey?.selectDoneAlpha ?: 1f
                        alpha = a
                        rotationZ = -36f * (1f - a)
                        val sc = 0.68f + 0.32f * a
                        scaleX = sc
                        scaleY = sc
                    },
                )
            }
        }
    }
}

internal const val GALLERY_HEADER_LIQUID_GLASS_AGSL = """
uniform shader content;
uniform float2 uSize;
uniform float uRadius;
uniform float uDensity;
uniform float uIsLight;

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
    float2 c = clamp(q, float2(0.5), max(uSize - float2(0.5), float2(0.5)));
    return content.eval(c);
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

    // Input is hardware pre-blurred via RenderEffect.createBlurEffect (~6.8 dp); subtle 0.85 dp finish pass
    float s = max(0.85 * uDensity, 0.8);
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
    float3 tintRgb = mix(float3(0.085, 0.085, 0.085), float3(0.96, 0.96, 0.96), uIsLight);
    float tintAmt = mix(0.34, 0.44, uIsLight);
    rgb = mix(rgb, tintRgb, tintAmt);

    // Readability & frost diffusion guard on high-contrast backgrounds
    float postLuma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
    if (uIsLight < 0.5) {
        float glare = smoothstep(0.62, 0.95, postLuma);
        rgb = mix(rgb, float3(0.085, 0.085, 0.085), glare * 0.22);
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

@Composable
internal fun GalleryLiquidGlassPill(
    galleryLayer: GraphicsLayer,
    galleryOrigin: () -> Offset,
    scrollTick: () -> Int,
    modifier: Modifier = Modifier,
    showGlass: Boolean = true,
    glassAlpha: Float = if (showGlass) 1f else 0f,
    onClick: (() -> Unit)? = null,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    val isLight = Pc.light
    val clickMod = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    val gAlpha = if (showGlass) glassAlpha.coerceIn(0f, 1f) else 0f
    if (Pc.disableLiquidGlass) {
        Box(
            modifier.clip(CircleShape).background(Pc.Capsule.copy(alpha = Pc.Capsule.alpha * gAlpha))
                .border(1.dp, Pc.CapsuleEdge.copy(alpha = Pc.CapsuleEdge.alpha * gAlpha), CircleShape).then(clickMod),
            contentAlignment = Alignment.Center,
            content = content,
        )
        return
    }
    var boxOrigin by remember { mutableStateOf(Offset.Zero) }
    val boxCoordsRef = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val runtimeShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RuntimeShader(GALLERY_HEADER_LIQUID_GLASS_AGSL) else null
    }
    val galleryBg = Pc.GalleryBackground
    val shadowAmbient = (if (isLight) Color(0x1C000000) else Color(0x44000000)).let { it.copy(alpha = it.alpha * gAlpha) }
    val shadowSpot = (if (isLight) Color(0x28000000) else Color(0x66000000)).let { it.copy(alpha = it.alpha * gAlpha) }
    val specularEdge = (if (isLight) Color(0xB0FFFFFF) else Color(0x42FFFFFF)).let { it.copy(alpha = it.alpha * gAlpha) }
    Box(
        modifier
            .then(if (gAlpha > 0.005f) Modifier else Modifier)
            .clip(CircleShape)
            .then(clickMod),
        contentAlignment = Alignment.Center,
    ) {
        if (gAlpha > 0.005f) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && runtimeShader != null) {
                Box(
                    Modifier
                        .matchParentSize()
                        .onGloballyPositioned {
                            boxCoordsRef[0] = it
                            boxOrigin = it.positionInWindow()
                        }
                        .graphicsLayer {
                            alpha = gAlpha
                            val w = size.width
                            val h = size.height
                            if (w > 1f && h > 1f) {
                                runtimeShader.setFloatUniform("uSize", w, h)
                                runtimeShader.setFloatUniform("uRadius", h * 0.5f)
                                runtimeShader.setFloatUniform("uDensity", density)
                                runtimeShader.setFloatUniform("uIsLight", if (isLight) 1f else 0f)
                                val blurPx = (6.8f * density).coerceAtLeast(1f)
                                val blurFx = android.graphics.RenderEffect.createBlurEffect(
                                    blurPx,
                                    blurPx,
                                    android.graphics.Shader.TileMode.CLAMP,
                                )
                                val glassFx = android.graphics.RenderEffect.createRuntimeShaderEffect(runtimeShader, "content")
                                renderEffect = android.graphics.RenderEffect
                                    .createChainEffect(glassFx, blurFx)
                                    .asComposeRenderEffect()
                            }
                        }
                        .drawBehind {
                            drawRect(galleryBg)
                            val tick = scrollTick()
                            val _settled = GalleryCoordSpace.settledTick
                            if (tick >= Int.MIN_VALUE && _settled >= 0 && galleryLayer.size.width > 0 && galleryLayer.size.height > 0) {
                                val gOrig = galleryOrigin()
                                val (bOrig, bSx, bSy) = GalleryCoordSpace.windowOriginAndScale(boxCoordsRef[0], boxOrigin)
                                val layerScale = GalleryCoordSpace.contentScale.coerceIn(0.5f, 1.5f)
                                val relSx = layerScale / bSx
                                val relSy = layerScale / bSy
                                translate(left = (gOrig.x - bOrig.x) / bSx, top = (gOrig.y - bOrig.y) / bSy) {
                                    scale(scaleX = relSx, scaleY = relSy, pivot = Offset.Zero) {
                                        drawLayer(galleryLayer)
                                    }
                                }
                            }
                        },
                )
            } else {
                Box(
                    Modifier
                        .matchParentSize()
                        .background(if (isLight) Color(0xCCFFFFFF) else Color(0x88222222)),
                )
            }
        }
        content()
    }
}


@Composable
internal fun GalleryLiquidGlassSurface(
    corner: Dp,
    galleryLayer: GraphicsLayer,
    galleryOrigin: () -> Offset,
    scrollTick: () -> Int,
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    val isLight = Pc.light
    val shape = SmoothRoundedCornerShape(corner)
    var boxOrigin by remember { mutableStateOf(Offset.Zero) }
    val boxCoordsRef = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val runtimeShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RuntimeShader(GALLERY_HEADER_LIQUID_GLASS_AGSL) else null
    }
    val galleryBg = Pc.GalleryBackground
    val shadowAmbient = if (isLight) Color(0x1E000000) else Color(0x4A000000)
    val shadowSpot = if (isLight) Color(0x2A000000) else Color(0x6E000000)
    val specularEdge = if (isLight) Color(0xA8FFFFFF) else Color(0x3EFFFFFF)
    Box(
        modifier
            .clip(shape),
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && runtimeShader != null) {
            Box(
                Modifier
                    .matchParentSize()
                    .onGloballyPositioned {
                        boxCoordsRef[0] = it
                        boxOrigin = it.positionInWindow()
                    }
                    .graphicsLayer {
                        val w = size.width
                        val h = size.height
                        if (w > 1f && h > 1f) {
                            runtimeShader.setFloatUniform("uSize", w, h)
                            runtimeShader.setFloatUniform("uRadius", corner.toPx().coerceAtMost(minOf(w, h) * 0.5f))
                            runtimeShader.setFloatUniform("uDensity", density)
                            runtimeShader.setFloatUniform("uIsLight", if (isLight) 1f else 0f)
                            val blurPx = (6.8f * density).coerceAtLeast(1f)
                            val blurFx = android.graphics.RenderEffect.createBlurEffect(
                                blurPx,
                                blurPx,
                                android.graphics.Shader.TileMode.CLAMP,
                            )
                            val glassFx = android.graphics.RenderEffect.createRuntimeShaderEffect(runtimeShader, "content")
                            renderEffect = android.graphics.RenderEffect
                                .createChainEffect(glassFx, blurFx)
                                .asComposeRenderEffect()
                        }
                    }
                    .drawBehind {
                        drawRect(galleryBg)
                        val tick = scrollTick()
                        val _settled = GalleryCoordSpace.settledTick
                        if (tick >= Int.MIN_VALUE && _settled >= 0 && galleryLayer.size.width > 0 && galleryLayer.size.height > 0) {
                            val gOrig = galleryOrigin()
                            val (bOrig, bSx, bSy) = GalleryCoordSpace.windowOriginAndScale(boxCoordsRef[0], boxOrigin)
                            val layerScale = GalleryCoordSpace.contentScale.coerceIn(0.5f, 1.5f)
                            val relSx = layerScale / bSx
                            val relSy = layerScale / bSy
                            translate(left = (gOrig.x - bOrig.x) / bSx, top = (gOrig.y - bOrig.y) / bSy) {
                                scale(scaleX = relSx, scaleY = relSy, pivot = Offset.Zero) {
                                    drawLayer(galleryLayer)
                                }
                            }
                        }
                    },
            )
        } else {
            Box(
                Modifier
                    .matchParentSize()
                    .background(if (isLight) Color(0xD2FFFFFF) else Color(0xA81E1E1E)),
            )
        }
        content()
    }
}

private val RenameBlur = 20.dp

/** Where a renamed artwork rises to: fitted in a 281 x 280 frame 20 from the top, the field 20 under it. */
private val RenameFrameWidth = 281.dp
private val RenameFrameHeight = 280.dp
private val RenameTop = 20.dp
private val RenameArtMargin = 12.dp
private val RenameFieldGap = 20.dp
private val RenameFieldWidth = 262.dp
private val RenameFieldHeight = 38.dp
private val RenameFieldFill = Color(0x14FFFFFF)

/**
 * Renaming an artwork: it rises from its cell ([from], window pixels) to the top middle, enlarged,
 * with its name in a field under it and the keyboard up. Done, or tapped away, it calls [onDone]
 * with the name and fades away ([closing], [shown]).
 */
@Composable
private fun RenameArtwork(a: Artwork, version: Int, from: androidx.compose.ui.geometry.Rect?, closing: Boolean, shown: Float, onDone: (String) -> Unit) {
    // the last one decoded shows while it loads again (an artwork opened or closed, saved meanwhile),
    // so a canvas of another colour never flashes white
    val image by produceState(ThumbnailsShown.get(a.thumbnail.path), a.dir.path, a.modified, version) {
        val decoded = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(a.thumbnail.path)?.asImageBitmap() }
        if (decoded != null) ThumbnailsShown.put(a.thumbnail.path, decoded)
        value = decoded ?: value
    }
    var text by remember(a) { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(a.name, androidx.compose.ui.text.TextRange(0, a.name.length))) }
    val rise = remember(a) { androidx.compose.animation.core.Animatable(if (from == null) 1f else 0f) }
    LaunchedEffect(a) { rise.animateTo(1f, Motion.renameRise()) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(a) { focus.requestFocus() }
    var done by remember(a) { mutableStateOf(false) }
    // losing the focus it had (not the lack of it before it is first given) ends the renaming
    var focused by remember(a) { mutableStateOf(false) }
    fun finish() {
        if (done) return
        done = true
        onDone(text.text.trim().ifEmpty { a.name })
    }
    BackHandler(enabled = !closing) { finish() }
    val ratio = a.ratio
    BoxWithConstraints(
        Modifier.fillMaxSize().graphicsLayer { alpha = if (closing) shown else 1f }
            .pointerInput(a) { detectTapGestures { finish() } },
    ) {
        val density = LocalDensity.current
        var origin by remember { mutableStateOf(Offset.Zero) }
        // the art fitted in its frame, centred across the screen
        val (fw, fh) = (RenameFrameWidth - RenameArtMargin * 2) to (RenameFrameHeight - RenameArtMargin * 2)
        val (aw, ah) = if (ratio > fw / fh) fw to fw / ratio else fh * ratio to fh
        val to = with(density) {
            val left = (maxWidth - aw).toPx() / 2f
            val top = (RenameTop + (RenameFrameHeight - ah) / 2).toPx()
            androidx.compose.ui.geometry.Rect(left, top, left + aw.toPx(), top + ah.toPx())
        }
        val start = from?.translate(-origin) ?: to
        Canvas(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }) {
            val at = androidx.compose.ui.geometry.lerp(start, to, rise.value)
            val corner = 8.dp.toPx()
            val outline = androidx.compose.ui.graphics.Path().apply {
                addRoundRect(androidx.compose.ui.geometry.RoundRect(at, androidx.compose.ui.geometry.CornerRadius(corner)))
            }
            drawPath(outline, Color.White)
            image?.let { img ->
                clipPath(outline) {
                    drawImage(
                        img,
                        dstOffset = IntOffset(at.left.toInt(), at.top.toInt()),
                        dstSize = IntSize(at.width.toInt().coerceAtLeast(1), at.height.toInt().coerceAtLeast(1)),
                        filterQuality = thumbnailFilter(img, at.width, density.density),
                    )
                }
            }
        }
        androidx.compose.foundation.text.BasicTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            textStyle = androidx.compose.material3.LocalTextStyle.current.copy(color = Pc.Text, fontSize = 17.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(Pc.Accent),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { finish() }),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = RenameTop + RenameFrameHeight + RenameFieldGap)
                .size(RenameFieldWidth, RenameFieldHeight).graphicsLayer { alpha = rise.value }
                .clip(SmoothRoundedCornerShape(10.dp)).background(RenameFieldFill).focusRequester(focus)
                .onFocusChanged {
                    if (it.isFocused) focused = true else if (focused) finish()
                },
            decorationBox = { field -> Box(Modifier.fillMaxSize().padding(horizontal = 12.dp), contentAlignment = Alignment.Center) { field() } },
        )
    }
}

/** How far a swiped artwork fades back under its actions. */
private const val SWIPED_FADE = 0.64f

/** How faint an artwork's cell stays while it is dragged. */
private const val DRAGGED_ALPHA = 0.3f

/** The blue over an artwork (or stack) a dragged artwork would be stacked with. */
private val DropWash = Color(0x800064DC)

/** How long a dragged artwork rests on a stack (or a stack's way back) before it opens (the gallery): the shared core's. */
private val SPRING_MS = io.github.artcraftandroid.procraft.core.gallerySpringMs()

/** Where the gallery's own drags land: the grid showing (its state, and its place and height in the root), and a stack's way back. */
private class DropPlaces {
    var grid: androidx.compose.foundation.lazy.grid.LazyGridState? = null
    var gridAt = Offset.Zero
    var gridHeight = 0f
    var back: androidx.compose.ui.geometry.Rect? = null
}

/** How near the grid's top or bottom a drag scrolls it, and how far each frame. */
private val DragScrollEdge = 60.dp
private val DragScrollStep = 12.dp

/** Artwork [a]'s picture as it sits in its thumbnail's [box]: fitted, standing on the box's bottom. */
private fun fitted(box: androidx.compose.ui.geometry.Rect, a: Artwork): androidx.compose.ui.geometry.Rect = fittedIn(box, a.ratio)

/** A picture [ratio] wide to its height as it sits in a thumbnail's [box]: fitted, standing on the box's bottom. */
fun fittedIn(box: androidx.compose.ui.geometry.Rect, ratio: Float): androidx.compose.ui.geometry.Rect {
    val w = if (ratio <= box.width / box.height) box.height * ratio else box.width
    val h = w / ratio
    return androidx.compose.ui.geometry.Rect(box.center.x - w / 2f, box.bottom - h, box.center.x + w / 2f, box.bottom)
}

/** Where a drag over the gallery's grid is: the cell it would be stacked onto, or else the slot it would go in. */
private data class DropAt(val onto: String?, val slot: Int)

/**
 * Where point [p] (the grid's pixels) is over [entries] laid out in [grid]: over another's picture
 * (the thumbnail as it sits in its box, or a stack's box) it is that one, when [stacking]; anywhere
 * else the slot between cells it is nearest, before a cell's middle or after it.
 */
private fun dropAt(
    grid: androidx.compose.foundation.lazy.grid.LazyGridState,
    entries: List<GalleryEntry>,
    draggedNames: Set<String>,
    p: Offset,
    top: Float,
    box: androidx.compose.ui.geometry.Size,
    stacking: Boolean,
): DropAt? {
    val items = grid.layoutInfo.visibleItemsInfo
    for (info in items) {
        val x = info.offset.x.toFloat()
        val y = info.offset.y.toFloat()
        if (p.x < x || p.x >= x + info.size.width || p.y < y || p.y >= y + info.size.height) continue
        val e = entries.getOrNull(info.index) ?: return null
        val left = x + (info.size.width - box.width) / 2f
        val inBox = androidx.compose.ui.geometry.Rect(left, y + top, left + box.width, y + top + box.height)
        val picture = if (e is Artwork) fitted(inBox, e) else inBox
        if (stacking && e.dir.name !in draggedNames && picture.contains(p)) return DropAt(e.dir.name, info.index)
        return DropAt(null, if (p.x < x + info.size.width / 2f) info.index else info.index + 1)
    }
    val last = items.lastOrNull() ?: return null
    return if (last.index == entries.size - 1 && (p.y >= last.offset.y + last.size.height || (p.y >= last.offset.y && p.x >= last.offset.x + last.size.width))) DropAt(null, entries.size) else null
}

@Composable
private fun Modifier.galleryDrop(
    places: DropPlaces,
    entries: List<GalleryEntry>,
    cell: CellSize,
    inStack: Boolean,
    stacking: Boolean,
    onBack: () -> Unit,
    onOpen: (io.github.artcraftandroid.procraft.gallery.Stack) -> Unit,
    onBackLit: (Boolean) -> Unit,
    onOver: (String?) -> Unit,
    onEnded: () -> Unit,
    onMove: (List<GalleryEntry>, Int) -> Unit,
    onTakeOut: (List<GalleryEntry>) -> Unit,
    onStack: (List<GalleryEntry>, GalleryEntry) -> Unit,
    onFiles: (List<android.net.Uri>) -> Unit,
): Modifier {
    val now = androidx.compose.runtime.rememberUpdatedState(entries)
    val inStackNow = androidx.compose.runtime.rememberUpdatedState(inStack)
    val allowStack = androidx.compose.runtime.rememberUpdatedState(stacking)
    val back = androidx.compose.runtime.rememberUpdatedState(onBack)
    val open = androidx.compose.runtime.rememberUpdatedState(onOpen)
    val backLit = androidx.compose.runtime.rememberUpdatedState(onBackLit)
    val over = androidx.compose.runtime.rememberUpdatedState(onOver)
    val ended = androidx.compose.runtime.rememberUpdatedState(onEnded)
    val move = androidx.compose.runtime.rememberUpdatedState(onMove)
    val takeOut = androidx.compose.runtime.rememberUpdatedState(onTakeOut)
    val stack = androidx.compose.runtime.rememberUpdatedState(onStack)
    val files = androidx.compose.runtime.rememberUpdatedState(onFiles)
    val activity = androidx.compose.ui.platform.LocalContext.current.activity()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val sizes = androidx.compose.runtime.rememberUpdatedState(
        with(density) { Triple(39.dp.toPx(), androidx.compose.ui.geometry.Size(cell.width.toPx(), cell.thumb.toPx()), DragScrollEdge.toPx()) },
    )
    val scope = rememberCoroutineScope()
    var edge by remember { mutableIntStateOf(0) }
    LaunchedEffect(edge) {
        val step = with(density) { DragScrollStep.toPx() }
        while (edge != 0) {
            places.grid?.scrollBy(edge * step)
            androidx.compose.runtime.withFrameNanos { }
        }
    }
    val target = remember {
        object : androidx.compose.ui.draganddrop.DragAndDropTarget {
            var at: DropAt? = null
            var spring: kotlinx.coroutines.Job? = null
            var springOn: String? = null
            var onBackNow = false

            fun stopSpring() {
                spring?.cancel()
                spring = null
                springOn = null
                backLit.value(false)
            }

            fun springOn(on: String, then: () -> Unit) {
                if (springOn == on) return
                stopSpring()
                springOn = on
                backLit.value(on.isEmpty())
                spring = scope.launch {
                    kotlinx.coroutines.delay(kotlin.time.Duration.parse("PT0.6S"))
                    stopSpring()
                    then()
                }
            }

            fun draggedList(e: androidx.compose.ui.draganddrop.DragAndDropEvent): List<GalleryEntry>? =
                (e.toAndroidDragEvent().localState as? io.github.artcraftandroid.procraft.gallery.GalleryDrag)?.entries

            fun track(e: androidx.compose.ui.draganddrop.DragAndDropEvent) {
                val d = e.toAndroidDragEvent()
                val dragged = draggedList(e) ?: return
                val draggedNames = dragged.map { it.dir.name }.toSet()
                val r = Offset(d.x, d.y)
                onBackNow = inStackNow.value && places.back?.contains(r) == true
                if (onBackNow) {
                    at = null
                    edge = 0
                    over.value(null)
                    springOn("") { back.value() }
                    return
                }
                val p = r - places.gridAt
                val (top, box, near) = sizes.value
                edge = when {
                    p.y < near -> -1
                    p.y > places.gridHeight - near -> 1
                    else -> 0
                }
                at = places.grid?.let { dropAt(it, now.value, draggedNames, p, top, box, allowStack.value) }
                over.value(at?.onto)
                val targetStack = at?.onto?.let { name -> now.value.firstOrNull { it.dir.name == name } } as? io.github.artcraftandroid.procraft.gallery.Stack
                if (targetStack != null && targetStack.dir.name !in draggedNames) {
                    springOn(targetStack.dir.name) { open.value(targetStack) }
                } else {
                    stopSpring()
                }
            }

            override fun onEntered(event: androidx.compose.ui.draganddrop.DragAndDropEvent) = track(event)

            override fun onMoved(event: androidx.compose.ui.draganddrop.DragAndDropEvent) = track(event)

            override fun onExited(event: androidx.compose.ui.draganddrop.DragAndDropEvent) {
                at = null
                onBackNow = false
                edge = 0
                stopSpring()
                over.value(null)
            }

            override fun onDrop(event: androidx.compose.ui.draganddrop.DragAndDropEvent): Boolean {
                val dragged = draggedList(event) ?: run {
                    val uris = event.droppedFiles(activity)
                    if (uris.isNotEmpty()) files.value(uris)
                    return uris.isNotEmpty()
                }
                if (onBackNow && inStackNow.value) {
                    takeOut.value(dragged)
                    return true
                }
                val drop = at ?: return true
                val list = now.value
                val draggedNames = dragged.map { it.dir.name }.toSet()
                val onto = drop.onto?.let { name -> list.firstOrNull { it.dir.name == name } }
                if (onto != null && onto.dir.name !in draggedNames) {
                    stack.value(dragged, onto)
                } else {
                    val removedBefore = list.take(drop.slot.coerceIn(0, list.size)).count { it.dir.name in draggedNames }
                    val to = (drop.slot - removedBefore).coerceAtLeast(0)
                    move.value(dragged, to)
                }
                return true
            }

            override fun onEnded(event: androidx.compose.ui.draganddrop.DragAndDropEvent) {
                at = null
                onBackNow = false
                edge = 0
                stopSpring()
                ended.value()
            }
        }
    }
    return Modifier.dragAndDropTarget(
        shouldStartDragAndDrop = { it.toAndroidDragEvent().localState is io.github.artcraftandroid.procraft.gallery.GalleryDrag || it.fromElsewhere() },
        target = target,
    )
}
private val SwipePillWidth = 94.dp
private val SwipePillHeight = 56.dp
private val SwipePillFill get() = if (Pc.light) Color(0xFFF5F5F5) else Color(0xDB1C1C1C)
private val SwipePillInk get() = if (Pc.light) Color(0xFF575757) else Color(0xFFA9A9A9)
private val SwipeDeleteFill = Color(0xFFFE604D)

/**
 * An artwork's actions, Share, Duplicate and Delete, in a row over it: they grow in from the right
 * as it is swiped open ([open], 0..1, springing), and shrink back as it closes.
 */
@Composable
private fun SwipeActions(
    open: Float,
    modifier: Modifier,
    onShare: (androidx.compose.ui.geometry.Rect) -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    allTags: List<GalleryTag> = DEFAULT_GALLERY_TAGS,
    activeTag: GalleryTag? = null,
    onPickTag: ((GalleryTag?) -> Unit)? = null,
    backdropLayer: GraphicsLayer? = null,
    backdropOrigin: () -> Offset = { Offset.Zero },
    scrollTick: () -> Int = { 0 },
) {
    var shareAt by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    val useGlass = !Pc.disableLiquidGlass && backdropLayer != null
    val glassInk = if (Pc.light) Color(0xE6141414) else Color.White
    val deleteTint = if (Pc.light) Color(0x9CEB3B2E) else Color(0x96FF453A)
    Column(
        modifier.graphicsLayer {
            val k = 0.2f + 0.8f * open
            scaleX = k
            scaleY = k
            alpha = open.coerceIn(0f, 1f)
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0.5f)
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.requiredWidth(SwipePillWidth * 3 + 12.dp).height(SwipePillHeight),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for ((label, delete, action) in listOf(Triple("Share", false) { onShare(shareAt) }, Triple("Duplicate", false, onDuplicate), Triple("Delete", true, onDelete))) {
                val baseMod = Modifier
                    .size(SwipePillWidth, SwipePillHeight)
                    .then(if (label == "Share") Modifier.onGloballyPositioned { shareAt = it.boundsInWindow() } else Modifier)
                if (useGlass) {
                    GalleryLiquidGlassSurface(
                        corner = 16.dp,
                        galleryLayer = backdropLayer!!,
                        galleryOrigin = backdropOrigin,
                        scrollTick = scrollTick,
                        modifier = baseMod,
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .then(if (delete) Modifier.background(deleteTint) else Modifier)
                                .clickable(onClick = action),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(label, color = if (delete) Color.White else glassInk, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                } else {
                    Box(
                        baseMod
                            .clip(SmoothRoundedCornerShape(14.dp))
                            .background(if (delete) SwipeDeleteFill else SwipePillFill)
                            .clickable(onClick = action),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, color = if (delete) Color.White else SwipePillInk, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
        if (onPickTag != null) {
            SwipeTagDotsBar(
                tags = allTags,
                currentTag = activeTag,
                onPickTag = onPickTag,
                backdropLayer = backdropLayer,
                backdropOrigin = backdropOrigin,
                scrollTick = scrollTick,
            )
        }
    }
}

/**
 * Artworks to share, the swiped Share button's place (window pixels; none from Select), and what
 * several of them shared as one PDF are named.
 */
private class GalleryShare(val artworks: List<Artwork>, val from: androidx.compose.ui.geometry.Rect?, val group: String)

private val FormatsWidth = 260.dp
private val FormatsTitleHeight = 55.dp
private val FormatsRow = 40.dp
private val FormatsHeight = FormatsTitleHeight + FormatsRow * CanvasViewModel.SHARE_FORMATS.size + (CanvasViewModel.SHARE_FORMATS.size - 1).dp + 10.dp

/** Where Share's formats go: their top left, the arrow's side and place, and where they grow from. */
private class FormatsPlace(val left: Dp, val top: Dp, val origin: androidx.compose.ui.graphics.TransformOrigin)

/** Select's Share button's centre: left of Delete and More, in the capsule 77 from the right. */
private fun selectShareCentre(screenWidth: Dp): Dp = screenWidth - 20.dp - 44.dp - 13.dp - 61.dp - 70.dp - 65.dp / 2

/**
 * Beside a swiped artwork's Share ([from], dp), pointing at it, on its right where they fit and
 * else on its left, kept 2 inside the screen; with no button, under Select's Share, centred on it
 * and 15 below it, kept 4 inside.
 */
private fun formatsPlace(from: androidx.compose.ui.geometry.Rect?, screenWidth: Dp, screenHeight: Dp, selectShare: Dp): FormatsPlace {
    if (from == null) {
        val left = (selectShare - FormatsWidth / 2).coerceIn(4.dp, (screenWidth - 4.dp - FormatsWidth).coerceAtLeast(4.dp))
        return FormatsPlace(left, 69.dp, androidx.compose.ui.graphics.TransformOrigin((selectShare - left) / FormatsWidth, 0f))
    }
    val gap = 2.dp
    val centreY = from.center.y.dp
    val top = (centreY - FormatsHeight / 2).coerceIn(2.dp, (screenHeight - 2.dp - FormatsHeight).coerceAtLeast(2.dp))
    val arrowAt = (centreY - top).coerceIn(Pc.PopoverCorner + Pc.ArrowHeight, FormatsHeight - Pc.PopoverCorner - Pc.ArrowHeight)
    val total = FormatsWidth + Pc.ArrowHeight
    val y = arrowAt / FormatsHeight
    // on the side of the pill with more room (right of a pill left of the middle), the other if
    // that side is too narrow
    val roomRight = screenWidth - 2.dp - from.right.dp - gap
    val roomLeft = from.left.dp - gap - 2.dp
    val right = if (roomRight >= roomLeft) roomRight >= total || roomLeft < total else roomLeft < total && roomRight >= total
    return if (right) {
        FormatsPlace(from.right.dp + gap, top, androidx.compose.ui.graphics.TransformOrigin(0f, y))
    } else {
        FormatsPlace((from.left.dp - gap - total).coerceAtLeast(2.dp), top, androidx.compose.ui.graphics.TransformOrigin(1f, y))
    }
}

/** Share's formats, the animated ones last: a tap on one shares in it. */
@Composable
private fun ImageFormats(
    modifier: Modifier,
    galleryLayer: GraphicsLayer? = null,
    galleryOrigin: () -> Offset = { Offset.Zero },
    scrollTick: () -> Int = { 0 },
    onPick: (String) -> Unit,
) {
    val glassOn = !Pc.disableLiquidGlass && galleryLayer != null
    val groupBg = if (glassOn) (if (Pc.light) Color(0x28FFFFFF) else Color(0x14FFFFFF)) else Pc.ActionsGroup
    val sep = if (glassOn) (if (Pc.light) Color(0x18000000) else Color(0x22FFFFFF)) else Pc.ActionsSeparator
    val body: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
        Box(Modifier.height(FormatsTitleHeight).padding(start = 22.dp), contentAlignment = Alignment.CenterStart) {
            Text(tr("Image Format"), color = Pc.PanelTitle, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp).clip(SmoothRoundedCornerShape(18.dp)).background(groupBg)) {
            for ((i, format) in CanvasViewModel.SHARE_FORMATS.withIndex()) {
                Box(Modifier.fillMaxWidth().height(FormatsRow).clickable { onPick(format) }.padding(start = 16.dp), contentAlignment = Alignment.CenterStart) {
                    Text(format, color = Pc.PanelTitle, fontSize = 17.sp)
                }
            }
        }
    }
    if (glassOn) {
        GalleryLiquidGlassSurface(
            corner = 24.dp,
            galleryLayer = galleryLayer!!,
            galleryOrigin = galleryOrigin,
            scrollTick = scrollTick,
            modifier = modifier.width(FormatsWidth),
        ) {
            Column(Modifier.fillMaxWidth().takingItsPresses(), content = body)
        }
    } else {
        Popover(FormatsWidth, modifier, fill = Pc.GalleryPopover, content = body)
    }
}

/** A row of More's list: its name, whether it can act now (else greyed), and what it does. */
private class MoreRow(val label: String, val enabled: Boolean, val onClick: () -> Unit)

/**
 * More's list, of what the title row has no room for: selecting, Preview, Stack (two or more;
 * none in a stack) and Duplicate, and in a narrow window Share and Delete too; else Import and
 * Photo, and in a narrow window Select too.
 */
@Composable
private fun MoreOptions(
    modifier: Modifier,
    arrowX: Dp,
    rows: List<MoreRow>,
    galleryLayer: GraphicsLayer? = null,
    galleryOrigin: () -> Offset = { Offset.Zero },
    scrollTick: () -> Int = { 0 },
) {
    val glassOn = !Pc.disableLiquidGlass && galleryLayer != null
    val groupBg = if (glassOn) (if (Pc.light) Color(0x28FFFFFF) else Color(0x14FFFFFF)) else Pc.ActionsGroup
    val sep = if (glassOn) (if (Pc.light) Color(0x18000000) else Color(0x22FFFFFF)) else Pc.ActionsSeparator
    val body: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
        Text(tr("More Options"), color = Pc.PanelTitle, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 24.dp, top = 14.dp, bottom = 12.dp))
        Column(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 12.dp).clip(SmoothRoundedCornerShape(18.dp)).background(groupBg)) {
            for ((i, row) in rows.withIndex()) {
                Box(Modifier.fillMaxWidth().height(44.dp).clickable(enabled = row.enabled, onClick = row.onClick).padding(start = 16.dp), contentAlignment = Alignment.CenterStart) {
                    Text(row.label, color = if (row.enabled) Pc.PanelTitle else Pc.ActionsDisabled, fontSize = 17.sp)
                }
            }
        }
    }
    if (glassOn) {
        GalleryLiquidGlassSurface(
            corner = 24.dp,
            galleryLayer = galleryLayer!!,
            galleryOrigin = galleryOrigin,
            scrollTick = scrollTick,
            modifier = modifier.width(250.dp),
        ) {
            Column(Modifier.fillMaxWidth().takingItsPresses(), content = body)
        }
    } else {
        Popover(250.dp, arrowX, modifier, fill = Pc.GalleryPopover, content = body)
    }
}

/**
 * A stack: its newest artwork on two more cards, the name, and how many it holds; a tap opens it.
 * While selecting ([chosen] not null) its top card has an artwork's mark, filled when picked.
 */
@Composable
private fun StackCell(
    s: io.github.artcraftandroid.procraft.gallery.Stack,
    version: Int,
    chosen: Boolean?,
    wash: Boolean,
    modifier: Modifier,
    onPlaced: (androidx.compose.ui.geometry.Rect) -> Unit,
    onSwipe: (Float, Float) -> Unit,
    onDrag: (Offset) -> Unit,
    onRename: () -> Unit,
    onOpen: () -> Unit,
) {
    val top = s.artworks.firstOrNull() ?: return
    val cell = LocalCell.current
    val view = LocalView.current
    // where the cell is in the window, for where the drag picture is held
    val cellAt = remember { arrayOf(Offset.Zero) }
    Column(
        modifier.height(cell.pitch).onGloballyPositioned {
            onPlaced(GalleryCoordSpace.unclippedRect(it))
            cellAt[0] = it.positionInWindow()
        }.pointerInput(s, chosen) {
            // a tap opens it (on its name, renames it); moved across, it is swiped ([onSwipe], how
            // far across and down); held and moved, it is dragged ([onDrag], with the finger's
            // place in the window)
            awaitEachGesture {
                val down = awaitFirstDown()
                var up: androidx.compose.ui.input.pointer.PointerInputChange? = null
                var moved: Offset? = null
                val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (up == null && moved == null) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        val d = c.position - down.position
                        if (!c.pressed) up = c else if (d.getDistance() > viewConfiguration.touchSlop) moved = d
                    }
                    false
                } ?: true
                moved?.let { d ->
                    onSwipe(d.x, d.y)
                    return@awaitEachGesture
                }
                if (!held) {
                    up?.let {
                        it.consume()
                        if (it.position.y > (39.dp + cell.thumb + 8.dp).toPx()) onRename() else onOpen()
                    }
                    return@awaitEachGesture
                }
                view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                while (true) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    c.consume()
                    if (!c.pressed) break
                    if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                        onDrag(cellAt[0] + c.position)
                        break
                    }
                }
            }
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.padding(top = 39.dp).size(cell.width, cell.thumb), contentAlignment = Alignment.BottomCenter) {
            // Real stack preview: show actual artworks inside the folder (up to 3 distinct cards, back-to-front)
            val cards = s.artworks.take(3)
            if (cards.size >= 3) {
                Box(
                    Modifier.graphicsLayer {
                        rotationZ = 7f
                        translationX = 8.dp.toPx()
                        translationY = (-3).dp.toPx()
                        scaleX = 0.93f
                        scaleY = 0.93f
                    },
                    contentAlignment = Alignment.BottomCenter,
                ) { Thumbnail(cards[2], version) }
            }
            if (cards.size >= 2) {
                Box(
                    Modifier.graphicsLayer {
                        rotationZ = -5.5f
                        translationX = (-7).dp.toPx()
                        translationY = (-1.5f).dp.toPx()
                        scaleX = 0.96f
                        scaleY = 0.96f
                    },
                    contentAlignment = Alignment.BottomCenter,
                ) { Thumbnail(cards[1], version) }
            }
            Thumbnail(top, version, chosen, wash = wash)
        }
        Text(s.name, color = if (chosen == true) Color.White else Pc.GalleryText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(top = 12.dp))
        Text(tr("{0} artworks", s.artworks.size), color = Pc.GallerySize, fontSize = 10.sp)
    }
}

/**
 * An artwork two fingers are spreading open: its thumbnail where it showed (window pixels), how far
 * the fingers have spread it and moved, and whether they have let go.
 */
private class PinchOpening(val artwork: Artwork, val from: androidx.compose.ui.geometry.Rect) {
    var scale by mutableFloatStateOf(1f)
    var moved by mutableStateOf(Offset.Zero)
    var letGo by mutableStateOf(false)
}

/** Pinched in, an artwork being spread open shrinks no further than this. */
private const val PINCH_LEAST = 0.6f

/**
 * An artwork spread open by two fingers ([o]): its picture follows them out of its thumbnail's
 * place, the gallery darkening behind it as it nears the whole screen; let go, it settles fitted
 * over black and [done] is told true (Preview takes over), or, spread too little, back into its
 * place and [done] is told false.
 */
private val PreviewCardCorner = 24.dp

private fun previewCardBounds(screen: androidx.compose.ui.geometry.Size, ratio: Float, density: Float): androidx.compose.ui.geometry.Rect {
    val safeRatio = ratio.coerceIn(0.25f, 4f)
    val screenWdp = screen.width / density
    val arrowReserve = (if (screenWdp > 520f) 180f else 124f) * density
    val topReserve = (42f * density).coerceAtLeast(screen.height * 0.055f)
    val bottomReserve = (screen.height * 0.20f).coerceIn(112f * density, 190f * density)
    val availW = (screen.width - arrowReserve).coerceIn(screen.width * 0.48f, screen.width * 0.78f)
    val availH = (screen.height - topReserve - bottomReserve).coerceAtLeast(screen.height * 0.48f)
    val (w, h) = if (availW / availH > safeRatio) {
        (availH * safeRatio) to availH
    } else {
        availW to (availW / safeRatio)
    }
    val top = topReserve + (availH - h) * 0.42f
    return androidx.compose.ui.geometry.Rect(
        Offset((screen.width - w) / 2f, top),
        androidx.compose.ui.geometry.Size(w, h),
    )
}

@Composable
private fun PinchOpeningOverlay(o: PinchOpening, version: Int, done: (Boolean) -> Unit) {
    val containerSize = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val side = maxOf(containerSize.width, containerSize.height)
    val initial = remember(o.artwork.dir.path, version) { PreviewCache.peekMem(o.artwork) }
    val image by produceState<ImageBitmap?>(initial, o.artwork.dir.path, version, side) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                PreviewCache.readDisk(o.artwork, side)
                    ?: BitmapFactory.decodeFile(o.artwork.thumbnail.path)?.asImageBitmap()
            }
        }
        val sharp = withContext(Dispatchers.IO) { PreviewCache.loadOrBuild(o.artwork, side) }
        if (sharp != null) value = sharp
    }
    val settle = remember { androidx.compose.animation.core.Animatable(0f) }
    var held by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var opens by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screen = with(density) { androidx.compose.ui.geometry.Size(maxWidth.toPx(), maxHeight.toPx()) }
        val from = o.from
        val full = previewCardBounds(screen, o.artwork.ratio, density.density)
        val following = androidx.compose.ui.geometry.Rect(
            from.center + o.moved - Offset(from.width * o.scale / 2f, from.height * o.scale / 2f),
            androidx.compose.ui.geometry.Size(from.width * o.scale, from.height * o.scale),
        )
        LaunchedEffect(o.letGo) {
            if (!o.letGo) return@LaunchedEffect
            held = following
            opens = o.scale >= Motion.ARTWORK_PINCH_OPEN
            settle.animateTo(1f, Motion.pinchSettle())
            done(opens)
        }
        val shown = held?.let { h ->
            val target = if (opens) full else from
            val k = settle.value
            androidx.compose.ui.geometry.Rect(
                androidx.compose.ui.geometry.lerp(h.topLeft, target.topLeft, k),
                androidx.compose.ui.geometry.lerp(h.bottomRight, target.bottomRight, k),
            )
        } ?: following
        val progress = ((shown.width - from.width) / (full.width - from.width).coerceAtLeast(1f)).coerceIn(0f, 1f)
        val scrim = if (Pc.light) Color(0x28F2F2F7) else Color(0x52000000)
        Box(Modifier.fillMaxSize().background(scrim.copy(alpha = scrim.alpha * progress)))
        val corner = PreviewCardCorner * progress
        val shape = SmoothRoundedCornerShape(corner)
        image?.let { img ->
            Box(
                Modifier
                    .offset { IntOffset(shown.left.roundToInt(), shown.top.roundToInt()) }
                    .size(with(density) { shown.width.toDp() }, with(density) { shown.height.toDp() })
                    .clip(shape),
            ) {
                ThumbnailImage(img, o.artwork.name, ContentScale.Crop, smooth = true)
            }
        }
    }
}

/**
 * Artworks one at a time over the whole screen, from the one at [start]: the picked ones, or the
 * gallery's from a thumbnail spread open; swiped through, closed by its cross (pinching in doesn't
 * close it, as measured).
 */
private const val PREVIEW_REFLECTION_AGSL = """
uniform shader img;
uniform float2 uSize;
uniform float uCardW;
uniform float uCardH;
uniform float2 uImgSize;
uniform float uCorner;
uniform float uIsLight;

half4 sampleImg(float2 uv) {
    float2 c = clamp(uv, float2(0.002), float2(0.998));
    return img.eval(c * uImgSize);
}

half4 main(float2 fragCoord) {
    float w = max(uSize.x, 1.0);
    float h = max(uSize.y, 1.0);
    float v = clamp(fragCoord.y / h, 0.0, 1.0);

    // Perspective trapezoidal flare like ColorOS Flux / Magazine floor reflection
    float spread = 1.0 + v * 0.26;
    float halfReflW = max(uCardW * 0.5 * spread, 1.0);
    float dx = fragCoord.x - w * 0.5;
    float nx = dx / halfReflW;

    float uvX = nx * 0.5 + 0.5;
    float uvY = 0.992 - pow(max(v, 0.0001), 0.88) * 0.40;
    float2 baseUv = float2(uvX, uvY);

    // Progressive optical floor blur (sharper near bottom edge, softer further away)
    float aspect = max(uCardW / max(uCardH, 1.0), 0.25);
    float r = mix(0.015, 0.072, pow(max(v, 0.0001), 0.78));
    float2 rx = float2(r / aspect, r);

    half4 acc = sampleImg(baseUv) * 0.22;
    acc += sampleImg(baseUv + float2( rx.x,  0.0)) * 0.11;
    acc += sampleImg(baseUv + float2(-rx.x,  0.0)) * 0.11;
    acc += sampleImg(baseUv + float2( 0.0,  rx.y)) * 0.11;
    acc += sampleImg(baseUv + float2( 0.0, -rx.y)) * 0.11;
    acc += sampleImg(baseUv + float2( rx.x * 0.72,  rx.y * 0.72)) * 0.085;
    acc += sampleImg(baseUv + float2(-rx.x * 0.72,  rx.y * 0.72)) * 0.085;
    acc += sampleImg(baseUv + float2( rx.x * 0.72, -rx.y * 0.72)) * 0.085;
    acc += sampleImg(baseUv + float2(-rx.x * 0.72, -rx.y * 0.72)) * 0.085;

    float3 col = float3(acc.r, acc.g, acc.b);
    float luma = dot(col, float3(0.299, 0.587, 0.114));
    col = clamp(mix(float3(luma), col, mix(1.24, 1.16, uIsLight)), float3(0.0), float3(1.0));

    float topTaper = clamp(1.0 - v * 4.5, 0.0, 1.0);
    float cornerInset = (uCorner / max(uCardW * 0.5, 1.0)) * topTaper * topTaper * 0.42;
    float edgeSoft = mix(0.08, 0.36, v);
    float xMask = 1.0 - smoothstep(1.0 - edgeSoft - cornerInset, 1.0 + edgeSoft * 0.85, abs(nx));

    // Wide ambient floor bloom underneath the card
    float bloomX = 1.0 - smoothstep(0.65, 1.35, abs(nx));
    float bloomY = (1.0 - v) * (1.0 - v) * smoothstep(0.0, 0.08, v);
    float bloom = bloomX * bloomY * mix(0.30, 0.20, uIsLight);

    float yFade = pow(max(1.0 - v, 0.0001), 1.65) * smoothstep(0.0, 0.04, v);
    float coreAlpha = xMask * yFade * mix(0.60, 0.46, uIsLight);
    float alpha = clamp(coreAlpha + bloom, 0.0, 0.80) * float(acc.a);

    float sheen = exp(-nx * nx * 2.2) * exp(-v * 6.5) * mix(0.11, 0.06, uIsLight) * xMask;
    col = clamp(col + float3(sheen), float3(0.0), float3(1.0));

    return half4(half3(col * alpha), half(alpha));
}
"""

private const val PREVIEW_SHADER_MAX_SIDE = 640

private const val PREVIEW_PILL_LIQUID_GLASS_AGSL = """
uniform shader img;
uniform float2 uSize;
uniform float uRadius;
uniform float uDensity;
uniform float uIsLight;
uniform float2 uImgSize;
uniform float2 uCardSize;
uniform float2 uPillOffset;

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

half4 sampleCard(float2 cardPos) {
    float2 uv = clamp(cardPos / max(uCardSize, float2(1.0)), float2(0.0), float2(1.0));
    return img.eval(uv * uImgSize);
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
    float2 warpedCardPos = uPillOffset + fragCoord - n2d * refractPx;

    // 13-tap frosted Gaussian (~4.2 dp) for richer frosted glass with stretched rim refraction
    float s = max(4.2 * uDensity, 2.8);
    float r1 = 0.62 * s;
    float r2 = 1.45 * s;
    float r2d = 1.025 * s;

    half4 acc = sampleCard(warpedCardPos) * 0.16;
    acc += sampleCard(warpedCardPos + float2( r1,  r1)) * 0.10;
    acc += sampleCard(warpedCardPos + float2(-r1,  r1)) * 0.10;
    acc += sampleCard(warpedCardPos + float2( r1, -r1)) * 0.10;
    acc += sampleCard(warpedCardPos + float2(-r1, -r1)) * 0.10;
    acc += sampleCard(warpedCardPos + float2( r2,  0.0)) * 0.055;
    acc += sampleCard(warpedCardPos + float2(-r2,  0.0)) * 0.055;
    acc += sampleCard(warpedCardPos + float2(0.0,  r2)) * 0.055;
    acc += sampleCard(warpedCardPos + float2(0.0, -r2)) * 0.055;
    acc += sampleCard(warpedCardPos + float2( r2d,  r2d)) * 0.055;
    acc += sampleCard(warpedCardPos + float2(-r2d,  r2d)) * 0.055;
    acc += sampleCard(warpedCardPos + float2( r2d, -r2d)) * 0.055;
    acc += sampleCard(warpedCardPos + float2(-r2d, -r2d)) * 0.055;

    float3 rgb = float3(acc.rgb) / max(float(acc.a), 0.001);

    // Keep underlying colors vibrant as they diffuse through the frosted glass
    float luma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
    float satBoost = mix(1.22, 1.16, uIsLight);
    rgb = clamp(mix(float3(luma), rgb, satBoost), float3(0.0), float3(1.0));

    // Frosted slate-dark tint (dark) / richer frosted milky-white tint (light)
    float3 tintRgb = mix(float3(0.085, 0.085, 0.085), float3(0.96, 0.96, 0.96), uIsLight);
    float tintAmt = mix(0.34, 0.44, uIsLight);
    rgb = mix(rgb, tintRgb, tintAmt);

    // Readability & frost diffusion guard on high-contrast backgrounds
    float postLuma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
    if (uIsLight < 0.5) {
        float glare = smoothstep(0.62, 0.95, postLuma);
        rgb = mix(rgb, float3(0.085, 0.085, 0.085), glare * 0.22);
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
    return half4(half3(rgb * coverage), half(coverage));
}
"""

private const val PREVIEW_BUTTON_GLASS_AGSL = """
uniform float2 uSize;
uniform float uRadius;
uniform float uDensity;
uniform float uIsLight;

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

    // iOS26 transparent liquid glass v2: clean smoked-black / crystal-white + crisp 2.2 dp rim, zero inner shadow
    float2 n2d = liquidNormal(p, halfSize, radius);
    float bezel = max(min(9.0 * uDensity, minHalf * 0.56), 3.0 * uDensity);
    float t = clamp(-d / bezel, 0.0, 1.0);
    float uEdge = 1.0 - t;

    float3 baseCol = mix(float3(0.06, 0.06, 0.08), float3(0.97, 0.975, 0.99), uIsLight);
    float baseAlpha = mix(0.34, 0.30, uIsLight);

    float rimW = max(2.2 * uDensity, 2.0);
    float rimT = 1.0 - clamp(-d / rimW, 0.0, 1.0);
    float crispRim = (rimT * rimT) * smoothstep(0.0, max(0.85 * uDensity, 0.8), -d);
    float2 keyDir = normalize(float2(-0.55, -0.83));
    float2 bounceDir = normalize(float2(0.55, 0.83));
    float dKey = max(dot(n2d, keyDir), 0.0);
    float dBounce = max(dot(n2d, bounceDir), 0.0);
    float spec = (dKey * dKey * 0.48 + dBounce * dBounce * sqrt(max(dBounce, 0.0)) * 0.22 + 0.16) * crispRim;

    float outAlpha = clamp(baseAlpha + spec * 0.52, 0.0, 0.92) * coverage;
    float3 col = clamp(baseCol + float3(spec), float3(0.0), float3(1.0));
    return half4(half3(col * outAlpha), half(outAlpha));
}
"""

private data class PreviewMeta(
    val author: String,
    val signature: List<List<Offset>>,
    val modifiedText: String,
)

private data class PreviewShaderSource(
    val bitmap: Bitmap,
    val shader: BitmapShader,
    val bottomLuma: Float,
)

private fun previewShaderSourceOf(picture: ImageBitmap): PreviewShaderSource {
    val src = picture.asAndroidBitmap()
    val maxDim = maxOf(src.width, src.height)
    val bmp = if (maxDim > PREVIEW_SHADER_MAX_SIDE) {
        val scale = PREVIEW_SHADER_MAX_SIDE.toFloat() / maxDim
        val w = (src.width * scale).roundToInt().coerceAtLeast(1)
        val h = (src.height * scale).roundToInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        android.graphics.Canvas(out).drawBitmap(src, null, android.graphics.Rect(0, 0, w, h), paint)
        out
    } else {
        src
    }
    val w = bmp.width.coerceAtLeast(1)
    val h = bmp.height.coerceAtLeast(1)
    var lumaSum = 0f
    var samples = 0
    val yStart = (h * 0.82f).toInt().coerceIn(0, h - 1)
    val yEnd = (h * 0.96f).toInt().coerceIn(yStart, h - 1)
    val xStart = (w * 0.08f).toInt().coerceIn(0, w - 1)
    val xEnd = (w * 0.92f).toInt().coerceIn(xStart, w - 1)
    val yStep = ((yEnd - yStart) / 3).coerceAtLeast(1)
    val xStep = ((xEnd - xStart) / 7).coerceAtLeast(1)
    var yy = yStart
    while (yy <= yEnd) {
        var xx = xStart
        while (xx <= xEnd) {
            val px = bmp.getPixel(xx, yy)
            val a = ((px ushr 24) and 0xFF) / 255f
            val r = ((px ushr 16) and 0xFF) / 255f
            val g = ((px ushr 8) and 0xFF) / 255f
            val b = (px and 0xFF) / 255f
            val lum = (0.2126f * r + 0.7152f * g + 0.0722f * b) * a + (1f - a) * 0.5f
            lumaSum += lum
            samples++
            xx += xStep
        }
        yy += yStep
    }
    val avgLuma = if (samples > 0) lumaSum / samples else 0.5f
    val shader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        shader.filterMode = BitmapShader.FILTER_MODE_LINEAR
    }
    return PreviewShaderSource(bmp, shader, avgLuma)
}

private fun readPreviewMeta(a: Artwork): PreviewMeta {
    val jsonFile = java.io.File(a.dir, "artwork.json")
    val author = runCatching {
        if (!jsonFile.isFile) "" else {
            val obj = JSONObject(jsonFile.readText())
            val fromInfo = obj.optJSONObject("info")?.optString("author", "")?.trim().orEmpty()
            fromInfo.ifEmpty { obj.optString("author", "").trim() }
        }
    }.getOrDefault("")
    val signature = runCatching {
        io.github.artcraftandroid.procraft.core.readSignature(a.dir.path)
            .map { pts -> List(pts.size / 2) { j -> Offset(pts[j * 2], pts[j * 2 + 1]) } }
            .filter { it.size >= 2 }
    }.getOrDefault(emptyList())
    val ms = jsonFile.lastModified().takeIf { it > 0L } ?: a.modified
    val modifiedText = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))
    return PreviewMeta(author, signature, modifiedText)
}

@Composable
internal fun ArtworkPreview(list: List<Artwork>, version: Int, start: Int, playing: Boolean, onClose: () -> Unit) {
    var index by remember(list, start) { mutableIntStateOf(start) }
    var controls by remember { mutableStateOf(true) }
    val a = list.getOrNull(index) ?: return onClose()
    BackHandler(onBack = onClose)
    var cardBox by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(if (Pc.light) Color(0x28F2F2F7) else Color(0x52000000))
            .pointerInput(Unit) { detectTapGestures { onClose() } },
        contentAlignment = Alignment.TopStart,
    ) {
        val screen = with(density) { androidx.compose.ui.geometry.Size(maxWidth.toPx(), maxHeight.toPx()) }

        val containerSize = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
        val side = maxOf(containerSize.width, containerSize.height)
        val cachedSharp = remember(a.dir.path, version) { PreviewCache.peekMem(a) }
        val image by produceState<ImageBitmap?>(cachedSharp, a.dir.path, version) {
            if (value == null) {
                value = withContext(Dispatchers.IO) {
                    PreviewCache.readDisk(a, side)
                        ?: BitmapFactory.decodeFile(a.thumbnail.path)?.asImageBitmap()
                }
            }
        }
        val sharp by produceState<ImageBitmap?>(cachedSharp, a.dir.path, version, side) {
            value = cachedSharp
            val loaded = withContext(Dispatchers.IO) { PreviewCache.loadOrBuild(a, side) }
            if (loaded != null) value = loaded
        }
        LaunchedEffect(index, list, version, side) {
            listOfNotNull(list.getOrNull(index + 1), list.getOrNull(index - 1)).forEach { neighbor ->
                withContext(Dispatchers.IO) { PreviewCache.loadOrBuild(neighbor, side) }
            }
        }
        val played by produceState<PlayedFrames?>(null, a.dir.path, version) {
            value = null
            value = withContext(Dispatchers.Default) { readFrames(a.dir.path, side) }
        }
        val meta by produceState<PreviewMeta?>(null, a.dir.path, version) {
            value = withContext(Dispatchers.IO) { readPreviewMeta(a) }
        }
        var frame by remember(played) { mutableStateOf<ImageBitmap?>(null) }
        // (held while the app is away)
        androidx.compose.runtime.LaunchedEffect(played, playing) {
            val p = played ?: return@LaunchedEffect
            var at = 0u
            var step = 1
            while (playing) {
                frame = p.pictures.getOrNull(p.order.getOrElse(at.toInt()) { 0 })
                kotlinx.coroutines.delay(1000L / p.fps.coerceAtLeast(1))
                // round again, turned back, or (a single pass) staying on its last frame
                val next = io.github.artcraftandroid.procraft.core.animationNextStep(p.playback, p.order.size.toUInt(), at, step) ?: break
                at = next.at
                step = next.step
            }
        }
        val shownImg = frame ?: sharp ?: image
        val shaderSrc = remember(shownImg) { shownImg?.let(::previewShaderSourceOf) }
        val ratio = shownImg?.let { it.width.toFloat() / it.height.coerceAtLeast(1) } ?: a.ratio
        val targetRect = previewCardBounds(screen, ratio, density.density)
        val cardW = with(density) { targetRect.width.toDp() }
        val cardH = with(density) { targetRect.height.toDp() }
        val cardShape = SmoothRoundedCornerShape(PreviewCardCorner)
        var cardOrigin by remember { mutableStateOf(Offset.Zero) }

        // Magazine / ColorOS-style glossy floor reflection beneath the card
        val reflH = (screen.height - targetRect.bottom - 6f * density.density).coerceIn(72f * density.density, 175f * density.density)
        val reflW = (targetRect.width * 1.38f).coerceAtMost(screen.width * 0.96f)
        val reflLeft = ((screen.width - reflW) / 2f).roundToInt()
        val reflTop = (targetRect.bottom + 2f * density.density).roundToInt()
        if (shownImg != null && reflH > 20f) {
            PreviewFloorReflection(
                image = shownImg,
                shaderSrc = shaderSrc,
                cardWidthPx = targetRect.width,
                cardHeightPx = targetRect.height,
                modifier = Modifier
                    .offset { IntOffset(reflLeft, reflTop) }
                    .size(with(density) { reflW.toDp() }, with(density) { reflH.toDp() }),
            )
        }

        // Floating rounded artwork card
        Box(
            Modifier
                .offset { IntOffset(targetRect.left.roundToInt(), targetRect.top.roundToInt()) }
                .size(cardW, cardH)
                .clip(cardShape)
                .background(if (Pc.light) Color(0xFFF5F5F7) else Color(0xFF1C1C1E))
                .onSizeChanged { cardBox = it }
                .onGloballyPositioned { cardOrigin = it.positionInWindow() }
                .pointerInput(list) {
                    var moved = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { moved = 0f },
                        onDragEnd = {
                            if (moved < -60f && index < list.size - 1) index++ else if (moved > 60f && index > 0) index--
                        },
                    ) { c, dx ->
                        c.consume()
                        moved += dx
                    }
                }
                .pointerInput(Unit) { detectTapGestures { controls = !controls } },
            contentAlignment = Alignment.Center,
        ) {
            shownImg?.let {
                val painter = remember(it) { androidx.compose.ui.graphics.painter.BitmapPainter(it, filterQuality = FilterQuality.Medium) }
                Image(painter, contentDescription = a.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }

            // Bottom Liquid Glass watermark & metadata pill
            androidx.compose.animation.AnimatedVisibility(
                controls,
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                enter = androidx.compose.animation.fadeIn(tween(200)),
                exit = androidx.compose.animation.fadeOut(tween(150)),
            ) {
                PreviewLiquidGlassPill(
                    artworkName = a.name,
                    meta = meta,
                    shaderSrc = shaderSrc,
                    cardOrigin = cardOrigin,
                    cardSize = cardBox,
                    compact = cardW < 340.dp,
                )
            }
        }

        // Left / Right Liquid Glass navigation arrows & top-right close button
        androidx.compose.animation.AnimatedVisibility(
            controls,
            Modifier.fillMaxSize(),
            enter = androidx.compose.animation.fadeIn(tween(200)),
            exit = androidx.compose.animation.fadeOut(tween(150)),
        ) {
            Box(Modifier.fillMaxSize()) {
                PreviewGlassButton(
                    size = 40.dp,
                    enabled = true,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 18.dp, end = 22.dp),
                    onClick = onClose,
                ) {
                    Icon(PcIcons.Cross, contentDescription = tr("Close"), tint = Color.White, modifier = Modifier.size(16.dp))
                }
                if (list.size > 1) {
                    PreviewGlassButton(
                        size = 48.dp,
                        enabled = index > 0,
                        modifier = Modifier.align(Alignment.CenterStart).padding(start = 16.dp),
                        onClick = { if (index > 0) index-- },
                    ) {
                        PreviewChevron(left = true, enabled = index > 0)
                    }
                    PreviewGlassButton(
                        size = 48.dp,
                        enabled = index < list.size - 1,
                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = 16.dp),
                        onClick = { if (index < list.size - 1) index++ },
                    ) {
                        PreviewChevron(left = false, enabled = index < list.size - 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewFloorReflection(
    image: ImageBitmap,
    shaderSrc: PreviewShaderSource?,
    cardWidthPx: Float,
    cardHeightPx: Float,
    modifier: Modifier = Modifier,
) {
    val isLight = Pc.light
    val runtimeShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RuntimeShader(PREVIEW_REFLECTION_AGSL) else null
    }
    val shaderPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && runtimeShader != null && shaderSrc != null) {
        Box(
            modifier.drawBehind {
                runtimeShader.setInputShader("img", shaderSrc.shader)
                runtimeShader.setFloatUniform("uSize", size.width, size.height)
                runtimeShader.setFloatUniform("uCardW", cardWidthPx)
                runtimeShader.setFloatUniform("uCardH", cardHeightPx)
                runtimeShader.setFloatUniform("uImgSize", shaderSrc.bitmap.width.toFloat(), shaderSrc.bitmap.height.toFloat())
                runtimeShader.setFloatUniform("uCorner", PreviewCardCorner.toPx())
                runtimeShader.setFloatUniform("uIsLight", if (isLight) 1f else 0f)
                shaderPaint.shader = runtimeShader
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, shaderPaint)
                }
            },
        )
    } else {
        // Fallback for Android 12 and below: flipped blurred artwork with vertical fade mask
        val painter = remember(image) { androidx.compose.ui.graphics.painter.BitmapPainter(image, filterQuality = FilterQuality.Medium) }
        Box(
            modifier
                .graphicsLayer {
                    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                    alpha = if (isLight) 0.42f else 0.56f
                }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                            0f to Color.Black,
                            0.65f to Color(0x44000000),
                            1f to Color.Transparent,
                        ),
                        blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                    )
                },
            contentAlignment = Alignment.TopCenter,
        ) {
            Image(
                painter,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .width(with(LocalDensity.current) { cardWidthPx.toDp() })
                    .fillMaxHeight()
                    .graphicsLayer { scaleY = -1f }
                    .blur(14.dp),
            )
        }
    }
}

@Composable
private fun PreviewLiquidGlassPill(
    artworkName: String,
    meta: PreviewMeta?,
    shaderSrc: PreviewShaderSource?,
    cardOrigin: Offset,
    cardSize: IntSize,
    compact: Boolean,
) {
    val pillCorner = 22.dp
    val pillShape = SmoothRoundedCornerShape(pillCorner)
    var pillOrigin by remember { mutableStateOf(Offset.Zero) }
    val runtimeShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RuntimeShader(PREVIEW_PILL_LIQUID_GLASS_AGSL) else null
    }
    val shaderPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
    }
    val isLight = Pc.light
    // Adapt text ink to the actual brightness of the artwork behind the pill
    val brightBackdrop = (shaderSrc?.bottomLuma ?: if (isLight) 0.7f else 0.3f) >= 0.52f
    val primaryInk = if (brightBackdrop) Color(0xFF161618) else Color.White
    val secondaryInk = if (brightBackdrop) Color(0xB8161618) else Color(0xCCFFFFFF)
    val dividerInk = if (brightBackdrop) Color(0x36000000) else Color(0x45FFFFFF)
    val editionGold = if (brightBackdrop) Color(0xFFD4A000) else Color(0xFFFFD700)

    val bgMod = if (Pc.disableLiquidGlass) {
        Modifier
            .clip(pillShape)
            .background(if (isLight) Color(0xE6F2F2F7) else Color(0xE0222224))
    } else {
        Modifier
            .clip(pillShape)
            .onGloballyPositioned { pillOrigin = it.positionInWindow() }
            .drawBehind {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && runtimeShader != null && shaderSrc != null && cardSize.width > 0 && cardSize.height > 0) {
                    val relX = pillOrigin.x - cardOrigin.x
                    val relY = pillOrigin.y - cardOrigin.y
                    runtimeShader.setInputShader("img", shaderSrc.shader)
                    runtimeShader.setFloatUniform("uSize", size.width, size.height)
                    runtimeShader.setFloatUniform("uRadius", pillCorner.toPx())
                    runtimeShader.setFloatUniform("uDensity", this.density)
                    runtimeShader.setFloatUniform("uIsLight", if (isLight) 1f else 0f)
                    runtimeShader.setFloatUniform("uImgSize", shaderSrc.bitmap.width.toFloat(), shaderSrc.bitmap.height.toFloat())
                    runtimeShader.setFloatUniform("uCardSize", cardSize.width.toFloat(), cardSize.height.toFloat())
                    runtimeShader.setFloatUniform("uPillOffset", relX, relY)
                    shaderPaint.shader = runtimeShader
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, shaderPaint)
                    }
                } else {
                    drawRect(if (isLight) Color(0x66FFFFFF) else Color(0x66222226))
                }
            }
    }

    Row(
        bgMod
            .fillMaxWidth()
            .padding(horizontal = if (compact) 14.dp else 18.dp, vertical = if (compact) 9.dp else 11.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left: Artist signature / name (if present) + ProCraft Liquid Glass branding
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 11.dp),
            modifier = Modifier.weight(1f, fill = false),
        ) {
            val sig = meta?.signature.orEmpty()
            val author = meta?.author.orEmpty()
            if (sig.isNotEmpty() || author.isNotEmpty()) {
                Column(
                    horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.Center,
                ) {
                    if (sig.isNotEmpty()) {
                        PreviewSignatureView(
                            strokes = sig,
                            ink = primaryInk,
                            modifier = Modifier.size(if (compact) 54.dp else 68.dp, if (author.isNotEmpty()) 20.dp else 28.dp),
                        )
                    }
                    if (author.isNotEmpty()) {
                        Text(
                            text = author,
                            color = if (sig.isNotEmpty()) secondaryInk else primaryInk,
                            fontSize = if (sig.isNotEmpty()) 9.sp else if (compact) 12.sp else 13.sp,
                            fontWeight = if (sig.isNotEmpty()) FontWeight.Medium else FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = if (compact) 74.dp else 110.dp),
                        )
                    }
                }
                Box(Modifier.width(1.dp).height(26.dp).background(dividerInk))
            }

            Column(verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        "Liquid Glass ",
                        color = secondaryInk,
                        fontSize = if (compact) 8.sp else 9.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                    Text(
                        "EDITION",
                        color = editionGold,
                        fontSize = if (compact) 5.5.sp else 6.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
                Text(
                    "ProCraft",
                    color = primaryInk,
                    fontSize = if (compact) 16.sp else 19.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier.offset(y = (-2).dp),
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        // Right: Last modified timestamp + Project Name
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.weight(1f, fill = false),
        ) {
            if (!meta?.modifiedText.isNullOrEmpty()) {
                Text(
                    text = meta!!.modifiedText,
                    color = secondaryInk,
                    fontSize = if (compact) 9.sp else 10.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = artworkName,
                color = primaryInk,
                fontSize = if (compact) 15.sp else 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PreviewSignatureView(strokes: List<List<Offset>>, ink: Color, modifier: Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        // Aspect ratio of CanvasInfoUi signature pad is 401 x 121
        val padAspect = 401f / 121f
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (s in strokes) {
            for (p in s) {
                val px = p.x * padAspect
                val py = p.y
                if (px < minX) minX = px
                if (py < minY) minY = py
                if (px > maxX) maxX = px
                if (py > maxY) maxY = py
            }
        }
        val bw = (maxX - minX).coerceAtLeast(0.05f)
        val bh = (maxY - minY).coerceAtLeast(0.05f)
        val padPx = 2.dp.toPx()
        val availW = (size.width - padPx * 2).coerceAtLeast(1f)
        val availH = (size.height - padPx * 2).coerceAtLeast(1f)
        val scale = minOf(availW / bw, availH / bh)
        val ox = padPx + (availW - bw * scale) / 2f
        val oy = padPx + (availH - bh * scale) / 2f
        val strokeWidth = 1.6.dp.toPx()
        for (s in strokes) {
            val path = androidx.compose.ui.graphics.Path()
            s.forEachIndexed { idx, p ->
                val x = ox + (p.x * padAspect - minX) * scale
                val y = oy + (p.y - minY) * scale
                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(
                path,
                ink,
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = strokeWidth,
                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                    join = androidx.compose.ui.graphics.StrokeJoin.Round,
                ),
            )
        }
    }
}

@Composable
private fun PreviewGlassButton(
    size: Dp,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    val runtimeShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) RuntimeShader(PREVIEW_BUTTON_GLASS_AGSL) else null
    }
    val shaderPaint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val isLight = Pc.light
    val glassMod = if (Pc.disableLiquidGlass) {
        Modifier.clip(CircleShape).background(if (isLight) Color(0xCC9A9AA0) else Color(0xCC2C2C2E))
    } else {
        Modifier
            .clip(CircleShape)
            .drawBehind {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && runtimeShader != null) {
                    runtimeShader.setFloatUniform("uSize", this.size.width, this.size.height)
                    runtimeShader.setFloatUniform("uRadius", this.size.minDimension * 0.5f)
                    runtimeShader.setFloatUniform("uDensity", this.density)
                    runtimeShader.setFloatUniform("uIsLight", if (isLight) 1f else 0f)
                    shaderPaint.shader = runtimeShader
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawRect(0f, 0f, this.size.width, this.size.height, shaderPaint)
                    }
                } else {
                    drawRect(if (isLight) Color(0x66808088) else Color(0x73323236))
                }
            }
    }
    Box(
        modifier
            .size(size)
            .graphicsLayer { alpha = if (enabled) 1f else 0.32f }
            .then(glassMod)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
private fun PreviewChevron(left: Boolean, enabled: Boolean) {
    androidx.compose.foundation.Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val xTip = if (left) w * 0.30f else w * 0.70f
        val xBack = if (left) w * 0.68f else w * 0.32f
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(xBack, h * 0.16f)
            lineTo(xTip, h * 0.50f)
            lineTo(xBack, h * 0.84f)
        }
        drawPath(
            path,
            color = if (enabled) Color.White else Color(0xAAFFFFFF),
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = 2.6.dp.toPx(),
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
                join = androidx.compose.ui.graphics.StrokeJoin.Round,
            ),
        )
    }
}

/** The gallery thumbnail's longest side (the shared core's project.rs): an artwork shown no larger has its thumbnail to show. */
internal object PreviewCache {
    @Volatile private var rootDir: java.io.File? = null
    @Volatile private var enabled: Boolean = true
    private const val CACHE_SIDE = 2048
    private val mem = android.util.LruCache<String, ImageBitmap>(10)
    private val locks = java.util.concurrent.ConcurrentHashMap<String, Any>()
    private val offscreenBuildLock = Any()

    fun configure(dir: java.io.File, isEnabled: Boolean) {
        rootDir = dir
        enabled = isEnabled
    }

    fun clearMem() {
        mem.evictAll()
    }

    private fun artworkKey(dir: java.io.File): String {
        var h = 0xcbf29ce484222325UL
        for (b in dir.path.toByteArray(Charsets.UTF_8)) {
            h = h xor b.toUByte().toULong()
            h *= 0x1000000001b3UL
        }
        return "%016x".format(java.util.Locale.US, h.toLong())
    }

    private fun entryDir(dir: java.io.File): java.io.File? {
        val root = rootDir ?: return null
        if (!enabled) return null
        return java.io.File(root, artworkKey(dir))
    }

    private fun artworkMtime(dir: java.io.File): Long {
        val json = java.io.File(dir, "artwork.json")
        return json.lastModified()
    }

    private fun memKey(dir: java.io.File): String {
        val json = java.io.File(dir, "artwork.json")
        return "${dir.path}|${json.lastModified()}_${json.length()}"
    }

    private fun findFreshFile(dir: java.io.File): java.io.File? {
        val entry = entryDir(dir) ?: return null
        val artMs = artworkMtime(dir)
        for (name in arrayOf("preview.jpg", "preview.png")) {
            val f = java.io.File(entry, name)
            if (f.isFile && f.length() > 100L && (artMs <= 0L || f.lastModified() + 2000L >= artMs)) {
                return f
            }
        }
        return null
    }

    fun hasFreshDisk(dir: java.io.File): Boolean = findFreshFile(dir) != null

    private fun touchAtime(entry: java.io.File) {
        runCatching {
            entry.mkdirs()
            java.io.File(entry, ".atime").writeText((System.currentTimeMillis() / 1000L).toString())
        }
    }

    fun peekMem(a: Artwork): ImageBitmap? = mem.get(memKey(a.dir))

    fun readDisk(a: Artwork, @Suppress("UNUSED_PARAMETER") screenSide: Int = CACHE_SIDE): ImageBitmap? {
        val key = memKey(a.dir)
        mem.get(key)?.let { return it }
        val file = findFreshFile(a.dir) ?: return null
        val bmp = runCatching { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }.getOrNull() ?: return null
        mem.put(key, bmp)
        return bmp
    }

    fun loadOrBuild(a: Artwork, screenSide: Int = CACHE_SIDE): ImageBitmap? {
        if (a.width > 0 && a.height > 0 && maxOf(a.width, a.height) <= THUMBNAIL_SIDE.toInt()) return null
        return loadOrBuildDir(a.dir, screenSide)
    }

    fun warmDir(dir: java.io.File, screenSide: Int = CACHE_SIDE) {
        if (!enabled) return
        loadOrBuildDir(dir, screenSide)
    }

    private fun loadOrBuildDir(dir: java.io.File, @Suppress("UNUSED_PARAMETER") screenSide: Int): ImageBitmap? {
        val path = dir.path
        val key = memKey(dir)
        mem.get(key)?.let { return it }
        if (io.github.artcraftandroid.procraft.core.artworkPlays(path) ||
            io.github.artcraftandroid.procraft.core.openingEndedApp(path)
        ) {
            return null
        }
        val lock = locks.computeIfAbsent(path) { Any() }
        synchronized(lock) {
            mem.get(key)?.let { return it }
            val existing = findFreshFile(dir)
            if (existing != null) {
                val decoded = runCatching { BitmapFactory.decodeFile(existing.path)?.asImageBitmap() }.getOrNull()
                if (decoded != null) {
                    mem.put(key, decoded)
                    existing.parentFile?.let(::touchAtime)
                    return decoded
                }
            }
            val png = synchronized(offscreenBuildLock) {
                runCatching {
                    io.github.artcraftandroid.procraft.core.artworkPreviewPng(path, CACHE_SIDE.toUInt())
                }.getOrNull()
            } ?: return null
            val bmp = runCatching { BitmapFactory.decodeByteArray(png, 0, png.size)?.asImageBitmap() }.getOrNull()
            if (bmp != null) {
                mem.put(key, bmp)
                val entry = entryDir(dir)
                if (entry != null) {
                    runCatching {
                        entry.mkdirs()
                        val target = java.io.File(entry, "preview.png")
                        val tmp = java.io.File(entry, "preview.png.tmp")
                        tmp.writeBytes(png)
                        if (!tmp.renameTo(target)) {
                            target.writeBytes(png)
                            tmp.delete()
                        }
                        java.io.File(entry, "preview.jpg").delete()
                        touchAtime(entry)
                    }
                }
            }
            return bmp
        }
    }
}

private const val THUMBNAIL_SIDE = 512u

/** The longest side [a] is drawn at for Preview filling [box] (pixels), turned as it shows. */
private fun previewSide(a: Artwork, box: IntSize): UInt {
    val (w, h) = if (a.turns % 2 != 0) a.height to a.width else a.width to a.height
    return io.github.artcraftandroid.procraft.core.previewSide(w.coerceAtLeast(1).toUInt(), h.coerceAtLeast(1).toUInt(), box.width.toUInt(), box.height.toUInt())
}

/** Whether Preview would draw [a] whole for [box]: it shows larger than its thumbnail. */
private fun previewLoads(a: Artwork, box: IntSize): Boolean = box.width > 0 && box.height > 0 && previewSide(a, box) > THUMBNAIL_SIDE

/**
 * [a] as Preview shows it filling [box] (pixels): the whole picture at a pixel of its own a screen
 * pixel, as its thumbnail is made (the shared core's `artwork_preview_png`), never larger than the
 * screen. None where its thumbnail shows as much, it plays, opening it ended the app before (it
 * isn't opened again unasked), or it can't be drawn. Slow: the artwork is opened whole, then let go.
 */
private fun previewPicture(a: Artwork, box: IntSize): ImageBitmap? {
    val dir = a.dir.path
    if (!previewLoads(a, box)) return null
    if (io.github.artcraftandroid.procraft.core.artworkPlays(dir) || io.github.artcraftandroid.procraft.core.openingEndedApp(dir)) return null
    val png = io.github.artcraftandroid.procraft.core.artworkPreviewPng(dir, previewSide(a, box)) ?: return null
    return BitmapFactory.decodeByteArray(png, 0, png.size)?.asImageBitmap()
}

/** An artwork's frames as read for Preview, and how they play. */
private class PlayedFrames(val pictures: List<ImageBitmap>, val order: List<Int>, val fps: Int, val playback: io.github.artcraftandroid.procraft.core.AnimationPlayback)

/** The most memory (bytes) an animation's frames take in Preview: past it they are smaller. */
private const val PLAYED_MOST = 256e6

/** The frames of the artwork in [dir] if it is animated, at no more than [side] pixels. Slow. */
private fun readFrames(dir: String, side: Int): PlayedFrames? {
    if (!io.github.artcraftandroid.procraft.core.artworkPlays(dir)) return null
    val s = runCatching { io.github.artcraftandroid.procraft.core.CanvasSession.open(dir) }.getOrNull() ?: return null
    try {
        if (s.modelInfo() != null) return readTurntable(s, side)
        val settings = s.animationSettings()?.takeIf { !it.pages } ?: return null
        if (!s.drawWithoutWindow()) return null
        val count = s.animationFrameCount()
        val fit = kotlin.math.sqrt(PLAYED_MOST / 4.0 / count.coerceAtLeast(1u).toDouble()).toInt()
        val pictures = (0u until count).mapNotNull { i ->
            s.animationFrame(i, false, minOf(side, fit).toUInt())?.let { t ->
                val bitmap = CanvasSpace.tag(createBitmap(t.width.toInt(), t.height.toInt()))
                bitmap.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(t.rgba))
                bitmap.asImageBitmap()
            }
        }
        return PlayedFrames(pictures, s.animationPlayOrder().map { it.toInt() }, settings.fps.toInt(), settings.playback)
    } finally {
        s.destroy()
    }
}

/** A model going round, opened in [s], at no more than [side] pixels. */
private fun readTurntable(s: io.github.artcraftandroid.procraft.core.CanvasSession, side: Int): PlayedFrames? {
    if (!s.drawWithoutWindow()) return null
    val count = s.modelPreviewFrames()
    val fit = kotlin.math.sqrt(PLAYED_MOST / 4.0 / count.coerceAtLeast(1u).toDouble()).toInt()
    val pictures = (0u until count).mapNotNull { i ->
        s.modelPreviewPicture(i, minOf(side, fit).toUInt())?.let { t ->
            val bitmap = CanvasSpace.tag(createBitmap(t.width.toInt(), t.height.toInt()))
            bitmap.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(t.rgba))
            bitmap.asImageBitmap()
        }
    }
    return PlayedFrames(pictures, pictures.indices.toList(), s.modelPreviewFps().toInt(), io.github.artcraftandroid.procraft.core.AnimationPlayback.LOOP)
}

private val PreviewClose = Color(0xFFD7D7D7)
private val PreviewArrowInk = Color(0xFFB4B4B4)

/** One of Preview's arrows: a 13.5 x 23.5 chevron 40 in from its side, in a 44 wide touch area. */
@Composable
private fun PreviewArrow(left: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.padding(start = if (left) 18.dp else 0.dp, end = if (left) 0.dp else 18.dp).size(44.dp, 60.dp).clickable(onClick = onClick)
            .drawBehind {
                // drawn a little larger than the 13.5 x 23.5 it shows (the stroke's edges soften)
                val w = 14.5.dp.toPx()
                val h = 25.5.dp.toPx()
                val stroke = 4.dp.toPx()
                val cx = size.width / 2f
                val tip = if (left) cx - w / 2f + stroke / 2f else cx + w / 2f - stroke / 2f
                val back = if (left) cx + w / 2f - stroke / 2f else cx - w / 2f + stroke / 2f
                val top = size.height / 2f - h / 2f + stroke / 2f
                val bottom = size.height / 2f + h / 2f - stroke / 2f
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(back, top)
                    lineTo(tip, size.height / 2f)
                    lineTo(back, bottom)
                }
                drawPath(path, PreviewArrowInk, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, join = androidx.compose.ui.graphics.StrokeJoin.Miter))
            },
    )
}

/**
 * How a thumbnail drawn [shown] pixels wide is filtered: at 100% or more (each of its pixels a
 * point or larger) a square of its own colour, as the canvas shows them; smaller, smoothed.
 */
private fun thumbnailFilter(image: ImageBitmap, shown: Float, density: Float) =
    if (shown >= image.width * density * 0.999f) FilterQuality.None else FilterQuality.Low

/** An artwork's thumbnail fitted in its box (or filling it, by [scale]), filtered by [thumbnailFilter] (or [smooth]ly). */
@Composable
private fun ThumbnailImage(image: ImageBitmap, name: String, scale: ContentScale, smooth: Boolean = false) {
    val density = LocalDensity.current.density
    var shown by remember { mutableFloatStateOf(0f) }
    // made again when the filter changes (Image(bitmap) keeps its first)
    val filter = if (smooth) FilterQuality.Low else thumbnailFilter(image, shown, density)
    val painter = remember(image, filter) { androidx.compose.ui.graphics.painter.BitmapPainter(image, filterQuality = filter) }
    Image(
        painter,
        contentDescription = name,
        contentScale = scale,
        modifier = Modifier.fillMaxSize().onSizeChanged {
            // fitted, as wide as the box lets its height
            shown = minOf(it.width.toFloat(), it.height * image.width / image.height.coerceAtLeast(1).toFloat())
        },
    )
}

// as measured: a thumbnail's shadow dropped below it, and the rim round it
private val ThumbShadowDrop = 5.dp
private val ThumbShadow get() = if (Pc.light) Color(0x1D000000) else Color(0x45000000)
private val ThumbRim get() = if (Pc.light) Color(0xFFBEBEBE) else Color(0xFF424242)

/** The thumbnails last decoded, by file: shown while one loads again. */
private val ThumbnailsShown = android.util.LruCache<String, ImageBitmap>(64)

/** [picture] shown as the thumbnail in file [path] until the file is read: an artwork's canvas as it was just left. */
internal fun showThumbnailMeanwhile(path: String, picture: ImageBitmap) {
    ThumbnailsShown.put(path, picture)
}

internal fun peekShownThumbnail(path: String): ImageBitmap? = ThumbnailsShown.get(path)

/**
 * An artwork's thumbnail, as large as fits in its cell's box, with a soft shadow; while selecting,
 * a circle at its top right ([chosen]: filled blue with a tick).
 */
internal data class ArtboardFolderPreview(
    val totalCount: Int,
    val boards: List<io.github.artcraftandroid.procraft.canvas.CollectionBoard>,
    val tiles: List<ImageBitmap?>,
    val activeId: String = "main",
)

private val CollectionFolderCache = android.util.LruCache<String, ArtboardFolderPreview>(64)
private val CollectionFolderByPath = java.util.concurrent.ConcurrentHashMap<String, ArtboardFolderPreview>()

internal fun peekArtboardFolderPreview(dir: java.io.File): ArtboardFolderPreview? =
    CollectionFolderByPath[dir.path]

internal fun updateArtboardFolderPreview(
    dir: java.io.File,
    boards: List<io.github.artcraftandroid.procraft.canvas.CollectionBoard>,
    thumbs: List<ImageBitmap?>,
    activeId: String = "main",
) {
    if (boards.size <= 1) {
        CollectionFolderByPath.remove(dir.path)
        return
    }
    val maxTiles = if (boards.size <= 4) 4 else 9
    val preview = ArtboardFolderPreview(
        totalCount = boards.size,
        boards = boards,
        tiles = thumbs.take(maxTiles),
        activeId = activeId,
    )
    CollectionFolderByPath[dir.path] = preview
}

private fun decodeFolderTile(file: java.io.File, targetPx: Int): ImageBitmap? {
    if (!file.isFile) return null
    return runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, opts)
        val maxDim = maxOf(opts.outWidth, opts.outHeight)
        var sample = 1
        while (maxDim / (sample * 2) >= targetPx) sample *= 2
        val decOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(file.path, decOpts)?.asImageBitmap()
    }.getOrNull()
}

private fun loadArtboardFolderPreview(a: Artwork): ArtboardFolderPreview? {
    val manifestFile = io.github.artcraftandroid.procraft.canvas.CanvasCollectionStore.manifestFile(a.dir)
    if (!manifestFile.isFile) return null
    val manifest = io.github.artcraftandroid.procraft.canvas.CanvasCollectionStore.load(a.dir, a.width, a.height)
    if (manifest.boards.size <= 1) return null
    val maxTiles = if (manifest.boards.size <= 4) 4 else 9
    val targetPx = if (maxTiles == 4) 360 else 240
    val tiles = manifest.boards.take(maxTiles).map { b ->
        decodeFolderTile(java.io.File(b.resolveDir(a.dir), "thumbnail.png"), targetPx)
    }
    return ArtboardFolderPreview(totalCount = manifest.boards.size, boards = manifest.boards, tiles = tiles, activeId = manifest.activeId)
}

private val ThumbnailDecodeStamps = java.util.concurrent.ConcurrentHashMap<String, String>()

@Composable
private fun Thumbnail(a: Artwork, version: Int, chosen: Boolean? = null, wash: Boolean = false, onPlaced: (androidx.compose.ui.geometry.Rect) -> Unit = {}) {
    val folderCacheKey = "${a.dir.path}|${a.modified}|$version"
    val initialFolder = CollectionFolderCache.get(folderCacheKey) ?: CollectionFolderByPath[a.dir.path]
    val folderPreview by produceState(initialFolder, a.dir.path, a.modified, version) {
        if (CollectionFolderCache.get(folderCacheKey) != null) return@produceState
        val loaded = withContext(Dispatchers.IO) { loadArtboardFolderPreview(a) }
        if (loaded != null) {
            CollectionFolderCache.put(folderCacheKey, loaded)
            CollectionFolderByPath[a.dir.path] = loaded
        } else {
            CollectionFolderCache.remove(folderCacheKey)
            CollectionFolderByPath.remove(a.dir.path)
        }
        value = loaded
    }

    val folder = folderPreview
    if (folder != null && folder.totalCount > 1) {
        val cell = LocalCell.current
        val tall = 1f <= cell.width / cell.thumb
        val cols = if (folder.totalCount <= 4) 2 else 3
        val outerCorner = 20.dp
        val tileCorner = if (cols == 2) 10.dp else 6.5.dp
        val tileGap = if (cols == 2) 7.dp else 4.5.dp
        val innerPad = if (cols == 2) 9.dp else 7.dp
        val isLight = Pc.light
        val folderBg = if (isLight) Color(0xD6DFE2E8) else Color(0xD42E3038)
        val folderEdge = if (isLight) Color(0xAAFFFFFF) else Color(0x36FFFFFF)

        Box(
            Modifier
                .then(if (tall) Modifier.fillMaxHeight() else Modifier.fillMaxWidth())
                .aspectRatio(1f, matchHeightConstraintsFirst = tall)
                .onGloballyPositioned { onPlaced(GalleryCoordSpace.unclippedRect(it)) },
        ) {
            // HyperOS-style rounded folder container with side-by-side artboard tiles
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(SmoothRoundedCornerShape(outerCorner))
                    .background(folderBg)
                    .padding(innerPad),
            ) {
                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(tileGap),
                ) {
                    for (row in 0 until cols) {
                        Row(
                            Modifier.fillMaxWidth().weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(tileGap),
                        ) {
                            for (col in 0 until cols) {
                                val idx = row * cols + col
                                if (idx < folder.tiles.size) {
                                    val bmp = folder.tiles[idx]
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .clip(SmoothRoundedCornerShape(tileCorner))
                                            .background(Color.White),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (bmp != null) {
                                            Image(
                                                painter = remember(bmp) {
                                                    androidx.compose.ui.graphics.painter.BitmapPainter(
                                                        bmp,
                                                        filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium,
                                                    )
                                                },
                                                contentDescription = a.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                    }
                                } else {
                                    Spacer(Modifier.weight(1f).fillMaxHeight())
                                }
                            }
                        }
                    }
                }
                if (wash) Box(Modifier.matchParentSize().background(DropWash))
            }


            // Select mode checkmark
            FadingValue(chosen, Motion.selectMode()) { isPicked, shown ->
                Box(
                    Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 10.dp).size(16.dp).graphicsLayer { alpha = shown }.clip(CircleShape)
                        .background(if (isPicked) Color(0xFF0F7EFD) else Color.Transparent)
                        .then(if (isPicked) Modifier else Modifier.border(1.2.dp, Color(0xFFCCCCCC), CircleShape)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isPicked) Icon(PcIcons.MenuTick, contentDescription = tr("Picked"), tint = Color.White, modifier = Modifier.size(11.dp))
                }
            }
        }
        return
    }

    // Standard single-canvas artwork thumbnail (skip disk decode when RAM cache already matches modified+version)
    val thumbPath = a.thumbnail.path
    val thumbStamp = "${a.modified}|$version"
    val cachedThumb = ThumbnailsShown.get(thumbPath)
    val image by produceState(cachedThumb, a.dir.path, a.modified, version) {
        if (cachedThumb != null && ThumbnailDecodeStamps[thumbPath] == thumbStamp) return@produceState
        val decoded = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(thumbPath)?.asImageBitmap() }
        if (decoded != null) {
            ThumbnailsShown.put(thumbPath, decoded)
            ThumbnailDecodeStamps[thumbPath] = thumbStamp
        }
        value = decoded ?: value
    }
    val ratio = a.ratio
    val cell = LocalCell.current
    val tall = ratio <= cell.width / cell.thumb
    Box(
        Modifier.then(if (tall) Modifier.fillMaxHeight() else Modifier.fillMaxWidth())
            .aspectRatio(ratio, matchHeightConstraintsFirst = tall)
            .onGloballyPositioned { onPlaced(GalleryCoordSpace.unclippedRect(it)) }
            .clip(SmoothRoundedCornerShape(8.dp))
            // a picture with its background hidden shows the gallery through it (white while it loads)
            .background(if (image == null) Color.White else Pc.GalleryBackground),
    ) {
        image?.let { ThumbnailImage(it, a.name, ContentScale.FillBounds) }
        // blue while an artwork dragged over it would be stacked with it
        if (wash) Box(Modifier.matchParentSize().background(DropWash))
        // the marks fade in as Select starts, and out as it ends
        FadingValue(chosen, Motion.selectMode()) { chosen, shown ->
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 12.dp).size(14.dp).graphicsLayer { alpha = shown }.clip(CircleShape)
                    // unpicked, a thin light ring
                    .background(if (chosen) Color(0xFF0F7EFD) else Color.Transparent)
                    .then(if (chosen) Modifier else Modifier.border(1.dp, Color(0xFFCCCCCC), CircleShape)),
                contentAlignment = Alignment.Center,
            ) {
                if (chosen) Icon(PcIcons.MenuTick, contentDescription = tr("Picked"), tint = Color.White, modifier = Modifier.size(10.dp))
            }
        }
    }
}

/**
 * The new-canvas list: the screen's size first, and under it, while the system's clipboard holds a
 * picture, Clipboard (an artwork of that picture, its size); then the presets, each with its colour
 * profile and size; a preset row swiped left shows Edit and Delete. Under them, a row for each kind
 * of artwork a plugin on makes, the screen's size.
 */
@Composable
private fun NewCanvasPanel(
    modifier: Modifier,
    presets: List<CanvasPreset>,
    galleryLayer: GraphicsLayer? = null,
    galleryOrigin: () -> Offset = { Offset.Zero },
    scrollTick: () -> Int = { 0 },
    onCustom: () -> Unit,
    onEdit: (Int) -> Unit,
    onDelete: (Int) -> Unit,
    onPick: (CanvasPreset) -> Unit,
    kinds: List<io.github.artcraftandroid.procraft.core.PluginKind> = emptyList(),
    onKind: (io.github.artcraftandroid.procraft.core.PluginKind, Int, Int) -> Unit = { _, _, _ -> },
    clipboard: io.github.artcraftandroid.procraft.canvas.CanvasViewModel.ClipboardPicture? = null,
    onClipboard: () -> Unit = {},
    onScreenSize: (Int, Int) -> Unit,
) {
    val root = LocalView.current.rootView
    val (sw, sh) = root.width.coerceAtLeast(1) to root.height.coerceAtLeast(1)
    var opened by remember { mutableStateOf<Int?>(null) }
    val glassOn = !Pc.disableLiquidGlass && galleryLayer != null
    val titleInk = if (Pc.light) Color(0xFF1C1C1C) else Color.White
    val iconCutout = if (glassOn) (if (Pc.light) Color.White else Color(0xFF1C1C1C)) else Pc.LightPanel
    val strongRowFill = if (glassOn) {
        if (Pc.light) Color(0x62FFFFFF) else Color(0x1EFFFFFF)
    } else {
        Pc.LightRowStrong
    }
    val groupFill = if (glassOn) {
        if (Pc.light) Color(0x4EFFFFFF) else Color(0x14FFFFFF)
    } else {
        Pc.LightRow
    }
    val sepColor = if (glassOn) {
        if (Pc.light) Color(0x18000000) else Color(0x20FFFFFF)
    } else {
        Pc.LightSeparator
    }

    val body: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
        Box(Modifier.fillMaxWidth()) {
            Text(
                tr("New canvas"),
                color = titleInk,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 23.dp, top = 21.dp, bottom = 20.dp),
            )
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 18.dp, end = 13.dp).size(44.dp, 34.dp).clickable(onClick = onCustom),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(27.dp, 16.dp).drawBehind {
                        drawRoundRect(titleInk, cornerRadius = CornerRadius(4.dp.toPx()))
                        val w = 1.6.dp.toPx()
                        val c = Offset(8.dp.toPx(), size.height / 2f)
                        val arm = 3.6.dp.toPx()
                        drawLine(iconCutout, c - Offset(arm, 0f), c + Offset(arm, 0f), w, StrokeCap.Round)
                        drawLine(iconCutout, c - Offset(0f, arm), c + Offset(0f, arm), w, StrokeCap.Round)
                    },
                )
            }
        }
        PresetRow("Screen Size", "$sw × ${sh}px", CanvasPreset.chip(CanvasPreset.P3), Modifier.padding(horizontal = 9.dp).height(38.dp).clip(CircleShape).background(strongRowFill)) { onScreenSize(sw, sh) }
        if (clipboard != null) {
            PresetRow(
                tr("Clipboard"), "${clipboard.width} × ${clipboard.height}px", CanvasPreset.chip(if (clipboard.p3) CanvasPreset.P3 else CanvasPreset.SRGB),
                Modifier.padding(start = 9.dp, end = 9.dp, top = 1.dp).height(38.dp).clip(CircleShape).background(strongRowFill),
                onClipboard,
            )
        }
        Column(
            Modifier.padding(start = 9.dp, end = 9.dp, top = 9.5.dp, bottom = if (kinds.isEmpty()) 30.dp else 0.dp).heightIn(max = 376.dp).clip(SmoothRoundedCornerShape(24.dp)).background(groupFill)
                .kineticVerticalScroll(rememberScrollState()),
        ) {
            presets.forEachIndexed { i, p ->
                PresetSwipeRow(
                    p.name, p.label, CanvasPreset.chip(p.profile), Modifier.height(if (i > 0) 44.dp else 45.dp), open = opened == i, onOpen = { opened = if (it) i else null },
                    onEdit = {
                        opened = null
                        onEdit(i)
                    },
                    onDelete = {
                        opened = null
                        onDelete(i)
                    },
                ) {
                    if (opened != null) opened = null else onPick(p)
                }
            }
        }
        kinds.forEachIndexed { k, kind ->
            val bottom = if (k == kinds.lastIndex) 30.dp else 0.dp
            PresetRow(
                kind.label, "$sw × ${sh}px", CanvasPreset.chip(CanvasPreset.P3),
                Modifier.padding(start = 9.dp, end = 9.dp, top = 9.5.dp, bottom = bottom).height(38.dp).clip(CircleShape).background(strongRowFill),
            ) { onKind(kind, sw, sh) }
        }
    }

    if (glassOn && galleryLayer != null) {
        GalleryLiquidGlassSurface(
            corner = 32.dp,
            galleryLayer = galleryLayer,
            galleryOrigin = galleryOrigin,
            scrollTick = scrollTick,
            modifier = modifier.width(NewCanvasWidth),
        ) {
            Column(Modifier.fillMaxWidth().takingItsPresses(), content = body)
        }
    } else {
        Popover(NewCanvasWidth, modifier, fill = Pc.LightPanel, corner = 32.dp, content = body)
    }
}

/**
 * What the app is, over the gallery (blurred and dimmed under it): its icon 300 across, its name,
 * its version; a round button at the top right closes it, as back does. The version held shares the
 * app's log ([onShareLog]): the gallery's way to it with no canvas open, and nothing added to see.
 */
@Composable
internal fun AboutApp(onRecover: () -> Unit, onShareLog: () -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val context = androidx.compose.ui.platform.LocalContext.current
    val version = remember {
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "Version ${info.versionName} Build ${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(info)}"
        }.getOrDefault("")
    }
    Box(Modifier.fillMaxSize().background(AboutVeil).pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }) {
        Column(Modifier.fillMaxWidth().padding(top = 95.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // the launcher icon: its field, and its picture drawn at the adaptive icon's full size
            Box(Modifier.size(300.dp).clip(SmoothRoundedCornerShape(67.dp)).background(AboutIconField), contentAlignment = Alignment.Center) {
                androidx.compose.foundation.Image(
                    androidx.compose.ui.res.painterResource(io.github.artcraftandroid.procraft.R.drawable.ic_launcher_playstore),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Column(modifier = Modifier.padding(top = 12.dp)) {
                Row {
                    Text("Liquid Glass ", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text("EDITION", color = Color(0xFFFFD700), fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                }
                Text(tr("ProCraft"), color = Color.White, fontSize = 64.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            Text(
                version,
                color = AboutInk,
                fontSize = 13.sp,
                maxLines = 1,
                modifier = Modifier.padding(top = 14.dp).pointerInput(Unit) { detectTapGestures(onLongPress = { onShareLog() }) },
            )
        }
        Box(
            Modifier.align(Alignment.TopCenter).padding(top = AboutButtonTop).size(220.dp, 38.dp).clip(SmoothRoundedCornerShape(8.dp))
                .background(AboutButtonFill).clickable(onClick = onRecover),
            contentAlignment = Alignment.Center,
        ) {
            Text(tr("Start Gallery Recovery"), color = AboutButtonInk, fontSize = 15.sp, maxLines = 1)
        }
        Box(
            Modifier.align(Alignment.TopEnd).padding(top = 31.dp, end = 31.5.dp).size(22.5.dp).clip(CircleShape).background(AboutClose)
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.foundation.Canvas(Modifier.size(8.dp)) {
                val w = 1.8.dp.toPx()
                drawLine(AboutCloseInk, androidx.compose.ui.geometry.Offset.Zero, androidx.compose.ui.geometry.Offset(size.width, size.height), w, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(AboutCloseInk, androidx.compose.ui.geometry.Offset(size.width, 0f), androidx.compose.ui.geometry.Offset(0f, size.height), w, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }
    }
}

// as measured: the gallery under a near-black veil, the light round close button
private val AboutVeil = Color(0xD90B0B0B)
private val AboutIconField = Color(0xFF0B0B0C)
private val AboutInk = Color(0xFFBDBDBD)
private val AboutClose = Color(0xFFE3E3E3)
private val AboutCloseInk = Color(0xFF1C1C1C)
// the button 520 under the icon's top, 220 x 38
private val AboutButtonTop = 615.dp
private val AboutButtonFill = Color(0xFF1A1A1A)
private val AboutButtonInk = Color(0xFFC4C4C4)
private const val RECOVERY_SEARCH_MS = 700

private fun formatStorageSize(bytes: Long): String {
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format(java.util.Locale.US, "%.2f GB", mb / 1024.0)
    } else {
        String.format(java.util.Locale.US, "%.0f MB", mb.coerceAtLeast(0.0))
    }
}

@Composable
private fun DiskCacheDialog(
    vm: CanvasViewModel,
    onDismiss: () -> Unit,
    onOpenGestureControls: () -> Unit,
    onOpenDefaultSignature: () -> Unit,
) {
    val limitBytes = remember(vm.diskCacheUsedBytes) { vm.diskCacheLimitBytes() }
    var enabled by remember { mutableStateOf(vm.diskCacheEnabled) }
    var sliderMb by remember {
        mutableStateOf((vm.diskCacheMaxBytes.toFloat() / (1024f * 1024f)).coerceIn(0f, (limitBytes.toFloat() / (1024f * 1024f))))
    }
    val maxMb = (limitBytes.toFloat() / (1024f * 1024f)).coerceAtLeast(128f)
    val chosenBytes = (sliderMb.toLong() * 1024L * 1024L).coerceIn(0L, limitBytes)

    val galleryGlass = LocalGalleryGlassBackdrop.current
    val useGalleryGlass = !Pc.disableLiquidGlass && galleryGlass != null
    Box(
        Modifier
            .fillMaxSize()
            .background(if (useGalleryGlass) (if (Pc.light) Color(0x28000000) else Color(0x52000000)) else Color(0x66000000))
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = {
                    vm.updateDiskCache(enabled, chosenBytes)
                    onDismiss()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        val cardContent: @Composable () -> Unit = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (useGalleryGlass) {
                            Modifier.background(if (Pc.light) Color(0x28FFFFFF) else Color(0x34101218))
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Disk Cache", color = Pc.PanelTitle, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                androidx.compose.material3.Switch(
                    checked = enabled,
                    onCheckedChange = {
                        enabled = it
                        vm.updateDiskCache(it, chosenBytes)
                    },
                )
            }
            Text(
                "Render from cache saat membuka ulang project agar lebih cepat.",
                color = Pc.GallerySize,
                fontSize = 13.sp,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Batas Cache", color = Pc.PanelTitle, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text(formatStorageSize(chosenBytes), color = Pc.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                androidx.compose.material3.Slider(
                    value = sliderMb,
                    onValueChange = { sliderMb = it },
                    onValueChangeFinished = { vm.updateDiskCache(enabled, (sliderMb.toLong() * 1024L * 1024L)) },
                    valueRange = 0f..maxMb,
                    enabled = enabled,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("0 MB", color = Pc.GallerySize, fontSize = 11.sp)
                    Text("Maks: ${formatStorageSize(limitBytes)} (50% sisa storage)", color = Pc.GallerySize, fontSize = 11.sp)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Terpakai: ${formatStorageSize(vm.diskCacheUsedBytes)}", color = Pc.PanelTitle, fontSize = 13.sp)
                TextButton(onClick = { vm.clearDiskCacheNow() }) {
                    Text("Clear Cache", color = Color(0xFFFF453A), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(SmoothRoundedCornerShape(12.dp))
                    .clickable {
                        vm.updateDiskCache(enabled, chosenBytes)
                        onDismiss()
                        onOpenGestureControls()
                    }
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tr("Gesture Controls"), color = Pc.PanelTitle, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(tr("Shortcut & touch gesture settings"), color = Pc.GallerySize, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(PcIcons.ChevronRight, contentDescription = null, tint = Pc.GallerySize, modifier = Modifier.size(16.dp))
            }
            val sigSummary = when {
                vm.defaultAuthor.isNotBlank() && vm.hasDefaultSignature -> "${vm.defaultAuthor} • ${tr("Signed")}"
                vm.defaultAuthor.isNotBlank() -> vm.defaultAuthor
                vm.hasDefaultSignature -> tr("Signed")
                else -> tr("Auto-apply on new artworks")
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(SmoothRoundedCornerShape(12.dp))
                    .clickable {
                        vm.updateDiskCache(enabled, chosenBytes)
                        onDismiss()
                        onOpenDefaultSignature()
                    }
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tr("Default Signature"), color = Pc.PanelTitle, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(sigSummary, color = Pc.GallerySize, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(PcIcons.ChevronRight, contentDescription = null, tint = Pc.GallerySize, modifier = Modifier.size(16.dp))
            }
        }
        }
        val blockTap = Modifier.clickable(
            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
            indication = null,
            onClick = {},
        )
        if (useGalleryGlass) {
            GalleryLiquidGlassSurface(
                corner = 28.dp,
                galleryLayer = galleryGlass!!.layer,
                galleryOrigin = { galleryGlass.originProvider() },
                scrollTick = { galleryGlass.scrollTickProvider() },
                modifier = Modifier.width(340.dp).then(blockTap),
            ) { cardContent() }
        } else {
            Box(Modifier.width(340.dp).liquidGlassMenu(28.dp, overPanel = true).then(blockTap)) {
                cardContent()
            }
        }
    }
}


internal object GalleryCoordSpace {
    var rootRef: java.lang.ref.WeakReference<androidx.compose.ui.layout.LayoutCoordinates>? = null
    var hostOrigin: Offset = Offset.Zero
    var contentScale: Float = 1f
    var settledTick by androidx.compose.runtime.mutableIntStateOf(0)

    fun windowOriginAndScale(
        coords: androidx.compose.ui.layout.LayoutCoordinates?,
        fallbackOrigin: Offset,
    ): Triple<Offset, Float, Float> {
        val c = coords?.takeIf { it.isAttached } ?: return Triple(fallbackOrigin, 1f, 1f)
        val o = c.localToWindow(Offset.Zero)
        val px = c.localToWindow(Offset(100f, 0f))
        val py = c.localToWindow(Offset(0f, 100f))
        val sx = kotlin.math.hypot((px.x - o.x).toDouble(), (px.y - o.y).toDouble()).toFloat() / 100f
        val sy = kotlin.math.hypot((py.x - o.x).toDouble(), (py.y - o.y).toDouble()).toFloat() / 100f
        return Triple(
            o,
            if (sx > 0.05f) sx.coerceIn(0.25f, 4f) else 1f,
            if (sy > 0.05f) sy.coerceIn(0.25f, 4f) else 1f,
        )
    }

    fun unclippedRect(coords: androidx.compose.ui.layout.LayoutCoordinates): androidx.compose.ui.geometry.Rect {
        val root = rootRef?.get()
        val pos = if (root != null && root.isAttached && coords.isAttached) {
            runCatching { hostOrigin + root.localPositionOf(coords, Offset.Zero) }
                .getOrElse { coords.positionInWindow() }
        } else {
            coords.positionInWindow()
        }
        val s = contentScale.coerceIn(0.5f, 1.5f)
        return androidx.compose.ui.geometry.Rect(
            pos.x,
            pos.y,
            pos.x + coords.size.width.toFloat() * s,
            pos.y + coords.size.height.toFloat() * s,
        )
    }
}

internal fun updateGalleryHostOrigin(origin: Offset) {
    GalleryCoordSpace.hostOrigin = origin
}
// =========================================================================
// Unified AGSL Metaball Gooey Morph for Gallery Header <-> Select Header
// =========================================================================

@Stable
private class GallerySelectGooeyState {
    var progress by mutableFloatStateOf(0f)
    var targetSelecting by mutableStateOf(false)
    var normalMainW by mutableFloatStateOf(0f)
    var selectMainW by mutableFloatStateOf(0f)
    var selectAllW by mutableFloatStateOf(0f)
    var estNormalMainW by mutableFloatStateOf(0f)
    var estSelectMainW by mutableFloatStateOf(0f)
    var estSelectAllW by mutableFloatStateOf(0f)
    var densityPx by mutableFloatStateOf(2f)
    var hostOrigin by mutableStateOf(Offset.Zero)
    var hostWidth by mutableFloatStateOf(0f)
    var overlayOrigin by mutableStateOf(Offset.Zero)
    var hasOverlayOrigin by mutableStateOf(false)
    var galleryLayer: GraphicsLayer? = null
    var galleryOriginProvider: (() -> Offset)? = null

    val active: Boolean
        get() {
            val target = if (targetSelecting) 1f else 0f
            return abs(progress - target) > 0.0025f
        }

    val clampedP: Float
        get() = progress.coerceIn(0f, 1f)

    fun resolvedNormalW(): Float =
        if (normalMainW > 1f) normalMainW else if (estNormalMainW > 1f) estNormalMainW else 248f * densityPx

    fun resolvedSelectW(): Float =
        if (selectMainW > 1f) selectMainW else if (estSelectMainW > 1f) estSelectMainW else resolvedNormalW() * 1.45f

    fun resolvedSelectAllW(): Float =
        if (selectAllW > 1f) selectAllW else if (estSelectAllW > 1f) estSelectAllW else 104f * densityPx

    fun currentMainWidthPx(): Float {
        val nw = resolvedNormalW()
        val sw = resolvedSelectW()
        return (nw + (sw - nw) * progress).coerceAtLeast(45f * densityPx)
    }

    /** Horizontal shift (px) so the `Select All` label physically rides inside its splitting gooey droplet. */
    fun selectAllSlidePx(): Float {
        val d = densityPx.coerceAtLeast(1f)
        val p = clampedP
        val curMainW = currentMainWidthPx()
        val finalSelectW = resolvedSelectW()
        val selAllW = resolvedSelectAllW()
        val gap = 10f * d
        val rPx = 22.5f * d

        // Final Select All center relative to main capsule's right edge (x = 0)
        val finalCenter = -(finalSelectW + gap + selAllW * 0.5f)
        // Current live droplet center relative to main capsule's right edge
        val budP = ((p - 0.14f) / 0.86f).coerceIn(0f, 1f)
        val budE = budP * budP * (3f - 2f * budP)
        val curMainL = -curMainW
        val target1R = curMainL - gap
        val target1L = target1R - selAllW
        val tuckL = curMainL + rPx * 0.25f
        val tuckR = curMainL + rPx * 1.15f
        val curB1L = tuckL + (target1L - tuckL) * budE
        val curB1R = maxOf(curB1L + 2f, tuckR + (target1R - tuckR) * budE)
        val curCenter = (curB1L + curB1R) * 0.5f
        return curCenter - finalCenter
    }

    val normalLeftAlpha: Float
        get() = if (!active) 1f else (1f - clampedP * 2.4f).coerceIn(0f, 1f)

    val selectLeftAlpha: Float
        get() = if (!active) 1f else ((clampedP - 0.28f) / 0.52f).coerceIn(0f, 1f)

    val normalContentAlpha: Float
        get() = if (!active) 1f else (1f - clampedP * 2.8f).coerceIn(0f, 1f)

    val normalPlusAlpha: Float
        get() = if (!active) 1f else (1f - clampedP * 2.5f).coerceIn(0f, 1f)

    val selectMainContentAlpha: Float
        get() = if (!active) 1f else ((clampedP - 0.30f) / 0.48f).coerceIn(0f, 1f)

    val selectAllLabelAlpha: Float
        get() = if (!active) 1f else ((clampedP - 0.44f) / 0.40f).coerceIn(0f, 1f)

    val selectDoneAlpha: Float
        get() = if (!active) 1f else ((clampedP - 0.32f) / 0.46f).coerceIn(0f, 1f)
}

private val LocalGallerySelectGooey = compositionLocalOf<GallerySelectGooeyState?> { null }

private const val GALLERY_SELECT_GOOEY_AGSL = """
uniform shader content;
uniform float2 uSize;
uniform float uPad;
uniform float4 uBox0;
uniform float4 uBox1;
uniform float4 uBox2;
uniform float4 uCircleCol;
uniform float uCircleBlueT;
uniform float uSmoothK;
uniform float uBridgeK;
uniform float uDensity;
uniform float uIsLight;

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}

float evalBox(float2 localPos, float4 box, float cy, float halfH) {
    if (box.w < 0.5) return 1e5;
    float w = max((box.y - box.x) * 0.5, 0.5);
    float cx = (box.x + box.y) * 0.5;
    float r = min(box.z, min(w, halfH));
    return sdRoundBox(localPos - float2(cx, cy), float2(w, max(halfH - 0.5, 1.0)), r);
}

float smin(float a, float b, float k) {
    if (k <= 0.01) return min(a, b);
    float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}

float evalScene(float2 localPos, float cy, float halfH) {
    float d0 = evalBox(localPos, uBox0, cy, halfH);
    float d1 = evalBox(localPos, uBox1, cy, halfH);
    float dMain = smin(d0, d1, uSmoothK);
    float dCirc = evalBox(localPos, uBox2, cy, halfH);
    return smin(dMain, dCirc, uBridgeK);
}

half4 main(float2 fragCoord) {
    float2 localPos = fragCoord - float2(uPad, uPad);
    float2 nodeSize = uSize + float2(uPad * 2.0, uPad * 2.0);
    float cy = uSize.y * 0.5;
    float halfH = max(cy, 1.0);

    float d0 = evalBox(localPos, uBox0, cy, halfH);
    float d1 = evalBox(localPos, uBox1, cy, halfH);
    float dMain = smin(d0, d1, uSmoothK);
    float dCirc = evalBox(localPos, uBox2, cy, halfH);
    float d = smin(dMain, dCirc, uBridgeK);

    float cov = 1.0 - smoothstep(-0.75, 0.75, d);
    if (cov <= 0.001) {
        return half4(0.0);
    }

    // Surface normal of the unified metaball silhouette for curved-bezel refraction & rim
    float eps = 1.25;
    float gx = evalScene(localPos + float2(eps, 0.0), cy, halfH) - evalScene(localPos - float2(eps, 0.0), cy, halfH);
    float gy = evalScene(localPos + float2(0.0, eps), cy, halfH) - evalScene(localPos - float2(0.0, eps), cy, halfH);
    float2 g = float2(gx, gy);
    float gl = length(g);
    float2 n2d = gl > 1e-4 ? (g / gl) : float2(0.0);

    float bezel = max(min(13.5 * uDensity, halfH * 0.78), 4.0 * uDensity);
    float uEdge = 1.0 - clamp(-d / bezel, 0.0, 1.0);

    float2 samplePos = fragCoord;
    float highlight = 0.0;
    if (uEdge > 0.001) {
        float u2 = uEdge * uEdge;
        float uCurve = uEdge * sqrt(max(uEdge, 0.0));
        float bend = (uCurve * 1.15) / sqrt(max(1.0 - u2 * 0.92, 0.08));
        float refractAmp = min(16.0 * uDensity, halfH * 0.85);
        float refractPx = refractAmp * clamp(bend, 0.0, 2.8);
        samplePos = clamp(fragCoord - n2d * refractPx, float2(1.0), max(nodeSize - float2(1.0), float2(1.0)));

        float rimW = max(2.2 * uDensity, 2.0);
        float rimT = 1.0 - clamp(-d / rimW, 0.0, 1.0);
        float crispRim = (rimT * rimT) * smoothstep(0.0, max(0.8 * uDensity, 0.75), -d);
        float wideSheen = (u2 * uEdge) * smoothstep(0.0, max(1.1 * uDensity, 1.0), -d);

        float2 keyDir = normalize(float2(-0.52, -0.85));
        float2 bounceDir = normalize(float2(0.52, 0.85));
        float dKey = max(dot(n2d, keyDir), 0.0);
        float dBounce = max(dot(n2d, bounceDir), 0.0);
        float dirSpec = dKey * dKey * mix(0.42, 0.44, uIsLight)
            + dBounce * dBounce * sqrt(max(dBounce, 0.0)) * mix(0.20, 0.22, uIsLight);
        float fresnel = mix(0.14, 0.24, uIsLight);
        highlight = (dirSpec + fresnel) * crispRim + (dirSpec * 0.22 + mix(0.025, 0.05, uIsLight)) * wideSheen;
    }

    half4 acc = content.eval(samplePos);
    float bgA = clamp(float(acc.a), 0.0, 1.0);
    float3 bgRgb = bgA > 0.005 ? clamp(float3(acc.rgb) / bgA, float3(0.0), float3(1.0)) : mix(float3(0.05), float3(0.95), uIsLight);
    float lum = dot(bgRgb, float3(0.2126, 0.7152, 0.0722));
    bgRgb = clamp(mix(float3(lum), bgRgb, mix(1.18, 1.14, uIsLight)), float3(0.0), float3(1.0));

    float3 tintRgb = mix(float3(0.085, 0.085, 0.085), float3(0.96, 0.96, 0.96), uIsLight);
    float tintAmt = mix(0.34, 0.44, uIsLight);
    float3 glassRgb = mix(bgRgb, tintRgb, tintAmt);
    glassRgb = clamp(glassRgb + float3(highlight), float3(0.0), float3(1.0));

    // Smoothly colorize the right circle droplet into blue Done button as Select mode engages
    float circWeight = smoothstep(3.0 * uDensity, -3.0 * uDensity, dCirc - dMain);
    float blueMix = circWeight * clamp(uCircleBlueT, 0.0, 1.0);
    float3 finalRgb = mix(glassRgb, clamp(uCircleCol.rgb + float3(highlight * 0.45), float3(0.0), float3(1.0)), blueMix);

    // Crisp 0.75dp specular border matching GalleryLiquidGlassPill
    float borderLine = 1.0 - smoothstep(0.0, max(1.1 * uDensity, 1.0), abs(d + 0.5 * uDensity));
    float borderStrength = mix(0.24, 0.62, uIsLight) * (1.0 - blueMix * 0.75);
    finalRgb = clamp(finalRgb + float3(borderLine * borderStrength), float3(0.0), float3(1.0));

    float a = cov;
    float4 fg = float4(finalRgb * a, a);
    return half4(fg);
}
"""

@Composable
private fun GallerySelectGooeyOverlay(
    state: GallerySelectGooeyState,
    modifier: Modifier = Modifier,
) {
    val gooeyGlassLayer = rememberGraphicsLayer()
    val gooeyShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(GALLERY_SELECT_GOOEY_AGSL) }.getOrNull()
        } else {
            null
        }
    }
    val isLight = Pc.light
    val glassFallback = if (Pc.disableLiquidGlass) Pc.Capsule else if (isLight) Color(0xCCFFFFFF) else Color(0xCC12141A)
    val blueDoneFill = Pc.tinted(Color(0xFF0190FF))
    val ovCoordsRef = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }

    Box(
        modifier
            .onGloballyPositioned {
                ovCoordsRef[0] = it
                state.overlayOrigin = it.positionInWindow()
                state.hasOverlayOrigin = true
            }
            .drawBehind {
                val w = size.width
                val h = size.height
                if (w <= 4f || h <= 4f) return@drawBehind
                val rawP = state.progress
                val p = rawP.coerceIn(0f, 1f)
                val rPx = h * 0.5f

                val circleSize = (42f + 2f * p) * density
                val circleGap = (13f - 1f * p) * density
                val circleL = w - circleSize
                val circleR = w

                val normalW = state.resolvedNormalW()
                val selectW = state.resolvedSelectW()
                val selAllW = state.resolvedSelectAllW()
                val mainR = (circleL - circleGap).coerceAtLeast(10f)
                val curMainW = (normalW + (selectW - normalW) * rawP).coerceIn(h, mainR.coerceAtLeast(h))
                val mainL = (mainR - curMainW).coerceAtLeast(0f)

                // Select All droplet buds and splits smoothly out of main capsule's left edge via metaball neck
                val budP = ((p - 0.14f) / 0.86f).coerceIn(0f, 1f)
                val budE = budP * budP * (3f - 2f * budP)
                val targetGap = 10f * density
                val target1R = (mainL - targetGap).coerceAtLeast(4f)
                val target1L = (target1R - selAllW).coerceAtLeast(0f)
                val tuckL = mainL + rPx * 0.25f
                val tuckR = mainL + rPx * 1.15f
                val b1L = tuckL + (target1L - tuckL) * budE
                val b1R = maxOf(b1L + 2f, tuckR + (target1R - tuckR) * budE)
                val b1On = if (p > 0.03f) 1f else 0f

                // Strong liquid meniscus while budding/splitting, cleanly pinching off as gap opens
                val neckBell = kotlin.math.sin((budP * kotlin.math.PI).toDouble()).toFloat().coerceAtLeast(0f)
                val smoothK = 26f * density * neckBell
                // Subtle liquid tension between main capsule and +/Done circle at mid-transition
                val bridgeK = 10f * density * kotlin.math.sin((p * kotlin.math.PI).toDouble()).toFloat().coerceAtLeast(0f)
                val blueT = ((p - 0.10f) / 0.72f).coerceIn(0f, 1f)

                val gl = state.galleryLayer
                if (!Pc.disableLiquidGlass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && gooeyShader != null && gl != null) {
                    val padPx = kotlin.math.ceil(22.dp.toPx()).toInt().coerceAtLeast(22)
                    val blurPx = (6.8f * density).coerceIn(4f, 24f)
                    val blurEff = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                    gooeyShader.setFloatUniform("uSize", w, h)
                    gooeyShader.setFloatUniform("uPad", padPx.toFloat())
                    gooeyShader.setFloatUniform("uBox0", mainL, mainR, rPx, 1f)
                    gooeyShader.setFloatUniform("uBox1", b1L, b1R, rPx, b1On)
                    gooeyShader.setFloatUniform("uBox2", circleL, circleR, circleSize * 0.5f, 1f)
                    gooeyShader.setFloatUniform("uCircleCol", blueDoneFill.red, blueDoneFill.green, blueDoneFill.blue, 1f)
                    gooeyShader.setFloatUniform("uCircleBlueT", blueT)
                    gooeyShader.setFloatUniform("uSmoothK", smoothK)
                    gooeyShader.setFloatUniform("uBridgeK", bridgeK)
                    gooeyShader.setFloatUniform("uDensity", density)
                    gooeyShader.setFloatUniform("uIsLight", if (isLight) 1f else 0f)
                    val refractEff = RenderEffect.createRuntimeShaderEffect(gooeyShader, "content")
                    gooeyGlassLayer.renderEffect = RenderEffect.createChainEffect(refractEff, blurEff).asComposeRenderEffect()
                    val _settled = GalleryCoordSpace.settledTick
                    val gOrig = state.galleryOriginProvider?.invoke() ?: Offset.Zero
                    val fallbackOv = if (state.hasOverlayOrigin) {
                        state.overlayOrigin
                    } else {
                        Offset(state.hostOrigin.x, state.hostOrigin.y + 10.dp.toPx())
                    }
                    val (ovOrig, ovSx, ovSy) = GalleryCoordSpace.windowOriginAndScale(ovCoordsRef[0], fallbackOv)
                    val layerScale = GalleryCoordSpace.contentScale.coerceIn(0.5f, 1.5f)
                    val dx = (gOrig.x - ovOrig.x) / ovSx + padPx.toFloat()
                    val dy = (gOrig.y - ovOrig.y) / ovSy + padPx.toFloat()
                    val relSx = layerScale / ovSx
                    val relSy = layerScale / ovSy
                    gooeyGlassLayer.record(size = IntSize(w.roundToInt() + padPx * 2, h.roundToInt() + padPx * 2)) {
                        drawRect(Pc.GalleryBackground)
                        if (_settled >= 0) {
                            translate(left = dx, top = dy) {
                                scale(scaleX = relSx, scaleY = relSy, pivot = Offset.Zero) {
                                    drawLayer(gl)
                                }
                            }
                        }
                    }
                    translate(left = -padPx.toFloat(), top = -padPx.toFloat()) {
                        drawLayer(gooeyGlassLayer)
                    }
                } else {
                    val circleCol = androidx.compose.ui.graphics.lerp(glassFallback, blueDoneFill, blueT)
                    drawRoundRect(glassFallback, Offset(mainL, 0f), androidx.compose.ui.geometry.Size(curMainW, h), CornerRadius(rPx))
                    if (b1On > 0.5f) {
                        drawRoundRect(glassFallback, Offset(b1L, 0f), androidx.compose.ui.geometry.Size((b1R - b1L).coerceAtLeast(1f), h), CornerRadius(rPx))
                    }
                    drawRoundRect(circleCol, Offset(circleL, 0f), androidx.compose.ui.geometry.Size(circleSize, h), CornerRadius(circleSize * 0.5f))
                }
            },
    )
}

@androidx.compose.runtime.Stable
private class SidebarAnimState(initial: Float) {
    var progress by androidx.compose.runtime.mutableFloatStateOf(initial)
    var animating by mutableStateOf(false)
}

@androidx.compose.runtime.Stable
internal class GalleryGlassBackdrop(
    val layer: GraphicsLayer,
) {
    var originProvider: () -> Offset = { Offset.Zero }
    var scrollTickProvider: () -> Int = { 0 }
}

internal val LocalGalleryGlassBackdrop =
    androidx.compose.runtime.staticCompositionLocalOf<GalleryGlassBackdrop?> { null }
