package io.github.artcraftandroid.procraft.ui

import androidx.core.graphics.createBitmap
import androidx.core.graphics.withMatrix

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.Panel
import io.github.artcraftandroid.procraft.canvas.TextRenderer
import io.github.artcraftandroid.procraft.core.TextAlignment
import io.github.artcraftandroid.procraft.core.TextInfo
import kotlin.math.abs
import kotlin.math.roundToInt

private val SheetFill get() = if (Pc.disableLiquidGlass) {
    if (Pc.light) Color(0xFFE6E6E6) else Color(0xFF212121)
} else {
    if (Pc.light) Color(0x38FFFFFF) else Color(0x45000000)
}
private val SheetBar = Color.Transparent
private val SheetCapsule get() = if (Pc.disableLiquidGlass) {
    if (Pc.light) Color(0xFFD8D8D8) else Color(0xFF2C2C2C)
} else {
    if (Pc.light) Color(0x99FFFFFF) else Color(0x8C1A1A1A)
}
private val CardFill get() = if (Pc.disableLiquidGlass) {
    if (Pc.light) Color(0xFFD8D8D8) else Color(0xFF2C2C2C)
} else {
    if (Pc.light) Color(0x99FFFFFF) else Color(0x8C1A1A1A)
}
private val CardCorner = 22.dp
private val ButtonFill get() = if (Pc.light) Color(0xFFE6E6E6) else Color(0xFF474747)
private val SegmentTrack get() = if (Pc.light) Color(0xFFE3E3E3) else Color(0xFF646464)
private val CapsuleInk get() = if (Pc.light) Color(0xFF565656) else Color.White
private val DoneBlue = Color(0xFF0190FF)
private val BoxLine = Color(0xFF0076FD)
private val BoxOutline = Color(0xFF0184FF)
private val SideDot = 7.5.dp
private val SideReach = 20.dp
private const val EditTapMs = 300L
private val DesignTrack get() = if (Pc.light) Color(0xFFE3E3E3) else Color(0xFF5A5A5A)
private val DesignTick get() = if (Pc.light) Color(0xFFC8C8C8) else Color(0xFF8A8A8A)
private val SheetInk get() = if (Pc.light) Color(0xFF222222) else Color.White
private val WIDE_SHEET = 900.dp

/**
 * Text being edited: kotak seleksi di kanvas, panel 4 kolom (Font | Style | Design | Attributes),
 * serta single-line text box full-width di paling bawah untuk menggeser kursor dan mengetik teks.
 */
@Composable
fun BoxScope.TextEditor(vm: CanvasViewModel) {
    val info = vm.textInfo ?: return
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val box by rememberUpdatedState(windowBox(vm, info))

    // Gesture area kanvas di luar panel bawah
    Box(Modifier.fillMaxSize().pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            vm.textSideAt(down.position, SideReach.toPx())?.let { side ->
                down.consume()
                var dragging = false
                while (true) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!dragging && (c.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                        dragging = vm.beginTextSide(side, down.position)
                    }
                    if (dragging) vm.dragTextSide(c.position)
                    c.consume()
                    if (!c.pressed) break
                }
                if (dragging) vm.endTextSide() else {
                    focus.requestFocus()
                    if (vm.textKeyboard) keyboard?.show()
                }
                return@awaitEachGesture
            }
            if (!box.contains(down.position)) {
                var most = 1
                var moved = false
                var lastAt = down.uptimeMillis
                val from = mutableMapOf(down.id to down.position)
                while (true) {
                    val e = awaitPointerEvent()
                    most = maxOf(most, e.changes.count { it.pressed })
                    for (c in e.changes) {
                        val at = from.getOrPut(c.id) { c.position }
                        moved = moved || (c.position - at).getDistance() > viewConfiguration.touchSlop
                        lastAt = maxOf(lastAt, c.uptimeMillis)
                    }
                    if (e.changes.none { it.pressed }) break
                }
                val tapped = !moved && lastAt - down.uptimeMillis <= EditTapMs
                when {
                    most == 1 -> {
                        if (vm.panel != io.github.artcraftandroid.procraft.canvas.Panel.NONE || vm.floatingColorsAt != null) {
                            vm.closePanels()
                            vm.floatingColorsAt = null
                        } else {
                            vm.endText(true)
                        }
                    }
                    most == 2 && tapped -> vm.undo()
                    most >= 3 && tapped -> vm.redo()
                }
                return@awaitEachGesture
            }
            focus.requestFocus()
            if (vm.textKeyboard) keyboard?.show()
            var last = down.position
            while (true) {
                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!c.pressed) break
                vm.moveText(last, c.position)
                last = c.position
                c.consume()
            }
        }
    })

    TextBox(vm, info)

    LaunchedEffect(vm.textKeyboard) {
        focus.requestFocus()
        if (!vm.textKeyboard) keyboard?.hide() else keyboard?.show()
    }

    // Panel 4 kolom + Full-Width Single-Line Text Box di bagian paling bawah layar
    TextStyleSheet(
        vm = vm,
        info = info,
        focus = focus,
        onKeepFocus = { focus.requestFocus() },
        modifier = Modifier.align(Alignment.BottomCenter),
    )
}

@Composable
private fun TextStyleSheet(
    vm: CanvasViewModel,
    info: TextInfo,
    focus: FocusRequester,
    onKeepFocus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.importFonts(uris)
        onKeepFocus()
    }
    var narrowPage by remember { mutableIntStateOf(0) }

    Column(
        modifier
            .fillMaxWidth()
            .then(if (!Pc.disableLiquidGlass) rememberFrost(0.dp) else Modifier)
            .background(SheetFill)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .windowInsetsPadding(WindowInsets.ime)
            .pointerInput(Unit) {
                // Tahan sentuhan pada area kosong panel agar tidak menutup TextEditor
                detectTapGestures { }
            },
    ) {
        // Bar Atas Panel: Keyboard, Cut, Copy, Paste, dan tombol Import / Cancel / Done berukuran setara
        Row(
            Modifier
                .fillMaxWidth()
                .height(46.dp)
                .background(SheetBar)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(SheetCapsule)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SheetActionPill("⌨", active = vm.textKeyboard) {
                    vm.textKeyboard = !vm.textKeyboard
                    onKeepFocus()
                    if (vm.textKeyboard) keyboard?.show() else keyboard?.hide()
                }
                SheetActionPill("Cut") {
                    vm.copyText(cut = true)
                    onKeepFocus()
                }
                SheetActionPill("Copy") {
                    vm.copyText(cut = false)
                    onKeepFocus()
                }
                SheetActionPill("Paste") {
                    vm.pasteText()
                    onKeepFocus()
                }
            }

            Spacer(Modifier.weight(1f))

            val actionBtnWidth = 76.dp

            Box(
                Modifier
                    .width(actionBtnWidth)
                    .height(32.dp)
                    .clip(CircleShape)
                    .background(SheetCapsule)
                    .clickable {
                        importLauncher.launch(arrayOf("font/*", "application/x-font-ttf", "application/x-font-opentype", "application/octet-stream"))
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text("Import", color = SheetInk, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }

            Box(
                Modifier
                    .width(actionBtnWidth)
                    .height(32.dp)
                    .clip(CircleShape)
                    .background(SheetCapsule)
                    .clickable { vm.endText(false) },
                contentAlignment = Alignment.Center,
            ) {
                Text("Cancel", color = SheetInk, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }

            Box(
                Modifier
                    .width(actionBtnWidth)
                    .height(32.dp)
                    .clip(CircleShape)
                    .background(DoneBlue)
                    .clickable { vm.endText(true) },
                contentAlignment = Alignment.Center,
            ) {
                Text("Done", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }

        // Panel Detail 4 Kolom: Font | Style | Design | Attributes
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(276.dp)
                .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 6.dp),
        ) {
            val wide = maxWidth >= WIDE_SHEET
            if (wide) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.weight(1.7f).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                        FontCard(vm, info, Modifier.weight(1f), onKeepFocus)
                        StyleCard(vm, info, Modifier.weight(0.95f), onKeepFocus)
                    }
                    DesignCard(vm, info, Modifier.weight(1.25f), onKeepFocus)
                    AttributesCard(vm, info, Modifier.weight(1.15f), wide = true, onKeepFocus = onKeepFocus)
                }
            } else {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (narrowPage == 0) {
                            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                                FontCard(vm, info, Modifier.weight(1f), onKeepFocus)
                                StyleCard(vm, info, Modifier.weight(1f), onKeepFocus)
                            }
                        } else {
                            DesignCard(vm, info, Modifier.weight(1.1f), onKeepFocus)
                            AttributesCard(vm, info, Modifier.weight(0.9f), wide = false, onKeepFocus = onKeepFocus)
                        }
                    }
                    Row(
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .clip(CircleShape)
                            .background(SegmentTrack)
                            .padding(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf("Font & Style", "Design & Attributes").forEachIndexed { idx, title ->
                            val selected = narrowPage == idx
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) Pc.Accent else Color.Transparent)
                                    .clickable {
                                        narrowPage = idx
                                        onKeepFocus()
                                    }
                                    .padding(horizontal = 14.dp, vertical = 4.dp),
                            ) {
                                Text(title, color = if (selected) Color.White else SheetInk, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        // Full-Width Single-Line Text Box di Paling Bawah Layar (seukuran 1 baris teks untuk atur kursor kanan-kiri)
        Box(
            Modifier
                .fillMaxWidth()
                .background(SheetBar)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            BasicTextField(
                value = vm.textField,
                onValueChange = vm::changeTextField,
                singleLine = true,
                textStyle = TextStyle(
                    color = SheetInk,
                    fontSize = 15.sp,
                ),
                cursorBrush = SolidColor(BoxLine),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(SheetCapsule)
                    .padding(horizontal = 12.dp)
                    .focusRequester(focus)
                    .onPreviewKeyEvent { e ->
                        val z = e.type == KeyEventType.KeyDown && e.key == Key.Z && (e.isCtrlPressed || e.isMetaPressed)
                        if (z) {
                            if (e.isShiftPressed) vm.redo() else vm.undo()
                        }
                        z
                    },
                decorationBox = { innerTextField ->
                    Box(
                        Modifier.fillMaxSize(),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (vm.textField.text.isEmpty()) {
                            Text("Type text...", color = CapsuleInk, fontSize = 14.sp, maxLines = 1)
                        }
                        innerTextField()
                    }
                },
            )
        }
    }
}

@Composable
private fun SheetActionPill(label: String, active: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .height(26.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (active) Pc.Accent else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (active) Color.White else SheetInk, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

/** A stroke on a text layer: it takes paint once rasterized. */
@Composable
fun RasterizePrompt(vm: CanvasViewModel) {
    Alert(
        if (vm.askRasterize) Unit else null,
        title = { "Rasterize this text layer?" },
        message = { "Its text can't be edited afterwards; you can paint on it." },
        action = "Rasterize",
        destructive = false,
        onCancel = { vm.askRasterize = false },
        onAction = {
            vm.askRasterize = false
            vm.layers.firstOrNull { it.current }?.let(vm::rasterize)
        },
    )
}

private fun windowBox(vm: CanvasViewModel, info: TextInfo): androidx.compose.ui.geometry.Rect {
    val b = TextRenderer.bounds(info)
    val corners = listOf(Offset(b.left, b.top), Offset(b.right, b.top), Offset(b.right, b.bottom), Offset(b.left, b.bottom)).map(vm::canvasToWindow)
    return androidx.compose.ui.geometry.Rect(corners.minOf { it.x }, corners.minOf { it.y }, corners.maxOf { it.x }, corners.maxOf { it.y })
}

@Composable
private fun TextBox(vm: CanvasViewModel, info: TextInfo) {
    val box = remember(info) { TextRenderer.bounds(info) }
    val corners = listOf(Offset(box.left, box.top), Offset(box.right, box.top), Offset(box.right, box.bottom), Offset(box.left, box.bottom)).map(vm::canvasToWindow)
    val selection = vm.textField.selection
    val length = info.text.length
    val (start, end) = selection.min.coerceIn(0, length) to selection.max.coerceIn(0, length)
    val caretStart = remember(info, start) { TextRenderer.caret(info, start) }
    val caretEnd = remember(info, end) { TextRenderer.caret(info, end) }
    val selRects = remember(info, start, end) { TextRenderer.selectionRects(info, start, end) }
    Canvas(Modifier.fillMaxSize()) {
        val path = Path().apply {
            moveTo(corners[0].x, corners[0].y)
            corners.drop(1).forEach { lineTo(it.x, it.y) }
            close()
        }
        drawPath(path, BoxOutline, style = Stroke(1.dp.toPx()))
        for (side in listOf(corners[0] + (corners[3] - corners[0]) / 2f, corners[1] + (corners[2] - corners[1]) / 2f)) {
            drawCircle(BoxOutline, SideDot.toPx() / 2f, side)
        }
        if (info.vertical) return@Canvas
        fun at(caret: FloatArray?, bottom: Boolean): Offset? = caret?.let { vm.canvasToWindow(Offset(it[0], if (bottom) it[2] else it[1])) }
        if (start == end) {
            val (top, bottom) = (at(caretStart, false) ?: return@Canvas) to (at(caretStart, true) ?: return@Canvas)
            drawLine(BoxLine, top, bottom, 2.dp.toPx())
            return@Canvas
        }
        for (r in selRects) {
            val p0 = vm.canvasToWindow(Offset(r.left, r.top))
            val p1 = vm.canvasToWindow(Offset(r.right, r.top))
            val p2 = vm.canvasToWindow(Offset(r.right, r.bottom))
            val p3 = vm.canvasToWindow(Offset(r.left, r.bottom))
            val selPath = Path().apply {
                moveTo(p0.x, p0.y)
                lineTo(p1.x, p1.y)
                lineTo(p2.x, p2.y)
                lineTo(p3.x, p3.y)
                close()
            }
            drawPath(selPath, BoxLine.copy(alpha = 0.28f))
        }
        val top = at(caretStart, false) ?: return@Canvas
        val bottom = at(caretEnd, true) ?: return@Canvas
        drawLine(BoxLine, top, at(caretStart, true) ?: top, 2.dp.toPx())
        drawLine(BoxLine, at(caretEnd, false) ?: bottom, bottom, 2.dp.toPx())
        drawCircle(BoxLine, 6.dp.toPx(), top)
        drawCircle(BoxLine, 6.dp.toPx(), bottom)
    }
}

@Composable
private fun FontCard(vm: CanvasViewModel, info: TextInfo, modifier: Modifier, onKeepFocus: () -> Unit) {
    Card("Font", modifier, RoundedCornerShape(topStart = CardCorner, bottomStart = CardCorner)) {
        LazyColumn(
            Modifier.padding(start = 10.dp, end = 17.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(TextRenderer.families) { f ->
                Cell(f.name, f.family == info.font, TextRenderer.typeface(f.family, "Regular")) {
                    vm.changeText { it.copy(font = f.family) }
                    onKeepFocus()
                }
            }
        }
    }
}

@Composable
private fun StyleCard(vm: CanvasViewModel, info: TextInfo, modifier: Modifier, onKeepFocus: () -> Unit) {
    Card("Style", modifier, RoundedCornerShape(topEnd = CardCorner, bottomEnd = CardCorner)) {
        LazyColumn(
            Modifier.padding(start = 10.dp, end = 17.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(TextRenderer.styles) { st ->
                Cell(st.name, st.name == info.style, TextRenderer.typeface(info.font, st.name)) {
                    vm.changeText { it.copy(style = st.name) }
                    onKeepFocus()
                }
            }
        }
    }
}

@Composable
private fun DesignCard(vm: CanvasViewModel, info: TextInfo, modifier: Modifier, onKeepFocus: () -> Unit) {
    val dpi = vm.canvasDpi()
    val pt = { px: Float -> px * 72f / dpi }
    val pxFromPt = { points: Float -> (points * dpi / 72f).coerceIn(1f, 2000f) }
    val currentPt = pt(info.size)
    val scrollState = rememberScrollState()

    Card("Design", modifier) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(start = 4.dp, end = 4.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SizeDesignRow(
                value = sizeToSlider(info.size),
                shownPt = "%.1fpt".format(currentPt),
                onMinus = {
                    val step = if (currentPt <= 16f) 1f else 2f
                    val nextPt = (currentPt - step).coerceAtLeast(4f)
                    vm.changeText { it.copy(size = pxFromPt(nextPt)) }
                    onKeepFocus()
                },
                onPlus = {
                    val step = if (currentPt < 16f) 1f else 2f
                    val nextPt = (currentPt + step).coerceAtMost(512f)
                    vm.changeText { it.copy(size = pxFromPt(nextPt)) }
                    onKeepFocus()
                },
                onChange = { v -> vm.changeText { it.copy(size = sliderToSize(v)) } },
            )
            DesignRow("Kerning", info.kerning / 2f + 0.5f, "%.1f%%".format(info.kerning * 100f)) { v -> vm.changeText { it.copy(kerning = v * 2f - 1f) } }
            DesignRow("Tracking", info.tracking / 2f + 0.5f, "%.1f%%".format(info.tracking * 100f)) { v -> vm.changeText { it.copy(tracking = v * 2f - 1f) } }
            DesignRow("Leading", info.leading / 2f + 0.5f, "${pt(info.leading * info.size).roundToInt()}pt") { v -> vm.changeText { it.copy(leading = v * 2f - 1f) } }
            DesignRow("Baseline", info.baseline / 2f + 0.5f, "${pt(info.baseline * info.size).roundToInt()}pt") { v -> vm.changeText { it.copy(baseline = v * 2f - 1f) } }
            DesignRow("Opacity", info.opacity, "%.1f%%".format(info.opacity * 100f), fromMiddle = false) { v -> vm.changeText { it.copy(opacity = v) } }
        }
    }
}

@Composable
private fun AttributesCard(vm: CanvasViewModel, info: TextInfo, modifier: Modifier, wide: Boolean, onKeepFocus: () -> Unit) {
    val aligns = listOf(
        TextAlignment.LEFT to PcIcons.AlignLeft,
        TextAlignment.CENTER to PcIcons.AlignCenter,
        TextAlignment.RIGHT to PcIcons.AlignRight,
        TextAlignment.JUSTIFY to PcIcons.AlignJustify,
    )
    val gridTall = if (wide) 34.dp else 33.dp
    val scrollState = rememberScrollState()

    Card("Attributes", modifier) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(start = if (wide) 10.dp else 6.5.dp, end = if (wide) 10.dp else 6.5.dp, top = if (wide) 4.dp else 6.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 1. Paragraph Alignment (Left, Center, Right, Justify)
            for (row in aligns.chunked(if (wide) 4 else 2)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for ((a, icon) in row) {
                        Attribute(icon, a.name, info.align == a, Modifier.weight(1f), 30.dp, gridTall) {
                            vm.changeText { it.copy(align = a) }
                            onKeepFocus()
                        }
                    }
                }
            }

            // 2. Underline, Vertical, & All Caps (TT)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Attribute(PcIcons.TextUnderline, "Underline", info.underline, Modifier.weight(1f), 34.dp, 34.dp) {
                    vm.changeText { it.copy(underline = !it.underline) }
                    onKeepFocus()
                }
                Attribute(PcIcons.TextVertical, "Vertical", info.vertical, Modifier.weight(1f), 36.dp, 34.dp) {
                    vm.changeText { it.copy(vertical = !it.vertical) }
                    onKeepFocus()
                }
                Row(
                    Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(ButtonFill)
                        .clickable {
                            vm.changeText { it.copy(allCaps = !it.allCaps) }
                            onKeepFocus()
                        }
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("TT", color = SheetInk, fontSize = 18.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
                    Switch(info.allCaps, enabled = true)
                }
            }

            // 3. Fill & Stroke: Toggle Show/Hide + Color Box + Ketebalan (pt) tepat di bawah masing-masing
            val fillCol = Color(info.r.coerceIn(0f, 1f), info.g.coerceIn(0f, 1f), info.b.coerceIn(0f, 1f))
            val strokeCol = Color(info.strokeR.coerceIn(0f, 1f), info.strokeG.coerceIn(0f, 1f), info.strokeB.coerceIn(0f, 1f))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                // Kolom Kiri: Fill (Toggle + Color Box + Weight pt di bawahnya)
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ButtonFill)
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            Modifier
                                .weight(1f)
                                .height(28.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (info.fillEnabled) Pc.Accent else SheetCapsule)
                                .clickable {
                                    vm.changeText { it.copy(fillEnabled = !it.fillEnabled) }
                                    onKeepFocus()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("Fill", color = if (info.fillEnabled) Color.White else SheetInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (info.fillEnabled) fillCol else fillCol.copy(alpha = 0.35f))
                                .drawBehind {
                                    drawRoundRect(
                                        color = if (vm.textColorTarget == io.github.artcraftandroid.procraft.canvas.CanvasViewModel.TextColorTarget.FILL && vm.panel == io.github.artcraftandroid.procraft.canvas.Panel.COLOR) Pc.Accent else Color.White,
                                        style = Stroke(width = 2.dp.toPx()),
                                        cornerRadius = CornerRadius(6.dp.toPx()),
                                    )
                                }
                                .clickable {
                                    vm.openTextColorPicker(io.github.artcraftandroid.procraft.canvas.CanvasViewModel.TextColorTarget.FILL)
                                    onKeepFocus()
                                },
                        )
                    }
                    // Ketebalan Fill (pt) di bawah tombol Fill
                    PtMiniStepper(
                        valuePt = info.fillWeightPt,
                        onMinus = {
                            vm.changeText { it.copy(fillWeightPt = (it.fillWeightPt - 0.5f).coerceAtLeast(0f), fillEnabled = true) }
                            onKeepFocus()
                        },
                        onPlus = {
                            vm.changeText { it.copy(fillWeightPt = (it.fillWeightPt + 0.5f).coerceAtMost(24f), fillEnabled = true) }
                            onKeepFocus()
                        },
                    )
                }

                // Kolom Kanan: Stroke (Toggle + Color Box + Width pt di bawahnya)
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ButtonFill)
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            Modifier
                                .weight(1f)
                                .height(28.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (info.strokeEnabled) Pc.Accent else SheetCapsule)
                                .clickable {
                                    vm.changeText {
                                        val next = !it.strokeEnabled
                                        it.copy(strokeEnabled = next, outline = next)
                                    }
                                    onKeepFocus()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("Stroke", color = if (info.strokeEnabled) Color.White else SheetInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(SheetCapsule)
                                .drawBehind {
                                    drawRoundRect(
                                        color = if (info.strokeEnabled) strokeCol else strokeCol.copy(alpha = 0.35f),
                                        style = Stroke(width = 3.dp.toPx()),
                                        cornerRadius = CornerRadius(6.dp.toPx()),
                                    )
                                }
                                .clickable {
                                    vm.openTextColorPicker(io.github.artcraftandroid.procraft.canvas.CanvasViewModel.TextColorTarget.STROKE)
                                    onKeepFocus()
                                },
                        )
                    }
                    // Ketebalan Stroke (pt) di bawah tombol Stroke
                    PtMiniStepper(
                        valuePt = info.strokeWidthPt,
                        onMinus = {
                            vm.changeText {
                                val nextW = (it.strokeWidthPt - 0.5f).coerceAtLeast(0.5f)
                                it.copy(strokeWidthPt = nextW, strokeEnabled = true, outline = true)
                            }
                            onKeepFocus()
                        },
                        onPlus = {
                            vm.changeText {
                                val nextW = (it.strokeWidthPt + 0.5f).coerceAtMost(48f)
                                it.copy(strokeWidthPt = nextW, strokeEnabled = true, outline = true)
                            }
                            onKeepFocus()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun PtMiniStepper(valuePt: Float, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(26.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(SheetCapsule)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(
            Modifier.size(22.dp).clip(CircleShape).clickable(onClick = onMinus),
            contentAlignment = Alignment.Center,
        ) {
            Text("−", color = SheetInk, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Text("%.1fpt".format(valuePt), color = SheetInk, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        Box(
            Modifier.size(22.dp).clip(CircleShape).clickable(onClick = onPlus),
            contentAlignment = Alignment.Center,
        ) {
            Text("+", color = SheetInk, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun Card(title: String, modifier: Modifier, shape: RoundedCornerShape = RoundedCornerShape(CardCorner), content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxHeight().clip(shape).background(CardFill)) {
        Text(title, color = SheetInk, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 18.dp, top = 12.dp, bottom = 6.dp))
        content()
    }
}

@Composable
private fun Cell(name: String, selected: Boolean, face: android.graphics.Typeface, onClick: () -> Unit) {
    val family = remember(face) { FontFamily(face) }
    Box(
        Modifier
            .fillMaxWidth()
            .height(32.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) Pc.Accent else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(start = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(name, color = if (selected) Color.White else SheetInk, fontSize = 15.sp, fontFamily = family, maxLines = 1)
    }
}

@Composable
private fun Attribute(icon: ImageVector, label: String, on: Boolean, modifier: Modifier, iconSize: Dp, tall: Dp, onClick: () -> Unit) {
    Box(
        modifier.height(tall).clip(RoundedCornerShape(8.dp)).background(if (on) Pc.Accent else ButtonFill).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = if (on) Color.White else SheetInk, modifier = Modifier.requiredSize(iconSize))
    }
}

/**
 * Track slider yang membedakan drag horizontal (mengubah nilai slider) dengan drag vertikal
 * (men-scroll daftar Design) agar slider tidak terlalu sensitif saat panel di-scroll.
 */
private fun Modifier.horizontalSliderGesture(onChange: (Float) -> Unit): Modifier =
    this.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val slop = viewConfiguration.touchSlop
            var mode = 0 // 0 = belum diputuskan, 1 = drag horizontal slider, -1 = scroll vertikal
            while (true) {
                val event = awaitPointerEvent()
                val c = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!c.pressed) {
                    // Tap singkat tanpa drag -> lompat ke titik tap
                    if (mode == 0) {
                        onChange((c.position.x / size.width).coerceIn(0f, 1f))
                        c.consume()
                    }
                    break
                }
                val dx = c.position.x - down.position.x
                val dy = c.position.y - down.position.y
                if (mode == 0 && (abs(dx) > slop || abs(dy) > slop)) {
                    mode = if (abs(dx) >= abs(dy)) 1 else -1
                }
                if (mode == 1) {
                    c.consume()
                    onChange((c.position.x / size.width).coerceIn(0f, 1f))
                } else if (mode == -1) {
                    // Jangan consume agar parent verticalScroll mengambil alih gesture
                    break
                }
            }
        }
    }

@Composable
private fun SizeDesignRow(
    value: Float,
    shownPt: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    onChange: (Float) -> Unit,
) {
    val change by rememberUpdatedState(onChange)
    Column(Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Size", color = SheetInk, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Box(
                Modifier.size(22.dp).clip(CircleShape).background(ButtonFill).clickable(onClick = onMinus),
                contentAlignment = Alignment.Center,
            ) {
                Text("−", color = SheetInk, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            Box(Modifier.height(22.dp).clip(CircleShape).background(ButtonFill).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                Text(shownPt, color = SheetInk, fontSize = 12.sp)
            }
            Box(
                Modifier.size(22.dp).clip(CircleShape).background(ButtonFill).clickable(onClick = onPlus),
                contentAlignment = Alignment.Center,
            ) {
                Text("+", color = SheetInk, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(22.dp)
                .horizontalSliderGesture { change(it) }
                .drawBehind {
                    val y = size.height / 2f
                    val h = 2.dp.toPx()
                    val v = value.coerceIn(0f, 1f)
                    drawRoundRect(DesignTrack, Offset(0f, y - h / 2f), Size(size.width, h), CornerRadius(h / 2f))
                    drawRoundRect(Pc.Accent, Offset(0f, y - h / 2f), Size(size.width * v, h), CornerRadius(h / 2f))
                    val knob = Size(14.dp.toPx(), 9.dp.toPx())
                    val x = (size.width * v).coerceIn(knob.width / 2f, size.width - knob.width / 2f)
                    drawRoundRect(Color.White, Offset(x - knob.width / 2f, y - knob.height / 2f), knob, CornerRadius(knob.height / 2f))
                },
        )
    }
}

@Composable
private fun DesignRow(label: String, value: Float, shown: String, fromMiddle: Boolean = true, onChange: (Float) -> Unit) {
    val change by rememberUpdatedState(onChange)
    Column(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = SheetInk, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Box(Modifier.height(22.dp).clip(CircleShape).background(ButtonFill).padding(horizontal = 9.dp), contentAlignment = Alignment.Center) {
                Text(shown, color = SheetInk, fontSize = 12.sp)
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(22.dp)
                .horizontalSliderGesture { change(it) }
                .drawBehind {
                    val y = size.height / 2f
                    val h = 2.dp.toPx()
                    val v = value.coerceIn(0f, 1f)
                    drawRoundRect(DesignTrack, Offset(0f, y - h / 2f), Size(size.width, h), CornerRadius(h / 2f))
                    if (fromMiddle) {
                        drawLine(DesignTick, Offset(size.width / 2f, y - 5.dp.toPx()), Offset(size.width / 2f, y + 5.dp.toPx()), 1.dp.toPx())
                    } else {
                        drawRoundRect(Pc.Accent, Offset(0f, y - h / 2f), Size(size.width * v, h), CornerRadius(h / 2f))
                    }
                    val knob = Size(14.dp.toPx(), 9.dp.toPx())
                    val x = (size.width * v).coerceIn(knob.width / 2f, size.width - knob.width / 2f)
                    drawRoundRect(Color.White, Offset(x - knob.width / 2f, y - knob.height / 2f), knob, CornerRadius(knob.height / 2f))
                },
        )
    }
}

private fun sliderToSize(v: Float) = 1f + 1999f * v * v

private fun sizeToSlider(size: Float) = kotlin.math.sqrt(((size - 1f) / 1999f).coerceIn(0f, 1f))