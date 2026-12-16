package com.alfred.camx.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewToSensorTest {
    private fun assertPoint(x: Float, y: Float, actual: Pair<Float, Float>) {
        assertEquals(x, actual.first, 1e-6f)
        assertEquals(y, actual.second, 1e-6f)
    }

    @Test
    fun undoesTheRotationFromSensorToPreview() {
        // Cảm biến thường nằm ngang: góc trên trái của nó xoay 90 độ thành góc trên phải của preview.
        assertPoint(0f, 0f, previewToSensor(1f, 0f, 90, mirrored = false))
        assertPoint(0f, 0f, previewToSensor(1f, 1f, 180, mirrored = false))
        assertPoint(0f, 0f, previewToSensor(0f, 1f, 270, mirrored = false))
        assertPoint(0.2f, 0.3f, previewToSensor(0.2f, 0.3f, 0, mirrored = false))
    }

    @Test
    fun frontCameraPreviewIsMirrored() {
        assertPoint(0f, 0f, previewToSensor(1f, 1f, 270, mirrored = true))
        assertPoint(0.8f, 0.3f, previewToSensor(0.2f, 0.3f, 0, mirrored = true))
    }
}
