package com.alfred.camx

import com.alfred.camx.editor.CropHandle
import com.alfred.camx.editor.CropRatio
import com.alfred.camx.editor.fitted
import com.alfred.camx.editor.moved
import com.alfred.camx.editor.resized
import com.alfred.camx.imaging.CropRect
import com.alfred.camx.imaging.PixelSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CropMathTest {
    private val frame = PixelSize(300, 400)

    private fun assertInside(crop: CropRect, message: String) {
        val slack = 1e-4f
        assertTrue("$message: $crop", crop.x >= -slack && crop.y >= -slack && crop.width > 0 && crop.height > 0)
        assertTrue("$message: $crop", crop.x + crop.width <= 1 + slack && crop.y + crop.height <= 1 + slack)
    }

    @Test
    fun ratiosAreMeasuredInPixels() {
        for (ratio in CropRatio.entries) {
            val within = ratio.within(frame) ?: continue
            val crop = CropRect().fitted(within)
            val expected = if (ratio == CropRatio.ORIGINAL) 0.75f else ratio.value!!
            assertInside(crop, ratio.name)
            assertEquals(ratio.name, expected, crop.width * frame.width / (crop.height * frame.height), 1e-3f)
        }
    }

    @Test
    fun draggingNeverLeavesThePhotoAndKeepsTheRatio() {
        val start = CropRect(0.2f, 0.3f, 0.5f, 0.4f)
        for (handle in CropHandle.entries) {
            for (dx in listOf(-2f, -0.1f, 0f, 0.1f, 2f)) {
                for (dy in listOf(-2f, -0.1f, 0f, 0.1f, 2f)) {
                    assertInside(start.resized(handle, dx, dy, null), "$handle $dx $dy")
                    val locked = start.resized(handle, dx, dy, 1.25f)
                    assertInside(locked, "$handle $dx $dy locked")
                    assertEquals("$handle $dx $dy", 1.25f, locked.width / locked.height, 1e-3f)
                }
            }
        }
    }

    @Test
    fun theOppositeCornerStaysPut() {
        val start = CropRect(0.2f, 0.3f, 0.5f, 0.4f)
        val result = start.resized(CropHandle.TOP_LEFT, 0.1f, 0.05f, null)
        assertEquals(0.3f, result.x, 1e-6f)
        assertEquals(0.35f, result.y, 1e-6f)
        assertEquals(0.7f, result.x + result.width, 1e-6f)
        assertEquals(0.7f, result.y + result.height, 1e-6f)
    }

    @Test
    fun movingStopsAtTheEdges() {
        val start = CropRect(0.2f, 0.3f, 0.5f, 0.4f)
        assertEquals(CropRect(0.5f, 0f, 0.5f, 0.4f), start.moved(3f, -3f))
        assertEquals(CropRect(), CropRect().moved(0.4f, 0.4f))
    }
}
