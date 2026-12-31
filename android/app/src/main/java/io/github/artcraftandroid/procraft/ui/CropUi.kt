package io.github.artcraftandroid.procraft.ui

import io.github.artcraftandroid.procraft.tr
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import kotlin.math.abs
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// light over the dark surround; dark with the light interface
private val FrameLine get() = if (Pc.light) Color(0xCC303030) else Color(0xCCFFFFFF)
private val GridLine get() = if (Pc.light) Color(0x99606060) else Color(0x66C8C8C8)
private val Mark get() = if (Pc.light) Color(0xFF3A3A3A) else Color(0xFFD0D0D0)
// Settings: dark, or with the light interface #dbdedf behind #e4e4e6 groups, #d3d3d5 fields, dark words
private val PopoverFill get() = if (Pc.light) Color(0xF2DBDEDF) else Color(0xF21F1F1F)
private val FieldFill get() = if (Pc.light) Color(0xFFD3D3D5) else Color(0xFF242424)
private val GroupFill get() = if (Pc.light) Color(0xFFE4E4E6) else Color(0xFF2A2A2A)
private val RowLine get() = if (Pc.light) Color(0xFFD6D6D8) else Color(0xFF3A3A3A)
private val SettingsInk get() = if (Pc.light) Color(0xFF3B3B3B) else Color(0xFFD2D2D2)
private val Muted = Color(0xFF8E8E93)

/** Which part of the crop's frame a drag takes. */

/**
 * Crop and Resize: the canvas, fitted inside a margin, with a frame over it in quarters whose
 * corners and sides are dragged to change what is kept (inside it, to move it: the canvas's
 * touches do it, two fingers moving the canvas with the frame on it); outside the frame darkened,
 * and the frame past the canvas in the background's colour; the header with Cancel, Settings,
 * Reset and Done.
 */
@Composable
fun BoxScope.CropOverlay(vm: CanvasViewModel) {
    val rect = vm.cropRect ?: return
    // the frame's corners in the window, turned with the crop
    fun corners(r: Rect): List<Offset> {
        val c = r.center
        val (s, k) = sin(vm.cropAngle) to cos(vm.cropAngle)
        return listOf(Offset(r.left, r.top), Offset(r.right, r.top), Offset(r.right, r.bottom), Offset(r.left, r.bottom)).map { p ->
            val d = p - c
            vm.canvasToWindow(Offset(c.x + d.x * k - d.y * s, c.y + d.x * s + d.y * k))
        }
    }
    // (the canvas's touches work the frame: nothing here takes them)
    Canvas(Modifier.fillMaxSize()) {
        // the frame past the canvas in the background's colour, and outside the frame darkened
        fun fill(parts: List<List<Float>>, colour: Int) {
            for (part in parts) {
                if (part.size < 6) continue
                val path = Path().apply {
                    moveTo(part[0], part[1])
                    for (i in 1 until part.size / 2) lineTo(part[2 * i], part[2 * i + 1])
                    close()
                }
                drawPath(path, Color(colour))
            }
        }
        fill(vm.cropSurround, vm.cropSurroundColour)
        fill(vm.cropVeil, vm.cropVeilColour)
        val cs = corners(rect)
        // quarters
        for (i in 1..3) {
            val f = i / 4f
            drawLine(GridLine, cs[0] + (cs[1] - cs[0]) * f, cs[3] + (cs[2] - cs[3]) * f, 1.dp.toPx())
            drawLine(GridLine, cs[0] + (cs[3] - cs[0]) * f, cs[1] + (cs[2] - cs[1]) * f, 1.dp.toPx())
        }
        val frame = Path().apply {
            moveTo(cs[0].x, cs[0].y)
            cs.drop(1).forEach { lineTo(it.x, it.y) }
            close()
        }
        drawPath(frame, FrameLine, style = Stroke(1.dp.toPx()))
        // small marks at the corners and the sides' middles
        val arm = 10.dp.toPx()
        val w = 3.dp.toPx()
        for (i in 0..3) {
            val p = cs[i]
            val next = cs[(i + 1) % 4]
            val toNext = (next - p).let { it / it.getDistance().coerceAtLeast(1f) }
            val toPrev = (cs[(i + 3) % 4] - p).let { it / it.getDistance().coerceAtLeast(1f) }
            drawLine(Mark, p, p + toNext * arm, w, StrokeCap.Butt)
            drawLine(Mark, p, p + toPrev * arm, w, StrokeCap.Butt)
            val m = (p + next) / 2f
            drawLine(Mark, m - toNext * arm, m + toNext * arm, w, StrokeCap.Butt)
        }
        // while dragged with snapping on: the lines it lies on, across the canvas, fading out past it
        val snaps = vm.cropSnapLines
        for (i in 0 until snaps.size / 4) {
            val a = Offset(snaps[4 * i], snaps[4 * i + 1])
            val b = Offset(snaps[4 * i + 2], snaps[4 * i + 3])
            drawLine(SnapGuide, a, b, 1.dp.toPx())
            val past = (b - a).let { it / it.getDistance().coerceAtLeast(1f) } * vm.cropSnapFade
            for ((end, out) in listOf(a to a - past, b to b + past)) {
                drawLine(Brush.linearGradient(listOf(SnapGuide, SnapGuide.copy(alpha = 0f)), end, out), end, out, 1.dp.toPx())
            }
        }
    }
    SizeReadout(vm)
    ToolHeader(
        tr("Crop and Resize"),
        listOf(
            ToolButton(tr("Cancel")) { vm.endCrop(false) },
            ToolButton(tr("Settings"), chosen = vm.cropSettingsOpen) { vm.cropSettingsOpen = !vm.cropSettingsOpen },
            ToolButton(tr("Reset")) { vm.resetCrop() },
        ),
        onDone = { vm.endCrop(true) },
        modifier = Modifier.align(Alignment.TopCenter),
        leadingActions = { CropTransformActions(vm, DarkToolHeader) },
    )
    // 9 from the screen's right edge, its arrow up at Settings (183 from that edge)
    if (vm.cropSettingsOpen) CropSettings(vm, Modifier.align(Alignment.TopEnd).offset(x = (-9).dp, y = 66.dp))
}

/**
 * While a corner or side of the frame is dragged: its width and height in a small box above the
 * touch, beside it away from the frame's middle (the core places it), fading as the touch lifts.
 */
@Composable
private fun BoxScope.SizeReadout(vm: CanvasViewModel) {
    val now = vm.cropReadout
    var last by remember { mutableStateOf(now) }
    if (now != null) last = now
    val shown = last ?: return
    androidx.compose.animation.AnimatedVisibility(
        now != null,
        Modifier.offset { IntOffset(shown.x.roundToInt(), shown.y.roundToInt()) },
        enter = EnterTransition.None,
        exit = fadeOut(tween(300)),
    ) {
        Box(Modifier.size(148.dp, 54.dp).clip(SmoothRoundedCornerShape(8.dp)).background(PopoverFill)) {
            // each row's name from its left half, its value to the right; 8 either side of the middle
            ReadoutRow(tr("Width"), shown.width, Modifier.align(Alignment.TopStart).padding(top = 3.dp))
            ReadoutRow(tr("Height"), shown.height, Modifier.align(Alignment.TopStart).padding(top = 35.dp))
        }
    }
}

@Composable
private fun ReadoutRow(name: String, value: UInt, modifier: Modifier) {
    Row(modifier.padding(horizontal = 10.dp).fillMaxWidth().height(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, color = SettingsInk, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f).padding(start = 4.dp))
        Text(tr("{0}px", value), color = SettingsInk, fontSize = 13.sp, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.weight(1f).padding(start = 4.dp, end = 4.dp))
    }
}

/** The settings popover: the size (aspect locked or not), DPI, resampling, snapping, the turn. */
@Composable
private fun CropSettings(vm: CanvasViewModel, modifier: Modifier) {
    Popover(348.dp, modifier, fill = PopoverFill, corner = 24.dp) {
        Column(Modifier.padding(10.dp)) {
            Box(Modifier.height(40.dp), contentAlignment = Alignment.CenterStart) {
                Text(tr("Settings"), color = SettingsInk, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 14.dp))
            }
            val (w, h) = vm.cropSize
            Row(Modifier.padding(top = 10.dp).fillMaxWidth().height(44.dp).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                NumberField(w.toString(), "px", Modifier.width(137.dp)) { it.toIntOrNull()?.let { v -> vm.changeCropSize(v, null) } }
                Box(Modifier.padding(horizontal = 8.dp).size(34.dp, 40.dp).clickable { vm.changeCropAspectLocked(!vm.cropAspectLocked) }, contentAlignment = Alignment.Center) {
                    Icon(PcIcons.Link, contentDescription = tr("Aspect lock"), tint = if (vm.cropAspectLocked) Pc.Accent else SettingsInk, modifier = Modifier.size(20.dp))
                }
                NumberField(h.toString(), "px", Modifier.width(137.dp)) { it.toIntOrNull()?.let { v -> vm.changeCropSize(null, v) } }
            }
            Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(SmoothRoundedCornerShape(14.dp)).background(GroupFill)) {
                Row(Modifier.fillMaxWidth().height(44.dp).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("DPI"), color = SettingsInk, fontSize = 17.sp, modifier = Modifier.weight(1f))
                    NumberField(cropDpiText(vm.cropDpi), null, Modifier.width(80.dp).height(36.dp)) { it.toFloatOrNull()?.let(vm::changeCropDpi) }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(RowLine))
                SwitchRow(tr("Resample canvas"), vm.cropResample, vm::changeCropResample)
                Box(Modifier.fillMaxWidth().height(1.dp).background(RowLine))
                SwitchRow(tr("Snapping"), vm.cropSnapping, vm::changeCropSnapping)
            }
            Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(64.dp).clip(SmoothRoundedCornerShape(14.dp)).background(GroupFill)) {
                RotationSlider(vm.cropAngle) { vm.changeCropAngle(it) }
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().height(44.dp).clickable { onChange(!on) }.padding(start = 12.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = SettingsInk, fontSize = 17.sp, modifier = Modifier.weight(1f))
        Switch(on, enabled = true)
    }
}

/**
 * The DPI as its field shows it: with a point in every language, as the field reads it back (in
 * Russian, Spanish or German "72,0", a digit typed after it made 7205).
 */
internal fun cropDpiText(dpi: Float): String = String.format(Locale.ROOT, "%.1f", dpi)

/**
 * What a number field keeps of [typed]: digits and the decimal point, a comma (the decimal key of
 * many languages' keyboards) taken as the point; seven characters at most.
 */
internal fun numberTyped(typed: String): String =
    typed.map { if (it == ',') '.' else it }.filter { it.isDigit() || it == '.' }.joinToString("").take(7)

/** A number typed into a capsule, its unit after it; done as it is typed. */
@Composable
private fun NumberField(value: String, unit: String?, modifier: Modifier, onChange: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    val style = TextStyle(color = SettingsInk, fontSize = 17.sp, textAlign = TextAlign.Center)
    // as wide as its text (and the cursor), so the number and unit sit together in the middle
    val measurer = rememberTextMeasurer()
    val textWidth = with(LocalDensity.current) { measurer.measure(text, style).size.width.toDp() } + 2.dp
    Row(modifier.height(40.dp).clip(CircleShape).background(FieldFill).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        BasicTextField(
            text,
            { t ->
                text = numberTyped(t)
                onChange(text)
            },
            singleLine = true,
            textStyle = style,
            cursorBrush = SolidColor(Color.White),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.width(textWidth),
        )
        if (unit != null) Text(" $unit", color = SettingsInk, fontSize = 17.sp)
    }
}

/** The turn, -180 to 180 degrees, dragged anywhere along the bar; a tick marks no turn. */
@Composable
private fun RotationSlider(radians: Float, onChange: (Float) -> Unit) {
    val change by rememberUpdatedState(onChange)
    val degrees = Math.toDegrees(radians.toDouble()).toFloat()
    val pressed = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val glass = rememberIos26Glass(pressed.value)
    Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
        Row {
            Text(tr("Rotation"), color = SettingsInk, fontSize = 17.sp, modifier = Modifier.weight(1f))
            Text(tr("{0}°", "%.1f".format(degrees)), color = SettingsInk, fontSize = 17.sp)
        }
        Box(
            Modifier.fillMaxWidth().height(22.dp)
                .trackGlassPress(true) { pressed.value = it }
                .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun at(x: Float) = Math.toRadians(((x / size.width).coerceIn(0f, 1f) * 360f - 180f).let { if (abs(it) < 2f) 0f else it }.toDouble()).toFloat()
                    change(at(down.position.x))
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        change(at(c.position.x))
                        c.consume()
                    }
                }
            }.drawBehind {
                val y = size.height / 2f
                val h = 3.dp.toPx()
                val trackBg = if (Pc.light) Color(0xFFCFCFD1) else Color(0xFF555555)
                val mid = size.width / 2f
                val kw = 26.dp.toPx()
                val kh = 15.dp.toPx()
                val x = (((degrees + 180f) / 360f).coerceIn(0f, 1f) * size.width).coerceIn(kw / 2f, (size.width - kw / 2f).coerceAtLeast(kw / 2f))
                drawRoundRect(trackBg, Offset(0f, y - h / 2f), Size(size.width, h), CornerRadius(h / 2f))
                val fStart = minOf(mid, x)
                val fEnd = maxOf(mid, x)
                if (fEnd > fStart) {
                    drawRoundRect(Pc.Accent, Offset(fStart, y - h / 2f), Size(fEnd - fStart, h), CornerRadius(h / 2f))
                }
                drawLine(Muted, Offset(mid, y - 6.dp.toPx()), Offset(mid, y + 6.dp.toPx()), 1.dp.toPx())
                drawIos26GlassSliderKnob(
                    center = Offset(x, y),
                    baseWidth = kw,
                    baseHeight = kh,
                    glass = glass,
                    accentColor = Pc.Accent,
                    trackColor = trackBg,
                    trackHeight = h,
                    fillLeft = x >= mid,
                    fillRight = x < mid,
                )
            },
        )
    }
}

private enum class CropIconKind { ROTATE_CCW, ROTATE_CW, FLIP_H, FLIP_V }

/** Simplified, minimalist vector icons matching ProCraft's rounded hairline aesthetic. */
@Composable
private fun CropTransformActions(vm: CanvasViewModel, colors: ToolHeaderColors) {
    val ink = if (Pc.light) Color(0xFF3A3A3A) else Color(0xFFD0D0D0)
    Row(
        Modifier
            .height(43.dp)
            .clip(CircleShape)
            .background(colors.capsule)
            .border(1.dp, colors.edge, CircleShape)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CropIconButton(CropIconKind.ROTATE_CCW, tr("Rotate left 90°"), ink) { vm.cropRotateQuarter(clockwise = false) }
        CropIconButton(CropIconKind.ROTATE_CW, tr("Rotate right 90°"), ink) { vm.cropRotateQuarter(clockwise = true) }
        CropIconButton(CropIconKind.FLIP_H, tr("Flip horizontal"), ink) { vm.cropFlip(horizontal = true) }
        CropIconButton(CropIconKind.FLIP_V, tr("Flip vertical"), ink) { vm.cropFlip(horizontal = false) }
    }
}

@Composable
private fun CropIconButton(kind: CropIconKind, label: String, ink: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .size(38.dp, 39.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(22.dp)) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val sw = 1.55.dp.toPx()
            val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
            when (kind) {
                CropIconKind.ROTATE_CCW, CropIconKind.ROTATE_CW -> {
                    val cw = kind == CropIconKind.ROTATE_CW
                    val r = 7.0.dp.toPx()
                    val topLeft = Offset(cx - r, cy - r)
                    val arcSize = Size(r * 2f, r * 2f)
                    val startDeg = if (cw) 120f else 60f
                    val sweepDeg = if (cw) 235f else -235f
                    drawArc(
                        color = ink,
                        startAngle = startDeg,
                        sweepAngle = sweepDeg,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = stroke,
                    )
                    val endDeg = startDeg + sweepDeg
                    val endRad = Math.toRadians(endDeg.toDouble())
                    val tip = Offset(cx + r * cos(endRad).toFloat(), cy + r * sin(endRad).toFloat())
                    val tx = (if (cw) -sin(endRad) else sin(endRad)).toFloat()
                    val ty = (if (cw) cos(endRad) else -cos(endRad)).toFloat()
                    val headLen = 3.1.dp.toPx()
                    val baseAngle = Math.atan2((-ty).toDouble(), (-tx).toDouble())
                    val spread = Math.toRadians(38.0)
                    val wingA = Offset(
                        tip.x + headLen * cos(baseAngle + spread).toFloat(),
                        tip.y + headLen * sin(baseAngle + spread).toFloat(),
                    )
                    val wingB = Offset(
                        tip.x + headLen * cos(baseAngle - spread).toFloat(),
                        tip.y + headLen * sin(baseAngle - spread).toFloat(),
                    )
                    val arrow = Path().apply {
                        moveTo(wingA.x, wingA.y)
                        lineTo(tip.x, tip.y)
                        lineTo(wingB.x, wingB.y)
                    }
                    drawPath(arrow, color = ink, style = stroke)
                    val boxSide = 5.4.dp.toPx()
                    drawRoundRect(
                        color = ink,
                        topLeft = Offset(cx - boxSide / 2f, cy - boxSide / 2f),
                        size = Size(boxSide, boxSide),
                        cornerRadius = CornerRadius(1.25.dp.toPx()),
                        style = Stroke(width = 1.3.dp.toPx()),
                    )
                }
                CropIconKind.FLIP_H -> {
                    val axisH = 7.0.dp.toPx()
                    drawLine(
                        color = ink.copy(alpha = 0.45f),
                        start = Offset(cx, cy - axisH),
                        end = Offset(cx, cy + axisH),
                        strokeWidth = 1.3.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    val gap = 2.4.dp.toPx()
                    val reach = 7.4.dp.toPx()
                    val half = 4.6.dp.toPx()
                    val leftWing = Path().apply {
                        moveTo(cx - gap, cy - half)
                        lineTo(cx - gap, cy + half)
                        lineTo(cx - reach, cy)
                        close()
                    }
                    val rightWing = Path().apply {
                        moveTo(cx + gap, cy - half)
                        lineTo(cx + gap, cy + half)
                        lineTo(cx + reach, cy)
                        close()
                    }
                    drawPath(leftWing, color = ink, style = Stroke(width = 1.35.dp.toPx(), join = StrokeJoin.Round))
                    drawPath(rightWing, color = ink)
                }
                CropIconKind.FLIP_V -> {
                    val axisW = 7.0.dp.toPx()
                    drawLine(
                        color = ink.copy(alpha = 0.45f),
                        start = Offset(cx - axisW, cy),
                        end = Offset(cx + axisW, cy),
                        strokeWidth = 1.3.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    val gap = 2.4.dp.toPx()
                    val reach = 7.4.dp.toPx()
                    val half = 4.6.dp.toPx()
                    val topWing = Path().apply {
                        moveTo(cx - half, cy - gap)
                        lineTo(cx + half, cy - gap)
                        lineTo(cx, cy - reach)
                        close()
                    }
                    val botWing = Path().apply {
                        moveTo(cx - half, cy + gap)
                        lineTo(cx + half, cy + gap)
                        lineTo(cx, cy + reach)
                        close()
                    }
                    drawPath(topWing, color = ink, style = Stroke(width = 1.35.dp.toPx(), join = StrokeJoin.Round))
                    drawPath(botWing, color = ink)
                }
            }
        }
    }
}
