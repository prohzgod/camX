package com.alfred.camx.analysis

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PoseDetectorTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun photo(): Bitmap = instrumentation.context.assets.open("pose.jpg").use(BitmapFactory::decodeStream)

    private fun Bitmap.turned(degrees: Int): Bitmap =
        Bitmap.createBitmap(this, 0, 0, width, height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
            .copy(Bitmap.Config.ARGB_8888, false)

    /** Khớp trong ảnh đã xoay đúng chiều, khi cảm biến nằm lệch [degrees] so với người. */
    private fun detectUpright(degrees: Int): List<PoseLandmark> {
        val results = ArrayBlockingQueue<Result<List<PoseLandmark>>>(1)
        return PoseDetector(
            context = instrumentation.targetContext,
            useGpu = false,
            onResult = { _, landmarks -> results.offer(Result.success(landmarks)) },
            onError = { results.offer(Result.failure(it)) },
        ).use { detector ->
            detector.detect(photo().turned(-degrees), degrees, timestampMillis = 1)
            val result = results.poll(30, TimeUnit.SECONDS)
            assertNotNull("No result for $degrees°", result)
            result!!.getOrThrow().map { it.rotated(degrees) }
        }
    }

    @Test
    fun findsTheSamePersonInEverySensorOrientation() {
        val upright = detectUpright(0)
        assertEquals(33, upright.size)

        for (degrees in listOf(90, 180, 270)) {
            val turned = detectUpright(degrees)
            assertEquals("$degrees°", 33, turned.size)
            for (joint in listOf(PoseJoint.NOSE, PoseJoint.LEFT_SHOULDER, PoseJoint.RIGHT_SHOULDER, PoseJoint.LEFT_HIP)) {
                assertEquals("x of $joint at $degrees°", upright[joint].x, turned[joint].x, 0.05f)
                assertEquals("y of $joint at $degrees°", upright[joint].y, turned[joint].y, 0.05f)
            }
        }
    }

    @Test
    fun emptySceneGivesNoLandmarks() {
        val results = ArrayBlockingQueue<List<PoseLandmark>>(1)
        PoseDetector(instrumentation.targetContext, useGpu = false, { _, it -> results.offer(it) }, { throw it }).use {
            it.detect(Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888), 90, timestampMillis = 1)
            assertTrue(results.poll(30, TimeUnit.SECONDS)!!.isEmpty())
        }
    }
}
