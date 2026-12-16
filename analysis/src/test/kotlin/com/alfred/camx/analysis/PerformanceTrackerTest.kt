package com.alfred.camx.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PerformanceTrackerTest {
    private val millis = 1_000_000L

    @Test
    fun emptyTrackerHasNoNumbers() {
        val performance = PerformanceTracker().snapshot(0)
        assertEquals(0f, performance.fps, 0f)
        assertNull(performance.modelMillis)
        assertNull(performance.latencyMillis)
        assertNull(performance.latencyP95Millis)
    }

    @Test
    fun reportsRateAndPercentiles() {
        val tracker = PerformanceTracker()
        for (index in 1..100) {
            tracker.recordResult(nowNanos = index * 100 * millis, cameraNanos = 60 * millis, prepareNanos = 5 * millis, modelNanos = 20 * millis)
            tracker.recordDrawn(drawNanos = 10 * millis, latencyNanos = index * millis)
        }

        val performance = tracker.snapshot(nowNanos = 10_000 * millis)

        assertEquals(10f, performance.fps, 0.01f)
        assertEquals(60f, performance.cameraMillis!!, 0f)
        assertEquals(5f, performance.prepareMillis!!, 0f)
        assertEquals(20f, performance.modelMillis!!, 0f)
        assertEquals(10f, performance.drawMillis!!, 0f)
        assertEquals(50f, performance.latencyMillis!!, 0f)
        assertEquals(95f, performance.latencyP95Millis!!, 0f)
    }

    @Test
    fun onlyRecentSamplesCount() {
        val tracker = PerformanceTracker()
        repeat(150) { tracker.recordDrawn(millis, 500 * millis) }
        repeat(150) { tracker.recordDrawn(millis, 40 * millis) }
        tracker.recordResult(0, millis, millis, millis)
        tracker.recordResult(millis, millis, millis, millis)

        val performance = tracker.snapshot(nowNanos = 10_000 * millis)

        assertEquals(40f, performance.latencyP95Millis!!, 0f)
        assertEquals(0f, performance.fps, 0f)
    }
}
