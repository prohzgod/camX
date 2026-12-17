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

    private fun asset(name: String): Bitmap = instrumentation.context.assets.open(name).use { input ->
        checkNotNull(BitmapFactory.decodeStream(input)).let { Bitmap.createScaledBitmap(it, 720, 720 * it.height / it.width, true) }
    }

    /** Người đứng xa, thấy cả người. */
    private val body by lazy { asset("pose.jpg") }

    /** Người chụp cận, nhìn thẳng vào máy. */
    private val portrait by lazy { asset("portrait.jpg") }

    @After
    fun close() = studio.close()

    private fun look(photo: Bitmap) = runBlocking { studio.look(photo) }

    private fun render(photo: Bitmap, people: PhotoPeople, look: Look): Bitmap = runBlocking { studio.render(photo, people, look) }

    /** Trung bình mỗi điểm ảnh đổi bao nhiêu, tách riêng phần người và phần nền. */
    private fun change(photo: Bitmap, people: PhotoPeople, result: Bitmap): Pair<Float, Float> {
        assertEquals(photo.width to photo.height, result.width to result.height)
        val mask = checkNotNull(people.mask)
        var person = 0f
        var personCount = 0
        var back = 0f
        var backCount = 0
        for (y in 0 until photo.height step 6) {
            for (x in 0 until photo.width step 6) {
                val apart = apart(photo.getPixel(x, y), result.getPixel(x, y))
                val at = mask.at((x + 0.5f) / photo.width, (y + 0.5f) / photo.height)
                if (at > 0.97f) { person += apart; personCount++ }
                if (at < 0.03f) { back += apart; backCount++ }
            }
        }
        return (person / personCount to back / backCount).also { Log.i("CamXStudio", "person ${it.first}, back ${it.second}") }
    }

    private fun apart(a: Int, b: Int) =
        (abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b))) / 3f

    @Test
    fun findsPersonAndFace() {
        assertTrue(look(body).hasPerson)
        val people = look(portrait)
        assertTrue("person", people.hasPerson)
        assertTrue("face", people.hasFace)
    }

    @Test
    fun blursOnlyTheBackdrop() {
        val people = look(body)
        for (backdrop in listOf(Backdrop.SOFT, Backdrop.DISC, Backdrop.SWIRL)) {
            val (person, back) = change(body, people, render(body, people, Look(PortraitLook(backdrop, blur = 1f))))
            assertTrue("$backdrop: người đổi $person", person < 3f)
            assertTrue("$backdrop: nền chỉ đổi $back", back > person + 1f)
        }
    }

    @Test
    fun replacesTheBackdrop() {
        val people = look(body)
        val (person, back) = change(body, people, render(body, people, Look(PortraitLook(Backdrop.WALL, wall = 0xB4564A))))
        assertTrue("người đổi $person", person < 3f)
        assertTrue("nền đổi $back", back > 20f)
    }

    @Test
    fun paintsTheFaceAndNothingElse() {
        val people = look(portrait)
        val full = PortraitLook(makeup = MakeupStyle.CLASSIC.makeup, skin = Skin(1f, 1f, 1f, 1f))
        val (person, back) = change(portrait, people, render(portrait, people, Look(full)))
        assertTrue("nền đổi $back, người đổi $person", back < 1.5f && person > back)

        // Môi phải đỏ lên so với ảnh gốc.
        val mesh = people.faces.first().mesh
        val red = render(portrait, people, Look(PortraitLook(makeup = Makeup(lips = Tint(0xFF0000, 1f)))))
        val x = ((mesh.x(17) + mesh.x(14)) / 2 * portrait.width).toInt()
        val y = ((mesh.y(17) + mesh.y(14)) / 2 * portrait.height).toInt()
        fun redness(bitmap: Bitmap) = bitmap.getPixel(x, y).let { Color.red(it) - (Color.green(it) + Color.blue(it)) / 2 }
        assertTrue("${redness(portrait)} -> ${redness(red)}", redness(red) > redness(portrait) + 15)
    }

    @Test
    fun smoothsSkinWithoutBlurringTheEyes() {
        val people = look(portrait)
        val result = render(portrait, people, Look(PortraitLook(skin = Skin(smooth = 1f))))
        val mesh = people.faces.first().mesh

        /** Độ gồ ghề quanh một điểm trên mặt. */
        fun roughness(bitmap: Bitmap, point: Int, reach: Int): Float {
            val x = (mesh.x(point) * bitmap.width).toInt()
            val y = (mesh.y(point) * bitmap.height).toInt()
            return (-reach..reach).sumOf { i -> (-reach..reach).sumOf { j -> apart(bitmap.getPixel(x + i, y + j), bitmap.getPixel(x + i + 1, y + j)).toDouble() } }.toFloat()
        }
        val cheek = roughness(result, 50, 8) / roughness(portrait, 50, 8)
        // 468 là giữa tròng mắt trái trong ảnh.
        val eye = roughness(result, 468, 3) / roughness(portrait, 468, 3)
        assertTrue("má còn $cheek, mắt còn $eye", cheek < 0.85f && eye > 0.9f)
    }

    @Test
    fun everyLookRenders() {
        val people = look(portrait)
        val looks = PortraitLight.entries.map { Look(PortraitLook(light = it, lightAmount = 1f)) } +
            Filter.entries.map { Look(filter = it) } +
            Look(PortraitLook(shape = FaceShape(1f, 1f))) +
            Look(PortraitLook(Backdrop.DISC, skin = Skin(0.5f), shape = FaceShape(0.5f, 0.5f)), Filter.KEEP_PERSON_COLOR)
        for (look in looks) {
            val result = render(portrait, people, look)
            if (look.isOff) {
                assertEquals(portrait, result)
            } else {
                assertTrue("$look", change(portrait, people, result).toList().sum() > 0.05f)
            }
        }
    }

    @Test
    fun keepPictures() {
        val people = look(portrait)
        keep(portrait, "e0")
        val skin = Skin(0.7f, 0.3f, 0.35f, 0.6f)
        keep(render(portrait, people, Look(PortraitLook(skin = skin))), "e1skin")
        for (style in listOf(MakeupStyle.NATURAL, MakeupStyle.CLASSIC, MakeupStyle.SMOKY)) {
            keep(render(portrait, people, Look(PortraitLook(Backdrop.DISC, skin = Skin(0.4f), makeup = style.makeup))), "e2$style")
        }
        keep(render(portrait, people, Look(PortraitLook(shape = FaceShape(1f, 1f)))), "e3shape")
        keep(render(portrait, people, Look(PortraitLook(light = PortraitLight.STAGE))), "e4stage")
        keep(render(portrait, people, Look(PortraitLook(light = PortraitLight.RIM))), "e5rim")
        keep(render(portrait, people, Look(PortraitLook(Backdrop.WALL))), "e6wall")
        val far = look(body)
        keep(render(body, far, Look(PortraitLook(Backdrop.SWIRL))), "e7swirl")
        keep(render(body, far, Look(filter = Filter.PLANET)), "e8planet")
        keep(render(body, far, Look(filter = Filter.KEEP_PERSON_COLOR)), "e9pop")
    }

    @Test
    fun joinsSeveralShots() {
        val people = look(body)
        val mirrored = Bitmap.createBitmap(
            body, 0, 0, body.width, body.height, android.graphics.Matrix().apply { setScale(-1f, 1f) }, true,
        )
        runBlocking {
            val clones = studio.clones(listOf({ body }, { mirrored }))
            assertEquals(body.width, clones.width)
            val trail = studio.trail(listOf(mirrored, body))
            assertTrue("người ở khung cuối phải rõ nét", change(body, people, trail).first < 3f)
            val double = studio.doubleExposure(body, checkNotNull(people.mask), mirrored)
            assertTrue("nền phải là giấy trắng", change(body, people, double).second > 10f)
        }
    }
}

/** Chỉ ở nhánh xem thử. */
internal fun keep(bitmap: android.graphics.Bitmap, name: String, width: Int = 420) {
    val i = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
    val soft = bitmap.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
    val small = android.graphics.Bitmap.createScaledBitmap(soft, width, width * soft.height / soft.width, true)
    val file = java.io.File(i.targetContext.getExternalFilesDir(null), "$name.jpg")
    file.outputStream().use { small.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, it) }
    for (c in listOf("mkdir -p /data/local/tmp/keep", "cp ${file.path} /data/local/tmp/keep/$name.jpg")) {
        android.os.ParcelFileDescriptor.AutoCloseInputStream(i.uiAutomation.executeShellCommand(c)).use { it.readBytes() }
    }
}
