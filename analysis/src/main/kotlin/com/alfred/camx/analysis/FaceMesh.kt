package com.alfred.camx.analysis

/**
 * 478 điểm trên một khuôn mặt, theo thứ tự của MediaPipe.
 *
 * @param points x, y nối nhau, 0..1 theo khung hình đã đưa vào.
 */
class FaceMesh(
    val points: FloatArray,
    /** 0..1, mắt nhắm nhiều hơn trong hai mắt. Chỉ có khi tìm từ ảnh, 0 khi không biết. */
    val blink: Float = 0f,
) {
    val size: Int get() = points.size / 2

    fun x(point: Int): Float = points[point * 2]

    fun y(point: Int): Float = points[point * 2 + 1]
}

/** Xoay thuận chiều kim đồng hồ cùng với ảnh, rồi lật trái phải nếu [mirrored]. */
fun FaceMesh.oriented(degrees: Int, mirrored: Boolean): FaceMesh {
    if (degrees.mod(360) == 0 && !mirrored) return this
    val turned = FloatArray(points.size)
    for (i in 0 until size) {
        val point = PoseLandmark(x(i), y(i), 1f).rotated(degrees)
        turned[i * 2] = if (mirrored) 1 - point.x else point.x
        turned[i * 2 + 1] = point.y
    }
    return FaceMesh(turned, blink)
}
