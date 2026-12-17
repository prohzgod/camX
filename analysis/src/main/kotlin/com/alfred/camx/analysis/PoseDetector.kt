package com.alfred.camx.analysis

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import java.nio.ByteOrder

/**
 * Chạy MediaPipe Pose Landmarker trên luồng khung hình liên tiếp.
 *
 * Tạo, gọi và đóng trên cùng một luồng. Callback chạy trên luồng riêng của MediaPipe.
 * Chỉ theo dõi một người: ở chế độ này MediaPipe tự làm mượt khớp bằng One Euro filter, nên
 * không lọc thêm lần nữa, vì lọc hai lần chỉ làm tăng độ trễ.
 *
 * @param onResult nhận timestamp và các khớp, theo tọa độ của bitmap đầu vào. Danh sách rỗng nếu
 *   không thấy người. `readMask` đọc phần ảnh có người, chỉ gọi được trong lúc [onResult] đang chạy; đọc mất vài
 *   mili giây nên chỉ gọi khi cần.
 */
internal class PoseDetector(
    context: Context,
    useGpu: Boolean,
    onResult: (timestampMillis: Long, landmarks: List<PoseLandmark>, readMask: () -> PersonMask?) -> Unit,
    onError: (RuntimeException) -> Unit,
) : AutoCloseable {
    private val landmarker = PoseLandmarker.createFromOptions(
        context,
        PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(
                BaseOptions.builder()
                    .setModelAssetBuffer(Models.load(context, Models.POSE))
                    .setDelegate(if (useGpu) Delegate.GPU else Delegate.CPU)
                    .build(),
            )
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumPoses(1)
            // Model vốn đã tính sẵn phần này để theo dõi người, bật lên chỉ là lấy nó ra.
            .setOutputSegmentationMasks(true)
            .setResultListener { result, _ ->
                val person = result.landmarks().firstOrNull().orEmpty()
                onResult(
                    result.timestampMs(),
                    person.map { PoseLandmark(it.x(), it.y(), it.visibility().orElse(0f)) },
                ) { result.segmentationMasks().orElse(null)?.firstOrNull()?.toMask() }
            }
            .setErrorListener { onError(it) }
            .build(),
    )

    /**
     * Gửi một khung hình. MediaPipe chép [bitmap] trước khi hàm này trả về, nên dùng lại được ngay.
     *
     * @param bitmap ảnh đã xoay đúng chiều, xem [UprightBitmap].
     * @param timestampMillis phải tăng dần giữa các lần gọi.
     */
    fun detect(bitmap: Bitmap, timestampMillis: Long) =
        landmarker.detectAsync(BitmapImageBuilder(bitmap).build(), timestampMillis)

    override fun close() = landmarker.close()
}

/** Mặt nạ của MediaPipe to bằng ảnh đầu vào, mỗi pixel một số thực. Lấy thưa ra cho nhẹ. */
internal fun MPImage.toMask(): PersonMask {
    val numbers = ByteBufferExtractor.extract(this).order(ByteOrder.nativeOrder()).asFloatBuffer()
    val step = (maxOf(width, height) / PersonMask.LONG_SIDE).coerceAtLeast(1)
    val columns = width / step
    val rows = height / step
    val values = FloatArray(columns * rows) { at ->
        numbers.get((at / columns * step + step / 2) * width + at % columns * step + step / 2)
    }
    return PersonMask(columns, rows, values)
}
