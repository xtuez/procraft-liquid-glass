package io.github.artcraftandroid.procraft.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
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
import androidx.lifecycle.viewModelScope
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.CollectionBoard
import io.github.artcraftandroid.procraft.tr
import kotlinx.coroutines.launch

private val ArtboardsWidth = 356.dp

/**
 * Layers-style Artboards panel opened from the 45-deg Artboard button next to Transform:
 * - Header with glassy `•••` (Fit All, Duplicate, Share Artboards >) and `+` (Add Artboard).
 * - Scrollable list of artboards with thumbnails, dimensions, active indicator, tap to switch, and per-row menu.
 */
@Composable
fun ArtboardsPanel(
    vm: CanvasViewModel,
    arrowX: Dp,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var titleMenu by remember { mutableStateOf(false) }
    var rowMenuFor by remember { mutableStateOf<String?>(null) }
    var renamingBoard by remember { mutableStateOf<CollectionBoard?>(null) }
    var pdfAskingAll by remember { mutableStateOf(false) }
    var pdfAskingCombined by remember { mutableStateOf(false) }

    LaunchedEffect(vm.activeBoardId, vm.collectionBoards.size) {
        vm.refreshActiveBoardThumb()
    }

    fun shareAllSeparate(format: String, pdfQuality: Int = 100) {
        vm.viewModelScope.launch {
            vm.exportAllArtboardsSeparate(format, pdfQuality)?.let { (files, mime) ->
                offerToShare(vm, context, files, mime)
            }
        }
    }

    fun shareAllCombined(format: String, pdfQuality: Int = 100) {
        vm.viewModelScope.launch {
            vm.exportAllArtboardsCombined(format, pdfQuality)?.let { (file, mime) ->
                offerToShare(vm, context, listOf(file), mime)
            }
        }
    }

    PdfQualityAlert(pdfAskingAll, onCancel = { pdfAskingAll = false }) { quality ->
        pdfAskingAll = false
        shareAllSeparate("PDF", quality.jpeg)
    }

    PdfQualityAlert(pdfAskingCombined, onCancel = { pdfAskingCombined = false }) { quality ->
        pdfAskingCombined = false
        shareAllCombined("PDF", quality.jpeg)
    }

    val boards = vm.collectionBoards
    val isLight = Pc.light

    Popover(ArtboardsWidth, arrowX, modifier) {
        PanelHeader(
            tr("Artboards"),
            chevron = false,
            onTitle = null,
            menu = {},
        ) {
            Row(
                Modifier.padding(top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArtboardsGlassCircleButton(
                    active = titleMenu,
                    onClick = { titleMenu = !titleMenu },
                ) {
                    Icon(
                        PcIcons.More,
                        contentDescription = tr("More"),
                        tint = Pc.PanelGlyph,
                        modifier = Modifier.size(21.dp),
                    )
                    ArtboardsTitleMenu(
                        open = titleMenu,
                        vm = vm,
                        onDismiss = { titleMenu = false },
                        onShareAllFormat = { fmt ->
                            if (fmt == "PDF") pdfAskingAll = true else shareAllSeparate(fmt)
                        },
                        onShareCombinedFormat = { fmt ->
                            if (fmt == "PDF") pdfAskingCombined = true else shareAllCombined(fmt)
                        },
                    )
                }
                ArtboardsGlassCircleButton(
                    active = false,
                    onClick = { vm.addCollectionArtboard() },
                ) {
                    Icon(
                        PcIcons.PlusMedium,
                        contentDescription = tr("Add Artboard"),
                        tint = Pc.PanelGlyph,
                        modifier = Modifier.requiredSize(24.dp),
                    )
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .kineticVerticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (board in boards) {
                val isActive = board.id == vm.activeBoardId
                val thumb = vm.collectionThumbs[board.id]
                val rowFill = if (isActive) Pc.Accent else Pc.LayerRow
                val titleInk = if (isActive) Color.White else Pc.PanelTitle
                val subInk = if (isActive) Color.White.copy(alpha = 0.80f) else Pc.PanelTitle.copy(alpha = 0.60f)

                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .clip(SmoothRoundedCornerShape(14.dp))
                        .background(rowFill)
                        .clickable {
                            if (isActive) {
                                vm.settleToFit()
                            } else {
                                vm.switchCollectionBoard(board.id, fitAfter = false)
                            }
                        }
                        .padding(start = 10.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Artboard thumbnail
                    Box(
                        Modifier
                            .size(52.dp, 42.dp)
                            .clip(SmoothRoundedCornerShape(8.dp))
                            .background(Color(0xFFF3F4F6))
                            .border(
                                0.8.dp,
                                if (isActive) Color.White.copy(alpha = 0.45f) else Color(0x28000000),
                                SmoothRoundedCornerShape(8.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (thumb != null) {
                            val painter = remember(thumb) { BitmapPainter(thumb, filterQuality = FilterQuality.Medium) }
                            Image(
                                painter = painter,
                                contentDescription = board.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }

                    // Name + Flow badge + Dimensions
                    val boardFlow = vm.flowForBoard(board.id)
                    val orderedPos = remember(boards, vm.collectionFlows) {
                        vm.orderedCollectionBoards().indexOfFirst { it.id == board.id } + 1
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                board.name,
                                color = titleInk,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (boardFlow != null) {
                                Box(
                                    Modifier
                                        .clip(SmoothRoundedCornerShape(6.dp))
                                        .background(if (isActive) Color(0x38FFFFFF) else Pc.Accent.copy(alpha = 0.18f))
                                        .padding(horizontal = 6.dp, vertical = 1.5.dp),
                                ) {
                                    Text(
                                        "▶ ${boardFlow.name}",
                                        color = if (isActive) Color.White else Pc.Accent,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        Text(
                            if (boards.size > 1 && orderedPos > 0) {
                                "Page $orderedPos · ${board.width} × ${board.height} px"
                            } else {
                                "${board.width} × ${board.height} px"
                            },
                            color = subInk,
                            fontSize = 12.sp,
                            maxLines = 1,
                        )
                    }

                    // Per-artboard ••• menu button
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(if (isActive) Color(0x2EFFFFFF) else if (isLight) Color(0x12000000) else Color(0x18FFFFFF))
                            .clickable { rowMenuFor = if (rowMenuFor == board.id) null else board.id },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            PcIcons.More,
                            contentDescription = tr("Artboard options"),
                            tint = titleInk,
                            modifier = Modifier.size(18.dp),
                        )
                        if (rowMenuFor == board.id) {
                            val density = LocalDensity.current
                            val gapPx = with(density) { 6.dp.roundToPx() }
                            PcPopup(
                                popupPositionProvider = MenuPlace { a, sz -> IntOffset(a.right - sz.width, a.bottom + gapPx) },
                                onDismissRequest = { rowMenuFor = null },
                                properties = PopupProperties(focusable = true),
                            ) {
                                val menuInk = if (isLight) Color(0xFF181A1F) else Color(0xFFF3F4F7)
                                val sep = if (isLight) Color(0x1A000000) else Color(0x20FFFFFF)
                                Column(
                                    Modifier
                                        .width(198.dp)
                                        .liquidGlassMenu(18.dp, overPanel = true)
                                        .padding(vertical = 6.dp),
                                ) {
                                    val rowFlow = vm.flowForBoard(board.id)
                                    ArtboardPanelMenuRow(
                                        if (rowFlow?.name == "Flow 1") tr("Remove Flow 1") else tr("Set as Flow 1 (Home)"),
                                        if (rowFlow?.name == "Flow 1") Pc.Accent else menuInk,
                                    ) {
                                        rowMenuFor = null
                                        if (rowFlow?.name == "Flow 1") {
                                            vm.removeCollectionFlow(rowFlow.id)
                                        } else {
                                            vm.setBoardAsHomeFlow(board.id)
                                        }
                                    }
                                    ArtboardPanelMenuRow(tr("Rename"), menuInk) {
                                        rowMenuFor = null
                                        renamingBoard = board
                                    }
                                    ArtboardPanelMenuRow(tr("Duplicate"), menuInk) {
                                        rowMenuFor = null
                                        if (isActive) {
                                            vm.duplicateActiveArtboard()
                                        } else {
                                            vm.switchCollectionBoard(board.id, fitAfter = false)
                                        }
                                    }
                                    ArtboardPanelMenuRow(tr("Fit to Screen"), menuInk) {
                                        rowMenuFor = null
                                        if (isActive) {
                                            vm.closePanels()
                                            vm.settleToFit()
                                        } else {
                                            vm.switchCollectionBoard(board.id, fitAfter = true)
                                        }
                                    }
                                    if (boards.size > 1) {
                                        Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(sep))
                                        ArtboardPanelMenuRow(tr("Delete"), Color(0xFFFF453A)) {
                                            rowMenuFor = null
                                            vm.deleteCollectionBoard(board.id)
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

    // Rename dialog
    renamingBoard?.let { board ->
        var text by remember(board.id) { mutableStateOf(board.name) }
        val atOrigin = remember {
            object : PopupPositionProvider {
                override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) = IntOffset.Zero
            }
        }
        PcPopup(atOrigin, onDismissRequest = { renamingBoard = null }, properties = PopupProperties(focusable = true, clippingEnabled = false)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0x52000000))
                    .pointerInput(Unit) { detectTapGestures { renamingBoard = null } },
                contentAlignment = Alignment.Center,
            ) {
                val dialogShape = SmoothRoundedCornerShape(24.dp)
                val ink = if (isLight) Color(0xFF16181D) else Color(0xFFF2F3F6)
                val fieldBg = if (isLight) Color(0x99FFFFFF) else Color(0x38FFFFFF)
                Column(
                    Modifier
                        .width(310.dp)
                        .clip(dialogShape)
                        .liquidGlassMenu(24.dp, overPanel = true)
                        .pointerInput(Unit) { detectTapGestures { } }
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(tr("Rename Artboard"), color = ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .clip(SmoothRoundedCornerShape(12.dp))
                            .background(fieldBg)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        BasicTextField(
                            value = text,
                            onValueChange = { if (it.length <= 36) text = it },
                            singleLine = true,
                            textStyle = TextStyle(color = ink, fontSize = 15.5.sp),
                            cursorBrush = SolidColor(Pc.Accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Box(
                            Modifier
                                .height(36.dp)
                                .clip(CircleShape)
                                .background(fieldBg)
                                .clickable { renamingBoard = null }
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(tr("Cancel"), color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier
                                .height(36.dp)
                                .clip(CircleShape)
                                .background(Pc.Accent)
                                .clickable {
                                    val clean = text.trim()
                                    if (clean.isNotEmpty()) vm.renameCollectionBoard(board.id, clean)
                                    renamingBoard = null
                                }
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(tr("Save"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtboardsTitleMenu(
    open: Boolean,
    vm: CanvasViewModel,
    onDismiss: () -> Unit,
    onShareAllFormat: (String) -> Unit,
    onShareCombinedFormat: (String) -> Unit,
) {
    // null = none, "flows" = Figma-style Flows panel, "share" = Share All + Separate Files
    var activeFlyout by remember(open) { mutableStateOf<String?>(null) }
    val density = LocalDensity.current
    val gapPx = with(density) { 8.dp.roundToPx() }
    val isLight = Pc.light
    val menuInk = if (isLight) Color(0xFF181A1F) else Color(0xFFF3F4F7)
    val subInk = if (isLight) Color(0xFF606570) else Color(0xFFA2A8B4)
    val sep = if (isLight) Color(0x1A000000) else Color(0x20FFFFFF)
    val activeRowBg = if (isLight) Color(0x16000000) else Color(0x22FFFFFF)
    val dismissAll = {
        activeFlyout = null
        onDismiss()
    }
    val mainWidth = 224.dp
    val flyWidth = 232.dp
    val totalWidth = mainWidth + 8.dp + flyWidth

    MenuPresence(open, androidx.compose.ui.graphics.TransformOrigin(1f, 0f)) { look ->
        PcPopup(
            popupPositionProvider = MenuPlace { a, sz -> IntOffset((a.right - sz.width).coerceAtLeast(8), a.bottom + gapPx) },
            onDismissRequest = dismissAll,
            properties = PopupProperties(focusable = true),
        ) {
            Box(
                Modifier
                    .width(totalWidth)
                    .heightIn(min = 260.dp, max = 460.dp)
                    .pointerInput(Unit) { detectTapGestures { dismissAll() } },
            ) {
                // Subpanel flyout on the left of the main menu (so it never clips off the right edge of screen)
                Box(Modifier.align(Alignment.TopStart)) {
                    // 1. Figma-style Flows subpanel ("Flows" + "+" button)
                    MenuPresence(open && activeFlyout == "flows", androidx.compose.ui.graphics.TransformOrigin(1f, 0.25f)) { flyLook ->
                        val flows = vm.collectionFlows
                        val boardsById = vm.collectionBoards.associateBy { it.id }
                        Column(
                            flyLook
                                .width(flyWidth)
                                .heightIn(min = 140.dp, max = 380.dp)
                                .liquidGlassMenu(20.dp, overPanel = true)
                                .clickable(interactionSource = null, indication = null) {}
                                .padding(vertical = 8.dp),
                        ) {
                            // Header: "Flows" + "+" button (Figma style)
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 10.dp, top = 2.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    tr("Flows"),
                                    color = menuInk,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                Box(
                                    Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(if (isLight) Color(0x16000000) else Color(0x22FFFFFF))
                                        .clickable { vm.addCollectionFlow() },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        PcIcons.PlusMedium,
                                        contentDescription = tr("Add Flow"),
                                        tint = menuInk,
                                        modifier = Modifier.requiredSize(19.dp),
                                    )
                                }
                            }
                            Box(Modifier.fillMaxWidth().padding(bottom = 4.dp).height(1.dp).background(sep))

                            if (flows.isEmpty()) {
                                Column(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        tr("No flows yet"),
                                        color = menuInk.copy(alpha = 0.78f),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        tr("Tap + to set the active artboard as Flow 1 (Home / Page 1)."),
                                        color = subInk,
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp,
                                    )
                                }
                            } else {
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .verticalScroll(rememberScrollState()),
                                ) {
                                    flows.forEachIndexed { idx, fl ->
                                        val b = boardsById[fl.boardId]
                                        val isHome = idx == 0
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(44.dp)
                                                .clickable {
                                                    dismissAll()
                                                    if (b != null) {
                                                        if (b.id == vm.activeBoardId) vm.settleToFit()
                                                        else vm.switchCollectionBoard(b.id, fitAfter = true)
                                                    }
                                                }
                                                .padding(start = 16.dp, end = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                ) {
                                                    Text(
                                                        fl.name,
                                                        color = if (isHome) Pc.Accent else menuInk,
                                                        fontSize = 14.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                    )
                                                    if (isHome) {
                                                        Text(
                                                            tr("Home"),
                                                            color = Pc.Accent,
                                                            fontSize = 10.5.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            maxLines = 1,
                                                        )
                                                    }
                                                }
                                                Text(
                                                    b?.name ?: fl.boardId,
                                                    color = subInk,
                                                    fontSize = 11.5.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            if (idx > 0) {
                                                Box(
                                                    Modifier
                                                        .size(26.dp)
                                                        .clip(CircleShape)
                                                        .background(if (isLight) Color(0x12000000) else Color(0x1CFFFFFF))
                                                        .clickable { vm.moveCollectionFlowUp(fl.id) },
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text("↑", color = menuInk, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                            Box(
                                                Modifier
                                                    .size(26.dp)
                                                    .clip(CircleShape)
                                                    .background(if (isLight) Color(0x12000000) else Color(0x1CFFFFFF))
                                                    .clickable { vm.removeCollectionFlow(fl.id) },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text("×", color = subInk, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2. Share All + Separate Files subpanel
                    MenuPresence(open && activeFlyout == "share", androidx.compose.ui.graphics.TransformOrigin(1f, 0.35f)) { flyLook ->
                        Column(
                            flyLook
                                .width(flyWidth)
                                .heightIn(max = 420.dp)
                                .liquidGlassMenu(20.dp, overPanel = true)
                                .clickable(interactionSource = null, indication = null) {}
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 8.dp),
                        ) {
                            Text(
                                tr("Share All"),
                                color = Pc.PanelTitle.copy(alpha = 0.65f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                            val combinedFmts = listOf(
                                CanvasViewModel.OWN_LABEL to CanvasViewModel.OWN_LABEL,
                                CanvasViewModel.PACKAGE_LABEL to CanvasViewModel.PACKAGE_LABEL,
                                tr("PSD") to "PSD",
                                tr("PDF") to "PDF",
                            )
                            for ((label, fmt) in combinedFmts) {
                                ArtboardPanelMenuRow(label, menuInk) {
                                    dismissAll()
                                    onShareCombinedFormat(fmt)
                                }
                            }
                            Box(Modifier.fillMaxWidth().padding(vertical = 5.dp).height(1.dp).background(sep))
                            Text(
                                tr("Separate Files"),
                                color = Pc.PanelTitle.copy(alpha = 0.65f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                            val fmts = listOf(
                                tr("PNG Files") to "PNG",
                                tr("JPEG Files") to "JPEG",
                                tr("PSD Files") to "PSD",
                                tr("PDF Files") to "PDF",
                                tr("TIFF Files") to "TIFF",
                                "${CanvasViewModel.OWN_LABEL} Files" to CanvasViewModel.OWN_LABEL,
                                "${CanvasViewModel.PACKAGE_LABEL} Files" to CanvasViewModel.PACKAGE_LABEL,
                            )
                            for ((label, fmt) in fmts) {
                                ArtboardPanelMenuRow(label, menuInk) {
                                    dismissAll()
                                    onShareAllFormat(fmt)
                                }
                            }
                        }
                    }
                }

                // Main `•••` menu
                Column(
                    Modifier
                        .align(Alignment.TopEnd)
                        .then(look)
                        .width(mainWidth)
                        .liquidGlassMenu(20.dp, overPanel = true)
                        .clickable(interactionSource = null, indication = null) {}
                        .padding(vertical = 7.dp),
                ) {
                    ArtboardPanelMenuRow(tr("Add Artboard"), menuInk) {
                        dismissAll()
                        vm.addCollectionArtboard()
                    }
                    ArtboardPanelMenuRow(tr("Duplicate Active"), menuInk) {
                        dismissAll()
                        vm.duplicateActiveArtboard()
                    }
                    ArtboardPanelMenuRow(tr("Fit All Artboards"), menuInk) {
                        dismissAll()
                        vm.fitAllCollectionBoards()
                    }
                    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(sep))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .background(if (activeFlyout == "flows") activeRowBg else Color.Transparent)
                            .clickable { activeFlyout = if (activeFlyout == "flows") null else "flows" }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            tr("Flows"),
                            color = menuInk,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        if (vm.collectionFlows.isNotEmpty()) {
                            Text(
                                "${vm.collectionFlows.size}",
                                color = subInk,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(end = 6.dp),
                            )
                        }
                        Icon(PcIcons.MenuChevron, contentDescription = null, tint = menuInk.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .background(if (activeFlyout == "share") activeRowBg else Color.Transparent)
                            .clickable { activeFlyout = if (activeFlyout == "share") null else "share" }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            tr("Share Artboards"),
                            color = menuInk,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(PcIcons.MenuChevron, contentDescription = null, tint = menuInk.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtboardsGlassCircleButton(
    active: Boolean,
    onClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val isLight = Pc.light
    val fillBrush = when {
        Pc.disableLiquidGlass -> Brush.verticalGradient(
            listOf(
                Pc.PanelGlyph.copy(alpha = if (active) 0.18f else 0.10f),
                Pc.PanelGlyph.copy(alpha = if (active) 0.13f else 0.08f),
            ),
        )
        active -> Brush.verticalGradient(
            if (isLight) listOf(Color(0x8AFFFFFF), Color(0x4EFFFFFF))
            else listOf(Color(0x42FFFFFF), Color(0x20FFFFFF)),
        )
        isLight -> Brush.verticalGradient(listOf(Color(0x66FFFFFF), Color(0x2EFFFFFF)))
        else -> Brush.verticalGradient(listOf(Color(0x28FFFFFF), Color(0x10FFFFFF)))
    }
    val rimBrush = if (isLight) {
        Brush.linearGradient(listOf(Color(0xE8FFFFFF), Color(0x1E000000), Color(0x8CFFFFFF)))
    } else {
        Brush.linearGradient(listOf(Color(0x52FFFFFF), Color(0x14FFFFFF), Color(0x34FFFFFF)))
    }
    Box(
        Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(fillBrush)
            .border(0.85.dp, rimBrush, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
private fun ArtboardPanelMenuRow(
    label: String,
    ink: Color,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            color = ink,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
