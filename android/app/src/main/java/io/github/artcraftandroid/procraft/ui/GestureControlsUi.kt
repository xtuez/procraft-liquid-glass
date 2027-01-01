package io.github.artcraftandroid.procraft.ui

import androidx.activity.compose.BackHandler
import io.github.artcraftandroid.procraft.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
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
import io.github.artcraftandroid.procraft.canvas.CanvasViewModel
import io.github.artcraftandroid.procraft.canvas.GestureOptions
import io.github.artcraftandroid.procraft.canvas.GestureSettings
import io.github.artcraftandroid.procraft.canvas.heading
import io.github.artcraftandroid.procraft.canvas.title
import io.github.artcraftandroid.procraft.core.GestureOption
import io.github.artcraftandroid.procraft.core.GesturePurpose

private val DoneBlue get() = Pc.tinted(Color(0xFF0190FF))
private val ScrollHintInk get() = if (Pc.light) Color(0x55000000) else Color(0x70FFFFFF)

/**
 * A thin bar at a scrolling list's right edge, as far down as the list is scrolled: shown for a
 * moment when the list first shows and while it moves, then fading out.
 */
@Composable
private fun Modifier.scrollHint(state: androidx.compose.foundation.ScrollState): Modifier {
    val shown = remember { androidx.compose.animation.core.Animatable(0f) }
    val scrolling = state.isScrollInProgress
    val more = state.maxValue > 0
    androidx.compose.runtime.LaunchedEffect(more, scrolling) {
        if (!more) return@LaunchedEffect
        shown.snapTo(1f)
        if (!scrolling) {
            kotlinx.coroutines.delay(1200)
            shown.animateTo(0f, androidx.compose.animation.core.tween(400))
        }
    }
    return drawWithContent {
        drawContent()
        val seen = shown.value
        val max = state.maxValue
        if (seen <= 0f || max <= 0 || max == Int.MAX_VALUE) return@drawWithContent
        val box = size.height
        val length = (box * box / (box + max)).coerceAtLeast(24.dp.toPx())
        val top = (box - length) * state.value / max
        val width = 3.dp.toPx()
        drawRoundRect(
            ScrollHintInk.copy(alpha = ScrollHintInk.alpha * seen),
            topLeft = Offset(size.width - width - 2.dp.toPx(), top),
            size = Size(width, length),
            cornerRadius = CornerRadius(width / 2),
        )
    }
}

private fun icon(p: GesturePurpose): ImageVector = when (p) {
    GesturePurpose.SMUDGE -> PcIcons.Smudge
    GesturePurpose.ERASE -> PcIcons.Erase
    GesturePurpose.ASSISTED -> PcIcons.GestureAssisted
    GesturePurpose.EYEDROPPER -> PcIcons.GestureEyedropper
    GesturePurpose.QUICKSHAPE -> PcIcons.GestureQuickShape
    GesturePurpose.QUICKMENU -> PcIcons.GestureQuickMenu
    GesturePurpose.FULL_SCREEN -> PcIcons.GestureFullScreen
    GesturePurpose.CLEAR_LAYER -> PcIcons.GestureClearLayer
    GesturePurpose.COPY_PASTE -> PcIcons.GestureCopyPaste
    GesturePurpose.LAYER_SELECT -> PcIcons.GestureLayerSelect
    GesturePurpose.HOVER -> PcIcons.GestureHover
    GesturePurpose.GENERAL -> PcIcons.GestureGeneral
}

/**
 * Gesture controls as a centered floating Liquid Glass Frosted window matching Browse Fonts:
 * real AGSL backdrop blur over the canvas & underlying UI, translucent glass cards, and crisp ink.
 */
@Composable
fun GestureControls(vm: CanvasViewModel) {
    var page by vm::gesturePage
    var resetting by remember { mutableStateOf(false) }
    val settings = vm.gestures
    val screen = androidx.compose.ui.platform.LocalConfiguration.current
    val wide = screen.screenWidthDp > screen.screenHeightDp

    val isLight = Pc.light
    val glassOn = !Pc.disableLiquidGlass
    val galleryGlass = LocalGalleryGlassBackdrop.current
    val useGalleryGlass = glassOn && galleryGlass != null
    val cardBg = when {
        !glassOn -> if (isLight) Color(0xE8FFFFFF) else Color(0xCC262626)
        useGalleryGlass -> if (isLight) Color(0x6CFFFFFF) else Color(0x3E1C1C1C)
        isLight -> Color(0x88FFFFFF)
        else -> Color(0x4A222222)
    }
    val cardEdge = if (isLight) Color(0xA6FFFFFF) else Color(0x2CFFFFFF)
    val sepColor = if (isLight) Color(0x18000000) else Color(0x22FFFFFF)
    val glassInk = if (isLight) Color(0xFF161616) else Color(0xFFF2F2F2)
    val subInk = if (isLight) Color(0xFF5E5E5E) else Color(0xFFB4B4B4)
    val dialogShape = SmoothRoundedCornerShape(26.dp)
    val paneShape = SmoothRoundedCornerShape(18.dp)

    val dialogBody: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
                // Header row matching Browse Fonts
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.weight(1f).padding(end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            tr("Gesture controls"),
                            color = glassInk,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(cardBg)
                                .border(0.85.dp, cardEdge, CircleShape)
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                        ) {
                            Text(
                                page.heading,
                                color = subInk,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(DoneBlue)
                            .clickable { vm.gestureControlsOpen = false },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            PcIcons.DoneTick,
                            contentDescription = tr("Done"),
                            tint = Color.White,
                            modifier = Modifier.requiredSize(32.dp),
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Body: Glass sidebar card + scrollable glass options card
                Row(
                    Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    val railScroll = rememberScrollState()
                    if (wide) {
                        Column(
                            Modifier
                                .width(248.dp)
                                .fillMaxHeight()
                                .clip(paneShape)
                                .background(cardBg)
                                .border(0.85.dp, cardEdge, paneShape)
                                .scrollHint(railScroll)
                                .kineticVerticalScroll(railScroll)
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            for (p in GesturePurpose.entries) {
                                val chosen = p == page
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                        .clip(SmoothRoundedCornerShape(13.dp))
                                        .background(if (chosen) Pc.Accent else Color.Transparent)
                                        .clickable { page = p }
                                        .padding(end = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(Modifier.width(46.dp), contentAlignment = Alignment.Center) {
                                        Icon(
                                            icon(p),
                                            contentDescription = null,
                                            tint = if (chosen) Color.White else glassInk.copy(alpha = 0.82f),
                                            modifier = Modifier.requiredSize(32.dp),
                                        )
                                    }
                                    Text(
                                        p.title,
                                        color = if (chosen) Color.White else glassInk,
                                        fontSize = 15.sp,
                                        fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    } else {
                        Column(
                            Modifier
                                .width(68.dp)
                                .fillMaxHeight()
                                .clip(paneShape)
                                .background(cardBg)
                                .border(0.85.dp, cardEdge, paneShape)
                                .scrollHint(railScroll)
                                .kineticVerticalScroll(railScroll)
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            for (p in GesturePurpose.entries) {
                                val chosen = p == page
                                Box(
                                    Modifier
                                        .size(52.dp, 44.dp)
                                        .clip(SmoothRoundedCornerShape(13.dp))
                                        .background(if (chosen) Pc.Accent else Color.Transparent)
                                        .clickable { page = p },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        icon(p),
                                        contentDescription = p.title,
                                        tint = if (chosen) Color.White else glassInk.copy(alpha = 0.82f),
                                        modifier = Modifier.requiredSize(32.dp),
                                    )
                                }
                            }
                        }
                    }

                    val contentScroll = remember(page) { androidx.compose.foundation.ScrollState(0) }
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .scrollHint(contentScroll)
                            .kineticVerticalScroll(contentScroll),
                    ) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(paneShape)
                                .background(cardBg)
                                .border(0.85.dp, cardEdge, paneShape),
                        ) {
                            val options = GestureOptions[page].orEmpty()
                            options.forEachIndexed { i, o ->
                                if (i > 0) Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(1.dp).background(sepColor))
                                OptionRow(
                                    o = o,
                                    on = settings.isOn(page, o.key),
                                    height = if (o.delayed) 58.dp else 66.dp,
                                    ink = glassInk,
                                    detailInk = subInk,
                                ) { settings.set(page, o.key, it) }
                                if (o.delayed) {
                                    DelayRow(
                                        seconds = settings.delay(page),
                                        enabled = settings.isOn(page, o.key),
                                        ink = glassInk,
                                        subInk = subInk,
                                    ) { settings.setDelay(page, it) }
                                }
                            }
                        }

                        if (page == GesturePurpose.GENERAL) {
                            Spacer(Modifier.height(12.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .clip(SmoothRoundedCornerShape(16.dp))
                                    .background(cardBg)
                                    .border(0.85.dp, cardEdge, SmoothRoundedCornerShape(16.dp))
                                    .clickable { resetting = true },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(tr("Reset to defaults"), color = glassInk, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }

    val dialogOverlay: @Composable () -> Unit = {
        Box(
            Modifier
                .fillMaxSize()
                .background(if (isLight) Color(0x2A000000) else Color(0x4C000000))
                .pointerInput(Unit) { detectTapGestures { vm.gestureControlsOpen = false } },
            contentAlignment = Alignment.Center,
        ) {
            if (useGalleryGlass) {
                GalleryLiquidGlassSurface(
                    corner = 26.dp,
                    galleryLayer = galleryGlass!!.layer,
                    galleryOrigin = { galleryGlass.originProvider() },
                    scrollTick = { galleryGlass.scrollTickProvider() },
                    modifier = Modifier
                        .fillMaxWidth(0.86f)
                        .fillMaxHeight(0.86f)
                        .pointerInput(Unit) { detectTapGestures { } },
                ) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        content = dialogBody,
                    )
                }
            } else {
                Column(
                    Modifier
                        .fillMaxWidth(0.86f)
                        .fillMaxHeight(0.86f)
                        .clip(dialogShape)
                        .liquidGlassMenu(corner = 26.dp, overPanel = true)
                        .pointerInput(Unit) { detectTapGestures { } }
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    content = dialogBody,
                )
            }

            Alert(
                if (resetting) Unit else null,
                title = { tr("Reset gesture controls?") },
                message = { tr("Every gesture goes back to how the app starts out.") },
                action = tr("Reset"),
                onCancel = { resetting = false },
                onAction = {
                    settings.resetAll()
                    resetting = false
                },
            )
        }
    }

    if (useGalleryGlass) {
        BackHandler {
            if (resetting) resetting = false else vm.gestureControlsOpen = false
        }
        dialogOverlay()
    } else {
        val atOrigin = remember {
            object : PopupPositionProvider {
                override fun calculatePosition(
                    anchorBounds: IntRect,
                    windowSize: IntSize,
                    layoutDirection: LayoutDirection,
                    popupContentSize: IntSize,
                ) = IntOffset.Zero
            }
        }
        PcPopup(
            atOrigin,
            onDismissRequest = {
                if (resetting) resetting = false else vm.gestureControlsOpen = false
            },
            properties = PopupProperties(focusable = true, clippingEnabled = false),
        ) {
            dialogOverlay()
        }
    }
}

/** A way of touching: its name and what it does, and its switch. */
@Composable
private fun OptionRow(
    o: GestureOption,
    on: Boolean,
    height: Dp,
    ink: Color,
    detailInk: Color,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(height)
            .clickable { onChange(!on) }
            .padding(start = 20.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(o.label, color = ink, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(o.detail, color = detailInk, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Switch(on, enabled = true)
    }
}

/** How long a hold waits, 0.1 to 1.5 seconds, dragged or tapped along the bar. */
@Composable
private fun DelayRow(
    seconds: Float,
    enabled: Boolean,
    ink: Color,
    subInk: Color,
    onChange: (Float) -> Unit,
) {
    val change by rememberUpdatedState(onChange)
    val span = GestureSettings.MAX_DELAY_S - GestureSettings.MIN_DELAY_S
    val fraction = ((seconds - GestureSettings.MIN_DELAY_S) / span).coerceIn(0f, 1f)
    var pressed by remember { mutableStateOf(false) }
    val glass = rememberIos26Glass(pressed && enabled)
    val trackColor = if (Pc.light) Color(0x28000000) else Color(0x38FFFFFF)
    val trackOffColor = if (Pc.light) Color(0x1A000000) else Color(0x1FFFFFFF)
    val knobOffColor = if (Pc.light) Color(0xFFC2C2C2) else Color(0xFF4E4E4E)

    Row(
        Modifier.fillMaxWidth().height(46.dp).padding(start = 20.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(tr("Delay"), color = if (enabled) ink else subInk, fontSize = 14.5.sp, modifier = Modifier.width(64.dp))
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .trackGlassPress(enabled) { pressed = it }
                .then(
                    if (!enabled) {
                        Modifier
                    } else {
                        Modifier
                            .pointerInput(Unit) {
                                fun at(x: Float) = GestureSettings.MIN_DELAY_S + (x / size.width).coerceIn(0f, 1f) * span
                                detectTapGestures { change(at(it.x)) }
                            }
                            .pointerInput(Unit) {
                                fun at(x: Float) = GestureSettings.MIN_DELAY_S + (x / size.width).coerceIn(0f, 1f) * span
                                detectHorizontalDragGestures(onDragStart = { change(at(it.x)) }) { c, _ ->
                                    c.consume()
                                    change(at(c.position.x))
                                }
                            }
                    },
                )
                .drawBehind {
                    val y = size.height / 2f
                    val x = fraction * size.width
                    if (enabled) {
                        val h = 3.dp.toPx()
                        drawRoundRect(trackColor, Offset(0f, y - h / 2f), Size(size.width, h), CornerRadius(h / 2f))
                        drawRoundRect(Pc.Accent, Offset(0f, y - h / 2f), Size(x, h), CornerRadius(h / 2f))
                        drawIos26GlassSliderKnob(
                            center = Offset(x, y),
                            baseWidth = 22.dp.toPx(),
                            baseHeight = 13.dp.toPx(),
                            glass = glass,
                            accentColor = Pc.Accent,
                            trackColor = trackColor,
                            trackHeight = h,
                        )
                    } else {
                        val h = 2.dp.toPx()
                        drawRoundRect(trackOffColor, Offset(0f, y - h / 2f), Size(size.width, h), CornerRadius(h / 2f))
                        val knob = Size(16.dp.toPx(), 10.dp.toPx())
                        drawRoundRect(knobOffColor, Offset(x - knob.width / 2f, y - knob.height / 2f), knob, CornerRadius(knob.height / 2f))
                    }
                },
        )
        Text(
            tr("{0}s", "%.2f".format(seconds)),
            color = if (enabled) ink else subInk,
            fontSize = 14.5.sp,
            modifier = Modifier.padding(start = 14.dp),
        )
    }
}
