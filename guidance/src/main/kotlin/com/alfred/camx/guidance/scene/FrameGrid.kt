package com.alfred.camx.guidance.scene

import com.alfred.camx.guidance.Vec

/**
 * Vị trí các điểm mạnh của một lưới theo mỗi chiều, 0..1. Bốn điểm mạnh là bốn cách ghép x với y.
 *
 * @param aspectRatio chiều rộng chia chiều cao của ảnh. Chỉ tam giác vàng cần tới nó.
 */
internal fun CompositionKind.strongSpots(aspectRatio: Float): List<Float> {
    val near = when (this) {
        CompositionKind.GOLDEN_GRID -> 0.382f
        CompositionKind.GOLDEN_SPIRAL -> 0.2764f
        // Chân đường vuông góc hạ từ góc ảnh xuống đường chéo.
        CompositionKind.GOLDEN_TRIANGLES -> (aspectRatio * aspectRatio / (1 + aspectRatio * aspectRatio)).let { minOf(it, 1 - it) }
        else -> 1 / 3f
    }
    return listOf(near, 1 - near)
}

/**
 * Các nét của một lưới, tọa độ 0..1 theo từng chiều.
 *
 * @param focus điểm mạnh đang nhắm tới, để biết nên vẽ lưới theo chiều nào.
 */
fun frameLines(kind: CompositionKind, focus: Vec, aspectRatio: Float): List<Line> = when (kind) {
    CompositionKind.THIRDS, CompositionKind.GOLDEN_GRID -> kind.strongSpots(aspectRatio).flatMap {
        listOf(Line(Vec(it, 0f), Vec(it, 1f)), Line(Vec(0f, it), Vec(1f, it)))
    }
    CompositionKind.GOLDEN_TRIANGLES -> {
        // Vẽ cho đường chéo đi lên bên phải, rồi lật lại nếu điểm nhắm nằm trên đường chéo kia.
        val square = aspectRatio * aspectRatio
        // Đường vuông góc đi từ góc trên trái, chạm cạnh dưới hoặc cạnh phải tùy ảnh đứng hay ngang.
        val end = if (square <= 1) Vec(1f, square) else Vec(1 / square, 1f)
        val lines = listOf(Line(Vec(0f, 1f), Vec(1f, 0f)), Line(Vec(0f, 0f), end), Line(Vec(1f, 1f), Vec(1 - end.x, 1 - end.y)))
        val falling = (focus.x < 0.5f) == (focus.y < 0.5f)
        if (falling) lines.map { Line(Vec(1 - it.from.x, it.from.y), Vec(1 - it.to.x, it.to.y)) } else lines
    }
    else -> emptyList()
}
