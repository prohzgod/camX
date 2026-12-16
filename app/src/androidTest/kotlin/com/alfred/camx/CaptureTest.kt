package com.alfred.camx

import android.Manifest
import android.provider.MediaStore
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CaptureTest {
    private val compose = createAndroidComposeRule<MainActivity>()

    // Cấp quyền trước khi mở activity, nếu không hộp thoại hệ thống sẽ che màn hình.
    @get:Rule
    val rules: RuleChain = RuleChain
        .outerRule(GrantPermissionRule.grant(Manifest.permission.CAMERA))
        .around(compose)

    @Test
    fun shutterSavesAPhotoToTheGallery() {
        val before = savedPhotos()
        val shutter = compose.activity.getString(R.string.take_photo)
        val lastPhoto = compose.activity.getString(R.string.open_last_photo)

        compose.waitUntil(TIMEOUT_MILLIS) {
            compose.onAllNodes(hasContentDescription(shutter) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription(shutter).performClick()
        compose.waitUntil(TIMEOUT_MILLIS) {
            compose.onAllNodes(hasContentDescription(lastPhoto)).fetchSemanticsNodes().isNotEmpty()
        }

        val added = savedPhotos() - before.keys
        assertEquals(1, added.size)
        assertTrue("Photo is empty", added.values.single() > 0)
    }

    @Test
    fun tappingTheViewfinderFocusesAndZoomKeepsWorking() {
        val activity = compose.activity
        val shutter = activity.getString(R.string.take_photo)
        compose.waitUntil(TIMEOUT_MILLIS) {
            compose.onAllNodes(hasContentDescription(shutter) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }

        compose.onNodeWithContentDescription(activity.getString(R.string.viewfinder)).performClick()
        val ring = hasContentDescription(activity.getString(R.string.clear_focus))
        compose.waitUntil(TIMEOUT_MILLIS) { compose.onAllNodes(ring).fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithContentDescription(activity.getString(R.string.zoom_to, "2")).performClick()
        val viewModel = ViewModelProvider(activity)[CameraViewModel::class.java]
        compose.waitUntil(TIMEOUT_MILLIS) { viewModel.zoom.value == 2f }

        compose.onNode(ring).performClick()
        compose.waitUntil(TIMEOUT_MILLIS) { compose.onAllNodes(ring).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun everyThemeDrawsItsOwnShutterAndIsRemembered() {
        val activity = compose.activity
        val viewModel = ViewModelProvider(activity)[CameraViewModel::class.java]
        val shutter = hasContentDescription(activity.getString(R.string.take_photo))
        compose.waitUntil(TIMEOUT_MILLIS) {
            compose.onAllNodes(shutter and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }

        val drawings = AppTheme.entries.map { theme ->
            compose.runOnUiThread { viewModel.updateSettings { it.copy(theme = theme) } }
            compose.waitForIdle()
            assertEquals(theme, CameraSettingsStore(activity).load().theme)
            val pixels = compose.onNode(shutter).captureToImage().toPixelMap()
            listOf(0.5f to 0.5f, 0.5f to 0.04f, 0.5f to 0.25f).map { (x, y) ->
                pixels[(x * pixels.width).toInt(), (y * pixels.height).toInt()]
            }
        }

        assertEquals("Two shutters look the same", drawings.size, drawings.toSet().size)
        compose.runOnUiThread { viewModel.updateSettings { CameraSettings() } }
    }

    @Test
    fun speaksVietnameseByDefaultAndEnglishWhenChosen() {
        val scenario = compose.activityRule.scenario
        fun language(chosen: AppLanguage): String {
            lateinit var text: String
            scenario.onActivity { activity ->
                ViewModelProvider(activity)[CameraViewModel::class.java].updateSettings { it.copy(language = chosen) }
            }
            scenario.recreate()
            scenario.onActivity { text = it.getString(R.string.take_photo) }
            return text
        }

        assertEquals("Chụp ảnh", compose.activity.getString(R.string.take_photo))
        assertEquals("Take photo", language(AppLanguage.ENGLISH))
        assertEquals("Chụp ảnh", language(AppLanguage.VIETNAMESE))
        repeat(15) {
            Thread.sleep(it * 150L)
            language(AppLanguage.entries[it % 2])
        }
        language(AppLanguage.VIETNAMESE)
    }

    @Test
    fun stampOnCaptureSavesASecondPhoto() {
        val before = savedPhotos()
        val viewModel = ViewModelProvider(compose.activity)[CameraViewModel::class.java]
        compose.runOnUiThread { viewModel.updateSettings { it.copy(stampOnCapture = true) } }
        compose.waitUntil(TIMEOUT_MILLIS) { viewModel.state.value.ready }
        compose.runOnUiThread { viewModel.onShutter() }
        compose.waitUntil(TIMEOUT_MILLIS) { savedPhotos().size == before.size + 2 }
        compose.runOnUiThread { viewModel.updateSettings { CameraSettings() } }
    }

    @Test
    fun levelLineIsDrawnWhenThePhoneIsUpright() {
        val activity = compose.activity
        val viewModel = ViewModelProvider(activity)[CameraViewModel::class.java]
        compose.runOnUiThread { viewModel.updateSettings { CameraSettings(grid = true) } }
        // Máy ảo mặc định đứng thẳng, nên đường cân bằng phải nằm ngang và đổi sang màu "đã thẳng".
        compose.waitUntil(TIMEOUT_MILLIS) { viewModel.tilt.value?.let { abs(it) < 1 } == true }
        compose.waitForIdle()

        val pixels = compose.onNodeWithContentDescription(activity.getString(R.string.viewfinder)).captureToImage().toPixelMap()
        val center = pixels[pixels.width / 2, pixels.height / 2]
        val expected = FrameColors.Good
        val difference = maxOf(
            abs(center.red - expected.red),
            abs(center.green - expected.green),
            abs(center.blue - expected.blue),
        )
        assertTrue("Center pixel is $center", difference < 0.05f)
    }

    /** Id và dung lượng ảnh do app tạo trong Pictures/CamX. */
    private fun savedPhotos(): Map<Long, Long> {
        val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.SIZE)
        return compose.activity.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            "${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
            arrayOf("Pictures/CamX/"),
            null,
        )!!.use { cursor ->
            buildMap { while (cursor.moveToNext()) put(cursor.getLong(0), cursor.getLong(1)) }
        }
    }

    private companion object {
        const val TIMEOUT_MILLIS = 60_000L
    }
}
