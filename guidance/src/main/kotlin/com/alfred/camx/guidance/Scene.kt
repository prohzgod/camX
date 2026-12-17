package com.alfred.camx.guidance

import com.alfred.camx.analysis.BrightnessMap
import com.alfred.camx.analysis.PoseJoint
import com.alfred.camx.analysis.PoseLandmark
import kotlin.math.abs
import kotlin.math.hypot

/** Những gì các luật bố cục nhìn thấy tại một thời điểm. */
class Scene(
    /** Null khi không có người. */
    val person: Person?,
    /** Máy nghiêng bao nhiêu độ so với đường chân trời, dương là nghiêng phải. Null khi máy nằm phẳng. */
    val tiltDegrees: Float?,
    val brightness: BrightnessMap?,
    val frontCamera: Boolean,
    /** Đã có chỗ đứng theo bố cục của cảnh, nên không nhắc thêm về vị trí trái phải nữa. */
    val staged: Boolean = false,
)

/**
 * Người trong ảnh, theo tọa độ của ảnh sẽ chụp.
 *
 * Khoảng cách tính theo chiều cao ảnh, nên cùng một con số có cùng ý nghĩa ở ảnh dọc và ảnh ngang.
 *
 * @param aspectRatio chiều rộng chia chiều cao của ảnh.
 */
class Person(private val landmarks: List<PoseLandmark>, private val aspectRatio: Float) {
    fun sees(vararg joints: Int): Boolean = joints.all { landmarks[it].visibility >= MIN_VISIBILITY }

    fun x(joint: Int): Float = landmarks[joint].x

    fun y(joint: Int): Float = landmarks[joint].y

    private fun distance(a: Pair<Int, Int>, b: Pair<Int, Int>): Float =
        hypot((middleX(a) - middleX(b)) * aspectRatio, middleY(a) - middleY(b))

    private fun middleX(pair: Pair<Int, Int>) = (x(pair.first) + x(pair.second)) / 2

    private fun middleY(pair: Pair<Int, Int>) = (y(pair.first) + y(pair.second)) / 2

    /** Khoảng cách tới mép ảnh gần nhất, âm khi khớp nằm ngoài ảnh. */
    fun edgeDistance(joint: Int): Float =
        minOf(x(joint) * aspectRatio, (1 - x(joint)) * aspectRatio, y(joint), 1 - y(joint))

    /** Từ giữa hai vai tới giữa hai hông, làm thước đo kích thước người. */
    val torso: Float = distance(SHOULDERS, HIPS)

    /** Giữa thân theo chiều ngang, 0..1. */
    val centerX: Float = if (sees(HIPS.first, HIPS.second)) {
        (middleX(SHOULDERS) + middleX(HIPS)) / 2
    } else {
        middleX(SHOULDERS)
    }

    val shoulderWidth: Float = abs(x(SHOULDERS.first) - x(SHOULDERS.second))

    /** Null khi không thấy mặt, ví dụ người quay lưng. */
    val head: Head? = if (sees(PoseJoint.NOSE, EYES.first, EYES.second, MOUTH.first, MOUTH.second)) {
        // Từ mắt tới miệng khoảng 0,3 chiều cao đầu; từ tai tới tai khoảng 0,68. Lấy số lớn hơn, vì
        // cúi mặt làm ngắn số thứ nhất, còn quay ngang làm ngắn số thứ hai.
        val height = maxOf(distance(EYES, MOUTH) / 0.3f, distance(EARS.first to EARS.first, EARS.second to EARS.second) / 0.68f)
        Head(
            height = height,
            // Mắt ở giữa đầu, cộng thêm một chút cho tóc.
            top = middleY(EYES) - 0.55f * height,
            centerX = middleX(EARS),
            centerY = middleY(EYES),
            facing = (x(PoseJoint.NOSE) - middleX(EARS)) * aspectRatio / height,
        )
    } else {
        null
    }

    /** Dáng người để so với dáng mẫu. Null khi không thấy hông, vì hông là gốc để tính mọi khớp khác. */
    fun figure(): SeenFigure? {
        if (!sees(HIPS.first, HIPS.second)) return null
        fun at(joint: Int) = Vec(x(joint) * aspectRatio, y(joint))
        val origin = middle(at(HIPS.first), at(HIPS.second))
        val shoulders = middle(at(SHOULDERS.first), at(SHOULDERS.second))
        val unit = (shoulders - origin).length
        // Cúi gập về phía máy thì thân ngắn lại, chia cho nó sẽ ra số vô nghĩa.
        if (unit < 0.02f) return null
        fun local(joint: Int) = (at(joint) - origin) * (1 / unit)
        val nose = local(PoseJoint.NOSE)
        val figure = Figure(
            left = SideJoints(
                shoulder = local(PoseJoint.LEFT_SHOULDER),
                elbow = local(PoseJoint.LEFT_ELBOW),
                wrist = local(PoseJoint.LEFT_WRIST),
                hip = local(PoseJoint.LEFT_HIP),
                knee = local(PoseJoint.LEFT_KNEE),
                ankle = local(PoseJoint.LEFT_ANKLE),
            ),
            right = SideJoints(
                shoulder = local(PoseJoint.RIGHT_SHOULDER),
                elbow = local(PoseJoint.RIGHT_ELBOW),
                wrist = local(PoseJoint.RIGHT_WRIST),
                hip = local(PoseJoint.RIGHT_HIP),
                knee = local(PoseJoint.RIGHT_KNEE),
                ankle = local(PoseJoint.RIGHT_ANKLE),
            ),
            face = middle(middle(local(EARS.first), local(EARS.second)), nose),
            facing = nose.x - ((shoulders - origin) * (1 / unit)).x,
            parts = buildSet {
                add(BodyPart.TORSO)
                if (head != null) add(BodyPart.HEAD)
                if (sees(PoseJoint.LEFT_ELBOW, PoseJoint.LEFT_WRIST)) add(BodyPart.LEFT_ARM)
                if (sees(PoseJoint.RIGHT_ELBOW, PoseJoint.RIGHT_WRIST)) add(BodyPart.RIGHT_ARM)
                if (sees(PoseJoint.LEFT_KNEE, PoseJoint.LEFT_ANKLE)) add(BodyPart.LEFT_LEG)
                if (sees(PoseJoint.RIGHT_KNEE, PoseJoint.RIGHT_ANKLE)) add(BodyPart.RIGHT_LEG)
            },
        )
        return SeenFigure(figure, origin, unit)
    }

    /** Trong hình chữ nhật bao quanh các khớp nhìn thấy được, nới thêm [margin]. */
    fun covers(x: Float, y: Float, margin: Float): Boolean {
        val seen = landmarks.filter { it.visibility >= MIN_VISIBILITY }
        if (seen.isEmpty()) return false
        return x in seen.minOf { it.x } - margin..seen.maxOf { it.x } + margin &&
            y in seen.minOf { it.y } - margin..seen.maxOf { it.y } + margin
    }

    /** Điểm ảnh nằm trên mặt. */
    fun onFace(head: Head, x: Float, y: Float): Boolean =
        hypot((x - head.centerX) * aspectRatio, y - head.centerY) < 0.4f * head.height

    class Head(
        val height: Float,
        /** Đỉnh đầu, 0 là mép trên của ảnh, âm khi bị cắt. */
        val top: Float,
        val centerX: Float,
        val centerY: Float,
        /** Hướng mặt: 0 là nhìn thẳng, âm là nhìn về mép trái ảnh, khoảng ±0,5 là quay ngang hẳn. */
        val facing: Float,
    )

    companion object {
        private const val MIN_VISIBILITY = 0.6f
        private val SHOULDERS = PoseJoint.LEFT_SHOULDER to PoseJoint.RIGHT_SHOULDER
        private val HIPS = PoseJoint.LEFT_HIP to PoseJoint.RIGHT_HIP
        private val EYES = PoseJoint.LEFT_EYE to PoseJoint.RIGHT_EYE
        private val EARS = PoseJoint.LEFT_EAR to PoseJoint.RIGHT_EAR
        private val MOUTH = PoseJoint.MOUTH_LEFT to PoseJoint.MOUTH_RIGHT

        /** Null nếu không thấy rõ hai vai, vì khi đó mọi số đo khác đều không đáng tin. */
        fun from(landmarks: List<PoseLandmark>, aspectRatio: Float): Person? =
            Person(landmarks, aspectRatio).takeIf { it.sees(SHOULDERS.first, SHOULDERS.second) }
    }
}
