package com.alfred.camx.analysis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SceneImageTest {
    @Test
    fun shrinksByAveragingAndKeepsColorsInPlace() {
        val bitmap = Bitmap.createBitmap(480, 640, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(200, 100, 50))
        canvas.drawRect(0f, 320f, 480f, 640f, Paint().apply { color = Color.rgb(10, 20, 30) })
        // Một nửa của mỗi ô 2 × 2 ở góc trên bên trái.
        for (x in 0 until 40 step 2) for (y in 0 until 40) bitmap.setPixel(x, y, Color.rgb(0, 0, 250))

        val image = SceneImage.from(bitmap)
        assertEquals(240 to 320, image.width to image.height)
        fun at(x: Int, y: Int) = (y * image.width + x).let { Triple(image.red[it], image.green[it], image.blue[it]) }
        assertEquals(Triple(200f, 100f, 50f), at(200, 10))
        assertEquals(Triple(10f, 20f, 30f), at(200, 300))
        assertEquals(Triple(100f, 50f, 150f), at(5, 5))
    }
}
