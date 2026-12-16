package com.alfred.camx.camera

import android.view.OrientationEventListener
import android.view.Surface

/**
 * Làm tròn góc cầm máy (0..359, theo [OrientationEventListener]) về 0, 90, 180 hoặc 270 độ, theo chiều
 * kim đồng hồ. Trả về null khi máy nằm phẳng và không rõ góc.
 */
fun quarterTurn(orientationDegrees: Int): Int? = when (orientationDegrees) {
    OrientationEventListener.ORIENTATION_UNKNOWN -> null
    in 45..134 -> 90
    in 135..224 -> 180
    in 225..314 -> 270
    else -> 0
}

/** Hướng cầm máy theo cách đếm của Surface.ROTATION_*, tức là ngược chiều kim đồng hồ. */
internal fun surfaceRotation(quarterTurnDegrees: Int): Int = when (quarterTurnDegrees) {
    90 -> Surface.ROTATION_270
    180 -> Surface.ROTATION_180
    270 -> Surface.ROTATION_90
    else -> Surface.ROTATION_0
}
