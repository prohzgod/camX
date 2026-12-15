package com.alfred.camx.camera

import android.view.OrientationEventListener
import android.view.Surface

/**
 * Đổi góc cầm máy (0..359, theo [OrientationEventListener]) sang Surface.ROTATION_*, để ảnh chụp
 * ngang vẫn đúng chiều dù giao diện khóa dọc. Trả về null khi máy nằm phẳng và không rõ góc.
 */
internal fun surfaceRotation(orientationDegrees: Int): Int? = when (orientationDegrees) {
    OrientationEventListener.ORIENTATION_UNKNOWN -> null
    in 45..134 -> Surface.ROTATION_270
    in 135..224 -> Surface.ROTATION_180
    in 225..314 -> Surface.ROTATION_90
    else -> Surface.ROTATION_0
}
