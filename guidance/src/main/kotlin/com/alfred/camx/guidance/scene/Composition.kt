package com.alfred.camx.guidance.scene

import com.alfred.camx.guidance.Vec

/** Kiểu bố cục của một cảnh không có người. */
enum class CompositionKind { LEADING_LINES, PARALLEL_LINES, REFLECTION, SYMMETRY, GOLDEN_RATIO }

/** Đoạn thẳng trong ảnh, tọa độ 0..1 theo từng chiều. */
data class Line(val from: Vec, val to: Vec)

/**
 * Một bố cục tìm thấy trong cảnh. Mọi tọa độ là 0..1 theo từng chiều của ảnh sẽ chụp.
 *
 * @property strength rõ tới đâu, 0..1. Từ 0,5 trở lên mới đáng nhắc.
 */
sealed interface Composition {
    val kind: CompositionKind
    val strength: Float

    /** Các đường cùng chạy về [vanishing]. */
    class LeadingLines(override val strength: Float, val vanishing: Vec, val lines: List<Line>) : Composition {
        override val kind get() = CompositionKind.LEADING_LINES
    }

    /** @param angle góc chung của các đường so với phương ngang trong ảnh, radian, dương là dốc xuống bên phải. */
    class ParallelLines(override val strength: Float, val angle: Float, val lines: List<Line>) : Composition {
        override val kind get() = CompositionKind.PARALLEL_LINES
    }

    /** Nửa dưới là hình soi gương của nửa trên qua đường ngang [axis]. */
    class Reflection(override val strength: Float, val axis: Float) : Composition {
        override val kind get() = CompositionKind.REFLECTION
    }

    /** Hai nửa trái phải giống nhau qua đường dọc [axis]. */
    class Symmetry(override val strength: Float, val axis: Float) : Composition {
        override val kind get() = CompositionKind.SYMMETRY
    }

    /** Một chủ thể nổi hẳn lên, hoặc chỉ có đường chân trời. Ít nhất một trong hai khác null. */
    class GoldenRatio(override val strength: Float, val subject: Vec?, val horizon: Float?) : Composition {
        override val kind get() = CompositionKind.GOLDEN_RATIO
    }
}
