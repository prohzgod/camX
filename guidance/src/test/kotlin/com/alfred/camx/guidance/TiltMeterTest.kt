package com.alfred.camx.guidance

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TiltMeterTest {
    /** Trọng lực đo được khi máy dựng đứng và xoay [clockwise] độ theo chiều kim đồng hồ. */
    private fun tiltAt(clockwise: Double): Float? {
        val radians = Math.toRadians(clockwise)
        return TiltMeter().apply { add((-9.81 * sin(radians)).toFloat(), (9.81 * cos(radians)).toFloat(), 0f) }.degrees
    }

    @Test
    fun measuresFromTheNearestUprightPosition() {
        for (upright in listOf(0.0, 90.0, 180.0, 270.0)) {
            assertEquals(0f, tiltAt(upright)!!, 0.01f)
            assertEquals(7f, tiltAt(upright + 7)!!, 0.01f)
            assertEquals(-7f, tiltAt(upright - 7)!!, 0.01f)
        }
    }

    @Test
    fun lyingFlatHasNoTilt() {
        assertNull(TiltMeter().apply { add(0.5f, 0.5f, 9.8f) }.degrees)
    }

    @Test
    fun handShakeIsSmoothed() {
        val meter = TiltMeter()
        meter.add(0f, 9.81f, 0f)
        meter.add(-3f, 9.3f, 0f)
        assertEquals(3.5f, meter.degrees!!, 0.5f)
    }
}
