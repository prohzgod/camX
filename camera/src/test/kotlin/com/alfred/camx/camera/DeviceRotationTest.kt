package com.alfred.camx.camera

import android.view.OrientationEventListener
import android.view.Surface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceRotationTest {
    @Test
    fun mapsEachQuadrantToItsSurfaceRotation() {
        val expected = mapOf(
            0 to Surface.ROTATION_0,
            44 to Surface.ROTATION_0,
            45 to Surface.ROTATION_270,
            134 to Surface.ROTATION_270,
            135 to Surface.ROTATION_180,
            224 to Surface.ROTATION_180,
            225 to Surface.ROTATION_90,
            314 to Surface.ROTATION_90,
            315 to Surface.ROTATION_0,
            359 to Surface.ROTATION_0,
        )
        for ((degrees, rotation) in expected) {
            assertEquals("$degrees°", rotation, surfaceRotation(quarterTurn(degrees)!!))
        }
    }

    @Test
    fun unknownOrientationKeepsTheCurrentRotation() {
        assertNull(quarterTurn(OrientationEventListener.ORIENTATION_UNKNOWN))
    }
}
