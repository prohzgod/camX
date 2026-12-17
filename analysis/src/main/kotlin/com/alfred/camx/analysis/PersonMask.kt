package com.alfred.camx.analysis

import java.nio.ByteBuffer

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

    /** Xoay thuận chiều kim đồng hồ, rồi lật trái phải nếu [mirrored]. Mỗi ô một byte, sẵn để đưa lên GPU. */
    fun toBytes(degrees: Int, mirrored: Boolean): MaskBytes {
        val turned = degrees.mod(180) != 0
        val columns = if (turned) height else width
        val rows = if (turned) width else height
        val bytes = ByteBuffer.allocateDirect(columns * rows)
        for (row in 0 until rows) {
            for (column in 0 until columns) {
                val x = if (mirrored) columns - 1 - column else column
                val at = when (degrees.mod(360)) {
                    90 -> (height - 1 - x) * width + row
                    180 -> (height - 1 - row) * width + width - 1 - x
                    270 -> x * width + width - 1 - row
                    else -> row * width + x
                }
                bytes.put((values[at].coerceIn(0f, 1f) * 255).toInt().toByte())
            }
        }
        bytes.rewind()
        return MaskBytes(columns, rows, bytes)
    }

    internal companion object {
        /** Viền người to bằng màn hình vẽ từ 320 ô vẫn mượt, vì nó được làm trơn sau đó. */
        const val LONG_SIDE = 320
    }
}

/** Mặt nạ người, 0 là nền và 255 là người. */
class MaskBytes(val width: Int, val height: Int, val bytes: ByteBuffer)
