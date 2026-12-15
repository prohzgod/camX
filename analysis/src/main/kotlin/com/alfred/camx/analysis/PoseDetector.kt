package com.alfred.camx.analysis

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.ImageProcessingOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker

/**
 * Chạy MediaPipe Pose Landmarker trên luồng khung hình liên tiếp.
 *
 * Tạo, gọi và đóng trên cùng một luồng. Callback chạy trên luồng riêng của MediaPipe.
 * Chỉ theo dõi một người: ở chế độ này MediaPipe tự làm mượt khớp bằng One Euro filter, nên
 * không lọc thêm lần nữa, vì lọc hai lần chỉ làm tăng độ trễ.
 *
 * @param onResult nhận timestamp và các khớp, theo tọa độ của bitmap đầu vào, chưa xoay.
 *   Danh sách rỗng nếu không thấy người.
 */
internal class PoseDetector(
    context: Context,
    useGpu: Boolean,
    onResult: (timestampMillis: Long, landmarks: List<PoseLandmark>) -> Unit,
    onError: (RuntimeException) -> Unit,
) : AutoCloseable {
    private val landmarker = PoseLandmarker.createFromOptions(
        context,
        PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(
                BaseOptions.builder()
                    .setModelAssetPath("pose_landmarker_lite.task")
                    .setDelegate(if (useGpu) Delegate.GPU else Delegate.CPU)
                    .build(),
            )
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumPoses(1)
            .setResultListener { result, _ ->
                val person = result.landmarks().firstOrNull().orEmpty()
                onResult(result.timestampMs(), person.map { PoseLandmark(it.x(), it.y(), it.visibility().orElse(0f)) })
            }
            .setErrorListener { onError(it) }
            .build(),
    )

    /**
     * Gửi một khung hình. MediaPipe chép [bitmap] trước khi hàm này trả về, nên dùng lại được ngay.
     *
     * @param rotationDegrees góc xoay theo chiều kim đồng hồ để người trong ảnh đứng thẳng.
     * @param timestampMillis phải tăng dần giữa các lần gọi.
     */
    fun detect(bitmap: Bitmap, rotationDegrees: Int, timestampMillis: Long) {
        val options = ImageProcessingOptions.builder().setRotationDegrees(rotationDegrees).build()
        landmarker.detectAsync(BitmapImageBuilder(bitmap).build(), options, timestampMillis)
    }

    override fun close() = landmarker.close()
}
