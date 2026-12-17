package com.alfred.camx

import android.Manifest
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.alfred.camx.camera.VideoQuality
import com.alfred.camx.effects.PortraitLight
import com.alfred.camx.modes.CaptureMode
import com.alfred.camx.modes.Creative
import com.alfred.camx.modes.Looks
import com.alfred.camx.modes.ModeState
import com.alfred.camx.modes.VideoOptions
import com.alfred.camx.modes.VideoStyle
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ModesTest {
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain
        .outerRule(GrantPermissionRule.grant(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        .around(compose)

    private val viewModel by lazy { ViewModelProvider(compose.activity)[CameraViewModel::class.java] }
    private val state get() = viewModel.state.value

    @Before
    fun waitForCamera() = waitUntilReady()

    @After
    fun forgetEverything() {
        compose.runOnUiThread { viewModel.changeLooks { Looks() } }
        compose.runOnUiThread { viewModel.saveLooks() }
        compose.runOnUiThread { viewModel.changeModes { ModeState() } }
    }

    private fun waitUntilReady() {
        compose.waitUntil(TIMEOUT_MILLIS) { state.ready || state.error != null }
        assertEquals("${state.modes}", null, state.error?.let(compose.activity::getString))
    }

    /** Đổi chế độ rồi chờ camera mở lại đúng như chế độ đó cần. */
    private fun switch(change: (ModeState) -> ModeState) {
        compose.runOnUiThread { viewModel.changeModes(change) }
        compose.waitForIdle()
        waitUntilReady()
        assertFalse("Hiệu ứng hỏng ở ${state.modes}", state.modes.effectsBroken)
    }

    private fun shot() = checkNotNull(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())

    private fun press() = compose.runOnUiThread { viewModel.onShutter() }

    /** Quay chừng này giây rồi trả về video đã lưu. */
    private fun film(millis: Long): Uri {
        press()
        compose.waitUntil(TIMEOUT_MILLIS) { viewModel.recording.value?.started == true }
        Thread.sleep(millis)
        keep(shot(), "c${state.modes.video.style}", 300)
        press()
        compose.waitUntil(TIMEOUT_MILLIS) { viewModel.recording.value == null }
        assertEquals(null, state.error?.let(compose.activity::getString))
        assertTrue(state.lastIsVideo)
        return checkNotNull(state.lastPhoto)
    }

    private class Clip(val millis: Long, val width: Int, val height: Int, val pixels: List<Int>)

    private fun read(video: Uri): Clip = MediaMetadataRetriever().use { reader ->
        reader.setDataSource(compose.activity, video)
        fun number(key: Int) = checkNotNull(reader.extractMetadata(key)).toLong()
        val frame = checkNotNull(reader.getFrameAtTime(0))
        Clip(
            number(MediaMetadataRetriever.METADATA_KEY_DURATION),
            frame.width,
            frame.height,
            (1..8).flatMap { x -> (1..8).map { y -> frame.getPixel(frame.width * x / 9, frame.height * y / 9) } },
        ).also { Log.i("CamXTest", "${it.millis} ms, ${it.width} x ${it.height}") }
    }

    private fun spread(color: Int) = maxOf(Color.red(color), Color.green(color), Color.blue(color)) -
        minOf(Color.red(color), Color.green(color), Color.blue(color))

    @Test
    fun everyModeOpensWithoutErrors() {
        for (mode in CaptureMode.entries) {
            val name = compose.activity.getString(mode.label)
            compose.onNode(hasText(name) and isSelectable()).performClick()
            compose.waitForIdle()
            waitUntilReady()
            compose.onNode(hasText(name) and isSelectable()).assertIsSelected()
            Thread.sleep(2500)
            keep(shot(), "a${mode.ordinal}$mode", 360)
        }
        for (tab in listOf(R.string.portrait_skin, R.string.portrait_makeup, R.string.portrait_light, R.string.portrait_shape)) {
            compose.onNode(hasText(compose.activity.getString(tab)) and isSelectable()).performClick()
            if (tab == R.string.portrait_makeup) compose.onNode(hasText("Son") and isSelectable()).performClick()
            compose.waitForIdle(); Thread.sleep(600)
            keep(shot(), "d${compose.activity.resources.getResourceEntryName(tab)}", 360)
        }
        for (creative in Creative.entries) {
            switch { it.copy(mode = CaptureMode.CREATIVE, creative = creative) }
            Thread.sleep(1500)
            keep(shot(), "b$creative", 300)
        }
    }

    @Test
    fun plainVideoIsSavedWithTheRightShape() {
        switch { it.copy(mode = CaptureMode.VIDEO, video = VideoOptions(VideoQuality.HD, sound = false)) }
        val clip = read(film(2_000))
        assertTrue("${clip.millis} ms", clip.millis > 800)
        assertEquals(16f / 9, maxOf(clip.width, clip.height).toFloat() / minOf(clip.width, clip.height), 0.02f)
    }

    @Test
    fun theVideoCarriesTheEffectsSeenOnScreen() {
        compose.runOnUiThread {
            viewModel.changeLooks { it.copy(video = it.video.copy(light = PortraitLight.MONO, lightAmount = 1f)) }
        }
        switch { it.copy(mode = CaptureMode.VIDEO, video = VideoOptions(VideoQuality.HD, sound = false)) }
        assertTrue(state.plan.effects)
        val clip = read(film(3_000))
        // Đen trắng thì ba màu phải bằng nhau, chỉ lệch chút ít vì nén video.
        assertTrue("${clip.pixels.map(::spread)}", clip.pixels.map(::spread).average() < 8)
        assertTrue("Video đen thui", clip.pixels.any { Color.green(it) > 40 })
    }

    @Test
    fun timeLapsePlaysFasterThanItWasFilmed() {
        switch { it.copy(mode = CaptureMode.VIDEO, video = VideoOptions(VideoQuality.HD, style = VideoStyle.LAPSE, speedUp = 4)) }
        val clip = read(film(6_000))
        assertTrue("${clip.millis} ms", clip.millis in 300..3_500)
    }

    @Test
    fun portraitKeepsTheOriginalAndSavesAnEditedCopy() {
        compose.runOnUiThread { viewModel.changeLooks { it.copy(portrait = it.portrait.copy(light = PortraitLight.MONO, lightAmount = 1f)) } }
        switch { it.copy(mode = CaptureMode.PORTRAIT) }
        press()
        compose.waitUntil(TIMEOUT_MILLIS) { !state.capturing && state.processing == 0 && state.lastPhoto != null }
        assertEquals(null, state.error?.let(compose.activity::getString))
        val photo = PhotoFiles(compose.activity).open(checkNotNull(state.lastPhoto), maxSide = 400)
        val colors = (1..8).map { spread(photo.getPixel(photo.width * it / 9, photo.height / 2)) }
        assertTrue("$colors", colors.average() < 6)
    }

    @Test
    fun lightPaintingGathersFramesUntilStopped() {
        switch { it.copy(mode = CaptureMode.CREATIVE, creative = Creative.LIGHT) }
        press()
        compose.waitUntil(TIMEOUT_MILLIS) { state.stacking }
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.stacking_stop)).assertExists()
        Thread.sleep(2_000)
        press()
        compose.waitUntil(TIMEOUT_MILLIS) { !state.capturing && state.lastPhoto != null }
        val photo = PhotoFiles(compose.activity).open(checkNotNull(state.lastPhoto))
        assertTrue("${photo.width} x ${photo.height}", photo.height > photo.width && photo.width >= 480)
        assertTrue((1..8).any { Color.green(photo.getPixel(photo.width * it / 9, photo.height / 2)) > 40 })
    }

    @Test
    fun modesThatNeedAPersonSayWhenNobodyIsThere() {
        for (creative in listOf(Creative.CLONE, Creative.TRAIL)) {
            switch { it.copy(mode = CaptureMode.CREATIVE, creative = creative) }
            press()
            compose.waitUntil(TIMEOUT_MILLIS) { !state.capturing && state.error != null }
            assertEquals(R.string.error_nobody, state.error)
            assertTrue(viewModel.unfinished.value.photos.isEmpty())
        }
    }

    @Test
    fun manualExposureReachesTheSensor() {
        switch { it.copy(mode = CaptureMode.PRO) }
        val range = state.manual?.iso ?: return
        compose.waitUntil(TIMEOUT_MILLIS) { viewModel.metering.value != null }
        val wanted = (range.first * 2).coerceAtMost(range.last)
        compose.runOnUiThread { viewModel.setManual(viewModel.manual.value.copy(iso = wanted)) }
        compose.waitUntil(TIMEOUT_MILLIS) { abs((viewModel.metering.value?.iso ?: 0) - wanted) <= wanted / 10 }
        compose.waitUntil(TIMEOUT_MILLIS) { viewModel.histogram.value != null }
    }

    private companion object {
        const val TIMEOUT_MILLIS = 60_000L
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
