package com.alfred.camx.analysis

import android.os.PowerManager

/** Số khung hình phân tích mỗi giây theo nhiệt độ máy. 0 nghĩa là tạm dừng. */
internal fun analysisFps(thermalStatus: Int): Int = when {
    thermalStatus < PowerManager.THERMAL_STATUS_MODERATE -> 15
    thermalStatus < PowerManager.THERMAL_STATUS_SEVERE -> 8
    thermalStatus < PowerManager.THERMAL_STATUS_CRITICAL -> 5
    else -> 0
}

/** Chọn khung hình nào được phân tích để giữ đúng nhịp. */
internal class FramePacer {
    private var lastAcceptedNanos: Long? = null

    fun accept(frameNanos: Long, fps: Int): Boolean {
        if (fps <= 0) return false
        val last = lastAcceptedNanos
        // Camera 30 fps cách nhau 33 ms, dao động vài ms. Không chừa khoảng dung sai thì khung
        // thứ hai hay bị coi là tới sớm, và nhịp 15 fps tụt xuống 10.
        if (last != null && frameNanos - last in 0 until NANOS_PER_SECOND / fps - TOLERANCE_NANOS) return false
        lastAcceptedNanos = frameNanos
        return true
    }

    private companion object {
        const val NANOS_PER_SECOND = 1_000_000_000L
        const val TOLERANCE_NANOS = 10_000_000L
    }
}
