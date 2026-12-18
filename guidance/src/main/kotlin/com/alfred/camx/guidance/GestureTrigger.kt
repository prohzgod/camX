package com.alfred.camx.guidance

import com.alfred.camx.analysis.PoseJoint

/** Một cổ tay giơ cao hơn mắt. Tọa độ của ảnh đã xoay cho người đứng thẳng. */
fun Person.handRaised(): Boolean {
    if (!sees(PoseJoint.LEFT_EYE, PoseJoint.RIGHT_EYE)) return false
    val eyes = minOf(y(PoseJoint.LEFT_EYE), y(PoseJoint.RIGHT_EYE))
    return listOf(PoseJoint.LEFT_WRIST, PoseJoint.RIGHT_WRIST).any { wrist ->
        sees(wrist) && y(wrist) < eyes - torso * RAISED_ABOVE_EYES
    }
}

private const val RAISED_ABOVE_EYES = 0.15f

/** Giơ tay giữ một lúc thì báo một lần, rồi nghỉ để không chụp liên tục khi người ta quên hạ tay. */
class GestureTrigger {
    private var raisedSinceNanos: Long? = null
    private var readyAtNanos = Long.MIN_VALUE

    /** Trả về true đúng một lần cho mỗi lần giơ tay. */
    fun update(raised: Boolean, nowNanos: Long): Boolean {
        if (!raised) {
            raisedSinceNanos = null
            return false
        }
        if (nowNanos < readyAtNanos) return false
        val since = raisedSinceNanos ?: nowNanos.also { raisedSinceNanos = it }
        if (nowNanos - since < HOLD_NANOS) return false
        raisedSinceNanos = null
        readyAtNanos = nowNanos + REST_NANOS
        return true
    }

    private companion object {
        const val HOLD_NANOS = 600_000_000L
        const val REST_NANOS = 6_000_000_000L
    }
}
