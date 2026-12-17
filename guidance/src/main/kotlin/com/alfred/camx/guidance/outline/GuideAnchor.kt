package com.alfred.camx.guidance.outline

import com.alfred.camx.guidance.Figure
import com.alfred.camx.guidance.SeenFigure
import com.alfred.camx.guidance.Vec
import com.alfred.camx.guidance.scene.StageAdvice

/**
 * Chỗ đặt viền dáng trong ảnh. x và y cùng đơn vị là chiều cao ảnh.
 *
 * @param origin giữa hai hông của viền.
 * @param torso chiều dài thân.
 */
class GuidePlacement(val origin: Vec, val torso: Float)

/**
 * Đặt viền dáng: cỡ theo người thật, chân chạm đúng mặt đất họ đang đứng, còn trái phải thì theo bố cục. Số đo của
 * người được làm mượt qua các khung hình, để viền đứng yên cho người mẫu bước vào.
 */
class GuideAnchor {
    private var torso = 0f
    private var floor = 0f
    private var hips: Vec? = null
    private var seesLegs = true

    /** Chỗ người đang đứng, null khi chưa từng thấy ai. */
    val person: GuidePlacement? get() = hips?.let { GuidePlacement(it, torso) }

    /** Gọi một lần cho mỗi khung hình mới có người. */
    fun see(seen: SeenFigure) {
        val legs = seen.figure.seesLegs
        val ground = seen.origin.y + seen.figure.lowestAnkle * seen.torso
        val before = hips
        if (before == null) {
            hips = seen.origin
            torso = seen.torso
            floor = ground
        } else {
            hips = before + (seen.origin - before) * SMOOTHING
            torso += (seen.torso - torso) * SMOOTHING
            if (legs) floor = if (seesLegs) floor + (ground - floor) * SMOOTHING else ground
        }
        seesLegs = legs
    }

    private val size: Float get() = if (hips == null) DEFAULT_TORSO else torso

    /**
     * Giữa hai hông của viền nên nằm ở đâu theo chiều ngang.
     *
     * @param goal dáng đích đã chỉnh theo tầm vóc người này.
     * @param stage null thì đặt ngay chỗ người đang đứng.
     * @param aspectRatio chiều rộng chia chiều cao của ảnh.
     */
    fun standingX(goal: Figure, stage: StageAdvice?, aspectRatio: Float): Float = when {
        stage != null -> stage.x * aspectRatio - if (stage.byHead) goal.skull.x * size else 0f
        else -> hips?.x ?: (aspectRatio / 2)
    }

    /** @param x lấy từ [standingX], có thể đang trên đường dịch sang chỗ mới. */
    fun place(goal: Figure, x: Float): GuidePlacement {
        val current = hips
        // Không thấy chân thì không biết mặt đất ở đâu, đành canh theo hông.
        val y = if (current != null && !seesLegs) current.y else (if (current == null) DEFAULT_FLOOR else floor) - goal.lowestAnkle * size
        return GuidePlacement(Vec(x, y), size)
    }

    private val Figure.lowestAnkle: Float get() = maxOf(left.ankle.y, right.ankle.y)

    private companion object {
        /** Phần của khung hình mới trong số đo của người. Nhỏ hơn thì yên hơn nhưng bám chậm hơn. */
        const val SMOOTHING = 0.2f

        /** Người đứng trọn trong ảnh, khi chưa thấy ai để đo. */
        const val DEFAULT_TORSO = 0.2f
        const val DEFAULT_FLOOR = 0.92f
    }
}

/** Dáng này chiếm từ đâu tới đâu theo chiều ngang, tính từ giữa hai hông, đơn vị là chiều dài thân. */
fun Figure.reach(): ClosedFloatingPointRange<Float> {
    val points = listOf(left, right).flatMap { listOf(it.shoulder, it.elbow, it.wrist, it.knee, it.ankle) } + skull
    val margin = 0.2f
    return points.minOf { it.x } - margin..points.maxOf { it.x } + margin
}
