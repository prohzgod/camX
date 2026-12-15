package com.alfred.camx.analysis

import org.junit.Assert.assertEquals
import org.junit.Test

class GeometryTest {
    private val point = PoseLandmark(x = 0.1f, y = 0.3f, visibility = 0.9f)

    private fun assertPoint(x: Float, y: Float, actual: PoseLandmark) {
        assertEquals(x, actual.x, 1e-6f)
        assertEquals(y, actual.y, 1e-6f)
        assertEquals(0.9f, actual.visibility, 0f)
    }

    @Test
    fun rotatesClockwiseWithTheImage() {
        assertPoint(0.1f, 0.3f, point.rotated(0))
        assertPoint(0.7f, 0.1f, point.rotated(90))
        assertPoint(0.9f, 0.7f, point.rotated(180))
        assertPoint(0.3f, 0.9f, point.rotated(270))
        assertPoint(0.3f, 0.9f, point.rotated(-90))
    }

    @Test
    fun rotationsCompose() {
        for (first in 0..270 step 90) {
            for (second in 0..270 step 90) {
                val expected = point.rotated(first + second)
                assertPoint(expected.x, expected.y, point.rotated(first).rotated(second))
            }
        }
    }

    @Test
    fun findsWhichClockTheSensorUses() {
        // Máy từng ngủ 1000 đơn vị, nên đồng hồ chạy liên tục lớn hơn nanoTime 1000.
        assertEquals(470, captureTimeNanos(sensorNanos = 470, nanoTime = 500, elapsedRealtimeNanos = 1500))
        assertEquals(470, captureTimeNanos(sensorNanos = 1470, nanoTime = 500, elapsedRealtimeNanos = 1500))
        // Cảm biến báo giờ ở tương lai: coi như vừa chụp.
        assertEquals(500, captureTimeNanos(sensorNanos = 9999, nanoTime = 500, elapsedRealtimeNanos = 1500))
    }
}
