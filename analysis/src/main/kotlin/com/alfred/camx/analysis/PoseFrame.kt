package com.alfred.camx.analysis

/** Một điểm khớp. [x], [y] chuẩn hóa theo ảnh; [visibility] là khả năng khớp nhìn thấy được, 0..1. */
data class PoseLandmark(val x: Float, val y: Float, val visibility: Float)

/** Khung xương của một người trong một khung hình. */
class PoseFrame(
    /** 33 khớp theo thứ tự của MediaPipe, trong ảnh đã xoay đúng chiều như ảnh sẽ chụp. */
    val landmarks: List<PoseLandmark>,
    /** Góc xoay thêm để khớp với preview, khác 0 khi cầm máy ngang. */
    val photoToPreviewDegrees: Int,
    /** Chiều rộng chia chiều cao của ảnh mà [landmarks] thuộc về. */
    val aspectRatio: Float,
    val brightness: BrightnessMap,
    /** Lúc cảm biến chụp khung hình, theo [System.nanoTime]. */
    val capturedAtNanos: Long,
    /** Lúc model trả kết quả, theo [System.nanoTime]. */
    internal val detectedAtNanos: Long,
)

/** Người trong một khung hình đưa qua [PoseAnalyzer.offer], để vẽ hiệu ứng lên đúng khung đó. */
class PersonFrame(
    /** Giờ của khung hình, đúng như nơi gọi đã đưa vào. */
    val sensorNanos: Long,
    /** Trong ảnh đã xoay cho người đứng thẳng, cùng chiều với [mask]. */
    val landmarks: List<PoseLandmark>,
    val mask: PersonMask?,
    /** Góc xoay để [landmarks] và [mask] khớp lại với khung hình đã đưa vào. */
    val photoToPreviewDegrees: Int,
)

/** Vị trí các khớp trong [PoseFrame.landmarks]. */
object PoseJoint {
    const val NOSE = 0
    const val LEFT_EYE = 2
    const val RIGHT_EYE = 5
    const val LEFT_EAR = 7
    const val RIGHT_EAR = 8
    const val MOUTH_LEFT = 9
    const val MOUTH_RIGHT = 10
    const val LEFT_SHOULDER = 11
    const val RIGHT_SHOULDER = 12
    const val LEFT_ELBOW = 13
    const val RIGHT_ELBOW = 14
    const val LEFT_WRIST = 15
    const val RIGHT_WRIST = 16
    const val LEFT_HIP = 23
    const val RIGHT_HIP = 24
    const val LEFT_KNEE = 25
    const val RIGHT_KNEE = 26
    const val LEFT_ANKLE = 27
    const val RIGHT_ANKLE = 28
    const val LEFT_FOOT = 31
    const val RIGHT_FOOT = 32

    /** Các đoạn xương để vẽ, bỏ chi tiết mặt và ngón tay. */
    val BONES: List<Pair<Int, Int>> = listOf(
        LEFT_SHOULDER to RIGHT_SHOULDER,
        LEFT_SHOULDER to LEFT_ELBOW,
        LEFT_ELBOW to LEFT_WRIST,
        RIGHT_SHOULDER to RIGHT_ELBOW,
        RIGHT_ELBOW to RIGHT_WRIST,
        LEFT_SHOULDER to LEFT_HIP,
        RIGHT_SHOULDER to RIGHT_HIP,
        LEFT_HIP to RIGHT_HIP,
        LEFT_HIP to LEFT_KNEE,
        LEFT_KNEE to LEFT_ANKLE,
        LEFT_ANKLE to LEFT_FOOT,
        RIGHT_HIP to RIGHT_KNEE,
        RIGHT_KNEE to RIGHT_ANKLE,
        RIGHT_ANKLE to RIGHT_FOOT,
    )
}
