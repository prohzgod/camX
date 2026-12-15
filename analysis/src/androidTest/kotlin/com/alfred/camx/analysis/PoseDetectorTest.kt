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
        val joints = listOf(
            PoseJoint.NOSE,
            PoseJoint.LEFT_SHOULDER,
            PoseJoint.RIGHT_SHOULDER,
            PoseJoint.LEFT_HIP,
            PoseJoint.RIGHT_HIP,
        )
        val found = listOf(0, 90, 180, 270).associateWith(::detectUpright)
        val report = found.entries.joinToString("\n") { (degrees, landmarks) ->
            "$degrees°: " + joints.joinToString { joint ->
                landmarks.getOrNull(joint)?.let { "%d (%.2f, %.2f)".format(joint, it.x, it.y) } ?: "$joint missing"
            }
        }

        for (landmarks in found.values) {
            assertEquals(report, 33, landmarks.size)
            for (joint in joints) {
                assertEquals(report, found.getValue(0)[joint].x, landmarks[joint].x, 0.05f)
                assertEquals(report, found.getValue(0)[joint].y, landmarks[joint].y, 0.05f)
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
