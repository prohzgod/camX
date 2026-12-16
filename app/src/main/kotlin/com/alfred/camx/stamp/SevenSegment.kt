package com.alfred.camx.stamp

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.withSkew

/** Chữ số bảy vạch phát sáng, như ngày in trên ảnh phim. Chỉ vẽ được chữ số, `'`, `:` và dấu cách. */
internal object SevenSegment {
    // Vạch a ở trên cùng, đi theo chiều kim đồng hồ tới f, còn g ở giữa.
    private val segments = mapOf(
        '0' to "abcdef",
        '1' to "bc",
        '2' to "abged",
        '3' to "abgcd",
        '4' to "fgbc",
        '5' to "afgcd",
        '6' to "afgedc",
        '7' to "abc",
        '8' to "abcdefg",
        '9' to "abcdfg",
    )

    /** Vẽ [text] cao [size], góc dưới bên phải tại ([right], [bottom]). */
    fun draw(canvas: Canvas, text: String, right: Float, bottom: Float, size: Float) {
        val width = size * 0.5f
        val gap = size * 0.2f
        fun advance(char: Char) = when (char) {
            ' ' -> gap * 1.6f
            '\'', ':' -> gap * 1.7f
            else -> width + gap
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = size * 0.115f
            color = Color.rgb(255, 162, 74)
            setShadowLayer(size * 0.28f, 0f, 0f, Color.rgb(255, 84, 20))
        }
        val end = size * 0.086f
        val half = size / 2
        canvas.withSkew(-0.08f, 0f) {
            // Nghiêng làm chữ lệch sang trái, phải bù lại để vẫn sát mép phải.
            translate(right - text.map(::advance).sum() + gap + bottom * 0.08f, bottom - size)
            for (char in text) {
                for (segment in segments[char].orEmpty()) {
                    when (segment) {
                        'a' -> drawLine(end, 0f, width - end, 0f, paint)
                        'b' -> drawLine(width, end, width, half - end, paint)
                        'c' -> drawLine(width, half + end, width, size - end, paint)
                        'd' -> drawLine(end, size, width - end, size, paint)
                        'e' -> drawLine(0f, half + end, 0f, size - end, paint)
                        'f' -> drawLine(0f, end, 0f, half - end, paint)
                        'g' -> drawLine(end, half, width - end, half, paint)
                    }
                }
                val dot = gap * 0.4f
                if (char == '\'') drawLine(dot, 0f, dot, size * 0.16f, paint)
                if (char == ':') {
                    drawPoint(dot, size * 0.3f, paint)
                    drawPoint(dot, size * 0.7f, paint)
                }
                translate(advance(char), 0f)
            }
        }
    }
}
