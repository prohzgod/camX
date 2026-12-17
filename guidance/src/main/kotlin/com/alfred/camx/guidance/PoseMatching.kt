package com.alfred.camx.guidance

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2

/** Hai đoạn xương lệch nhau bao nhiêu radian, 0..π. */
internal fun angleBetween(a: Vec, b: Vec): Float {
    val difference = abs(atan2(a.y, a.x) - atan2(b.y, b.x))
    return if (difference > PI) (2 * PI).toFloat() - difference else difference
}

/**
 * Mỗi phần của [current] lệch [goal] bao nhiêu, tính gần như radian. Chỉ xét phần nhìn thấy được.
 *
 * So góc chứ không so vị trí, nên người cao thấp khác nhau vẫn khớp được cùng một dáng.
 */
fun misfit(current: Figure, goal: Figure): Map<BodyPart, Float> = current.parts.associateWith { part ->
    val side = part.side
    when {
        part == BodyPart.TORSO ->
            boneMisfit(current.shoulders, goal.shoulders) + turnMisfit(current, goal)
        part == BodyPart.HEAD ->
            boneMisfit(current.face - current.shoulders, goal.face - goal.shoulders)
        side == null -> 0f
        part.isArm -> limbMisfit(current[side], goal[side]) { Triple(it.shoulder, it.elbow, it.wrist) }
        else -> limbMisfit(current[side], goal[side]) { Triple(it.hip, it.knee, it.ankle) }
    }
}

/** Quay ngược chiều là lệch lớn nhất, phải sửa trước rồi mới nói tới tay chân. */
private fun turnMisfit(current: Figure, goal: Figure): Float =
    if (current.fromBehind != goal.fromBehind) TURNED_AWAY else 0.8f * abs(current.shoulderWidth - goal.shoulderWidth)

private const val TURNED_AWAY = 4f

private fun limbMisfit(current: SideJoints, goal: SideJoints, joints: (SideJoints) -> Triple<Vec, Vec, Vec>): Float {
    val (top, bend, end) = joints(current)
    val (goalTop, goalBend, goalEnd) = joints(goal)
    return maxOf(boneMisfit(bend - top, goalBend - goalTop), boneMisfit(end - bend, goalEnd - goalBend))
}

/** Đoạn xương chĩa về phía máy thì trong ảnh rất ngắn, góc của nó không còn ý nghĩa nên tính nhẹ đi. */
private fun boneMisfit(current: Vec, goal: Vec): Float =
    angleBetween(current, goal) * minOf(1f, goal.length / 0.35f)

/** Phần nào sai thì ảnh hưởng tới dáng nhiều hơn. */
internal val BodyPart.weight: Float
    get() = when (this) {
        BodyPart.TORSO -> 1f
        BodyPart.HEAD -> 0.5f
        BodyPart.LEFT_ARM, BodyPart.RIGHT_ARM -> 1.2f
        BodyPart.LEFT_LEG, BodyPart.RIGHT_LEG -> 1f
    }

/** Khoảng cách trung bình giữa các khớp, tính theo chiều dài thân. */
internal fun distance(a: Figure, b: Figure, withLegs: Boolean): Float {
    var sum = 0.5f * (a.face - b.face).length
    var weights = 0.5f
    fun add(weight: Float, from: Vec, to: Vec) {
        sum += weight * (from - to).length
        weights += weight
    }
    for (side in Side.entries) {
        val (from, to) = a[side] to b[side]
        add(0.5f, from.shoulder, to.shoulder)
        add(1f, from.elbow, to.elbow)
        add(1.2f, from.wrist, to.wrist)
        if (withLegs) {
            add(0.5f, from.hip, to.hip)
            add(1f, from.knee, to.knee)
            add(1f, from.ankle, to.ankle)
        }
    }
    return sum / weights
}

/**
 * Xếp dáng cho người đang đứng như [current]: đẹp, dễ chuyển sang, và mỗi nhóm [GROUP_SIZE] dáng liền nhau
 * phải khác nhau rõ. Mỗi dáng được lật trái phải nếu như vậy gần tư thế hiện tại hơn.
 *
 * @param favorites id của các dáng người dùng thích, được ưu tiên hơn.
 */
fun rankPoses(library: List<ModelPose>, current: Figure, favorites: Set<String> = emptySet()): List<ModelPose> {
    // Không thấy chân thì chỉ so nửa người trên, và dáng đứng hợp với cả ảnh nửa người.
    val posture = current.posture() ?: Posture.STANDING
    val withLegs = current.seesLegs
    val remaining = library.filter { it.posture == posture }
        .map { pose ->
            val mirrored = pose.mirrored()
            val plain = distance(current, pose.figure, withLegs)
            val flipped = distance(current, mirrored.figure, withLegs)
            if (plain <= flipped) pose to plain else mirrored to flipped
        }
        .sortedByDescending { (pose, distance) ->
            pose.score / 100f - EFFORT_WEIGHT * distance + if (pose.id in favorites) FAVORITE_BONUS else 0f
        }
        .mapTo(mutableListOf()) { it.first }

    val ranked = mutableListOf<ModelPose>()
    while (remaining.isNotEmpty()) {
        val group = mutableListOf<ModelPose>()
        while (group.size < GROUP_SIZE && remaining.isNotEmpty()) {
            val next = remaining.firstOrNull { pose -> group.all { looksDifferent(it, pose, withLegs) } } ?: remaining.first()
            remaining.remove(next)
            group += next
        }
        ranked += group
    }
    return ranked
}

private fun looksDifferent(a: ModelPose, b: ModelPose, withLegs: Boolean): Boolean =
    distance(a.figure, b.figure, withLegs) > MIN_VARIETY &&
        distance(a.figure, b.figure.mirrored(), withLegs) > MIN_VARIETY

const val GROUP_SIZE = 3

/** Càng lớn càng ưu tiên dáng dễ chuyển sang hơn là dáng điểm cao. */
private const val EFFORT_WEIGHT = 0.9f
private const val FAVORITE_BONUS = 0.4f
private const val MIN_VARIETY = 0.3f
