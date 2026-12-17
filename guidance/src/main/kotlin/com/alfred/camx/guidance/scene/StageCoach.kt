package com.alfred.camx.guidance.scene

import kotlin.math.abs

/** Hướng người mẫu cần dịch, theo trái phải của ảnh. */
enum class StageMove { LEFT, RIGHT }

/**
 * Chỗ người mẫu nên đứng để hợp với bố cục của cảnh.
 *
 * @param x vị trí theo chiều ngang của ảnh, 0..1.
 * @param byHead [x] dành cho đầu. Nếu không thì dành cho hông, tức là giữa người.
 * @param move null khi đã đứng đúng chỗ, hoặc khi chưa thấy người.
 * @param ready người mẫu đang đứng đúng chỗ.
 */
data class StageAdvice(
    val kind: CompositionKind,
    val x: Float,
    val byHead: Boolean,
    val move: StageMove?,
    val ready: Boolean,
)

/** @param hips giữa hai hông, 0..1 theo chiều ngang của ảnh. */
class StandingAt(val head: Float, val hips: Float)

/** Chọn chỗ đứng và giữ nó yên, để viền dáng không nhảy từ bên này sang bên kia. */
class StageCoach {
    private var kind: CompositionKind? = null
    private var onRight = false
    private var ready = false

    fun reset() {
        kind = null
    }

    /**
     * @param person null khi chưa thấy người, khi đó vẫn chọn chỗ để vẽ viền chờ sẵn.
     * @param room dáng đã chọn chiếm từ đâu tới đâu quanh hông, tính theo chiều ngang của ảnh, để không đặt nó lọt ra ngoài ảnh.
     */
    fun update(composition: Composition, person: StandingAt?, room: ClosedFloatingPointRange<Float> = 0f..0f): StageAdvice {
        val byHead = composition.kind == CompositionKind.GOLDEN_RATIO
        val at = person?.let { if (byHead) it.head else it.hips }
        if (kind != composition.kind) {
            kind = composition.kind
            ready = false
            // Cột gợi ý dáng nằm ở mép phải, nên khi đứng giữa thì chọn bên trái cho khỏi bị che.
            onRight = at != null && at > 0.6f
        }
        if (at != null) {
            if (onRight && at < 0.35f) onRight = false else if (!onRight && at > 0.65f) onRight = true
        }
        val wanted = when (composition) {
            is Composition.LeadingLines -> composition.vanishing.x
            is Composition.Symmetry -> composition.axis
            is Composition.ParallelLines, is Composition.Reflection -> if (onRight) 0.618f else 0.382f
            is Composition.GoldenRatio -> if (onRight) 0.7236f else 0.2764f
        }
        val x = wanted.inside(EDGE - room.start, 1 - EDGE - room.endInclusive)
        val error = if (at == null) 0f else at - x
        ready = at != null && abs(error) <= if (ready) LEAVE else ENTER
        val move = if (at == null || ready) null else if (error > 0) StageMove.LEFT else StageMove.RIGHT
        return StageAdvice(composition.kind, x, byHead, move, ready)
    }

    private fun Float.inside(low: Float, high: Float) = if (low <= high) coerceIn(low, high) else (low + high) / 2

    private companion object {
        const val EDGE = 0.03f

        /** Người mẫu không đứng chính xác tới từng phân được, nên rộng hơn ngưỡng dành cho máy. */
        const val ENTER = 0.05f
        const val LEAVE = 0.09f
    }
}
