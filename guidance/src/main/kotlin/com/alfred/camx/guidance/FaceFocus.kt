package com.alfred.camx.guidance

import kotlin.math.hypot

/** Vị trí mặt trên preview, 0..1. [size] là chiều cao đầu so với chiều cao ảnh. */
data class Face(val x: Float, val y: Float, val size: Float)

/**
 * Quyết định khi nào cần lấy nét lại vào mặt.
 *
 * Mỗi lần lấy nét làm ống kính dò và hình nhòe đi một nhịp, nên chỉ làm khi mặt đã dịch đáng kể hoặc
 * tới gần, lùi xa, và sau khi mặt đã đứng yên.
 */
class FaceFocus {
    sealed interface Action {
        data class Focus(val face: Face) : Action

        /** Không còn mặt, trả camera về tự động. */
        data object Release : Action
    }

    private var focused: Face? = null
    private var focusedAtNanos = 0L
    private var seenAtNanos = 0L
    private var candidate: Face? = null
    private var candidateSinceNanos = 0L

    /** Trả về null khi không cần làm gì. */
    fun update(face: Face?, nowNanos: Long): Action? {
        val current = focused
        if (face == null) {
            candidate = null
            if (current == null || nowNanos - seenAtNanos < LOST_AFTER_NANOS) return null
            focused = null
            return Action.Release
        }
        seenAtNanos = nowNanos
        if (current != null && !face.isFarFrom(current, MOVED_DISTANCE, MOVED_SCALE)) {
            candidate = null
            return null
        }

        val waiting = candidate
        if (waiting == null || face.isFarFrom(waiting, STILL_DISTANCE, STILL_SCALE)) {
            candidate = face
            candidateSinceNanos = nowNanos
            return null
        }
        val still = nowNanos - candidateSinceNanos >= STILL_FOR_NANOS
        val rested = current == null || nowNanos - focusedAtNanos >= MIN_INTERVAL_NANOS
        if (!still || !rested) return null

        focused = face
        focusedAtNanos = nowNanos
        candidate = null
        return Action.Focus(face)
    }

    /** Quên mặt cũ, ví dụ khi người dùng vừa tự chọn điểm lấy nét. */
    fun reset() {
        focused = null
        candidate = null
    }

    private fun Face.isFarFrom(other: Face, distance: Float, scale: Float): Boolean =
        hypot(x - other.x, y - other.y) > distance || size > other.size * scale || size * scale < other.size

    private companion object {
        const val MOVED_DISTANCE = 0.12f
        const val MOVED_SCALE = 1.25f
        const val STILL_DISTANCE = 0.04f
        const val STILL_SCALE = 1.1f
        const val STILL_FOR_NANOS = 300_000_000L
        const val MIN_INTERVAL_NANOS = 2_000_000_000L
        const val LOST_AFTER_NANOS = 1_500_000_000L
    }
}
