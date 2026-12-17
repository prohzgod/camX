package com.alfred.camx.guidance

import kotlin.math.hypot

data class Vec(val x: Float, val y: Float) {
    operator fun plus(other: Vec) = Vec(x + other.x, y + other.y)

    operator fun minus(other: Vec) = Vec(x - other.x, y - other.y)

    operator fun times(scale: Float) = Vec(x * scale, y * scale)

    val length: Float get() = hypot(x, y)

    fun mirrored() = Vec(-x, y)
}

fun middle(a: Vec, b: Vec) = Vec((a.x + b.x) / 2, (a.y + b.y) / 2)

/** Bên trái, bên phải của người được chụp, không phải của người xem ảnh. */
enum class Side {
    LEFT,
    RIGHT,
    ;

    val other: Side get() = if (this == LEFT) RIGHT else LEFT
}

/** Phần cơ thể được so và nhắc riêng. */
enum class BodyPart(val side: Side? = null) {
    TORSO,
    HEAD,
    LEFT_ARM(Side.LEFT),
    RIGHT_ARM(Side.RIGHT),
    LEFT_LEG(Side.LEFT),
    RIGHT_LEG(Side.RIGHT),
    ;

    val isArm: Boolean get() = this == LEFT_ARM || this == RIGHT_ARM
    val isLeg: Boolean get() = this == LEFT_LEG || this == RIGHT_LEG

    fun mirrored(): BodyPart = when (this) {
        LEFT_ARM -> RIGHT_ARM
        RIGHT_ARM -> LEFT_ARM
        LEFT_LEG -> RIGHT_LEG
        RIGHT_LEG -> LEFT_LEG
        TORSO, HEAD -> this
    }
}

data class SideJoints(
    val shoulder: Vec,
    val elbow: Vec,
    val wrist: Vec,
    val hip: Vec,
    val knee: Vec,
    val ankle: Vec,
) {
    fun map(transform: (Vec) -> Vec) = SideJoints(
        shoulder = transform(shoulder),
        elbow = transform(elbow),
        wrist = transform(wrist),
        hip = transform(hip),
        knee = transform(knee),
        ankle = transform(ankle),
    )
}

/**
 * Dáng người không phụ thuộc chỗ đứng hay khoảng cách: gốc tọa độ ở giữa hai hông, đơn vị là chiều dài thân,
 * y hướng xuống.
 *
 * @param facing mũi lệch khỏi giữa hai vai bao nhiêu, âm là nhìn về mép trái ảnh.
 * @param parts các phần nhìn thấy rõ. Phần còn lại chỉ là phỏng đoán, không được đem so.
 */
class Figure(
    val left: SideJoints,
    val right: SideJoints,
    val face: Vec,
    val facing: Float,
    val parts: Set<BodyPart> = BodyPart.entries.toSet(),
) {
    operator fun get(side: Side): SideJoints = if (side == Side.LEFT) left else right

    val shoulders: Vec get() = middle(left.shoulder, right.shoulder)
    val shoulderWidth: Float get() = (left.shoulder - right.shoulder).length

    /**
     * Giữa hai tai. [face] là trung bình của nó và mũi, nên lệch về phía trước khi người quay nghiêng; còn tóc và
     * hộp sọ thì nằm quanh điểm này.
     */
    val skull: Vec get() = Vec(2 * face.x - shoulders.x - facing, face.y)

    /** Vai trái nằm bên trái ảnh là đang quay lưng. Đứng nghiêng hẳn thì hai vai trùng nhau, không tính là quay lưng. */
    val fromBehind: Boolean get() = right.shoulder.x - left.shoulder.x > MIN_BACK_WIDTH
    val seesLegs: Boolean get() = BodyPart.LEFT_LEG in parts && BodyPart.RIGHT_LEG in parts

    fun mirrored() = Figure(
        left = right.map(Vec::mirrored),
        right = left.map(Vec::mirrored),
        face = face.mirrored(),
        facing = -facing,
        parts = parts.mapTo(mutableSetOf(), BodyPart::mirrored),
    )
}

/** Dáng của người trong ảnh, kèm chỗ đứng để vẽ đúng lên người đó. */
class SeenFigure(
    val figure: Figure,
    /** Giữa hai hông, x và y cùng đơn vị là chiều cao ảnh. */
    val origin: Vec,
    /** Chiều dài thân, tính theo chiều cao ảnh. */
    val torso: Float,
)

enum class Posture { STANDING, CHAIR, FLOOR }

/** Null khi không thấy chân, vì khi đó không biết người đang đứng hay ngồi. */
fun Figure.posture(): Posture? {
    if (!seesLegs) return null
    return when {
        left.standsOnLeg() || right.standsOnLeg() -> Posture.STANDING
        maxOf(left.ankle.y, right.ankle.y) > 0.75f -> Posture.CHAIR
        else -> Posture.FLOOR
    }
}

/**
 * Chân đang đỡ người: đùi dựng đứng và gối gần thẳng.
 *
 * Không xét chân dài bao nhiêu so với thân, vì cầm máy chếch là chân trong ảnh ngắn lại ngay. Đùi thì khác: người ngồi
 * có đùi nằm ngang, hoặc chĩa về phía máy nên trông rất ngắn so với ống chân.
 */
private fun SideJoints.standsOnLeg(): Boolean {
    val thigh = knee - hip
    val shin = ankle - knee
    return angleBetween(thigh, Vec(0f, 1f)) < MAX_THIGH_LEAN &&
        angleBetween(thigh, shin) < MAX_KNEE_BEND &&
        thigh.length > MIN_THIGH &&
        thigh.length > MIN_THIGH_TO_SHIN * shin.length
}

private const val MIN_BACK_WIDTH = 0.15f

// Chọn bằng cách xem lại khoảng 11.000 người thấy đủ khớp trong COCO.
private const val MAX_THIGH_LEAN = 0.61f
private const val MAX_KNEE_BEND = 0.79f
private const val MIN_THIGH = 0.35f
private const val MIN_THIGH_TO_SHIN = 0.42f
