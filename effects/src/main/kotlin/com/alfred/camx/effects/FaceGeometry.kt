package com.alfred.camx.effects

import com.alfred.camx.analysis.FaceMesh
import kotlin.math.hypot

/** Vị trí các điểm trong 468 điểm mặt của MediaPipe. */
internal object FacePoint {
    const val FOREHEAD = 10
    const val CHIN = 152
    const val NOSE_TOP = 168
    const val NOSE_BRIDGE = 197
    const val NOSE_TIP = 4
    const val LIP_TOP = 0

    /** Thứ tự trong mỗi danh sách dưới đây: bên trái ảnh trước, bên phải sau. */
    val SIDES = intArrayOf(234, 454)
    val EYE_CORNERS = listOf(intArrayOf(33, 133), intArrayOf(263, 362))
    val CHEEKBONES = listOf(intArrayOf(117, 111), intArrayOf(346, 340))

    val OVAL = intArrayOf(
        10, 338, 297, 332, 284, 251, 389, 356, 454, 323, 361, 288, 397, 365, 379, 378, 400, 377, 152, 148, 176, 149,
        150, 136, 172, 58, 132, 93, 234, 127, 162, 21, 54, 103, 67, 109,
    )
    val LIPS = intArrayOf(61, 146, 91, 181, 84, 17, 314, 405, 321, 375, 291, 409, 270, 269, 267, 0, 37, 39, 40, 185)
    val MOUTH = intArrayOf(78, 95, 88, 178, 87, 14, 317, 402, 318, 324, 308, 415, 310, 311, 312, 13, 82, 81, 80, 191)
    val EYES = listOf(
        intArrayOf(33, 7, 163, 144, 145, 153, 154, 155, 133, 173, 157, 158, 159, 160, 161, 246),
        intArrayOf(263, 249, 390, 373, 374, 380, 381, 382, 362, 398, 384, 385, 386, 387, 388, 466),
    )
    val UPPER_LIDS = listOf(
        intArrayOf(33, 246, 161, 160, 159, 158, 157, 173, 133),
        intArrayOf(263, 466, 388, 387, 386, 385, 384, 398, 362),
    )
    val BROWS = listOf(
        intArrayOf(70, 63, 105, 66, 107, 55, 65, 52, 53, 46),
        intArrayOf(300, 293, 334, 296, 336, 285, 295, 282, 283, 276),
    )
    val CHEEKS = listOf(intArrayOf(117, 50, 205, 123), intArrayOf(346, 280, 425, 352))

    /** Chỗ da trơn để lấy màu da. */
    val SKIN = intArrayOf(50, 280, 205, 425, 151, 195, 101, 330)

    /** Những điểm ít đổi khi nói cười, dùng để biết mặt đã đi đâu. */
    val STABLE = intArrayOf(10, 151, 168, 197, 33, 133, 263, 362, 234, 454, 127, 356)
}

/** Phép dời, xoay và phóng: x' = a·x − b·y + c, y' = b·x + a·y + d. */
internal class Similarity(val a: Float, val b: Float, val c: Float, val d: Float) {
    fun x(x: Float, y: Float) = a * x - b * y + c

    fun y(x: Float, y: Float) = b * x + a * y + d

    val scale: Float get() = hypot(a, b)
}

/**
 * Phép biến đổi đưa các điểm của [from] về gần [to] nhất. Đơn vị là chiều cao ảnh, nên x nhân thêm [aspectRatio].
 */
internal fun fit(from: FaceMesh, to: FaceMesh, aspectRatio: Float, points: IntArray = FacePoint.STABLE): Similarity {
    var fromX = 0f; var fromY = 0f; var toX = 0f; var toY = 0f
    for (i in points) {
        fromX += from.x(i) * aspectRatio; fromY += from.y(i)
        toX += to.x(i) * aspectRatio; toY += to.y(i)
    }
    val n = points.size
    fromX /= n; fromY /= n; toX /= n; toY /= n
    var dot = 0f; var cross = 0f; var length = 0f
    for (i in points) {
        val x = from.x(i) * aspectRatio - fromX; val y = from.y(i) - fromY
        val u = to.x(i) * aspectRatio - toX; val v = to.y(i) - toY
        dot += x * u + y * v
        cross += x * v - y * u
        length += x * x + y * y
    }
    if (length < 1e-9f) return Similarity(1f, 0f, toX - fromX, toY - fromY)
    val a = dot / length
    val b = cross / length
    return Similarity(a, b, toX - a * fromX + b * fromY, toY - b * fromX - a * fromY)
}

/** Điểm ở giữa hai lần nhận diện. [share] 0 là [from], 1 là [to]. */
internal fun between(from: FaceMesh, to: FaceMesh, share: Float): FaceMesh =
    FaceMesh(FloatArray(from.points.size) { from.points[it] + (to.points[it] - from.points[it]) * share })

/** Ghép mặt trong lần nhận diện này với đúng mặt đó ở lần trước, null nếu không có mặt nào đủ gần. */
internal fun nearest(face: FaceMesh, others: List<FaceMesh>): FaceMesh? {
    val limit = hypot(face.x(454) - face.x(234), face.y(454) - face.y(234)) * 0.8f
    return others.minByOrNull { distance(face, it) }?.takeIf { distance(face, it) < limit }
}

private fun distance(a: FaceMesh, b: FaceMesh) =
    hypot(a.x(FacePoint.NOSE_TIP) - b.x(FacePoint.NOSE_TIP), a.y(FacePoint.NOSE_TIP) - b.y(FacePoint.NOSE_TIP))

/** Hình chữ nhật quanh mặt, đơn vị là chiều cao ảnh. Rộng hơn mặt để chỗ nhòe không bị cắt. */
internal class FaceBox(val left: Float, val top: Float, val width: Float, val height: Float)

internal fun boxOf(face: FaceMesh, aspectRatio: Float): FaceBox {
    val xs = FacePoint.OVAL.map { face.x(it) * aspectRatio }
    val ys = FacePoint.OVAL.map { face.y(it) }
    val width = xs.max() - xs.min()
    val height = ys.max() - ys.min()
    return FaceBox(xs.min() - width * 0.15f, ys.min() - height * 0.1f, width * 1.3f, height * 1.2f)
}

/** Ma trận cột trước cho shader: từ tọa độ 0..1 trong khung hình sang 0..1 trong ảnh vùng mặt. */
internal fun mapMatrix(toMapFrame: Similarity, box: FaceBox, aspectRatio: Float): FloatArray = floatArrayOf(
    toMapFrame.a * aspectRatio / box.width, toMapFrame.b * aspectRatio / box.height, 0f,
    -toMapFrame.b / box.width, toMapFrame.a / box.height, 0f,
    (toMapFrame.c - box.left) / box.width, (toMapFrame.d - box.top) / box.height, 1f,
)
