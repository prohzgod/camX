package com.alfred.camx.analysis

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker

/**
 * Tìm các điểm trên mặt. Tạo, gọi và đóng trên cùng một luồng, mỗi lần gọi chờ tới khi có kết quả.
 *
 * Chạy bằng CPU: model nhỏ nên vẫn nhanh, còn GPU thì để dành cho việc vẽ hiệu ứng.
 *
 * @param live các khung hình nối tiếp nhau, nhờ đó bám theo mặt nhanh hơn là tìm lại từ đầu.
 */
class FaceDetector(context: Context, private val live: Boolean, maxFaces: Int) : AutoCloseable {
    private val landmarker = FaceLandmarker.createFromOptions(
        context,
        FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(
                BaseOptions.builder()
                    .setModelAssetBuffer(Models.load(context, Models.FACE))
                    .setDelegate(Delegate.CPU)
                    .build(),
            )
            .setRunningMode(if (live) RunningMode.VIDEO else RunningMode.IMAGE)
            .setNumFaces(maxFaces)
            .setOutputFaceBlendshapes(true)
            .build(),
    )
    private val upright = UprightBitmap()
    private var lastTimestampMillis = 0L

    /**
     * @param uprightDegrees góc xoay thuận chiều kim đồng hồ để mặt thẳng đứng. Kết quả đã xoay lại theo [bitmap].
     * @param timestampMillis chỉ dùng khi [live].
     */
    fun detect(bitmap: Bitmap, uprightDegrees: Int = 0, timestampMillis: Long = 0): List<FaceMesh> {
        val image = BitmapImageBuilder(upright.rotate(bitmap, uprightDegrees)).build()
        val result = if (live) {
            lastTimestampMillis = maxOf(timestampMillis, lastTimestampMillis + 1)
            landmarker.detectForVideo(image, lastTimestampMillis)
        } else {
            landmarker.detect(image)
        }
        val shapes = result.faceBlendshapes().orElse(null)
        return result.faceLandmarks().mapIndexed { index, face ->
            val points = FloatArray(face.size * 2)
            face.forEachIndexed { i, point ->
                points[i * 2] = point.x()
                points[i * 2 + 1] = point.y()
            }
            val blink = shapes?.getOrNull(index)
                ?.filter { it.categoryName() == "eyeBlinkLeft" || it.categoryName() == "eyeBlinkRight" }
                ?.maxOfOrNull { it.score() } ?: 0f
            FaceMesh(points, blink).oriented(-uprightDegrees, mirrored = false)
        }
    }

    override fun close() = landmarker.close()
}
