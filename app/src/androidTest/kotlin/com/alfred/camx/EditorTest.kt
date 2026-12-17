package com.alfred.camx

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.alfred.camx.editor.BuiltInLook
import com.alfred.camx.editor.EditorActivity
import com.alfred.camx.editor.EditorTab
import com.alfred.camx.editor.EditorViewModel
import com.alfred.camx.effects.PortraitLight
import com.alfred.camx.stamp.ShotInfo
import com.alfred.camx.stamp.Stamp
import com.alfred.camx.stamp.StampField
import com.alfred.camx.stamp.StampRenderer
import com.alfred.camx.stamp.StampStyle
import java.time.LocalDate
import java.time.LocalTime
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class EditorTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver = context.contentResolver
    private val files = PhotoFiles(context)
    private val created = mutableListOf<Uri>()

    @After
    fun deletePhotos() = created.forEach { resolver.delete(it, null, null) }

    /** Ảnh ngang 800 × 600 ghi nhãn "xoay phải 90 độ", như ảnh chụp dọc của nhiều máy. */
    private fun addPhoto(): Uri {
        val bitmap = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.rgb(60, 120, 180))
            drawRect(0f, 0f, 400f, 600f, Paint().apply { color = Color.rgb(200, 80, 40) })
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "editor_test_${System.nanoTime()}")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/CamX")
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
        created += uri
        resolver.openOutputStream(uri)!!.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        resolver.openFileDescriptor(uri, "rw")!!.use { file ->
            ExifInterface(file.fileDescriptor).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2026:12:16 17:30:00")
                setAttribute(ExifInterface.TAG_MODEL, "Test phone")
                setLatLong(21.0285, 105.8542)
                saveAttributes()
            }
        }
        return uri
    }

    private fun bytes(uri: Uri) = resolver.openInputStream(uri)!!.use { it.readBytes() }

    private fun edit(photo: Uri, block: (EditorActivity, EditorViewModel) -> Unit) {
        val intent = Intent(context, EditorActivity::class.java).setData(photo)
        ActivityScenario.launch<EditorActivity>(intent).use { scenario ->
            lateinit var activity: EditorActivity
            scenario.onActivity { activity = it }
            val viewModel = ViewModelProvider(activity)[EditorViewModel::class.java]
            compose.waitUntilAtLeastOneExists(
                hasContentDescription(activity.getString(R.string.photo_preview)),
                TIMEOUT_MILLIS,
            )
            block(activity, viewModel)
        }
    }

    private fun saveAndWait(activity: EditorActivity, viewModel: EditorViewModel): Uri {
        compose.onNodeWithText(activity.getString(R.string.save)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(activity.getString(R.string.view_photo)), TIMEOUT_MILLIS)
        return viewModel.state.value.message!!.photo!!.also { created += it }
    }

    @Test
    fun savingAnEditMakesANewPhotoAndKeepsTheOriginal() {
        val original = addPhoto()
        val before = bytes(original)
        edit(original) { activity, viewModel ->
            val look = BuiltInLook.RUC_RO
            compose.onNodeWithText(activity.getString(look.label)).performClick()
            compose.waitUntil(TIMEOUT_MILLIS) { viewModel.state.value.edit.lookId == look.id }
            assertTrue(viewModel.hasUnsavedWork())

            val saved = saveAndWait(activity, viewModel)
            assertFalse(viewModel.hasUnsavedWork())
            // Ảnh lưu ra đã đứng thẳng thật, không còn cần nhãn xoay.
            assertEquals(600 to 800, files.open(saved).let { it.width to it.height })
            val info = files.readInfo(saved)
            assertEquals(LocalDate.of(2026, 12, 16), info.date)
            assertEquals("Test phone", info.device)
            assertEquals(21.0285, info.latitude!!, 0.001)
        }
        assertArrayEquals(before, bytes(original))
    }

    @Test
    fun draggingACornerCropsThePhotoAndUndoBringsItBack() {
        edit(addPhoto()) { activity, viewModel ->
            compose.onNodeWithText(activity.getString(R.string.tab_crop)).performClick()
            val area = activity.getString(R.string.crop_area)
            compose.waitUntilAtLeastOneExists(hasContentDescription(area), TIMEOUT_MILLIS)

            // Kéo góc dưới phải của ảnh 3:4 nằm giữa khung, cách mép 26 dp.
            compose.onNodeWithContentDescription(area).performTouchInput {
                val margin = 26 * density
                val photoWidth = minOf(width - 2 * margin, (height - 2 * margin) * 3 / 4)
                val corner = center.copy(x = center.x + photoWidth / 2, y = center.y + photoWidth * 2 / 3)
                swipe(corner, center)
            }
            compose.waitUntil(TIMEOUT_MILLIS) { viewModel.state.value.canUndo }
            val crop = viewModel.state.value.edit.geometry.crop
            assertEquals(0f, crop.x, 0.001f)
            assertEquals(0.5f, crop.width, 0.05f)
            assertEquals(0.5f, crop.height, 0.05f)

            val saved = saveAndWait(activity, viewModel)
            assertEquals(300f, files.open(saved).width.toFloat(), 30f)

            compose.onNodeWithContentDescription(activity.getString(R.string.undo)).performClick()
            compose.waitUntil(TIMEOUT_MILLIS) { viewModel.state.value.edit.geometry.crop.width == 1f }
        }
    }

    @Test
    fun everyTabOpensAndACollageCanBeSaved() {
        val photo = addPhoto()
        edit(photo) { activity, viewModel ->
            for (tab in EditorTab.entries - EditorTab.COLLAGE) {
                compose.onNodeWithText(activity.getString(tab.label)).performClick()
                compose.waitForIdle()
                assertEquals(tab, viewModel.state.value.tab)
            }
            compose.onNodeWithText(activity.getString(R.string.tab_collage)).performClick()
            compose.runOnUiThread { viewModel.fillCell(1, photo) }
            compose.waitUntil(TIMEOUT_MILLIS) { viewModel.collage.value.isFull }
            val saved = saveAndWait(activity, viewModel)
            assertEquals(2400 to 2400, files.open(saved).let { it.width to it.height })
        }
    }

    @Test
    fun portraitLightIsSavedAndLeavesTheOriginalAlone() {
        val original = addPhoto()
        val before = bytes(original)
        edit(original) { activity, viewModel ->
            compose.runOnUiThread {
                viewModel.selectTab(EditorTab.PORTRAIT)
                viewModel.edit { it.copy(portrait = it.portrait.copy(light = PortraitLight.MONO, lightAmount = 1f)) }
            }
            // Ảnh mẫu chỉ có hai mảng màu, nên phải báo là không thấy ai.
            compose.waitUntil(TIMEOUT_MILLIS) { viewModel.state.value.nobody }
            val saved = files.open(saveAndWait(activity, viewModel))
            assertEquals(600 to 800, saved.width to saved.height)
            val color = saved.getPixel(300, 200)
            assertTrue(Integer.toHexString(color), maxOf(Color.red(color), Color.green(color), Color.blue(color)) - minOf(Color.red(color), Color.green(color), Color.blue(color)) < 5)
        }
        assertArrayEquals(before, bytes(original))
    }

    @Test
    fun everyStampIsDrawnAroundOrOnThePhoto() {
        val photo = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.DKGRAY) }
        val info = ShotInfo(
            date = LocalDate.of(2026, 12, 16),
            time = LocalTime.of(17, 30),
            place = "Đà Lạt",
            latitude = 11.94,
            longitude = 108.44,
            shot = "24 mm  f/1,8",
            device = "Test phone",
            text = "Chuyến đi đầu tiên",
        )
        val renderer = StampRenderer(context)
        for (style in StampStyle.entries) {
            val result = renderer.draw(photo, Stamp(style = style, fields = StampField.entries.toSet()), info)
            val grows = style in setOf(StampStyle.STRIP, StampStyle.FRAME, StampStyle.INSTANT)
            assertEquals("$style", grows, result.height > photo.height)
            assertEquals("$style", style != StampStyle.NONE, !result.sameAs(photo))
        }
    }

    private companion object {
        const val TIMEOUT_MILLIS = 60_000L
    }
}
