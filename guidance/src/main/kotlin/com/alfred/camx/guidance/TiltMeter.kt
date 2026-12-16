package com.alfred.camx.guidance

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Tính độ nghiêng của máy từ cảm biến trọng lực, đã lọc rung tay. */
class TiltMeter {
    private var x = 0f
    private var y = 0f
    private var z = 0f
    private var started = false

    /** Độ lệch so với hướng cầm thẳng gần nhất (dọc hoặc ngang), -45..45, dương là nghiêng phải. */
    @Volatile
    var degrees: Float? = null
        private set

    /** Nhận giá trị của Sensor.TYPE_GRAVITY hoặc TYPE_ACCELEROMETER, theo hệ trục của Android. */
    fun add(newX: Float, newY: Float, newZ: Float) {
        val weight = if (started) SMOOTHING else 1f
        started = true
        x += weight * (newX - x)
        y += weight * (newY - y)
        z += weight * (newZ - z)

        val inScreenPlane = hypot(x, y)
        degrees = if (inScreenPlane < abs(z)) {
            // Máy gần như nằm phẳng: góc xoay không còn ý nghĩa và nhảy loạn.
            null
        } else {
            val clockwise = Math.toDegrees(atan2(-x, y).toDouble()).toFloat()
            clockwise - 90 * (clockwise / 90).roundToInt()
        }
    }

    private companion object {
        const val SMOOTHING = 0.2f
    }
}
