package com.alfred.camx.analysis

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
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
            onResult = { _, landmarks, _ -> results.offer(Result.success(landmarks)) },
            onError = { results.offer(Result.failure(it)) },
        ).use { detector ->
            detector.detect(UprightBitmap().rotate(photo().turned(-degrees), degrees), timestampMillis = 1)
            val result = results.poll(30, TimeUnit.SECONDS)
            assertNotNull("No result for $degrees°", result)
            result!!.getOrThrow()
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
    fun maskCoversThePersonButNotTheCorners() {
        val results = ArrayBlockingQueue<Pair<List<PoseLandmark>, PersonMask?>>(1)
        val photo = photo()
        PoseDetector(instrumentation.targetContext, useGpu = false, { _, it, mask -> results.offer(it to mask()) }, { throw it }).use {
            it.detect(photo, timestampMillis = 1)
            val (landmarks, found) = results.poll(30, TimeUnit.SECONDS)!!
            val mask = checkNotNull(found)
            assertEquals(photo.width.toFloat() / photo.height, mask.width.toFloat() / mask.height, 0.02f)
            for (joint in listOf(PoseJoint.LEFT_SHOULDER, PoseJoint.RIGHT_SHOULDER, PoseJoint.LEFT_HIP, PoseJoint.RIGHT_HIP)) {
                val (x, y) = landmarks[joint]
                assertTrue("Joint $joint is ${mask.at(x, y)}", mask.at(x, y) > 0.5f)
            }
            assertTrue(mask.at(0.02f, 0.02f) < 0.2f && mask.at(0.98f, 0.02f) < 0.2f)
            val share = mask.values.count { value -> value > 0.5f } / mask.values.size.toFloat()
            assertTrue("Person covers $share", share in 0.02f..0.7f)
        }
    }

    /** Thoát app rồi vào lại thật nhanh: hai model cùng mở một lúc. Lỗi ở đây làm văng cả tiến trình. */
    @Test
    fun modelsCanBeOpenedAtTheSameTime() {
        val photo = photo()
        val found = ConcurrentLinkedQueue<Result<Int>>()
        val openers = List(3) {
            thread {
                repeat(12) {
                    val results = ArrayBlockingQueue<Result<Int>>(1)
                    val result = runCatching {
                        PoseDetector(
                            context = instrumentation.targetContext,
                            useGpu = false,
                            onResult = { _, landmarks, _ -> results.offer(Result.success(landmarks.size)) },
                            onError = { results.offer(Result.failure(it)) },
                        ).use { detector ->
                            detector.detect(photo, timestampMillis = 1)
                            checkNotNull(results.poll(30, TimeUnit.SECONDS)) { "No result" }.getOrThrow()
                        }
                    }
                    found += result
                }
            }
        }
        openers.forEach { it.join() }
        assertEquals(List(36) { 33 }, found.map { it.getOrThrow() })
    }

    @Test
    fun emptySceneGivesNoLandmarks() {
        val results = ArrayBlockingQueue<List<PoseLandmark>>(1)
        PoseDetector(instrumentation.targetContext, useGpu = false, { _, it, _ -> results.offer(it) }, { throw it }).use {
            it.detect(Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888), timestampMillis = 1)
            assertTrue(results.poll(30, TimeUnit.SECONDS)!!.isEmpty())
        }
    }
}
