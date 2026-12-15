package com.alfred.camx.analysis

/**
 * Xoay điểm chuẩn hóa (0..1) theo chiều kim đồng hồ cùng với ảnh chứa nó.
 *
 * Gốc tọa độ là góc trên bên trái của ảnh, trước và sau khi xoay.
 */
fun PoseLandmark.rotated(degrees: Int): PoseLandmark = when (degrees.mod(360)) {
    90 -> copy(x = 1 - y, y = x)
    180 -> copy(x = 1 - x, y = 1 - y)
    270 -> copy(x = y, y = 1 - x)
    else -> this
}

/**
 * Đổi giờ chụp của cảm biến sang đồng hồ [System.nanoTime].
 *
 * Tùy máy, cảm biến dùng đồng hồ chạy liên tục hoặc đồng hồ dừng khi máy ngủ. Khung hình vừa tới
 * nên đồng hồ đúng là đồng hồ cho ra tuổi nhỏ nhất mà không âm.
 */
internal fun captureTimeNanos(sensorNanos: Long, nanoTime: Long, elapsedRealtimeNanos: Long): Long {
    val age = listOf(nanoTime - sensorNanos, elapsedRealtimeNanos - sensorNanos).filter { it >= 0 }.minOrNull()
    return nanoTime - (age ?: 0)
}
