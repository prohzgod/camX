package com.alfred.camx.guidance.scene

import kotlin.math.abs

/** Việc cần làm để người mẫu vào đúng chỗ. Trái phải theo ảnh. Ngẩng và chúc máy là việc của người chụp. */
enum class StageMove { LEFT, RIGHT, TILT_UP, TILT_DOWN }

/**
 * Chỗ người mẫu nên đứng để hợp với bố cục của cảnh.
 *
 * @param x vị trí theo chiều ngang của ảnh, 0..1.
 * @param y độ cao của đầu, 0..1. Null khi bố cục này không đòi hỏi.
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
    val y: Float? = null,
)

/**
 * Mọi số đo là 0..1 theo từng chiều của ảnh.
 *
 * @param hips giữa hai hông theo chiều ngang.
 * @param headY độ cao của đầu, null khi không biết.
 * @param feetY chỗ thấp nhất còn thấy của người.
 */
class StandingAt(val head: Float, val hips: Float, val headY: Float? = null, val feetY: Float = 1f)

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
     * @param aspectRatio chiều rộng chia chiều cao của ảnh.
     */
    fun update(
        composition: Composition,
        person: StandingAt?,
        room: ClosedFloatingPointRange<Float> = 0f..0f,
        aspectRatio: Float = 3f / 4f,
    ): StageAdvice {
        val byHead = composition is Composition.Framed || composition is Composition.Diagonal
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
        fun List<Float>.onThisSide() = if (onRight) last() else first()
        val spots = composition.kind.strongSpots(aspectRatio)
        val wanted = when (composition) {
            is Composition.LeadingLines -> composition.vanishing.x
            is Composition.Symmetry -> composition.axis
            is Composition.VShape -> composition.apex.x
            is Composition.Diagonal -> composition.line.thirdPoint().x
            is Composition.ParallelLines, is Composition.Reflection, is Composition.FocalMass -> if (onRight) 0.618f else 0.382f
            is Composition.Upright -> if (composition.cross) 0.5f else SIDES.onThisSide()
            is Composition.Framed -> spots.onThisSide()
        }
        val x = wanted.inside(EDGE - room.start, 1 - EDGE - room.endInclusive)
        val y = if (composition is Composition.Framed) spots.first() else null
        val error = if (at == null) 0f else at - x
        val sideways = abs(error) > if (ready) LEAVE else ENTER
        val tilt = if (person == null || y == null) null else tiltFor(person, y)
        ready = at != null && !sideways && tilt == null
        val move = when {
            at == null -> null
            sideways -> if (error > 0) StageMove.LEFT else StageMove.RIGHT
            else -> tilt
        }
        return StageAdvice(composition.kind, x, byHead, move, ready, y)
    }

    /** Ngẩng máy lên thì người tụt xuống trong ảnh, nên không được nhắc khi làm vậy sẽ cắt mất chân. */
    private fun tiltFor(person: StandingAt, y: Float): StageMove? {
        val low = (person.headY ?: return null) - y
        val allowed = if (ready) TILT_LEAVE else TILT_ENTER
        return when {
            low > allowed -> StageMove.TILT_DOWN
            low < -allowed && person.feetY - low < 1 - EDGE -> StageMove.TILT_UP
            else -> null
        }
    }

    private fun Float.inside(low: Float, high: Float) = if (low <= high) coerceIn(low, high) else (low + high) / 2

    private companion object {
        const val EDGE = 0.03f

        /** Người mẫu không đứng chính xác tới từng phân được, nên rộng hơn ngưỡng dành cho máy. */
        const val ENTER = 0.05f
        const val LEAVE = 0.09f

        /** Chiều dọc thì rộng hơn nữa, vì còn phải chừa chỗ cho chân và khoảng trời. */
        const val TILT_ENTER = 0.1f
        const val TILT_LEAVE = 0.14f
    }
}
