package io.github.artcraftandroid.procraft.ui

import io.github.artcraftandroid.procraft.tr
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.artcraftandroid.procraft.canvas.ADJUSTMENTS_LISTED
import io.github.artcraftandroid.procraft.canvas.LISTED
import io.github.artcraftandroid.procraft.canvas.adjustment
import io.github.artcraftandroid.procraft.canvas.label
import io.github.artcraftandroid.procraft.core.BrushInfo
import io.github.artcraftandroid.procraft.core.BrushSetInfo
import io.github.artcraftandroid.procraft.core.QuickAction
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.SideEffect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import io.github.artcraftandroid.procraft.canvas.QUICK_HOLD_MS
import io.github.artcraftandroid.procraft.canvas.QuickRing
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.tanh
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.style.TextOverflow

// Adaptive monochrome Liquid Glass pills (matches canvas UI in both Light & Dark mode)
private val QuickGlassFill get() = if (Pc.disableLiquidGlass) {
    if (Pc.light) Color(0xE8F0F0F0) else Color(0xE8242424)
} else {
    if (Pc.light) Color(0x3CF4F4F4) else Color(0x46161616)
}
private val QuickCenterGlassFill get() = if (Pc.disableLiquidGlass) {
    if (Pc.light) Color(0xF0E4E4E4) else Color(0xF0303030)
} else {
    if (Pc.light) Color(0x52FFFFFF) else Color(0x56242424)
}
private val QuickGlassInk get() = if (Pc.light) Color(0xFF141414) else Color(0xFFF5F5F5)
private val QuickGlassRim get() = if (Pc.light) {
    Brush.linearGradient(listOf(Color(0xD8FFFFFF), Color(0x28000000), Color(0x8AFFFFFF)))
} else {
    Brush.linearGradient(listOf(Color(0x56FFFFFF), Color(0x16FFFFFF), Color(0x34FFFFFF)))
}
private val QuickGlassSheen get() = Brush.linearGradient(
    listOf(
        Color.White.copy(alpha = if (Pc.light) 0.28f else 0.11f),
        Color.Transparent,
        Color.White.copy(alpha = if (Pc.light) 0.10f else 0.04f),
    ),
)
private val RingButtonWidth = 171.dp
private val RingButtonHeight = 48.dp

/** Where the buttons' centres are from the middle, clockwise from the top. */
private val Slots = listOf(0 to -69, 191 to -39, 191 to 39, 0 to 69, -191 to 39, -191 to -39)
private val RingReachX = 191.dp
private val RingReachY = 69.dp

/** The middle, as the button held down. */
private const val MIDDLE = -1

/** Omnidirectional liquid-glass stretch aligned along any drag direction (including diagonals). */
private fun Modifier.quickMenuStretch(
    angleDeg: Float,
    stretchAlong: Float,
    squashPerp: Float,
): Modifier = drawWithContent {
    if (kotlin.math.abs(stretchAlong - 1f) < 0.001f && kotlin.math.abs(squashPerp - 1f) < 0.001f) {
        drawContent()
        return@drawWithContent
    }
    val cx = size.width * 0.5f
    val cy = size.height * 0.5f
    val canvas = drawContext.canvas.nativeCanvas
    val saveCount = canvas.save()
    try {
        canvas.translate(cx, cy)
        canvas.rotate(angleDeg)
        canvas.scale(stretchAlong, squashPerp)
        canvas.rotate(-angleDeg)
        canvas.translate(-cx, -cy)
        drawContent()
    } finally {
        canvas.restoreToCount(saveCount)
    }
}

/** How a press on the ring ended: lifted on it soon (a tap), still down once the hold's time was up, or gone off it first. */
private enum class Press { TAPPED, HELD, GONE }

/** Waits on a press just come down: lifted on it within [holdMs], a tap; still down then, a hold; else (it slid off) neither. */
private suspend fun AwaitPointerEventScope.pressFor(holdMs: Long): Press {
    var press = Press.HELD
    withTimeoutOrNull(holdMs) {
        val up = waitForUpOrCancellation()
        up?.consume()
        press = if (up != null) Press.TAPPED else Press.GONE
    }
    return press
}

/**
 * The QuickMenu: its name in the middle of where it was opened, its six actions round it; an action
 * tapped runs and closes it, a tap anywhere else closes it, and a button held lists the actions it
 * can be set to (the middle held, the menus), while still held. The touch that opened it, still
 * down, aims at the buttons (the one it aims at shows pressed) and lifted taps that one.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BoxScope.QuickMenu(vm: CanvasViewModel) {
    // the buttons spread out from the point as it opens, and draw back in as it closes (the last
    // point kept while they go)
    val target = vm.quickMenuAt
    val last = remember { arrayOfNulls<Offset>(1) }
    if (target != null) last[0] = target
    val open = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(target) {
        if (target != null) {
            open.snapTo(0f)
            open.animateTo(1f, Motion.quickMenuOpen())
        } else {
            open.animateTo(0f, Motion.quickMenuClose())
        }
    }
    val at = last[0] ?: return
    if (target == null && open.value <= 0f) return
    val shown = open.value
    val density = LocalDensity.current
    // the button whose action is being chosen
    var choosing by remember { mutableStateOf<Int?>(null) }
    // the menus' popover (the middle tapped): open, the menus added while it shows, the row blue
    var menusOpen by remember { mutableStateOf(false) }
    val fresh = remember { mutableStateListOf<Int>() }
    var marked by remember { mutableStateOf<Int?>(null) }
    val closeMenus = {
        menusOpen = false
        fresh.clear()
    }
    val openMenus = {
        menusOpen = true
        marked = vm.quickMenuActive
    }
    // where it was opened, as the buttons' presses read it when they end
    val opened by rememberUpdatedState(at)
    // a tap elsewhere closes the picker or the menus if open, else the menu
    BoxWithConstraints(
        Modifier.fillMaxSize().pointerInput(Unit) {
            detectTapGestures {
                when {
                    choosing != null -> choosing = null
                    menusOpen -> closeMenus()
                    else -> vm.quickMenuAt = null
                }
            }
        },
    ) {
        // kept on the screen (in a window too small for the ring, in its middle)
        val c = with(density) { ringCentre(at.x.toDp(), at.y.toDp(), maxWidth, maxHeight) }
        // the touch that opened it aims at the buttons, against the ring as drawn, while no button's
        // Set Action or the menus' list shows
        val middle = with(density) { Offset(c.first.toPx(), c.second.toPx()) }
        val aiming = target != null && choosing == null && !menusOpen
        SideEffect { vm.quickRing = if (aiming) QuickRing(middle, density.density) else null }
        // the button or middle held down (it shows pressed, as the one the touch aims at does)
        var pressed by remember { mutableStateOf<Int?>(null) }
        val middlePressed = pressed == MIDDLE
        val glassAlphaNow = shown.coerceIn(0f, 1f)
        val glassOn = !Pc.disableLiquidGlass
        val pillCorner = RingButtonHeight / 2

        // Omnidirectional stretchy jelly physics while holding & dragging (left/right/up/down/diagonal)
        val aimAt = if (aiming) vm.quickMenuAimAt else null
        val isPulling = aimAt != null
        val rawPullX = if (aimAt != null) aimAt.x - middle.x else 0f
        val rawPullY = if (aimAt != null) aimAt.y - middle.y else 0f
        val pullX = remember { Animatable(0f) }
        val pullY = remember { Animatable(0f) }
        androidx.compose.runtime.LaunchedEffect(isPulling, rawPullX, rawPullY) {
            if (isPulling) {
                pullX.snapTo(rawPullX)
                pullY.snapTo(rawPullY)
            } else {
                launch { pullX.animateTo(0f, spring(dampingRatio = 0.48f, stiffness = 420f)) }
                launch { pullY.animateTo(0f, spring(dampingRatio = 0.48f, stiffness = 420f)) }
            }
        }
        val dPx = density.density
        val curPullX = pullX.value
        val curPullY = pullY.value
        val pullDist = hypot(curPullX, curPullY)
        val pullMag = tanh(pullDist / (155f * dPx))
        val pullUx = if (pullDist > 0.5f) curPullX / pullDist else 0f
        val pullUy = if (pullDist > 0.5f) curPullY / pullDist else 0f
        val pullAngleDeg = Math.toDegrees(atan2(pullUy.toDouble(), pullUx.toDouble())).toFloat()

        val ax = kotlin.math.abs(pullUx)
        val ay = kotlin.math.abs(pullUy)
        val midShiftX = pullUx * pullMag * 9.0f * dPx
        val midShiftY = pullUy * pullMag * 9.0f * dPx
        val midSx = (1f + pullMag * (0.075f * ax - 0.032f * ay)).coerceIn(0.95f, 1.09f)
        val midSy = (1f + pullMag * (0.085f * ay - 0.032f * ax)).coerceIn(0.95f, 1.10f)

        Box(
            Modifier.offset(x = c.first - RingButtonWidth / 2, y = c.second - RingButtonHeight / 2).size(RingButtonWidth, RingButtonHeight)
                .then(rememberFrost(pillCorner, BarGlass(shown = glassAlphaNow, moved = Offset(midShiftX, midShiftY), scaleX = midSx, scaleY = midSy)))
                .graphicsLayer {
                    translationX = midShiftX
                    translationY = midShiftY
                    scaleX = midSx
                    scaleY = midSy
                    alpha = glassAlphaNow
                }
                .clip(CircleShape)
                .background(if (middlePressed) Pc.Accent.copy(alpha = if (glassOn) 0.86f else 1f) else QuickCenterGlassFill)
                .then(if (glassOn && !middlePressed) Modifier.background(QuickGlassSheen) else Modifier)
                .border(0.9.dp, if (middlePressed) SolidColor(Pc.Accent) else QuickGlassRim, CircleShape)
                // tapped, it lists the menus (or closes the list); held, the list opens while it is held
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown().consume()
                        if (choosing != null) return@awaitEachGesture
                        pressed = MIDDLE
                        try {
                            when (pressFor(QUICK_HOLD_MS)) {
                                Press.TAPPED -> if (menusOpen) closeMenus() else openMenus()
                                Press.HELD -> {
                                    if (!menusOpen) openMenus()
                                    waitForUpOrCancellation()?.consume()
                                }
                                Press.GONE -> Unit
                            }
                        } finally {
                            pressed = null
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                vm.quickMenus.getOrNull(vm.quickMenuShown)?.name.orEmpty(),
                color = if (middlePressed) Color.White else QuickGlassInk,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
        val slots = vm.quickMenuSlots
        slots.forEachIndexed { i, _ ->
            val (dx, dy) = Slots.getOrNull(i) ?: return@forEachIndexed
            val x = c.first + dx.dp * shown - RingButtonWidth / 2
            val y = c.second + dy.dp * shown - RingButtonHeight / 2
            val lit = pressed == i || (aiming && vm.quickMenuAimed == i)
            val sLen = hypot(dx.toFloat(), dy.toFloat()).coerceAtLeast(1f)
            val align = ((dx.toFloat() / sLen) * pullUx + (dy.toFloat() / sLen) * pullUy) * 0.5f + 0.5f
            val slotShiftAmp = if (lit) 12.5f * dPx else (4.5f + 3.5f * align) * dPx
            val slotShiftX = pullUx * pullMag * slotShiftAmp
            val slotShiftY = pullUy * pullMag * slotShiftAmp
            val baseBoost = if (lit) 0.035f else 0f
            val stretchAmt = if (lit) 0.090f else (0.048f + 0.024f * align)
            val squashAmt = if (lit) 0.036f else 0.024f
            val slotSx = (1f + baseBoost + pullMag * (stretchAmt * ax - squashAmt * ay)).coerceIn(0.95f, 1.13f)
            val slotSy = (1f + baseBoost + pullMag * (stretchAmt * ay - squashAmt * ax)).coerceIn(0.95f, 1.13f)
            Box(
                Modifier.offset(x = x, y = y).size(RingButtonWidth, RingButtonHeight)
                    .then(rememberFrost(pillCorner, BarGlass(shown = glassAlphaNow, moved = Offset(slotShiftX, slotShiftY), scaleX = slotSx, scaleY = slotSy)))
                    .graphicsLayer {
                        translationX = slotShiftX
                        translationY = slotShiftY
                        scaleX = slotSx
                        scaleY = slotSy
                        alpha = glassAlphaNow
                    }
                    .clip(CircleShape)
                    .background(if (lit) Pc.Accent.copy(alpha = if (glassOn) 0.86f else 1f) else QuickGlassFill)
                    .then(if (glassOn && !lit) Modifier.background(QuickGlassSheen) else Modifier)
                    .border(0.9.dp, if (lit) SolidColor(Pc.Accent) else QuickGlassRim, CircleShape)
                    // tapped, it runs; held, its Set Action opens while it is held
                    .pointerInput(i) {
                        awaitEachGesture {
                            awaitFirstDown().consume()
                            pressed = i
                            try {
                                when (pressFor(QUICK_HOLD_MS)) {
                                    Press.TAPPED -> if (menusOpen) {
                                        closeMenus()
                                    } else {
                                        vm.quickMenuAt = null
                                        vm.runQuickSlot(i, opened)
                                    }
                                    Press.HELD -> {
                                        if (!menusOpen) choosing = i
                                        waitForUpOrCancellation()?.consume()
                                    }
                                    Press.GONE -> Unit
                                }
                            } finally {
                                pressed = null
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    vm.quickSlotLabel(i),
                    color = if (lit) Color.White else QuickGlassInk,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                )
            }
        }
        // the actions a held button can be set to, hung from it
        choosing?.let { i ->
            val (dx, dy) = Slots.getOrNull(i) ?: return@let
            val centre = c.first + dx.dp
            val top = c.second + dy.dp - RingButtonHeight / 2
            ActionPicker(
                slots.getOrNull(i) ?: QuickAction.NONE, vm.quickSlotBrush(i), vm.brushSets, centre, top, top + RingButtonHeight, maxWidth, maxHeight,
                onBrush = {
                    vm.setQuickSlotBrush(i, it)
                    choosing = null
                },
            ) {
                vm.setQuickSlot(i, it)
                choosing = null
            }
        }
        if (menusOpen) {
            val left = c.first - RingButtonWidth / 2
            val top = c.second - RingButtonHeight / 2
            MenusPopover(
                vm, left, top, left + RingButtonWidth, top + RingButtonHeight, maxWidth, maxHeight, fresh, marked,
                onAdd = {
                    // it shows, but the active one stays until a row is chosen
                    fresh.add(0, vm.addQuickMenu())
                    marked = null
                },
                onChoose = {
                    vm.chooseQuickMenu(it)
                    marked = it
                },
                onRename = { i, name -> vm.renameQuickMenu(i, name) },
                onDelete = { i ->
                    vm.deleteQuickMenu(i)
                    fresh.remove(i)
                    for (k in fresh.indices) if (fresh[k] > i) fresh[k] = fresh[k] - 1
                    marked = null
                },
            )
        }
    }
}

// the menus' popover (as measured): the picker's panel, 249 tall, 17 off the middle with its
// arrow's tip 5.5 off it; rows from 54 under its top, 8 in; a plus 21 across and 3.6 thick, 30 from
// its right and 28 from its top; a row swiped 70 shows a red Delete 63 x 42, 4.5 in from its end
private val MenusHeight = 249.dp
private val MenusOff = 17.dp
private val MenusTip = 5.5.dp
private val MenusRowsAt = 54.dp
private val MenusInset = 8.dp
private val PlusLength = 21.dp
private val PlusWeight = 3.6.dp
private val PlusInk = Color(0xFFC0C0C0)
private val SwipeOpen = 70.dp
private val DeleteWidth = 63.dp
private val DeleteHeight = 42.dp
private val DeleteIn = 4.5.dp
private val DeleteFill = Color(0xFFFE4346)

/**
 * The QuickMenu's menus, hung from the middle (below it where it fits, else above, else beside): a
 * plus adds one and shows it, a row tapped makes it the active one, a row swiped left shows Delete
 * (swiped most of the way, it goes at once). Menus added while it shows are listed first.
 */
@Composable
private fun MenusPopover(
    vm: CanvasViewModel,
    left: Dp,
    top: Dp,
    right: Dp,
    bottom: Dp,
    maxWidth: Dp,
    maxHeight: Dp,
    fresh: List<Int>,
    marked: Int?,
    onAdd: () -> Unit,
    onChoose: (Int) -> Unit,
    onRename: (Int, String) -> Unit,
    onDelete: (Int) -> Unit,
) {
    val cx = (left + right) / 2
    val cy = (top + bottom) / 2
    val places = listOf(
        cx - PickerWidth / 2 to bottom + MenusOff,
        cx - PickerWidth / 2 to top - MenusOff - MenusHeight,
        right + MenusOff to cy - MenusHeight / 2,
        left - MenusOff - PickerWidth to cy - MenusHeight / 2,
    )
    val side = places.indexOfFirst { (x, y) ->
        x >= PickerMargin && y >= PickerMargin && x + PickerWidth <= maxWidth - PickerMargin && y + MenusHeight <= maxHeight - PickerMargin
    }.coerceAtLeast(0)
    val (px, py) = places[side]
    // the arrow, its point just off the middle
    Canvas(Modifier.fillMaxSize()) {
        val a = PickerArrow.toPx()
        val tip = MenusTip.toPx()
        val path = Path()
        when (side) {
            0 -> path.apply { moveTo(cx.toPx(), bottom.toPx() + tip); lineTo(cx.toPx() + a, py.toPx() + 1f); lineTo(cx.toPx() - a, py.toPx() + 1f) }
            1 -> path.apply { moveTo(cx.toPx(), top.toPx() - tip); lineTo(cx.toPx() - a, (py + MenusHeight).toPx() - 1f); lineTo(cx.toPx() + a, (py + MenusHeight).toPx() - 1f) }
            2 -> path.apply { moveTo(right.toPx() + tip, cy.toPx()); lineTo(px.toPx() + 1f, cy.toPx() - a); lineTo(px.toPx() + 1f, cy.toPx() + a) }
            else -> path.apply { moveTo(left.toPx() - tip, cy.toPx()); lineTo((px + PickerWidth).toPx() - 1f, cy.toPx() + a); lineTo((px + PickerWidth).toPx() - 1f, cy.toPx() - a) }
        }
        path.close()
        drawPath(path, PickerFill)
    }
    Box(
        Modifier.offset(x = px, y = py).size(PickerWidth, MenusHeight)
            .clip(SmoothRoundedCornerShape(PickerCorner)).background(PickerFill).pointerInput(Unit) { detectTapGestures { } },
    ) {
        Text(
            tr("QuickMenu"), color = PickerTitleInk, fontSize = 19.3.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            modifier = Modifier.padding(start = 21.dp, top = 16.dp),
        )
        // the plus, its bars' ends round
        Canvas(
            Modifier.offset(x = PickerWidth - 30.dp - 22.dp, y = 28.dp - 22.dp).size(44.dp)
                .pointerInput(Unit) { detectTapGestures { onAdd() } },
        ) {
            val half = (PlusLength - PlusWeight).toPx() / 2
            val w = PlusWeight.toPx()
            drawLine(PlusInk, center - Offset(half, 0f), center + Offset(half, 0f), w, StrokeCap.Round)
            drawLine(PlusInk, center - Offset(0f, half), center + Offset(0f, half), w, StrokeCap.Round)
        }
        val menus = vm.quickMenus
        // the menus added this time first, newest first, then the rest as kept
        val order = fresh.filter { it in menus.indices } + menus.indices.filter { it !in fresh }
        // the row swiped and how far (px)
        var swipe by remember { mutableStateOf<Pair<Int, Float>?>(null) }
        // the menu being renamed: its row, the active one, tapped again
        var renaming by remember { mutableStateOf<Int?>(null) }
        val density = LocalDensity.current
        val openPx = with(density) { SwipeOpen.toPx() }
        androidx.compose.foundation.lazy.LazyColumn(
            Modifier.padding(top = MenusRowsAt, bottom = 9.5.dp).fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(PickerRowGap),
            contentPadding = PaddingValues(start = MenusInset, end = MenusInset, bottom = 6.dp),
            flingBehavior = rememberScrollFling(),
            overscrollEffect = rememberScrollEdges(),
        ) {
            items(order.size, key = { order[it] }) { k ->
                val i = order[k]
                val name = menus.getOrNull(i)?.name.orEmpty()
                val on = marked == i
                val offset = swipe?.takeIf { it.first == i }?.second ?: 0f
                BoxWithConstraints(
                    Modifier.fillMaxWidth().height(PickerRowHeight)
                        // started afresh as menus come and go
                        .menuRowSwipe(i to menus.size, menus.size > 1, openPx, { swipe?.takeIf { it.first == i }?.second ?: 0f }, { swipe = it?.let { o -> i to o } }) { onDelete(i) }
                        .pointerInput(i) {
                            // a tap closes a row left open, renames the active menu, else chooses the menu
                            detectTapGestures {
                                when {
                                    swipe != null -> swipe = null
                                    marked == i -> renaming = i
                                    else -> onChoose(i)
                                }
                            }
                        },
                ) {
                    val rowPx = with(density) { maxWidth.toPx() }
                    // the Delete, shown as far as the row has moved off it
                    Box(
                        Modifier.align(Alignment.CenterEnd).padding(end = DeleteIn).size(DeleteWidth, DeleteHeight)
                            .drawWithContent {
                                val bare = rowPx + offset + 2.5.dp.toPx() - (rowPx - DeleteIn.toPx() - size.width)
                                clipRect(left = bare) { this@drawWithContent.drawContent() }
                            }
                            .clip(CircleShape).background(DeleteFill)
                            .pointerInput(i) {
                                detectTapGestures {
                                    if ((swipe?.takeIf { it.first == i }?.second ?: 0f) <= -openPx) {
                                        swipe = null
                                        onDelete(i)
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(tr("Delete"), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                    Box(
                        Modifier.offset { androidx.compose.ui.unit.IntOffset(offset.roundToInt(), 0) }.fillMaxSize()
                            .clip(CircleShape).background(if (on) Pc.Accent else PickerRowFill).padding(horizontal = 16.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (renaming == i) {
                            InlineName(name, Color.White, RowText, Modifier.offset(y = RowTextDrop), FontWeight.SemiBold) {
                                onRename(i, it)
                                renaming = null
                            }
                        } else {
                            Text(
                                name, color = if (on) Color.White else PickerRowInk, fontSize = RowText, letterSpacing = RowTracking,
                                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, modifier = Modifier.offset(y = RowTextDrop),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * A menu's row ([key]) in the menus' list sliding left under a finger ([enabled]), told from the list's scroll as
 * the brushes' are ([detectRowSwipe]): [slid] is how far it lies (pixels, left negative), [onSlide] moves it (null
 * shut). Let go past most of the row it goes ([onDelete]); past half the Delete ([openPx]) it stays open on it.
 */
internal fun Modifier.menuRowSwipe(
    key: Any,
    enabled: Boolean,
    openPx: Float,
    slid: () -> Float,
    onSlide: (Float?) -> Unit,
    onDelete: () -> Unit,
): Modifier = pointerInput(key, enabled) {
    if (!enabled) return@pointerInput
    val widthPx = size.width.toFloat()
    detectRowSwipe(
        onDragEnd = {
            val o = slid()
            // past most of the row it goes; past half the Delete it stays open
            onSlide(
                when {
                    o < -widthPx * 0.6f -> {
                        onDelete()
                        null
                    }
                    o < -openPx / 2 -> -openPx
                    else -> null
                },
            )
        },
        onDragCancel = { onSlide(null) },
    ) { change, dx ->
        change.consume()
        onSlide((slid() + dx).coerceIn(-widthPx, 0f))
    }
}

/** A page of a held button's picker. */
private enum class PickerPage { ACTIONS, ADJUSTMENTS, BRUSH_SETS, BRUSHES }

/** A row of the picker: what it says, whether it opens a list of its own, and what a tap does. */
private class PickerRow(val label: String, val more: Boolean, val tap: () -> Unit)

/**
 * A held QuickMenu button's picker, hung from the button by an arrow (above it when there is no
 * room below): every action by name, the button's own blue, scrolled to it. Adjustments opens
 * their own list; Select brush the brush sets, then a set's brushes. A row tapped sets the button.
 */
@Composable
private fun ActionPicker(
    current: QuickAction,
    brush: BrushInfo?,
    sets: List<BrushSetInfo>,
    centreX: Dp,
    buttonTop: Dp,
    buttonBottom: Dp,
    maxWidth: Dp,
    maxHeight: Dp,
    onBrush: (BrushInfo) -> Unit,
    onPick: (QuickAction) -> Unit,
) {
    var page by remember { mutableStateOf(if (current.adjustment != null) PickerPage.ADJUSTMENTS else PickerPage.ACTIONS) }
    var set by remember { mutableStateOf(0) }
    val below = buttonBottom + PickerArrow + PickerHeight <= maxHeight - PickerMargin
    val left = (centreX - PickerWidth / 2).coerceIn(PickerMargin, (maxWidth - PickerWidth - PickerMargin).coerceAtLeast(PickerMargin))
    val top = if (below) buttonBottom + PickerArrow else buttonTop - PickerArrow - PickerHeight
    // the arrow, its point on the button
    Canvas(Modifier.fillMaxSize()) {
        val x = centreX.toPx()
        val a = PickerArrow.toPx()
        val tip = if (below) buttonBottom.toPx() else buttonTop.toPx()
        val base = if (below) tip + a + 1f else tip - a - 1f
        drawPath(Path().apply { moveTo(x, tip); lineTo(x + a, base); lineTo(x - a, base); close() }, PickerFill)
    }
    // the page's title, where its way back goes, its rows and the one blue (in a list of its own,
    // the button's, else the first)
    val (title, back) = when (page) {
        PickerPage.ACTIONS -> "Set Action" to null
        PickerPage.ADJUSTMENTS -> "Adjustments" to PickerPage.ACTIONS
        PickerPage.BRUSH_SETS -> "Brush Set" to PickerPage.ACTIONS
        PickerPage.BRUSHES -> "Brushes" to PickerPage.BRUSH_SETS
    }
    val rows: List<PickerRow> = when (page) {
        PickerPage.ACTIONS -> QuickAction.LISTED.map { a ->
            when (a) {
                null -> PickerRow("Adjustments", true) { page = PickerPage.ADJUSTMENTS }
                QuickAction.BRUSHES -> PickerRow(a.label, true) {
                    set = brush?.set?.toInt() ?: 0
                    page = PickerPage.BRUSH_SETS
                }
                else -> PickerRow(a.label, false) { onPick(a) }
            }
        }
        PickerPage.ADJUSTMENTS -> QuickAction.ADJUSTMENTS_LISTED.map { a -> PickerRow(a.label, false) { onPick(a) } }
        PickerPage.BRUSH_SETS -> sets.mapIndexed { s, info ->
            PickerRow(info.name, true) {
                set = s
                page = PickerPage.BRUSHES
            }
        }
        PickerPage.BRUSHES -> sets.getOrNull(set)?.brushes.orEmpty().map { b -> PickerRow(b.name, false) { onBrush(b) } }
    }
    val chosen = when (page) {
        PickerPage.ACTIONS -> QuickAction.LISTED.indexOf(current)
        PickerPage.ADJUSTMENTS -> QuickAction.ADJUSTMENTS_LISTED.indexOf(current).coerceAtLeast(0)
        PickerPage.BRUSH_SETS -> brush?.set?.toInt() ?: 0
        PickerPage.BRUSHES -> brush?.takeIf { it.set.toInt() == set }?.index?.toInt() ?: 0
    }
    Column(
        Modifier.offset(x = left, y = top).size(PickerWidth, PickerHeight)
            .clip(SmoothRoundedCornerShape(PickerCorner)).background(PickerFill).pointerInput(Unit) { detectTapGestures { } },
    ) {
        // the title; in a list of its own a way back
        Row(
            Modifier.fillMaxWidth().height(PickerHeader).let { m -> back?.let { m.clickable { page = it } } ?: m }
                .padding(start = if (back != null) 13.dp else 21.dp, top = 15.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (back != null) {
                Icon(PcIcons.ChevronLeft, contentDescription = tr("Back"), tint = PickerTitleInk, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(title, color = PickerTitleInk, fontSize = 19.3.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        val list = androidx.compose.foundation.lazy.rememberLazyListState()
        val past = with(LocalDensity.current) { (PickerRowPitch * 2 - PickerChosenAt).roundToPx() }
        androidx.compose.runtime.LaunchedEffect(page, set) {
            // the chosen row a little below the list's top
            if (chosen >= 2) list.scrollToItem(chosen - 2, past) else list.scrollToItem(0)
        }
        androidx.compose.foundation.lazy.LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            state = list,
            verticalArrangement = Arrangement.spacedBy(PickerRowGap),
            contentPadding = PaddingValues(start = PickerInset, end = PickerInset, bottom = 6.dp),
            flingBehavior = rememberScrollFling(),
            overscrollEffect = rememberScrollEdges(),
        ) {
            items(rows.size) { k ->
                val row = rows[k]
                val on = k == chosen
                Box(
                    Modifier.fillMaxWidth().height(PickerRowHeight).clip(CircleShape).background(if (on) Pc.Accent else PickerRowFill)
                        .clickable { row.tap() }.padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        row.label, color = if (on) Color.White else PickerRowInk, fontSize = RowText, letterSpacing = RowTracking,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, modifier = Modifier.offset(y = RowTextDrop),
                    )
                    if (row.more) {
                        val ink = if (on) Color.White else PickerRowInk
                        Icon(PcIcons.ChevronRight, contentDescription = null, tint = ink, modifier = Modifier.align(Alignment.CenterEnd).size(18.dp))
                    }
                }
            }
        }
    }
}

// the picker (as measured): a dark panel 220 wide, corners 30, an arrow 14 tall; capsule rows 47
// tall on a 50 pitch, 8.5 in from its sides, under a 55.5 tall title
private val PickerWidth = 220.dp
private val PickerCorner = 30.dp
private val PickerArrow = 14.dp
private val PickerHeader = 55.5.dp
private val PickerRowHeight = 47.dp
private val PickerRowGap = 3.dp
private val PickerRowPitch = PickerRowHeight + PickerRowGap
private val PickerInset = 8.5.dp
/** The rows' labels (as measured by ink): their size, letter spacing, and how far below the row's middle. */
private val RowText = 15.1.sp
private val RowTracking = (-0.024).em
private val RowTextDrop = 0.75.dp
private val PickerHeight = PickerHeader + PickerRowPitch * 6 - PickerRowGap + 6.dp
private val PickerMargin = 8.dp
/** How far below the list's top the chosen row shows. */
private val PickerChosenAt = 89.dp
private val PickerFill = Color(0xFF373737)
private val PickerRowFill = Color(0xFF2E2E2E)
private val PickerRowInk = Color(0xFFC5C5C5)
private val PickerTitleInk = Color(0xFFC4C4C4)

/** Layer Select's list: the layers drawn under the point, top first, the current one blue. */
@Composable
fun BoxScope.LayerChoice(vm: CanvasViewModel) {
    val (at, ids) = vm.layerChoice ?: return
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { vm.layerChoice = null } }) {
        // no taller than the window (more layers scroll), and on it
        val tall = minOf((ids.size * 44 + 16).dp, maxHeight - 16.dp).coerceAtLeast(60.dp)
        val x = with(density) { at.x.toDp() }.within(8.dp, maxWidth - 208.dp)
        val y = with(density) { at.y.toDp() + 24.dp }.within(8.dp, maxHeight - tall - 8.dp)
        androidx.compose.foundation.layout.Column(
            Modifier.offset(x = x, y = y).size(200.dp, tall).clip(SmoothRoundedCornerShape(16.dp))
                .background(Pc.PopoverFill).kineticVerticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        ) {
            for (id in ids) {
                val l = vm.layers.firstOrNull { it.id == id } ?: continue
                Box(
                    Modifier.fillMaxWidth().height(44.dp).background(if (l.current) Pc.Accent else Color.Transparent).clickable {
                        vm.selectLayer(id)
                        vm.layerChoice = null
                    }.padding(start = 16.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(l.name, color = if (l.current) Color.White else Pc.PanelTitle, fontSize = 16.sp, maxLines = 1)
                }
            }
        }
    }
}

/**
 * Where the ring's middle goes, opened at ([x], [y]) in a window [width] × [height]: where all of
 * it shows, or the window's middle if the window is too small for it (a split screen's half).
 */
internal fun ringCentre(x: Dp, y: Dp, width: Dp, height: Dp): Pair<Dp, Dp> =
    x.within(RingReachX + RingButtonWidth / 2, width - RingReachX - RingButtonWidth / 2) to
        y.within(RingReachY + RingButtonHeight, height - RingReachY - RingButtonHeight)

/** This kept between [low] and [high]; in a window too small for that, halfway between them. */
internal fun Dp.within(low: Dp, high: Dp): Dp = if (low <= high) coerceIn(low, high) else (low + high) / 2

/** Compact Actions-style QuickMenu popover for Bottom Interface top-right pill. */
@Composable
fun QuickMenuPopoverPanel(
    vm: CanvasViewModel,
    arrowX: Dp = 0.dp,
    screenCentre: Offset = Offset.Zero,
    modifier: Modifier = Modifier,
) {
    var editingSlot by remember { mutableStateOf<Int?>(null) }
    var pickerPage by remember { mutableStateOf(PickerPage.ACTIONS) }
    var pickerSet by remember { mutableStateOf(0) }
    var renamingMenu by remember { mutableStateOf<Int?>(null) }

    Popover(356.dp, arrowX, modifier) {
        val editIdx = editingSlot
        if (editIdx == null) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .kineticVerticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        tr("QuickMenu"),
                        color = Pc.PanelTitle,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Pc.ActionsGroup)
                            .clickable { vm.addQuickMenu() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("+", color = Pc.ActionsRow, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Menu profile selector pills (tap to select, tap active to rename, x to delete)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val menus = vm.quickMenus
                    menus.forEachIndexed { i, menu ->
                        val active = i == vm.quickMenuShown
                        Row(
                            Modifier
                                .height(32.dp)
                                .clip(CircleShape)
                                .background(if (active) Pc.Accent else Pc.ActionsGroup)
                                .clickable {
                                    if (active) renamingMenu = i else {
                                        renamingMenu = null
                                        vm.chooseQuickMenu(i)
                                    }
                                }
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (renamingMenu == i) {
                                InlineName(menu.name, Color.White, 13.5.sp, Modifier, FontWeight.SemiBold) {
                                    vm.renameQuickMenu(i, it)
                                    renamingMenu = null
                                }
                            } else {
                                Text(
                                    menu.name,
                                    color = if (active) Color.White else Pc.ActionsRow,
                                    fontSize = 13.5.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                )
                            }
                            if (active && menus.size > 1 && renamingMenu != i) {
                                Text(
                                    "×",
                                    color = Color.White.copy(alpha = 0.85f),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.clickable { vm.deleteQuickMenu(i) }.padding(start = 2.dp),
                                )
                            }
                        }
                    }
                }

                // 6 QuickMenu action slots in 2x3 Actions-style grid
                val slots = vm.quickMenuSlots
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (row in 0 until 3) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (col in 0 until 2) {
                                val idx = row * 2 + col
                                val label = vm.quickSlotLabel(idx).ifBlank { tr("No Action") }
                                Row(
                                    Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(SmoothRoundedCornerShape(13.dp))
                                        .background(Pc.ActionsGroup)
                                        .clickable {
                                            vm.closePanels()
                                            vm.runQuickSlot(idx, screenCentre)
                                        }
                                        .padding(start = 12.dp, end = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        label,
                                        color = Pc.ActionsRow,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Box(
                                        Modifier
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .background(if (Pc.light) Color(0x14000000) else Color(0x1EFFFFFF))
                                            .clickable {
                                                val cur = slots.getOrNull(idx) ?: QuickAction.NONE
                                                pickerPage = if (cur.adjustment != null) PickerPage.ADJUSTMENTS else PickerPage.ACTIONS
                                                pickerSet = vm.quickSlotBrush(idx)?.set?.toInt() ?: 0
                                                editingSlot = idx
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text("•••", color = Pc.ActionsRow.copy(alpha = 0.78f), fontSize = 9.sp, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }

                // Footer actions
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(SmoothRoundedCornerShape(13.dp))
                        .background(Pc.ActionsGroup),
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .clickable {
                                vm.closePanels()
                                vm.toggleQuickMenu(screenCentre)
                            }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(tr("Open radial QuickMenu"), color = Pc.ActionsRow, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Icon(PcIcons.ChevronRight, contentDescription = null, tint = Pc.ActionsRow.copy(alpha = 0.6f), modifier = Modifier.size(18.dp))
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Pc.ActionsSeparator))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .clickable {
                                vm.closePanels()
                                vm.gestureControlsOpen = true
                            }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(tr("Gesture controls"), color = Pc.ActionsRow, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Icon(PcIcons.ChevronRight, contentDescription = null, tint = Pc.ActionsRow.copy(alpha = 0.6f), modifier = Modifier.size(18.dp))
                    }
                }
            }
        } else {
            val current = vm.quickMenuSlots.getOrNull(editIdx) ?: QuickAction.NONE
            val brush = vm.quickSlotBrush(editIdx)
            val sets = vm.brushSets
            val (title, backPage) = when (pickerPage) {
                PickerPage.ACTIONS -> tr("Set Action") to null
                PickerPage.ADJUSTMENTS -> tr("Adjustments") to PickerPage.ACTIONS
                PickerPage.BRUSH_SETS -> tr("Brush Set") to PickerPage.ACTIONS
                PickerPage.BRUSHES -> tr("Brushes") to PickerPage.BRUSH_SETS
            }
            val rows: List<PickerRow> = when (pickerPage) {
                PickerPage.ACTIONS -> QuickAction.LISTED.map { a ->
                    when (a) {
                        null -> PickerRow(tr("Adjustments"), true) { pickerPage = PickerPage.ADJUSTMENTS }
                        QuickAction.BRUSHES -> PickerRow(a.label, true) {
                            pickerSet = brush?.set?.toInt() ?: 0
                            pickerPage = PickerPage.BRUSH_SETS
                        }
                        else -> PickerRow(a.label, false) {
                            vm.setQuickSlot(editIdx, a)
                            editingSlot = null
                        }
                    }
                }
                PickerPage.ADJUSTMENTS -> QuickAction.ADJUSTMENTS_LISTED.map { a ->
                    PickerRow(a.label, false) {
                        vm.setQuickSlot(editIdx, a)
                        editingSlot = null
                    }
                }
                PickerPage.BRUSH_SETS -> sets.mapIndexed { s, info ->
                    PickerRow(info.name, true) {
                        pickerSet = s
                        pickerPage = PickerPage.BRUSHES
                    }
                }
                PickerPage.BRUSHES -> sets.getOrNull(pickerSet)?.brushes.orEmpty().map { b ->
                    PickerRow(b.name, false) {
                        vm.setQuickSlotBrush(editIdx, b)
                        editingSlot = null
                    }
                }
            }
            val chosen = when (pickerPage) {
                PickerPage.ACTIONS -> QuickAction.LISTED.indexOf(current)
                PickerPage.ADJUSTMENTS -> QuickAction.ADJUSTMENTS_LISTED.indexOf(current)
                PickerPage.BRUSH_SETS -> brush?.set?.toInt() ?: -1
                PickerPage.BRUSHES -> brush?.takeIf { it.set.toInt() == pickerSet }?.index?.toInt() ?: -1
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .clickable {
                            if (backPage != null) pickerPage = backPage else editingSlot = null
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(PcIcons.ChevronLeft, contentDescription = tr("Back"), tint = Pc.PanelTitle, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(title, color = Pc.PanelTitle, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                Spacer(Modifier.height(8.dp))
                androidx.compose.foundation.lazy.LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    flingBehavior = rememberScrollFling(),
                    overscrollEffect = rememberScrollEdges(),
                ) {
                    items(rows.size) { k ->
                        val row = rows[k]
                        val on = k == chosen
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .clip(SmoothRoundedCornerShape(11.dp))
                                .background(if (on) Pc.Accent else Pc.ActionsGroup)
                                .clickable { row.tap() }
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                row.label,
                                color = if (on) Color.White else Pc.ActionsRow,
                                fontSize = 15.sp,
                                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (row.more) {
                                Icon(
                                    PcIcons.ChevronRight,
                                    contentDescription = null,
                                    tint = if (on) Color.White else Pc.ActionsRow.copy(alpha = 0.65f),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
