package com.alfred.camx.guidance

import org.junit.Assert.assertEquals
import org.junit.Test

class AutoShutterTest {
    private val shutter = AutoShutter()
    private var millis = 0L

    private fun hold(good: Boolean, duration: Int): List<Float> = (1..duration / 100).map {
        millis += 100
        shutter.update(good, millis * 1_000_000)
    }

    @Test
    fun firesOnceAfterTwoSteadySeconds() {
        val progress = hold(good = true, duration = 2100)
        assertEquals(1, progress.count { it == 1f })
        assertEquals(1f, progress.last(), 0f)
        // Nghỉ 5 giây rồi mới chụp tấm kế tiếp.
        assertEquals(0, hold(good = true, duration = 6900).count { it == 1f })
        assertEquals(1, hold(good = true, duration = 300).count { it == 1f })
    }

    @Test
    fun startsOverWhenFramingBreaks() {
        hold(good = true, duration = 1500)
        hold(good = false, duration = 100)
        assertEquals(0, hold(good = true, duration = 2000).count { it == 1f })
        assertEquals(1, hold(good = true, duration = 100).count { it == 1f })
    }
}
