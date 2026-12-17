package com.alfred.camx.analysis

/**
 * Chỗ nào trong ảnh là người, 0..1 cho mỗi ô. Phủ kín ảnh, cùng chiều với [PoseFrame.landmarks].
 */
class PersonMask(val width: Int, val height: Int, val values: FloatArray) {
    /** Giá trị tại điểm có tọa độ 0..1, nội suy giữa bốn ô gần nhất. Ngoài ảnh là 0. */
    fun at(x: Float, y: Float): Float {
        if (x !in 0f..1f || y !in 0f..1f) return 0f
        val column = (x * width - 0.5f).coerceIn(0f, width - 1f)
        val row = (y * height - 0.5f).coerceIn(0f, height - 1f)
        val left = column.toInt()
        val top = row.toInt()
        val right = minOf(left + 1, width - 1)
        val bottom = minOf(top + 1, height - 1)
        val across = column - left
        val down = row - top
        return (values[top * width + left] * (1 - across) + values[top * width + right] * across) * (1 - down) +
            (values[bottom * width + left] * (1 - across) + values[bottom * width + right] * across) * down
    }

    internal companion object {
        /** Viền người to bằng màn hình vẽ từ 320 ô vẫn mượt, vì nó được làm trơn sau đó. */
        const val LONG_SIDE = 320
    }
}
