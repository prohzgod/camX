package com.alfred.camx.guidance

import kotlin.math.abs
import kotlin.math.sign

/** Việc cần làm. Mỗi việc là một câu, phần lớn cần biết thêm bên trái hay bên phải. */
enum class PoseAction {
    LEAN,
    TURN,
    FACE_CAMERA,
    TURN_BACK,
    TILT_HEAD,
    LIFT_HEAD,
    RAISE_HAND,
    HAND_TO_FACE,
    HAND_ON_HIP,
    HOLD_ELBOW,
    HAND_AWAY,
    ARM_OUT,
    RELAX_ARM,
    BEND_ARM_UP,
    BEND_ARM_ACROSS,
    CROSS_LEG,
    BEND_KNEE,
    STRAIGHTEN_LEG,
    TUCK_LEG,
    EXTEND_LEG,
}

/** @param side tay, chân hay hướng theo người được chụp. Null khi câu không cần. */
data class PoseTip(val part: BodyPart, val action: PoseAction, val side: Side? = null)

/**
 * @param tip việc lệch nhiều nhất, null khi đã khớp.
 * @param match 0..1, chỉ bằng 1 khi mọi phần đã khớp.
 */
data class PoseProgress(val tip: PoseTip?, val match: Float) {
    val matched: Boolean get() = tip == null
}

/** Dẫn người mẫu từ tư thế hiện tại sang một dáng, mỗi lúc nhắc một việc. */
class PoseCoach {
    private var goal: ModelPose? = null
    private val settled = mutableSetOf<BodyPart>()
    private var focus: BodyPart? = null
    private var focusSinceNanos = 0L
    private var last: PoseProgress? = null
    private var lastSeenNanos = 0L

    /** Null khi không thấy đủ người để so. */
    fun update(current: Figure?, goal: ModelPose, nowNanos: Long): PoseProgress? {
        if (goal !== this.goal) {
            this.goal = goal
            settled.clear()
            focus = null
            last = null
        }
        // Chỉ thấy thân và đầu thì chưa đủ để nói là đã khớp dáng.
        if (current == null || current.parts.none(BodyPart::isArm)) return last.takeIf { nowNanos - lastSeenNanos < GRACE_NANOS }
        lastSeenNanos = nowNanos
        val errors = misfit(current, goal.figure)
        for ((part, error) in errors) {
            // Hai ngưỡng khác nhau, để tay run nhẹ không làm câu nhắc bật tắt liên tục.
            if (error <= SETTLED_BELOW) settled += part else if (error > UNSETTLED_ABOVE) settled -= part
        }
        val open = errors.filterKeys { it !in settled }
        val part = chooseFocus(open, nowNanos)
        return PoseProgress(
            tip = part?.let { advise(it, current, goal) },
            match = if (part == null) 1f else closeness(errors),
        ).also { last = it }
    }

    private fun chooseFocus(open: Map<BodyPart, Float>, nowNanos: Long): BodyPart? {
        val worst = open.maxByOrNull { (part, error) -> part.weight * error }?.key
        val current = focus?.takeIf { it in open }
        val keep = current != null && worst != null &&
            (nowNanos - focusSinceNanos < MIN_SHOWN_NANOS || open.getValue(worst) < SWITCH_RATIO * open.getValue(current))
        if (!keep && worst != focus) {
            focus = worst
            focusSinceNanos = nowNanos
        }
        return focus
    }

    private fun closeness(errors: Map<BodyPart, Float>): Float {
        var sum = 0f
        var weights = 0f
        for ((part, error) in errors) {
            sum += part.weight * if (part in settled) 1f else (1 - (error - SETTLED_BELOW) / WORST).coerceIn(0f, 1f)
            weights += part.weight
        }
        return (sum / weights).coerceAtMost(0.97f)
    }

    private companion object {
        /** Khoảng 17 độ. Chặt hơn thì người mẫu chỉnh mãi không xong, mà mắt thường khó thấy khác. */
        const val SETTLED_BELOW = 0.3f
        const val UNSETTLED_ABOVE = 0.42f
        const val WORST = 1.2f

        /** Đang nhắc một việc thì giữ đủ lâu để kịp nghe và làm, trừ khi việc đó đã xong. */
        const val MIN_SHOWN_NANOS = 2_500_000_000L
        const val SWITCH_RATIO = 1.5f
        const val GRACE_NANOS = 500_000_000L
    }
}

/** Câu nhắc để đưa [part] từ [current] về đúng [goal]. */
internal fun advise(part: BodyPart, current: Figure, goal: ModelPose): PoseTip {
    val figure = goal.figure
    val side = part.side
    return when {
        part == BodyPart.TORSO -> adviseTorso(current, figure)
        part == BodyPart.HEAD || side == null -> adviseHead(current, figure)
        part.isArm -> adviseArm(part, side, figure)
        else -> adviseLeg(part, side, figure, seated = goal.posture != Posture.STANDING)
    }
}

/** Người nhìn về phía máy thì bên phải của ảnh là bên trái của họ. Quay lưng thì ngược lại. */
private fun Figure.sideTowards(x: Float): Side = if ((x > 0) != fromBehind) Side.LEFT else Side.RIGHT

private fun adviseTorso(current: Figure, goal: Figure): PoseTip {
    val lean = goal.shoulders.x - current.shoulders.x
    val width = goal.shoulderWidth - current.shoulderWidth
    return when {
        goal.fromBehind && !current.fromBehind -> PoseTip(BodyPart.TORSO, PoseAction.TURN_BACK)
        current.fromBehind && !goal.fromBehind -> PoseTip(BodyPart.TORSO, PoseAction.FACE_CAMERA)
        abs(lean) > abs(width) -> PoseTip(BodyPart.TORSO, PoseAction.LEAN, goal.sideTowards(lean))
        width < 0 -> PoseTip(BodyPart.TORSO, PoseAction.TURN, goal.sideTowards(goal.facing))
        // Vai cần mở rộng ra: quay thẳng vào máy, hoặc quay lưng hẳn lại.
        else -> PoseTip(BodyPart.TORSO, if (goal.fromBehind) PoseAction.TURN_BACK else PoseAction.FACE_CAMERA)
    }
}

private fun adviseHead(current: Figure, goal: Figure): PoseTip {
    val shift = (goal.face - goal.shoulders).x - (current.face - current.shoulders).x
    return if (abs(shift) > 0.05f) {
        PoseTip(BodyPart.HEAD, PoseAction.TILT_HEAD, goal.sideTowards(shift))
    } else {
        PoseTip(BodyPart.HEAD, PoseAction.LIFT_HEAD)
    }
}

private fun adviseArm(part: BodyPart, side: Side, goal: Figure): PoseTip {
    val arm = goal[side]
    val wrist = arm.wrist
    val bend = angleBetween(arm.elbow - arm.shoulder, wrist - arm.elbow)
    val outward = (arm.shoulder.x - goal.shoulders.x).sign
    val elbowSticksOut = (arm.elbow.x - wrist.x) * outward > 0.08f
    // Bàn tay vươn ra khỏi vai bao xa, về phía ngoài người.
    val reach = (wrist.x - arm.shoulder.x) * outward
    val wristOnOwnSide = (wrist.x - goal.shoulders.x) * outward > -0.02f
    val action = when {
        wrist.y < goal.face.y - 0.22f -> PoseAction.RAISE_HAND
        (wrist - goal.face).length < 0.5f -> PoseAction.HAND_TO_FACE
        bend > 0.5f && elbowSticksOut && wristOnOwnSide && wrist.y in -0.62f..0.3f -> PoseAction.HAND_ON_HIP
        (wrist - goal[side.other].elbow).length < 0.35f -> PoseAction.HOLD_ELBOW
        reach > 0.4f && abs(wrist.y - arm.shoulder.y) < 0.3f && bend < 0.9f -> PoseAction.ARM_OUT
        reach > 0.4f && bend < 0.6f -> PoseAction.HAND_AWAY
        bend < 0.45f && wrist.y > -0.25f -> PoseAction.RELAX_ARM
        wrist.y < goal.shoulders.y + 0.25f -> PoseAction.BEND_ARM_UP
        else -> PoseAction.BEND_ARM_ACROSS
    }
    return PoseTip(part, action, side)
}

private fun adviseLeg(part: BodyPart, side: Side, goal: Figure, seated: Boolean): PoseTip {
    fun bend(leg: SideJoints) = angleBetween(leg.knee - leg.hip, leg.ankle - leg.knee)
    val leg = goal[side]
    val other = goal[side.other]
    val bend = bend(leg)
    if (seated) return PoseTip(part, if (bend > 1.2f) PoseAction.TUCK_LEG else PoseAction.EXTEND_LEG, side)
    val outward = (leg.hip.x - other.hip.x).sign
    val crossed = (leg.ankle.x - other.ankle.x) * outward < -0.05f
    // Chân chùng hơn là chân bắt chéo, chân kia là chân trụ.
    val looser = bend >= bend(other)
    val action = when {
        crossed && looser -> PoseAction.CROSS_LEG
        bend > 0.2f && looser -> PoseAction.BEND_KNEE
        else -> PoseAction.STRAIGHTEN_LEG
    }
    return PoseTip(part, action, side)
}
