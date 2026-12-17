package com.alfred.camx.guidance.scene

import com.alfred.camx.guidance.Vec

/**
 * Kiểu bố cục của một cảnh. Các kiểu từ [LEADING_LINES] tới [FOCAL_MASS] phải có sẵn trong cảnh, còn bốn kiểu cuối là
 * lưới để đặt chủ thể vào, cảnh nào có chủ thể cũng dùng được.
 */
enum class CompositionKind {
    LEADING_LINES,
    RADIAL,
    DIAGONAL,
    V_SHAPE,
    PARALLEL_LINES,
    REFLECTION,
    SYMMETRY,
    CROSS,
    L_SHAPE,
    FOCAL_MASS,
    THIRDS,
    GOLDEN_GRID,
    GOLDEN_TRIANGLES,
    GOLDEN_SPIRAL,
}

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

    /** Các đường cùng chạy về [vanishing]. @param radial tỏa ra đủ mọi phía như nan hoa. */
    class LeadingLines(
        override val strength: Float,
        val vanishing: Vec,
        val lines: List<Line>,
        val radial: Boolean = false,
    ) : Composition {
        override val kind get() = if (radial) CompositionKind.RADIAL else CompositionKind.LEADING_LINES
    }

    /** Một đường chéo lớn cắt ngang ảnh. @param line từ đầu trên tới đầu dưới. */
    class Diagonal(override val strength: Float, val line: Line) : Composition {
        override val kind get() = CompositionKind.DIAGONAL
    }

    /** Hai sườn dốc gặp nhau ở [apex] phía dưới, như khe núi. @param left đầu trên của sườn trái. */
    class VShape(override val strength: Float, val apex: Vec, val left: Vec, val right: Vec) : Composition {
        override val kind get() = CompositionKind.V_SHAPE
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

    /**
     * Một nét đứng gặp một nét ngang ở [joint]. Cắt nhau giữa chừng là chữ thập, gặp nhau ở chân là chữ L.
     * Có người trong khung thì người chính là nét đứng.
     *
     * @param top đầu trên của nét đứng.
     */
    class Upright(override val strength: Float, val joint: Vec, val top: Float, val cross: Boolean) : Composition {
        override val kind get() = if (cross) CompositionKind.CROSS else CompositionKind.L_SHAPE
    }

    /** Một khối nổi bật giữa khoảng trống. @param radius theo chiều cao của ảnh. */
    class FocalMass(override val strength: Float, val center: Vec, val radius: Float) : Composition {
        override val kind get() = CompositionKind.FOCAL_MASS
    }

    /**
     * Lưới để đặt chủ thể vào. Ít nhất một trong [subject] và [horizon] khác null.
     *
     * @param fit chủ thể đang nằm gần điểm mạnh của lưới này tới đâu, 0..1.
     */
    class Framed(
        override val kind: CompositionKind,
        override val strength: Float,
        val subject: Vec?,
        val horizon: Float?,
        val fit: Float = 0f,
    ) : Composition
}
