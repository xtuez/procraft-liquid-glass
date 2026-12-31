package io.github.artcraftandroid.procraft.ui

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

private const val DEFAULT_CORNER_SMOOTHING = 0.65f

/**
 * Apple/Figma-style continuous corner shape: straight edges stay completely flat while
 * only the corner transitions curve gradually with exact G2 curvature continuity.
 */
class SmoothRoundedCornerShape(
    topStart: CornerSize,
    topEnd: CornerSize,
    bottomEnd: CornerSize,
    bottomStart: CornerSize,
    val smoothing: Float = DEFAULT_CORNER_SMOOTHING,
) : CornerBasedShape(
    topStart = topStart,
    topEnd = topEnd,
    bottomEnd = bottomEnd,
    bottomStart = bottomStart,
) {
    override fun createOutline(
        size: Size,
        topStart: Float,
        topEnd: Float,
        bottomEnd: Float,
        bottomStart: Float,
        layoutDirection: LayoutDirection,
    ): Outline {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return Outline.Rectangle(size.toRect())
        if (topStart + topEnd + bottomEnd + bottomStart == 0f) {
            return Outline.Rectangle(size.toRect())
        }

        val rawTL = if (layoutDirection == LayoutDirection.Ltr) topStart else topEnd
        val rawTR = if (layoutDirection == LayoutDirection.Ltr) topEnd else topStart
        val rawBR = if (layoutDirection == LayoutDirection.Ltr) bottomEnd else bottomStart
        val rawBL = if (layoutDirection == LayoutDirection.Ltr) bottomStart else bottomEnd

        var scale = 1f
        if (rawTL + rawTR > w && rawTL + rawTR > 0f) scale = minOf(scale, w / (rawTL + rawTR))
        if (rawBL + rawBR > w && rawBL + rawBR > 0f) scale = minOf(scale, w / (rawBL + rawBR))
        if (rawTL + rawBL > h && rawTL + rawBL > 0f) scale = minOf(scale, h / (rawTL + rawBL))
        if (rawTR + rawBR > h && rawTR + rawBR > 0f) scale = minOf(scale, h / (rawTR + rawBR))

        val rTL = (rawTL * scale).coerceAtLeast(0f)
        val rTR = (rawTR * scale).coerceAtLeast(0f)
        val rBR = (rawBR * scale).coerceAtLeast(0f)
        val rBL = (rawBL * scale).coerceAtLeast(0f)

        val topRoomTL = if (rTL + rTR > 0f) w * (rTL / (rTL + rTR)) else w * 0.5f
        val topRoomTR = w - topRoomTL
        val botRoomBL = if (rBL + rBR > 0f) w * (rBL / (rBL + rBR)) else w * 0.5f
        val botRoomBR = w - botRoomBL
        val leftRoomTL = if (rTL + rBL > 0f) h * (rTL / (rTL + rBL)) else h * 0.5f
        val leftRoomBL = h - leftRoomTL
        val rightRoomTR = if (rTR + rBR > 0f) h * (rTR / (rTR + rBR)) else h * 0.5f
        val rightRoomBR = h - rightRoomTR

        val sClamp = smoothing.coerceIn(0f, 1f)
        val maxPTL = minOf(topRoomTL, leftRoomTL)
        val maxPTR = minOf(topRoomTR, rightRoomTR)
        val maxPBR = minOf(botRoomBR, rightRoomBR)
        val maxPBL = minOf(botRoomBL, leftRoomBL)

        val sTL = if (rTL > 0.5f) ((maxPTL / rTL) - 1f).coerceIn(0f, sClamp) else 0f
        val sTR = if (rTR > 0.5f) ((maxPTR / rTR) - 1f).coerceIn(0f, sClamp) else 0f
        val sBR = if (rBR > 0.5f) ((maxPBR / rBR) - 1f).coerceIn(0f, sClamp) else 0f
        val sBL = if (rBL > 0.5f) ((maxPBL / rBL) - 1f).coerceIn(0f, sClamp) else 0f

        // Fast hardware path for full pills, circles, or unsmoothed shapes
        if (sTL <= 0.002f && sTR <= 0.002f && sBR <= 0.002f && sBL <= 0.002f) {
            return Outline.Rounded(
                RoundRect(
                    left = 0f,
                    top = 0f,
                    right = w,
                    bottom = h,
                    topLeftCornerRadius = CornerRadius(rTL),
                    topRightCornerRadius = CornerRadius(rTR),
                    bottomRightCornerRadius = CornerRadius(rBR),
                    bottomLeftCornerRadius = CornerRadius(rBL),
                ),
            )
        }

        val pTL = rTL * (1f + sTL)
        val pTR = rTR * (1f + sTR)
        val pBR = rBR * (1f + sBR)
        val pBL = rBL * (1f + sBL)

        val path = Path().apply {
            moveTo(pTL, 0f)
            lineTo(w - pTR, 0f)
            addContinuousCorner(this, rTR, sTR, pTR, w, 0f, 0)
            lineTo(w, h - pBR)
            addContinuousCorner(this, rBR, sBR, pBR, w, h, 1)
            lineTo(pBL, h)
            addContinuousCorner(this, rBL, sBL, pBL, 0f, h, 2)
            lineTo(0f, pTL)
            addContinuousCorner(this, rTL, sTL, pTL, 0f, 0f, 3)
            close()
        }
        return Outline.Generic(path)
    }

    override fun copy(
        topStart: CornerSize,
        topEnd: CornerSize,
        bottomEnd: CornerSize,
        bottomStart: CornerSize,
    ): SmoothRoundedCornerShape = SmoothRoundedCornerShape(
        topStart = topStart,
        topEnd = topEnd,
        bottomEnd = bottomEnd,
        bottomStart = bottomStart,
        smoothing = smoothing,
    )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SmoothRoundedCornerShape) return false
        return topStart == other.topStart &&
            topEnd == other.topEnd &&
            bottomEnd == other.bottomEnd &&
            bottomStart == other.bottomStart &&
            smoothing == other.smoothing
    }

    override fun hashCode(): Int {
        var result = topStart.hashCode()
        result = 31 * result + topEnd.hashCode()
        result = 31 * result + bottomEnd.hashCode()
        result = 31 * result + bottomStart.hashCode()
        result = 31 * result + smoothing.hashCode()
        return result
    }
}

private fun addContinuousCorner(
    path: Path,
    r: Float,
    s: Float,
    p: Float,
    vx: Float,
    vy: Float,
    quadrant: Int,
) {
    if (r <= 0.5f) {
        path.lineTo(vx, vy)
        return
    }
    fun mx(u: Float, v: Float): Float = when (quadrant) {
        0 -> vx + u
        1 -> vx - v
        2 -> vx - u
        else -> vx + v
    }
    fun my(u: Float, v: Float): Float = when (quadrant) {
        0 -> vy + v
        1 -> vy + u
        2 -> vy - v
        else -> vy - u
    }
    if (s <= 0.002f) {
        val m = r * 0.55228475f
        path.cubicTo(
            mx(-r + m, 0f), my(-r + m, 0f),
            mx(0f, r - m), my(0f, r - m),
            mx(0f, r), my(0f, r),
        )
        return
    }

    val alpha = (Math.PI * 0.25) * s.toDouble()
    val halfA = alpha * 0.5
    val sinA = sin(alpha).toFloat()
    val cosA = cos(alpha).toFloat()
    val tanHalfA = tan(halfA).toFloat()
    val sinHalfA = sin(halfA).toFloat()
    val cosHalfA = cos(halfA).toFloat()

    val b = r * tanHalfA
    val d = r * (s + tanHalfA)
    val lenL = (0.75f * r * sinHalfA / (cosHalfA * cosHalfA * cosHalfA)).coerceIn(0f, d)
    val a = d - lenL

    val bx = -r + r * sinA
    val by = r - r * cosA
    val bpx = -r + r * cosA
    val bpy = r - r * sinA

    val beta = (Math.PI * 0.5) - 2.0 * alpha
    val m = (r * (4.0 / 3.0) * tan(beta * 0.25)).toFloat()

    // Segment 1: smooth G2 lead-in from flat edge (-p, 0) to arc start B
    path.cubicTo(
        mx(-p + a, 0f), my(-p + a, 0f),
        mx(-r + b, 0f), my(-r + b, 0f),
        mx(bx, by), my(bx, by),
    )
    // Segment 2: circular arc from B to B'
    path.cubicTo(
        mx(bx + m * cosA, by + m * sinA), my(bx + m * cosA, by + m * sinA),
        mx(bpx - m * sinA, bpy - m * cosA), my(bpx - m * sinA, bpy - m * cosA),
        mx(bpx, bpy), my(bpx, bpy),
    )
    // Segment 3: smooth G2 lead-out from arc end B' to flat edge (0, p)
    path.cubicTo(
        mx(0f, r - b), my(0f, r - b),
        mx(0f, p - a), my(0f, p - a),
        mx(0f, p), my(0f, p),
    )
}

fun SmoothRoundedCornerShape(corner: CornerSize): SmoothRoundedCornerShape =
    SmoothRoundedCornerShape(corner, corner, corner, corner)

fun SmoothRoundedCornerShape(size: Dp): SmoothRoundedCornerShape =
    SmoothRoundedCornerShape(CornerSize(size))

fun SmoothRoundedCornerShape(size: Float): SmoothRoundedCornerShape =
    SmoothRoundedCornerShape(CornerSize(size))

fun SmoothRoundedCornerShape(percent: Int): SmoothRoundedCornerShape =
    SmoothRoundedCornerShape(CornerSize(percent))

fun SmoothRoundedCornerShape(
    topStart: Dp = 0.dp,
    topEnd: Dp = 0.dp,
    bottomEnd: Dp = 0.dp,
    bottomStart: Dp = 0.dp,
): SmoothRoundedCornerShape = SmoothRoundedCornerShape(
    topStart = CornerSize(topStart),
    topEnd = CornerSize(topEnd),
    bottomEnd = CornerSize(bottomEnd),
    bottomStart = CornerSize(bottomStart),
)

fun SmoothRoundedCornerShape(
    topStart: Float = 0f,
    topEnd: Float = 0f,
    bottomEnd: Float = 0f,
    bottomStart: Float = 0f,
): SmoothRoundedCornerShape = SmoothRoundedCornerShape(
    topStart = CornerSize(topStart),
    topEnd = CornerSize(topEnd),
    bottomEnd = CornerSize(bottomEnd),
    bottomStart = CornerSize(bottomStart),
)

fun SmoothRoundedCornerShape(
    topStartPercent: Int = 0,
    topEndPercent: Int = 0,
    bottomEndPercent: Int = 0,
    bottomStartPercent: Int = 0,
): SmoothRoundedCornerShape = SmoothRoundedCornerShape(
    topStart = CornerSize(topStartPercent),
    topEnd = CornerSize(topEndPercent),
    bottomEnd = CornerSize(bottomEndPercent),
    bottomStart = CornerSize(bottomStartPercent),
)
