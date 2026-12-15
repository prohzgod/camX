package com.alfred.camx.imaging

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhotoProcessorTest {
    private fun bitmap(color: Int, config: Bitmap.Config = Bitmap.Config.ARGB_8888): Bitmap =
        Bitmap.createBitmap(7, 5, config).apply { eraseColor(color) }

    @Test
    fun exposureReachesEveryPixelAndKeepsTheSource() = runBlocking {
        val before = Color.rgb(100, 0, 255)
        val source = bitmap(before)

        val result = PhotoProcessor.adjustExposure(source, 1f)

        for (y in 0 until result.height) {
            for (x in 0 until result.width) {
                assertEquals(Color.rgb(138, 0, 255), result.getPixel(x, y))
            }
        }
        assertEquals(before, source.getPixel(0, 0))
    }

    @Test
    fun nativeErrorsBecomeExceptions() {
        val invalid = assertThrows(ImagingException::class.java) {
            runBlocking { PhotoProcessor.adjustExposure(bitmap(Color.GRAY), Float.NaN) }
        }
        assertEquals(ImagingException.Reason.INVALID_PARAMETER, invalid.reason)

        val unsupported = assertThrows(ImagingException::class.java) {
            checkNativeResult(NativeImaging.adjustExposure(bitmap(Color.GRAY, Bitmap.Config.RGB_565), 1f))
        }
        assertEquals(ImagingException.Reason.UNSUPPORTED_BITMAP, unsupported.reason)
    }
}
