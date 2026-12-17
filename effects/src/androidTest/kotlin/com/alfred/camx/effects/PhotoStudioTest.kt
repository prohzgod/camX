package com.alfred.camx.effects

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhotoStudioTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val studio = PhotoStudio(instrumentation.targetContext)
    private val photo: Bitmap = instrumentation.context.assets.open("pose.jpg").use { input ->
        checkNotNull(BitmapFactory.decodeStream(input)).let { Bitmap.createScaledBitmap(it, 720, 720 * it.height / it.width, true) }
    }

    @After
    fun close() = studio.close()

    private val people by lazy { runBlocking { studio.look(photo) } }

    private fun render(look: Look): Bitmap = runBlocking { studio.render(photo, people, look) }

    /** Trung bình mỗi điểm ảnh đổi bao nhiêu, tách riêng phần người và phần nền. */
    private fun change(result: Bitmap): Pair<Float, Float> {
        assertEquals(photo.width to photo.height, result.width to result.height)
        val mask = checkNotNull(people.mask)
        var person = 0f
        var personCount = 0
        var back = 0f
        var backCount = 0
        for (y in 0 until photo.height step 6) {
            for (x in 0 until photo.width step 6) {
                val a = photo.getPixel(x, y)
                val b = result.getPixel(x, y)
                val apart = (abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b))) / 3f
                val at = mask.at((x + 0.5f) / photo.width, (y + 0.5f) / photo.height)
                if (at > 0.97f) { person += apart; personCount++ }
                if (at < 0.03f) { back += apart; backCount++ }
            }
        }
        return (person / personCount to back / backCount).also { Log.i("CamXStudio", "person ${it.first}, back ${it.second}") }
    }

    @Test
    fun findsPersonAndFace() {
        assertTrue(people.hasPerson)
        assertTrue(people.hasFace)
    }

    @Test
    fun blursOnlyTheBackdrop() {
        for (backdrop in listOf(Backdrop.SOFT, Backdrop.DISC, Backdrop.SWIRL)) {
            val (person, back) = change(render(Look(PortraitLook(backdrop, blur = 1f))))
            assertTrue("$backdrop: người đổi $person", person < 3f)
            assertTrue("$backdrop: nền chỉ đổi $back", back > person + 1f)
        }
    }

    @Test
    fun replacesTheBackdrop() {
        val (person, back) = change(render(Look(PortraitLook(Backdrop.WALL, wall = 0xB4564A))))
        assertTrue("người đổi $person", person < 3f)
        assertTrue("nền đổi $back", back > 20f)
    }

    @Test
    fun paintsTheFaceAndNothingElse() {
        val (_, back) = change(render(Look(PortraitLook(makeup = MakeupStyle.CLASSIC.makeup, skin = Skin(1f, 1f, 1f, 1f)))))
        assertTrue("nền đổi $back", back < 1.5f)

        // Môi phải đỏ lên so với ảnh gốc.
        val mesh = people.faces.first().mesh
        val red = render(Look(PortraitLook(makeup = Makeup(lips = Tint(0xFF0000, 1f)))))
        val x = ((mesh.x(0) + mesh.x(13)) / 2 * photo.width).toInt()
        val y = ((mesh.y(0) + mesh.y(13)) / 2 * photo.height).toInt()
        fun redness(bitmap: Bitmap) = bitmap.getPixel(x, y).let { Color.red(it) - (Color.green(it) + Color.blue(it)) / 2 }
        assertTrue("${redness(photo)} -> ${redness(red)}", redness(red) > redness(photo) + 15)
    }

    @Test
    fun everyLookRenders() {
        val looks = PortraitLight.entries.map { Look(PortraitLook(light = it, lightAmount = 1f)) } +
            Filter.entries.map { Look(filter = it) } +
            Look(PortraitLook(shape = FaceShape(1f, 1f))) +
            Look(PortraitLook(Backdrop.DISC, skin = Skin(0.5f), shape = FaceShape(0.5f, 0.5f)), Filter.KEEP_PERSON_COLOR)
        for (look in looks) {
            val result = render(look)
            if (look.isOff) assertEquals(photo, result) else assertTrue("$look", change(result).toList().sum() > 0.05f)
        }
    }

    @Test
    fun joinsSeveralShots() {
        val mirrored = Bitmap.createBitmap(
            photo, 0, 0, photo.width, photo.height, android.graphics.Matrix().apply { setScale(-1f, 1f) }, true,
        )
        runBlocking {
            val clones = studio.clones(listOf({ photo }, { mirrored }))
            assertEquals(photo.width, clones.width)
            val trail = studio.trail(listOf(mirrored, photo))
            assertTrue("người ở khung cuối phải rõ nét", change(trail).first < 3f)
            val double = studio.doubleExposure(photo, checkNotNull(people.mask), mirrored)
            assertTrue("nền phải là giấy trắng", change(double).second > 10f)
        }
    }
}
