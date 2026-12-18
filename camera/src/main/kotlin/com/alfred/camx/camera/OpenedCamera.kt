package com.alfred.camx.camera

import androidx.camera.core.ImageCapture

/** Khả năng của camera vừa mở, khác nhau theo từng máy. */
data class OpenedCamera internal constructor(
    /** Góc xoay theo chiều kim đồng hồ từ ảnh của cảm biến sang preview, khi giao diện khóa dọc. */
    val previewRotationDegrees: Int,
    val zoomRange: ClosedFloatingPointRange<Float>,
    /** Khoảng chỉnh sáng theo EV, 0..0 nếu máy không hỗ trợ. */
    val exposureRange: ClosedFloatingPointRange<Float>,
    val hasFlash: Boolean,
    val manual: ManualRange,
    /** Có chống rung khi quay video. */
    val stabilizes: Boolean,
    /** Đang dùng chế độ chụp đêm của hãng máy. */
    val night: Boolean = false,
)

enum class FlashMode(internal val value: Int) {
    OFF(ImageCapture.FLASH_MODE_OFF),
    AUTO(ImageCapture.FLASH_MODE_AUTO),
    ON(ImageCapture.FLASH_MODE_ON),
}

/**
 * Đổi điểm trên preview sang tọa độ của cảm biến, cả hai đều 0..1.
 *
 * @param rotationDegrees góc xoay từ ảnh của cảm biến sang preview.
 * @param mirrored preview bị lật như soi gương, đúng với camera trước.
 */
internal fun previewToSensor(x: Float, y: Float, rotationDegrees: Int, mirrored: Boolean): Pair<Float, Float> {
    val photoX = if (mirrored) 1 - x else x
    return when (rotationDegrees.mod(360)) {
        90 -> y to 1 - photoX
        180 -> 1 - photoX to 1 - y
        270 -> 1 - y to photoX
        else -> photoX to y
    }
}
