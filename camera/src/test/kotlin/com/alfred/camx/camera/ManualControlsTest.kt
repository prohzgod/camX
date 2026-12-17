package com.alfred.camx.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ManualControlsTest {
    private val range = ManualRange(100..3200, 100_000L..500_000_000L, 10f, WhiteBalance.entries, raw = true)
    private val measured = Metering(iso = 400, exposureNanos = 10_000_000)

    @Test
    fun `doi ISO thi toc do bu lai de anh van sang nhu cu`() {
        assertEquals(Metering(800, 5_000_000), completeExposure(ManualControls(iso = 800), measured, range))
    }

    @Test
    fun `doi toc do thi ISO bu lai, trong gioi han cua may`() {
        assertEquals(Metering(200, 20_000_000), completeExposure(ManualControls(exposureNanos = 20_000_000), measured, range))
        assertEquals(Metering(3200, 100_000), completeExposure(ManualControls(exposureNanos = 100_000), measured, range))
    }

    @Test
    fun `khong chinh gi thi de may tu do`() {
        assertNull(completeExposure(ManualControls(focusDiopters = 2f), measured, range))
    }

    @Test
    fun `may khong cho chinh tay thi bo qua`() {
        val none = ManualRange(null, null, null, listOf(WhiteBalance.AUTO), raw = false)
        assertNull(completeExposure(ManualControls(iso = 800), measured, none))
    }
}
