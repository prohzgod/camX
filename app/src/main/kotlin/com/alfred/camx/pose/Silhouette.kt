package com.alfred.camx.pose

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import com.alfred.camx.guidance.BodyPart
import com.alfred.camx.guidance.Figure
import com.alfred.camx.guidance.Side
import com.alfred.camx.guidance.Vec
import com.alfred.camx.guidance.middle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/** Đoạn thon dần giữa hai điểm. Mọi số đo trong file này tính theo chiều dài thân. */
internal class Limb(val from: Vec, val to: Vec, val startRadius: Float, val endRadius: Float)

/** Một phần của bóng người, tô cùng một màu. */
internal sealed interface SilhouettePart {
    val part: BodyPart

    class Limbs(override val part: BodyPart, val limbs: List<Limb>) : SilhouettePart

    class Torso(val shoulders: Pair<Vec, Vec>, val waist: Pair<Vec, Vec>, val hips: Pair<Vec, Vec>) : SilhouettePart {
        override val part get() = BodyPart.TORSO
    }

    /** @param up hướng lên đỉnh đầu, dài 1. */
    class Head(val center: Vec, val up: Vec) : SilhouettePart {
        override val part get() = BodyPart.HEAD
    }
}

/**
 * Các phần của bóng người theo thứ tự vẽ, phần nằm sau vẽ trước.
 *
 * @param hiddenArms tay nằm sau thân.
 */
internal fun silhouetteOf(figure: Figure, hiddenArms: Set<Side>, withLegs: Boolean = true): List<SilhouettePart> = buildList {
    val shoulders = figure.shoulders
    val neck = figure.face - shoulders
    val up = neck * (1 / neck.length.coerceAtLeast(0.01f))
    val head = figure.face + up * 0.04f
    val look = (figure.facing * 3).coerceIn(-1f, 1f)

    fun arm(side: Side) {
        val joints = figure[side]
        val forearm = joints.wrist - joints.elbow
        val fingers = joints.wrist + forearm * (0.14f / forearm.length.coerceAtLeast(0.01f))
        add(
            SilhouettePart.Limbs(
                part = if (side == Side.LEFT) BodyPart.LEFT_ARM else BodyPart.RIGHT_ARM,
                limbs = listOf(
                    Limb(joints.shoulder, joints.elbow, 0.085f, 0.065f),
                    Limb(joints.elbow, joints.wrist, 0.065f, 0.045f),
                    Limb(joints.wrist, fingers, 0.05f, 0.035f),
                ),
            ),
        )
    }

    fun leg(side: Side) {
        val joints = figure[side]
        // Bàn chân chĩa theo hướng người quay, nhìn thẳng thì thấy ngắn lại.
        val toes = joints.ankle + Vec(look * 0.2f, 0.13f - 0.02f * abs(look))
        add(
            SilhouettePart.Limbs(
                part = if (side == Side.LEFT) BodyPart.LEFT_LEG else BodyPart.RIGHT_LEG,
                limbs = listOf(
                    Limb(joints.hip, joints.knee, 0.15f, 0.1f),
                    Limb(joints.knee, joints.ankle, 0.1f, 0.055f),
                    Limb(joints.ankle + Vec(0f, 0.04f), toes, 0.06f, 0.05f),
                ),
            ),
        )
    }

    hiddenArms.forEach(::arm)
    // Chân đặt thấp hơn trong ảnh là chân gần máy hơn.
    if (withLegs) Side.entries.sortedBy { figure[it].ankle.y }.forEach(::leg)
    add(torsoOf(figure))
    add(SilhouettePart.Limbs(BodyPart.HEAD, listOf(Limb(shoulders - up * 0.02f, head, 0.085f, 0.07f))))
    add(SilhouettePart.Head(head, headAxis(up)))
    (Side.entries - hiddenArms).forEach(::arm)
}

private fun torsoOf(figure: Figure): SilhouettePart.Torso {
    val (leftShoulder, rightShoulder) = widened(figure.left.shoulder, figure.right.shoulder)
    val (leftHip, rightHip) = widened(figure.left.hip, figure.right.hip)
    // Người vặn mạnh có thể làm vai và hông đảo chiều nhau, lúc đó phải nối chéo để hình không bị xoắn.
    val sameOrder = (leftShoulder.x - rightShoulder.x) * (leftHip.x - rightHip.x) >= 0
    val hips = if (sameOrder) leftHip to rightHip else rightHip to leftHip
    val center = figure.shoulders * (1 - WAIST)

    fun waist(shoulder: Vec, hip: Vec) = center + (shoulder + (hip - shoulder) * WAIST - center) * 0.8f
    return SilhouettePart.Torso(
        shoulders = leftShoulder to rightShoulder,
        waist = waist(leftShoulder, hips.first) to waist(rightShoulder, hips.second),
        hips = hips,
    )
}

/** Eo nằm ở đâu từ vai xuống hông. */
private const val WAIST = 0.62f

/** Người đứng nghiêng thì hai vai gần trùng nhau, nhưng thân vẫn phải có bề dày. */
private fun widened(a: Vec, b: Vec): Pair<Vec, Vec> {
    val half = maxOf(abs(a.x - b.x), 0.2f) / 2
    val direction = if (a.x == b.x) 1f else (a.x - b.x).sign
    val center = middle(a, b).x
    return Vec(center + direction * half, a.y) to Vec(center - direction * half, b.y)
}

/** Cổ nghiêng nhiều hơn đầu, nên đầu chỉ nghiêng theo một phần. */
private fun headAxis(up: Vec): Vec {
    val limit = (35 * PI / 180).toFloat()
    val lean = (atan2(up.x, -up.y) * 0.7f).coerceIn(-limit, limit)
    return Vec(sin(lean), -cos(lean))
}

/**
 * Vẽ một phần của bóng.
 *
 * @param unit chiều dài thân, tính bằng pixel.
 * @param grow nới ra mỗi phía bao nhiêu pixel, dùng để vẽ viền.
 * @param place đổi tọa độ trong [Figure] sang pixel.
 */
internal fun DrawScope.drawPart(
    part: SilhouettePart,
    color: Color,
    unit: Float,
    grow: Float,
    blendMode: BlendMode = BlendMode.SrcOver,
    place: (Vec) -> Offset,
) {
    when (part) {
        is SilhouettePart.Limbs -> for (limb in part.limbs) {
            drawLimb(
                from = place(limb.from),
                to = place(limb.to),
                startRadius = limb.startRadius * unit + grow,
                endRadius = limb.endRadius * unit + grow,
                color = color,
                blendMode = blendMode,
            )
        }
        is SilhouettePart.Torso -> {
            val path = torsoPath(part, place)
            drawPath(path, color, blendMode = blendMode)
            drawPath(path, color, style = Stroke(0.2f * unit + 2 * grow, join = StrokeJoin.Round), blendMode = blendMode)
        }
        is SilhouettePart.Head -> {
            val center = place(part.center)
            val top = place(part.center + part.up) - center
            val radius = Size(HEAD_WIDTH * unit + grow, HEAD_HEIGHT * unit + grow)
            rotate(Math.toDegrees(atan2(top.x, -top.y).toDouble()).toFloat(), center) {
                drawOval(
                    color = color,
                    topLeft = center - Offset(radius.width, radius.height),
                    size = radius * 2f,
                    blendMode = blendMode,
                )
            }
        }
    }
}

private const val HEAD_WIDTH = 0.165f
private const val HEAD_HEIGHT = 0.215f

private fun torsoPath(torso: SilhouettePart.Torso, place: (Vec) -> Offset) = Path().apply {
    fun move(to: Vec) = place(to).let { moveTo(it.x, it.y) }
    fun line(to: Vec) = place(to).let { lineTo(it.x, it.y) }
    fun curve(through: Vec, to: Vec) {
        val (control, end) = place(through) to place(to)
        quadraticTo(control.x, control.y, end.x, end.y)
    }
    move(torso.shoulders.first)
    curve(torso.waist.first, torso.hips.first)
    line(torso.hips.second)
    curve(torso.waist.second, torso.shoulders.second)
    close()
}

/** Hai hình tròn nối bằng hai tiếp tuyến. */
private fun DrawScope.drawLimb(
    from: Offset,
    to: Offset,
    startRadius: Float,
    endRadius: Float,
    color: Color,
    blendMode: BlendMode,
) {
    drawCircle(color, startRadius, from, blendMode = blendMode)
    drawCircle(color, endRadius, to, blendMode = blendMode)
    val length = (to - from).getDistance()
    if (length <= abs(startRadius - endRadius)) return
    val along = (to - from) / length
    val cosine = (startRadius - endRadius) / length
    val sine = sqrt(1 - cosine * cosine)
    val left = Offset(along.x * cosine - along.y * sine, along.y * cosine + along.x * sine)
    val right = Offset(along.x * cosine + along.y * sine, along.y * cosine - along.x * sine)
    val sides = Path().apply {
        val corners = listOf(from + left * startRadius, to + left * endRadius, to + right * endRadius, from + right * startRadius)
        moveTo(corners[0].x, corners[0].y)
        for (corner in corners.drop(1)) lineTo(corner.x, corner.y)
        close()
    }
    drawPath(sides, color, blendMode = blendMode)
}
