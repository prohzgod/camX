package com.alfred.camx.analysis

import android.os.PowerManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FramePacingTest {
    /** Số khung được nhận khi camera chạy 30 fps trong [seconds] giây, mỗi khung lệch tối đa 3 ms. */
    private fun acceptedFrames(fps: Int, seconds: Int): Int {
        val pacer = FramePacer()
        return (0 until 30 * seconds).count { index ->
            val jitter = listOf(0L, 3_000_000L, -3_000_000L, 1_000_000L)[index % 4]
            pacer.accept(1_000_000_000L + index * 33_333_333L + jitter, fps)
        }
    }

    @Test
    fun keepsTheRequestedRateDespiteJitter() {
        assertEquals(150, acceptedFrames(fps = 15, seconds = 10))
        assertEquals(75, acceptedFrames(fps = 8, seconds = 10))
        assertEquals(50, acceptedFrames(fps = 5, seconds = 10))
        assertEquals(0, acceptedFrames(fps = 0, seconds = 10))
    }

    @Test
    fun recoversWhenAnotherCameraUsesAnEarlierClock() {
        val pacer = FramePacer()
        assertTrue(pacer.accept(5_000_000_000L, 15))
        assertFalse(pacer.accept(5_010_000_000L, 15))
        assertTrue(pacer.accept(1_000_000_000L, 15))
    }

    @Test
    fun slowsDownAsTheDeviceHeatsUp() {
        assertEquals(15, analysisFps(PowerManager.THERMAL_STATUS_NONE))
        assertEquals(15, analysisFps(PowerManager.THERMAL_STATUS_LIGHT))
        assertEquals(8, analysisFps(PowerManager.THERMAL_STATUS_MODERATE))
        assertEquals(5, analysisFps(PowerManager.THERMAL_STATUS_SEVERE))
        assertEquals(0, analysisFps(PowerManager.THERMAL_STATUS_CRITICAL))
        assertEquals(0, analysisFps(PowerManager.THERMAL_STATUS_SHUTDOWN))
    }
}
