package com.alfred.camx.guidance

import com.alfred.camx.analysis.PoseJoint
import kotlin.math.abs

/** Mọi gợi ý đúng với [scene] lúc này, chưa xét ưu tiên. */
fun checkComposition(scene: Scene): Set<Suggestion> = buildSet {
    scene.tiltDegrees?.let { addIfNotNull(checkTilt(it)) }
    val person = scene.person ?: return@buildSet
    addIfNotNull(checkHands(person))
    addIfNotNull(checkLegs(person))
    addIfNotNull(checkHeadroom(person))
    if (!scene.staged) addIfNotNull(checkPosition(person, scene.frontCamera))
    if (isBacklit(scene, person)) add(Suggestion.BACKLIT) else addIfNotNull(checkSideLight(scene, person))
}

private fun MutableSet<Suggestion>.addIfNotNull(suggestion: Suggestion?) {
    if (suggestion != null) add(suggestion)
}

/** Dưới 2,5° mắt thường khó thấy; trên 20° thường là cố ý. */
private fun checkTilt(degrees: Float): Suggestion? = when {
    abs(degrees) !in 2.5f..20f -> null
    degrees > 0 -> Suggestion.LEANING_RIGHT
    else -> Suggestion.LEANING_LEFT
}

private fun checkHands(person: Person): Suggestion? {
    val arms = listOf(
        Triple(PoseJoint.LEFT_SHOULDER, PoseJoint.LEFT_ELBOW, PoseJoint.LEFT_WRIST),
        Triple(PoseJoint.RIGHT_SHOULDER, PoseJoint.RIGHT_ELBOW, PoseJoint.RIGHT_WRIST),
    )
    val cut = arms.any { (shoulder, elbow, wrist) ->
        person.isCutAt(elbow, parent = shoulder, margin = 0.15f) || person.isCutAt(wrist, parent = elbow, margin = 0.15f)
    }
    return if (cut) Suggestion.HANDS_CUT else null
}

private fun checkLegs(person: Person): Suggestion? {
    val legs = listOf(
        Triple(PoseJoint.LEFT_HIP, PoseJoint.LEFT_KNEE, PoseJoint.LEFT_ANKLE),
        Triple(PoseJoint.RIGHT_HIP, PoseJoint.RIGHT_KNEE, PoseJoint.RIGHT_ANKLE),
    )
    return when {
        legs.any { (hip, knee, _) -> person.isCutAt(knee, parent = hip, margin = 0.15f) } -> Suggestion.KNEES_CUT
        // Bàn chân còn ở dưới mắt cá một đoạn, nên cần chừa nhiều hơn.
        legs.any { (_, knee, ankle) -> person.isCutAt(ankle, parent = knee, margin = 0.25f) } -> Suggestion.FEET_CUT
        else -> null
    }
}

/**
 * Mép ảnh đi ngang qua khớp, trông như bị cụt. Cắt ở giữa đùi hay giữa bắp tay thì không sao.
 *
 * @param margin khoảng cách tối thiểu tới mép ảnh, tính theo chiều dài thân.
 */
private fun Person.isCutAt(joint: Int, parent: Int, margin: Float): Boolean {
    if (!sees(joint, parent) || edgeDistance(parent) <= 0) return false
    val limit = (margin * torso).coerceIn(0.02f, 0.08f)
    return edgeDistance(joint) in -limit..limit
}

private fun checkHeadroom(person: Person): Suggestion? {
    val head = person.head ?: return null
    // Ảnh cận mặt thường cố ý cắt đỉnh đầu.
    if (head.height > 0.45f) return null
    val feetInFrame = listOf(PoseJoint.LEFT_ANKLE, PoseJoint.RIGHT_ANKLE)
        .any { person.sees(it) && person.edgeDistance(it) > 0 }
    return when {
        head.top < 0.03f -> Suggestion.HEAD_AT_EDGE
        // Thấy cả người thì khoảng trống trên đầu là do đứng xa, hạ máy không giúp được gì.
        head.top > 0.33f && !feetInFrame -> Suggestion.TOO_MUCH_HEADROOM
        else -> null
    }
}

/** Người sát mép, hoặc nhìn ra mép gần nhất mà không còn khoảng trống trước mặt. */
private fun checkPosition(person: Person, frontCamera: Boolean): Suggestion? {
    if (person.shoulderWidth > 0.6f) return null
    val facing = person.head?.facing ?: 0f
    val x = person.centerX
    val needsSpaceOnLeft = x < 0.22f || (x < 0.4f && facing < -0.25f)
    val needsSpaceOnRight = x > 0.78f || (x > 0.6f && facing > 0.25f)
    return when {
        // Camera trước nhìn ngược lại người cầm máy, nên trái của ảnh là phải của họ.
        needsSpaceOnLeft -> if (frontCamera) Suggestion.TURN_RIGHT else Suggestion.TURN_LEFT
        needsSpaceOnRight -> if (frontCamera) Suggestion.TURN_LEFT else Suggestion.TURN_RIGHT
        else -> null
    }
}

/**
 * Một nửa mặt sáng gấp ba nửa kia, tức chênh hơn 1,5 stop. Chỉ xét khi mặt đủ to để chia đôi trên lưới độ sáng.
 * Gợi ý xoay mặt về phía sáng, để ánh sáng phủ đều cả hai má.
 */
private fun checkSideLight(scene: Scene, person: Person): Suggestion? {
    val head = person.head ?: return null
    if (head.height < MIN_HEAD_FOR_LIGHT) return null
    val brightness = scene.brightness ?: return null
    val left = brightness.average { x, y -> x < head.centerX && person.onFace(head, x, y) } ?: return null
    val right = brightness.average { x, y -> x >= head.centerX && person.onFace(head, x, y) } ?: return null
    val bright = maxOf(left, right)
    if (bright < 0.03f || bright < 3 * minOf(left, right)) return null
    // Màn hình camera trước lật như soi gương.
    val fromLeft = (left > right) != scene.frontCamera
    return if (fromLeft) Suggestion.LIGHT_FROM_LEFT else Suggestion.LIGHT_FROM_RIGHT
}

private const val MIN_HEAD_FOR_LIGHT = 0.12f

/**
 * Mặt tối hẳn trong khi nền sáng. Cần cả hai điều kiện, và chênh ít nhất 2 stop, để không nhầm da sẫm
 * màu trước tường sáng hoặc cảnh chụp đêm thành ngược sáng.
 */
private fun isBacklit(scene: Scene, person: Person): Boolean {
    val head = person.head ?: return false
    val brightness = scene.brightness ?: return false
    val face = brightness.average { x, y -> person.onFace(head, x, y) } ?: return false
    val background = brightness.average { x, y -> !person.covers(x, y, margin = 0.05f) } ?: return false
    return face < 0.08f && background > 0.25f && background > 4 * face
}
