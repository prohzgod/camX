package com.alfred.camx.guidance.scene

import com.alfred.camx.guidance.Vec
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Đường xoắn ốc vàng phủ kín ảnh, tọa độ 0..1 theo từng chiều, đi từ ngoài vào mắt.
 *
 * Ảnh hiếm khi đúng tỉ lệ 1,618 nên hình được kéo giãn cho vừa, mắt vẫn nằm ở 0,276 hoặc 0,724 mỗi chiều.
 *
 * @param landscape ảnh nằm ngang, vòng ngoài cùng chạy theo cạnh dài.
 */
fun goldenSpiral(eyeOnRight: Boolean, eyeAtBottom: Boolean, landscape: Boolean): List<Vec> {
    val points = mutableListOf<Vec>()
    var left = 0f
    var top = 0f
    var width = PHI
    var height = 1f
    for (turn in 0 until TURNS) {
        // Cắt một hình vuông ở bốn phía lần lượt, và vẽ một phần tư đường tròn trong hình vuông đó.
        val side = if (turn % 2 == 0) height else width
        val center = when (turn % 4) {
            0 -> Vec(left + side, top + side)
            1 -> Vec(left, top + side)
            2 -> Vec(left + width - side, top)
            else -> Vec(left + width, top + height - side)
        }
        for (step in 0..STEPS) {
            val angle = (PI * (1 + turn / 2.0 + step / (2.0 * STEPS))).toFloat()
            points += Vec((center.x + side * cos(angle)) / PHI, center.y + side * sin(angle))
        }
        when (turn % 4) {
            0 -> left += side
            1 -> top += side
        }
        if (turn % 2 == 0) width -= side else height -= side
    }
    // Hình gốc nằm ngang, có mắt ở bên phải, phía dưới.
    return points.map { point ->
        val turned = if (landscape) point else Vec(point.y, point.x)
        Vec(if (eyeOnRight) turned.x else 1 - turned.x, if (eyeAtBottom) turned.y else 1 - turned.y)
    }
}

private const val PHI = 1.618034f
private const val TURNS = 9
private const val STEPS = 12
