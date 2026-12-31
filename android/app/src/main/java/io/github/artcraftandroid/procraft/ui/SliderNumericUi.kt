package io.github.artcraftandroid.procraft.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import kotlin.math.roundToInt

private const val NUMERIC_WIDTH = 248

@Composable
fun SliderNumericUi(vm: CanvasViewModel) {
    val open = vm.sliderNumeric != null
    var lastIsSize by remember { mutableStateOf(true) }
    vm.sliderNumeric?.let { lastIsSize = it }
    val morph = rememberLiquidMorph(
        expanded = open,
        triggerKey = vm.sliderNumeric,
        preset = LiquidMorphPreset.CONTEXT_MENU,
    )
    if (!morph.visible) return
    val isSize = vm.sliderNumeric ?: lastIsSize
    val density = LocalDensity.current
    var typed by remember(isSize) { mutableStateOf("") }
    
    val fieldIdle = if (Pc.light) Color(0x1A000000) else Color(0x1AFFFFFF)
    val topKey = if (Pc.light) Color(0x0A000000) else Color(0x0AFFFFFF)
    val digitKey = if (Pc.light) Color(0x14000000) else Color(0x14FFFFFF)
    val numericInk = if (Pc.light) Color.Black else Color(0xFFDADADA)
    val numericTitleInk = if (Pc.light) Color(0xFF1C1C1E) else Color(0xFFDADADA)

    fun value(): Float = if (isSize) vm.size else vm.opacity

    fun shown(): String {
        if (typed.isNotEmpty()) return "$typed %"
        val v = value()
        return "${(v * 100f).roundToInt()} %"
    }

    fun apply() {
        val v = typed.toFloatOrNull() ?: return
        val fraction = (v / 100f).coerceIn(0f, 1f)
        if (isSize) {
            vm.changeSize(fraction)
        } else {
            vm.changeOpacity(fraction)
        }
    }

    fun key(k: String) {
        typed = when (k) {
            "AC" -> ""
            "±" -> if (typed.startsWith("-")) typed.drop(1) else "-" + typed.ifEmpty { (value() * 100f).roundToInt().toString() }
            "⌫" -> typed.dropLast(1)
            "." -> if ('.' in typed) typed else typed.ifEmpty { "0" } + "."
            else -> if (typed.length < 5) typed + k else typed
        }
        apply()
    }

    var tall by remember(isSize) { mutableStateOf<Dp?>(null) }

    BoxWithConstraints(
        Modifier.fillMaxSize().then(
            if (open) Modifier.pointerInput(isSize) { detectTapGestures { vm.closeSliderNumeric() } } else Modifier,
        ),
    ) {
        val width = NUMERIC_WIDTH.dp
        val height = tall ?: 384.dp
        val isBottomAnchored = vm.bottomInterface && vm.sliderNumericPos.x >= 0f

        val left: Dp
        val top: Dp
        val origin: TransformOrigin
        if (isBottomAnchored) {
            val anchorX = with(density) { vm.sliderNumericPos.x.toDp() }
            val anchorTopY = with(density) { vm.sliderNumericPos.y.toDp() }
            left = (anchorX - width / 2).coerceIn(12.dp, (maxWidth - width - 12.dp).coerceAtLeast(12.dp))
            top = (anchorTopY - height - 18.dp).coerceIn(8.dp, (maxHeight - height - 8.dp).coerceAtLeast(8.dp))
            val pivotX = ((anchorX - left) / width).coerceIn(0.12f, 0.88f)
            origin = TransformOrigin(pivotX, 1f)
        } else {
            val sideBarTop = io.github.artcraftandroid.procraft.core.sideBarFit(maxHeight.value, Pc.barShown.value, vm.sideBarCentre).top.dp
            val rightHanded = vm.rightHanded
            val sideBarWidth = Pc.SideBarWidth
            val floatPadding = 16.dp
            val percentageExtension = 30.dp
            val gap = 12.dp
            left = if (rightHanded) {
                maxWidth - sideBarWidth - floatPadding - gap - width
            } else {
                sideBarWidth + floatPadding + gap
            }
            val tapCenterY = with(density) { vm.sliderNumericPos.y.toDp() } + 9.dp
            val at = sideBarTop + (percentageExtension * 6) + tapCenterY
            top = (at - height / 2).coerceIn(8.dp, (maxHeight - height - 8.dp).coerceAtLeast(8.dp))
            origin = if (rightHanded) TransformOrigin(1f, 0.5f) else TransformOrigin(0f, 0.5f)
        }
        val morphHost = LocalLiquidMorphHost.current
        val numAnchorId = if (isSize) "slider_num_size" else "slider_num_opacity"
        androidx.compose.runtime.SideEffect {
            morphHost?.setMorphActive(numAnchorId, morph.progress, morph.visible, morph.expanding)
        }
        androidx.compose.runtime.DisposableEffect(morphHost, numAnchorId) {
            onDispose { morphHost?.setMorphActive(numAnchorId, 0f, false) }
        }
        val anchored = morph.withContext(
            anchorId = numAnchorId,
            anchor = morphHost?.anchorOf(numAnchorId),
            origin = origin,
            clampToTarget = false,
        )
        val panelLook = PanelLook(
            alpha = anchored.glassAlpha,
            scale = 1f,
            pivot = Offset.Zero,
            contentAlpha = anchored.contentAlpha,
            morph = anchored,
        )

        CompositionLocalProvider(LocalLiquidMorph provides anchored) {
            ProvidePanelLook(panelLook) {
                Popover(
                    width,
                    Modifier.offset(left, top)
                        .liquidGlassMorph(morph = anchored, corner = 20.dp)
                        .then(if (!open) Modifier.takingNoTouches() else Modifier)
                        .onSizeChanged { tall = with(density) { it.height.toDp() } }
                        .pointerInput(Unit) { detectTapGestures { } },
                    corner = 20.dp,
                ) {
            Column(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp)) {
                Text(if (isSize) "Brush Size" else "Brush Opacity", color = numericTitleInk, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp, top = 12.dp, bottom = 12.dp))
                Row(Modifier.fillMaxWidth().height(41.dp).clip(SmoothRoundedCornerShape(10.dp)).background(fieldIdle), verticalAlignment = Alignment.CenterVertically) {
                    Text("Value", color = numericTitleInk, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 12.dp))
                    Box(
                        Modifier.size(80.dp, 41.dp).clip(SmoothRoundedCornerShape(10.dp)).background(Pc.Accent).clickable { typed = "" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(shown(), color = Color.White, fontSize = 15.sp, maxLines = 1)
                    }
                }
                Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (row in listOf(listOf("AC", "±", "⌫"), listOf("7", "8", "9"), listOf("4", "5", "6"), listOf("1", "2", "3"))) {
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            for (k in row) {
                                Box(Modifier.size(71.dp, 48.dp).clip(SmoothRoundedCornerShape(9.dp)).background(if (row.first() == "AC") topKey else digitKey).clickable { key(k) }, contentAlignment = Alignment.Center) {
                                    if (k == "⌫") {
                                        Icon(PcIcons.Backspace, contentDescription = "Back space", tint = numericInk, modifier = Modifier.size(22.dp))
                                    } else {
                                        Text(k, color = numericInk, fontSize = if (k.length > 1) 15.sp else 22.sp)
                                    }
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Box(Modifier.size(150.dp, 48.dp).clip(SmoothRoundedCornerShape(9.dp)).background(digitKey).clickable { key("0") }, contentAlignment = Alignment.Center) {
                            Text("0", color = numericInk, fontSize = 22.sp)
                        }
                        Box(Modifier.size(71.dp, 48.dp).clip(SmoothRoundedCornerShape(9.dp)).background(digitKey).clickable { key(".") }, contentAlignment = Alignment.Center) {
                            Text(".", color = numericInk, fontSize = 22.sp)
                        }
                    }
                }
            }
                }
            }
        }
    }
}

