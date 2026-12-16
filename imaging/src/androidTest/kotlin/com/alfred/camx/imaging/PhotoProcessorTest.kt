package com.alfred.camx.imaging

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhotoProcessorTest {
    private val source = PixelSize(60, 80)

    private fun photo(config: Bitmap.Config = Bitmap.Config.ARGB_8888): Bitmap {
        val bitmap = Bitmap.createBitmap(source.width, source.height, config)
        for (y in 0 until source.height) {
            for (x in 0 until source.width) bitmap.setPixel(x, y, Color.rgb(x * 4, y * 3, (x + y) % 256))
        }
        return bitmap
    }

    private fun blank(size: PixelSize) = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)

    private fun pixels(bitmap: Bitmap) = IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }

    @Test
    fun flippingMirrorsExactlyWhatIsOnScreen() {
        val geometry = Geometry(quarterTurns = 1, crop = CropRect(0.1f, 0.25f, 0.5f, 0.5f))
        fun rendered(geometry: Geometry) = blank(geometry.outputSize(source)).also {
            PhotoProcessor.render(photo(), it, geometry)
        }
        val before = rendered(geometry)
        val across = rendered(geometry.flippedHorizontally())
        val over = rendered(geometry.flippedVertically())
        for (y in 0 until before.height) {
            for (x in 0 until before.width) {
                assertEquals(before.getPixel(x, y), across.getPixel(before.width - 1 - x, y))
                assertEquals(before.getPixel(x, y), over.getPixel(x, before.height - 1 - y))
            }
        }
    }

    @Test
    fun nothingChangesWithoutEdits() {
        val result = blank(source)
        PhotoProcessor.render(photo(), result)
        assertArrayEquals(pixels(photo()), pixels(result))
    }

    @Test
    fun turningRightMovesTheBottomLeftCornerToTheTopLeft() {
        val geometry = Geometry().turnedRight()
        val size = geometry.outputSize(source)
        val result = blank(size)

        PhotoProcessor.render(photo(), result, geometry)

        assertEquals(PixelSize(80, 60), size)
        assertEquals(photo().getPixel(0, 79), result.getPixel(0, 0))
        assertEquals(photo().getPixel(59, 79), result.getPixel(0, 59))
        assertEquals(Geometry(), geometry.turnedLeft())
    }

    @Test
    fun looksAndSlidersReachTheNativeCode() {
        val mono = blank(source)
        val texture = PhotoProcessor.lookTexture("bao-chi")
        PhotoProcessor.render(photo(), mono, lut = PhotoProcessor.bakeLook("bao-chi"))
        assertEquals(0.4f, texture.grain, 1e-6f)
        pixels(mono).forEach {
            assertEquals(Color.red(it).toFloat(), Color.green(it).toFloat(), 1f)
            assertEquals(Color.green(it).toFloat(), Color.blue(it).toFloat(), 1f)
        }

        // Mỗi thanh chỉnh phải làm ảnh khác đi, tức là thứ tự tham số hai bên khớp nhau về số lượng.
        for (adjustment in Adjustment.entries) {
            val result = blank(source)
            PhotoProcessor.render(photo(), result, adjustments = Adjustments().with(adjustment, 1f))
            assertFalse("$adjustment has no effect", pixels(photo()).contentEquals(pixels(result)))
        }
        val brighter = blank(source)
        PhotoProcessor.render(photo(), brighter, adjustments = Adjustments().with(Adjustment.BRIGHTNESS, 0.5f))
        assertEquals(138f, Color.red(brighter.getPixel(25, 0)).toFloat(), 14f)
    }

    @Test
    fun tweaksSurviveTheRoundTripAndChangeTheLook() {
        val tweaks = LookTweaks(contrast = 0.4f, grain = 0.7f, lensFilter = LensFilter.RED, hueShift = List(8) { it / 10f })
        assertEquals(tweaks, LookTweaks.fromFloats(tweaks.toFloats().toList()))
        assertNull(LookTweaks.fromFloats(listOf(1f)))
        assertEquals(0.7f, PhotoProcessor.lookTexture("muot", tweaks).grain, 1e-6f)
        assertFalse(
            PhotoProcessor.bakeLook("muot", size = 5).bytes.contentEquals(PhotoProcessor.bakeLook("muot", tweaks, 5).bytes),
        )
    }

    @Test
    fun badInputBecomesAnExceptionInsteadOfACrash() {
        fun reason(block: () -> Unit) = assertThrows(ImagingException::class.java, block).reason

        val bitmap = photo()
        assertEquals(ImagingException.Reason.INVALID_PARAMETER, reason { PhotoProcessor.render(bitmap, bitmap) })
        assertEquals(
            ImagingException.Reason.UNSUPPORTED_BITMAP,
            reason { PhotoProcessor.render(photo(Bitmap.Config.RGB_565), blank(source)) },
        )
        assertEquals(
            ImagingException.Reason.INVALID_PARAMETER,
            reason { PhotoProcessor.render(photo(), blank(source), Geometry(angle = Float.NaN)) },
        )
        assertEquals(ImagingException.Reason.INVALID_PARAMETER, reason { PhotoProcessor.bakeLook("khong-co") })
        assertNull(PhotoProcessor.parseCube("hello".toByteArray()))
        val cube = "LUT_3D_SIZE 2\n" + (0..7).joinToString("\n") { "${it and 1} ${it shr 1 and 1} ${it shr 2}" }
        assertNotNull(PhotoProcessor.parseCube(cube.toByteArray()))
    }
}
