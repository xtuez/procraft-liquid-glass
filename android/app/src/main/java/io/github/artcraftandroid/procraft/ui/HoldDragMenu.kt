package io.github.artcraftandroid.procraft.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.tanh

internal class HoldDragItemEntry(
    val groupId: String,
    var coords: LayoutCoordinates,
    var closeOnCommit: Boolean,
    var onSelect: () -> Unit,
)

internal data class HoldDragEndResult(
    val selected: Boolean,
    val shouldDismiss: Boolean,
)

internal data class JellyTransform(
    val sx: Float,
    val sy: Float,
    val pivFracX: Float,
    val pivFracY: Float,
    val tx: Float,
    val ty: Float,
    val active: Boolean,
)

@Stable
internal class JellySpringState {
    val animX = Animatable(0f)
    val animY = Animatable(0f)
    var strength: Float = 1f
    var pivotY: Float = 0f
}

internal fun computeJellyTransform(
    px: Float,
    py: Float,
    density: Float,
    strength: Float = 1f,
    pivotY: Float = 0f,
): JellyTransform {
    if (abs(px) < 0.25f && abs(py) < 0.25f) {
        return JellyTransform(1f, 1f, 0.5f, pivotY, 0f, 0f, active = false)
    }
    val spanX = 175f * density
    val spanY = 205f * density
    val nx = tanh(px / spanX)
    val ny = tanh(py / spanY)

    // Anchor opposite to horizontal pull so the stretched glass edge reaches toward the finger
    val pivFracX = (0.5f - nx * 0.36f).coerceIn(0.12f, 0.88f)
    val stretchY = if (ny >= 0f) ny * 0.044f * strength else ny * 0.024f * strength
    val stretchX = abs(nx) * 0.032f * strength

    val sx = (1f + stretchX - stretchY * 0.38f).coerceIn(0.955f, 1.050f)
    val sy = (1f + stretchY - stretchX * 0.30f).coerceIn(0.962f, 1.056f)
    val tx = nx * 5.5f * density * strength
    val ty = ny * 4.5f * density * strength

    return JellyTransform(sx, sy, pivFracX, pivotY, tx, ty, active = true)
}

private fun LayoutCoordinates.unclippedRootRect(): Rect {
    val p = positionInRoot()
    return Rect(p.x, p.y, p.x + size.width.toFloat(), p.y + size.height.toFloat())
}

/**
 * Coordinates continuous Hold-Drag-Release selection, edge auto-scrolling, and subtle
 * anchored directional jelly skew across trigger buttons and their floating menus/panels.
 */
@Stable
class HoldDragMenuController {
    var activeTriggerId by mutableStateOf<String?>(null)
        private set
    var activeGroupId by mutableStateOf<String?>(null)
        private set
    var isDragging by mutableStateOf(false)
        private set
    var pullX by mutableFloatStateOf(0f)
        private set
    var pullY by mutableFloatStateOf(0f)
        private set
    var pointerRootX by mutableFloatStateOf(0f)
        private set
    var pointerRootY by mutableFloatStateOf(0f)
        private set
    var hoveredItemId by mutableStateOf<String?>(null)
        private set

    private var anchorRoot = Offset.Zero
    private var lastHitPadX = 0f
    private var lastHitPadY = 0f
    private val items = mutableStateMapOf<String, HoldDragItemEntry>()
    private val containers = mutableStateMapOf<String, LayoutCoordinates>()
    private val scrollViewports = mutableStateMapOf<String, LayoutCoordinates>()
    private val springs = mutableMapOf<String, JellySpringState>()

    internal fun springFor(groupId: String): JellySpringState =
        springs.getOrPut(groupId) { JellySpringState() }

    fun registerItem(
        id: String,
        groupId: String,
        coords: LayoutCoordinates,
        closeOnCommit: Boolean = true,
        onSelect: () -> Unit,
    ) {
        val existing = items[id]
        if (existing != null) {
            existing.coords = coords
            existing.closeOnCommit = closeOnCommit
            existing.onSelect = onSelect
        } else {
            items[id] = HoldDragItemEntry(groupId, coords, closeOnCommit, onSelect)
        }
        if (isDragging && activeGroupId == groupId) {
            recheckHover()
        }
    }

    fun unregisterItem(id: String) {
        items.remove(id)
        if (hoveredItemId == id) hoveredItemId = null
    }

    fun registerContainer(groupId: String, coords: LayoutCoordinates) {
        containers[groupId] = coords
    }

    fun unregisterContainer(groupId: String) {
        containers.remove(groupId)
    }

    fun registerScrollViewport(groupId: String, coords: LayoutCoordinates) {
        scrollViewports[groupId] = coords
    }

    fun unregisterScrollViewport(groupId: String, coords: LayoutCoordinates?) {
        if (coords == null || scrollViewports[groupId] === coords) {
            scrollViewports.remove(groupId)
        }
    }

    fun isHovered(id: String): Boolean = isDragging && hoveredItemId == id

    fun begin(
        triggerId: String,
        groupId: String,
        anchorRootPos: Offset,
        pointerRootPos: Offset,
        hitPadX: Float,
        hitPadY: Float,
    ) {
        activeTriggerId = triggerId
        activeGroupId = groupId
        anchorRoot = anchorRootPos
        lastHitPadX = hitPadX
        lastHitPadY = hitPadY
        isDragging = true
        update(pointerRootPos, hitPadX, hitPadY)
    }

    private fun hitTestLive(groupId: String, pointRoot: Offset, hitPadX: Float, hitPadY: Float): String? {
        val vpRect = scrollViewports[groupId]?.takeIf { it.isAttached }?.unclippedRootRect()
        val containerRect = containers[groupId]?.takeIf { it.isAttached }?.unclippedRootRect()
        if (vpRect != null) {
            // Do not pick scrolled-off items outside the visible viewport
            if (pointRoot.y < vpRect.top - hitPadY || pointRoot.y > vpRect.bottom + hitPadY) {
                return null
            }
        }
        var bestId: String? = null
        var bestDist = Float.MAX_VALUE
        for ((id, entry) in items) {
            if (entry.groupId != groupId) continue
            val c = entry.coords
            if (!c.isAttached) continue
            val raw = c.unclippedRootRect()
            if (raw.width < 2f || raw.height < 2f) continue
            val b = if (vpRect != null) {
                val top = maxOf(raw.top, vpRect.top)
                val bottom = minOf(raw.bottom, vpRect.bottom)
                if (bottom - top < 2f) continue
                Rect(raw.left, top, raw.right, bottom)
            } else {
                raw
            }
            val leftBound = if (containerRect != null) maxOf(b.left - hitPadX, containerRect.left - hitPadX) else b.left - hitPadX
            val rightBound = if (containerRect != null) minOf(b.right + hitPadX, containerRect.right + hitPadX) else b.right + hitPadX
            if (pointRoot.x in leftBound..rightBound && pointRoot.y in (b.top - hitPadY)..(b.bottom + hitPadY)) {
                val dy = abs(pointRoot.y - b.center.y)
                if (dy < bestDist) {
                    bestDist = dy
                    bestId = id
                }
            }
        }
        return bestId
    }

    /** Re-evaluates hovered item at the current pointer coordinate (used after scroll or late mount). */
    fun recheckHover(): Boolean {
        val group = activeGroupId ?: return false
        if (!isDragging) return false
        val hit = hitTestLive(group, Offset(pointerRootX, pointerRootY), lastHitPadX, lastHitPadY)
        val changed = hit != hoveredItemId && hit != null
        hoveredItemId = hit
        return changed
    }

    /** Updates pull vector and live item hit-testing. Returns true if hover entered a new item. */
    fun update(pointerRootPos: Offset, hitPadX: Float, hitPadY: Float): Boolean {
        pointerRootX = pointerRootPos.x
        pointerRootY = pointerRootPos.y
        pullX = pointerRootPos.x - anchorRoot.x
        pullY = pointerRootPos.y - anchorRoot.y
        lastHitPadX = hitPadX
        lastHitPadY = hitPadY
        val group = activeGroupId ?: return false
        val hit = hitTestLive(group, pointerRootPos, hitPadX, hitPadY)
        val changed = hit != hoveredItemId && hit != null
        hoveredItemId = hit
        return changed
    }

    /** Ends the gesture. Re-tests live at [liftRootPos] and executes hovered item if [commit]. */
    internal fun end(commit: Boolean, liftRootPos: Offset, hitPadX: Float, hitPadY: Float): HoldDragEndResult {
        val group = activeGroupId
        val pickedId = if (commit && group != null) {
            hitTestLive(group, liftRootPos, hitPadX, hitPadY) ?: hoveredItemId
        } else {
            null
        }
        val picked = pickedId?.let { items[it] }
        isDragging = false
        hoveredItemId = null
        pullX = 0f
        pullY = 0f
        activeTriggerId = null
        activeGroupId = null
        if (picked != null) {
            picked.onSelect()
            return HoldDragEndResult(selected = true, shouldDismiss = picked.closeOnCommit)
        }
        return HoldDragEndResult(selected = false, shouldDismiss = true)
    }
}

val LocalHoldDragMenu = compositionLocalOf<HoldDragMenuController?> { null }
val LocalJellyPanelGroup = compositionLocalOf<String?> { null }

@Composable
fun ProvideHoldDragMenu(
    controller: HoldDragMenuController = remember { HoldDragMenuController() },
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalHoldDragMenu provides controller, content = content)
}

/**
 * Registers a menu/panel item using live unclipped root [LayoutCoordinates] so Hold-Drag-Release
 * hit-testing stays exact throughout morph animations and scrolling.
 */
fun Modifier.holdDragItem(
    id: String,
    groupId: String,
    closeOnCommit: Boolean = true,
    onSelect: () -> Unit,
): Modifier = composed {
    val controller = LocalHoldDragMenu.current ?: return@composed this
    val latestSelect by rememberUpdatedState(onSelect)
    DisposableEffect(controller, id) {
        onDispose { controller.unregisterItem(id) }
    }
    onGloballyPositioned { coords ->
        if (coords.isAttached) {
            controller.registerItem(id, groupId, coords, closeOnCommit) { latestSelect() }
        }
    }
}

/**
 * Combines [holdDragItem] with a clear accent hover highlight drawn over the item
 * while the user glides across it during a Hold-Drag gesture.
 */
fun Modifier.holdDragHighlight(
    id: String,
    groupId: String,
    corner: Dp = 10.dp,
    closeOnCommit: Boolean = true,
    onSelect: () -> Unit,
): Modifier = composed {
    val controller = LocalHoldDragMenu.current ?: return@composed this
    val accent = Pc.Accent
    this
        .holdDragItem(id = id, groupId = groupId, closeOnCommit = closeOnCommit, onSelect = onSelect)
        .drawWithContent {
            drawContent()
            if (controller.isHovered(id)) {
                val r = corner.toPx()
                drawRoundRect(
                    color = accent.copy(alpha = 0.30f),
                    cornerRadius = CornerRadius(r, r),
                )
            }
        }
}

/**
 * Edge auto-scroll for vertically scrollable [Column]s (`ScrollState`) during Hold-Drag gestures:
 * holding the finger near the top or bottom edge smoothly scrolls the list and updates item hover.
 */
fun Modifier.holdDragAutoScroll(
    groupId: String,
    scrollState: ScrollState,
): Modifier = composed {
    val controller = LocalHoldDragMenu.current ?: return@composed this
    val density = LocalDensity.current.density
    val view = LocalView.current
    val coordsRef = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val isActive = controller.isDragging && controller.activeGroupId == groupId

    DisposableEffect(controller, groupId) {
        onDispose { controller.unregisterScrollViewport(groupId, coordsRef[0]) }
    }

    LaunchedEffect(controller, groupId, isActive, scrollState) {
        if (!isActive) return@LaunchedEffect
        val edgeZone = 68f * density
        val maxSpeedPxPerSec = 680f * density
        val sidePad = 56f * density
        var lastNs = withFrameNanos { it }
        while (controller.isDragging && controller.activeGroupId == groupId) {
            val nowNs = withFrameNanos { it }
            val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.032f)
            lastNs = nowNs

            val c = coordsRef[0]?.takeIf { it.isAttached } ?: continue
            val rect = c.unclippedRootRect()
            if (rect.height < edgeZone * 1.4f) continue
            val px = controller.pointerRootX
            val py = controller.pointerRootY
            if (px < rect.left - sidePad || px > rect.right + sidePad) continue

            val velocity = when {
                py > rect.bottom - edgeZone && scrollState.canScrollForward -> {
                    val depth = ((py - (rect.bottom - edgeZone)) / edgeZone).coerceIn(0f, 1.45f)
                    maxSpeedPxPerSec * (0.24f + 0.76f * depth * depth).coerceAtMost(1.45f)
                }
                py < rect.top + edgeZone && scrollState.canScrollBackward -> {
                    val depth = (((rect.top + edgeZone) - py) / edgeZone).coerceIn(0f, 1.45f)
                    -maxSpeedPxPerSec * (0.24f + 0.76f * depth * depth).coerceAtMost(1.45f)
                }
                else -> 0f
            }
            if (abs(velocity) > 0.5f) {
                val moved = scrollState.scrollBy(velocity * dt)
                if (abs(moved) > 0.1f && controller.recheckHover()) {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            }
        }
    }

    onGloballyPositioned { coords ->
        coordsRef[0] = coords
        if (coords.isAttached) controller.registerScrollViewport(groupId, coords)
    }
}

/**
 * Edge auto-scroll for [LazyColumn]s (`LazyListState`) during Hold-Drag gestures.
 */
fun Modifier.holdDragAutoScroll(
    groupId: String,
    listState: LazyListState,
): Modifier = composed {
    val controller = LocalHoldDragMenu.current ?: return@composed this
    val density = LocalDensity.current.density
    val view = LocalView.current
    val coordsRef = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val isActive = controller.isDragging && controller.activeGroupId == groupId

    DisposableEffect(controller, groupId) {
        onDispose { controller.unregisterScrollViewport(groupId, coordsRef[0]) }
    }

    LaunchedEffect(controller, groupId, isActive, listState) {
        if (!isActive) return@LaunchedEffect
        val edgeZone = 68f * density
        val maxSpeedPxPerSec = 680f * density
        val sidePad = 56f * density
        var lastNs = withFrameNanos { it }
        while (controller.isDragging && controller.activeGroupId == groupId) {
            val nowNs = withFrameNanos { it }
            val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.032f)
            lastNs = nowNs

            val c = coordsRef[0]?.takeIf { it.isAttached } ?: continue
            val rect = c.unclippedRootRect()
            if (rect.height < edgeZone * 1.4f) continue
            val px = controller.pointerRootX
            val py = controller.pointerRootY
            if (px < rect.left - sidePad || px > rect.right + sidePad) continue

            val velocity = when {
                py > rect.bottom - edgeZone && listState.canScrollForward -> {
                    val depth = ((py - (rect.bottom - edgeZone)) / edgeZone).coerceIn(0f, 1.45f)
                    maxSpeedPxPerSec * (0.24f + 0.76f * depth * depth).coerceAtMost(1.45f)
                }
                py < rect.top + edgeZone && listState.canScrollBackward -> {
                    val depth = (((rect.top + edgeZone) - py) / edgeZone).coerceIn(0f, 1.45f)
                    -maxSpeedPxPerSec * (0.24f + 0.76f * depth * depth).coerceAtMost(1.45f)
                }
                else -> 0f
            }
            if (abs(velocity) > 0.5f) {
                val moved = listState.scrollBy(velocity * dt)
                if (abs(moved) > 0.1f && controller.recheckHover()) {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            }
        }
    }

    onGloballyPositioned { coords ->
        coordsRef[0] = coords
        if (coords.isAttached) controller.registerScrollViewport(groupId, coords)
    }
}

/**
 * Subtle anchored directional jelly skew for floating menus & panels:
 * - Top edge stays anchored while the body gently skews toward the finger.
 * - Snaps back crisply via spring on release with zero recompositions.
 */
fun Modifier.jellySkew(
    groupId: String,
    strength: Float = 1f,
    pivotY: Float = 0f,
    trackContainerBounds: Boolean = true,
): Modifier = composed {
    val controller = LocalHoldDragMenu.current ?: return@composed this
    val springState = remember(controller, groupId) { controller.springFor(groupId) }
    springState.strength = strength
    springState.pivotY = pivotY
    val isActive = controller.isDragging && controller.activeGroupId == groupId
    val targetX = if (isActive) controller.pullX else 0f
    val targetY = if (isActive) controller.pullY else 0f

    if (trackContainerBounds) {
        DisposableEffect(controller, groupId) {
            onDispose { controller.unregisterContainer(groupId) }
        }
    }

    LaunchedEffect(springState, isActive, targetX, targetY) {
        if (isActive) {
            springState.animX.snapTo(targetX)
            springState.animY.snapTo(targetY)
        } else {
            launch { springState.animX.animateTo(0f, spring(dampingRatio = 0.52f, stiffness = 460f)) }
            launch { springState.animY.animateTo(0f, spring(dampingRatio = 0.52f, stiffness = 460f)) }
        }
    }

    this
        .then(
            if (trackContainerBounds) {
                Modifier.onGloballyPositioned { coords ->
                    if (coords.isAttached) controller.registerContainer(groupId, coords)
                }
            } else {
                Modifier
            },
        )
        .drawWithContent {
            val t = computeJellyTransform(
                px = springState.animX.value,
                py = springState.animY.value,
                density = density,
                strength = strength,
                pivotY = pivotY,
            )
            if (!t.active) {
                drawContent()
                return@drawWithContent
            }

            val pivX = size.width * t.pivFracX
            val pivY = size.height * t.pivFracY

            val canvas = drawContext.canvas.nativeCanvas
            val saveCount = canvas.save()
            try {
                canvas.translate(pivX + t.tx, pivY + t.ty)
                canvas.scale(t.sx, t.sy)
                canvas.translate(-pivX, -pivY)
                drawContent()
            } finally {
                canvas.restoreToCount(saveCount)
            }
        }
}

/**
 * Subtle directional jelly skew scoped strictly to the single held trigger button [triggerId]
 * so neighboring toolbar icons remain completely stationary.
 */
fun Modifier.jellyButton(triggerId: String): Modifier = composed {
    val controller = LocalHoldDragMenu.current ?: return@composed this
    val density = LocalDensity.current.density
    val animX = remember(triggerId) { Animatable(0f) }
    val animY = remember(triggerId) { Animatable(0f) }
    val isActive = controller.isDragging && controller.activeTriggerId == triggerId
    val targetX = if (isActive) controller.pullX else 0f
    val targetY = if (isActive) controller.pullY else 0f

    LaunchedEffect(isActive, targetX, targetY) {
        if (isActive) {
            animX.snapTo(targetX)
            animY.snapTo(targetY)
        } else {
            launch { animX.animateTo(0f, spring(dampingRatio = 0.54f, stiffness = 500f)) }
            launch { animY.animateTo(0f, spring(dampingRatio = 0.54f, stiffness = 500f)) }
        }
    }

    drawWithContent {
        val px = animX.value
        val py = animY.value
        if (abs(px) < 0.25f && abs(py) < 0.25f) {
            drawContent()
            return@drawWithContent
        }
        val nx = tanh(px / (135f * density))
        val ny = tanh(py / (135f * density))
        val skewX = nx * 0.032f
        val sx = (1f + abs(nx) * 0.018f - ny * 0.010f).coerceIn(0.975f, 1.028f)
        val sy = (1f + ny * 0.026f - abs(nx) * 0.010f).coerceIn(0.975f, 1.032f)
        val pivX = size.width * 0.5f
        val pivY = size.height * 0.5f

        val canvas = drawContext.canvas.nativeCanvas
        val saveCount = canvas.save()
        try {
            canvas.translate(pivX + nx * 1.4f * density, pivY + ny * 1.4f * density)
            canvas.skew(skewX, 0f)
            canvas.scale(sx, sy)
            canvas.translate(-pivX, -pivY)
            drawContent()
        } finally {
            canvas.restoreToCount(saveCount)
        }
    }
}

/**
 * Unified tap + hold-drag-release trigger:
 * - Quick tap: invokes [onTap] (menu/panel opens and stays open).
 * - Hold (~145ms when [onStationaryHold] is null) or drag past touch slop:
 *   invokes [onDragOpen] and streams live root coordinates to [HoldDragMenuController].
 * - Release after hold/drag: executes the hovered item (if any) AND automatically closes
 *   the menu/panel via [onDragDismiss] (unless the item specifies `closeOnCommit = false`).
 */
fun Modifier.holdDragTrigger(
    triggerId: String,
    groupId: String,
    enabled: Boolean = true,
    onTap: () -> Unit,
    onDragOpen: (() -> Unit)? = null,
    onDragDismiss: (() -> Unit)? = null,
    onStationaryHold: (() -> Unit)? = null,
): Modifier = composed {
    val controller = LocalHoldDragMenu.current
    val view = LocalView.current
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    val coordsRef = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val tapState by rememberUpdatedState(onTap)
    val openState by rememberUpdatedState(onDragOpen)
    val dismissState by rememberUpdatedState(onDragDismiss)
    val holdState by rememberUpdatedState(onStationaryHold)

    onGloballyPositioned { coordsRef[0] = it }
        .pointerInput(enabled, triggerId, groupId, controller) {
            if (!enabled) return@pointerInput
            val slop = viewConfiguration.touchSlop
            val hitPadX = 10f * density
            val hitPadY = 2.5f * density

            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()

                fun toRoot(local: Offset): Offset {
                    val c = coordsRef[0]?.takeIf { it.isAttached }
                    return c?.localToRoot(local) ?: local
                }

                val startRoot = toRoot(down.position)
                var lastRoot = startRoot
                var dragMenuActive = false
                var stationaryHoldFired = false

                fun activateDrag(curRoot: Offset) {
                    if (dragMenuActive) return
                    dragMenuActive = true
                    openState?.invoke()
                    controller?.begin(triggerId, groupId, startRoot, curRoot, hitPadX, hitPadY)
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }

                val holdTimer = scope.launch {
                    if (holdState != null) {
                        delay(viewConfiguration.longPressTimeoutMillis)
                        if (!dragMenuActive) {
                            stationaryHoldFired = true
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            holdState?.invoke()
                        }
                    } else if (openState != null) {
                        delay(145L)
                        if (!dragMenuActive) {
                            activateDrag(lastRoot)
                        }
                    }
                }

                var cancelled = false
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        val curRoot = toRoot(change.position)
                        lastRoot = curRoot
                        val dist = (change.position - down.position).getDistance()

                        if (!change.pressed) {
                            change.consume()
                            break
                        }

                        if (!dragMenuActive && !stationaryHoldFired && dist > slop) {
                            holdTimer.cancel()
                            activateDrag(curRoot)
                        }
                        if (dragMenuActive) {
                            change.consume()
                            val changedHover = controller?.update(curRoot, hitPadX, hitPadY) == true
                            if (changedHover) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            }
                        }
                    }
                } catch (_: Throwable) {
                    cancelled = true
                } finally {
                    holdTimer.cancel()
                }

                if (dragMenuActive) {
                    val res = controller?.end(
                        commit = !cancelled,
                        liftRootPos = lastRoot,
                        hitPadX = hitPadX,
                        hitPadY = hitPadY,
                    )
                    if (res?.selected == true) {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    if (!cancelled && (res == null || res.shouldDismiss)) {
                        dismissState?.invoke()
                    }
                } else if (!stationaryHoldFired && !cancelled) {
                    tapState()
                }
            }
        }
}
