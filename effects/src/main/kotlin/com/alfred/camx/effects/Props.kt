package com.alfred.camx.effects

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import com.alfred.camx.analysis.FaceMesh
import kotlin.math.atan2
import kotlin.math.hypot

/** Đạo cụ vẽ tay, bám theo khuôn mặt. Tự vẽ hết, không lấy hình của ai. */
enum class Prop { NONE, ROUND_GLASSES, HEART_GLASSES, PARTY_HAT, BUNNY_EARS, MUSTACHE, CROWN, CHEEKS }

/** Đạo cụ đã vẽ cho một khuôn mặt, cùng chỗ mặt lúc vẽ. */
internal class PropMap(val mesh: FaceMesh, val box: FaceBox, val bitmap: Bitmap)

/** Khung quanh mặt, rộng và cao hơn hẳn để còn chỗ cho mũ và tai thỏ. */
internal fun propBoxOf(face: FaceMesh, aspect: Float): FaceBox {
    val box = boxOf(face, aspect)
    val width = box.width * 2f
    val height = box.height * 2.3f
    return FaceBox(box.left + box.width / 2 - width / 2, box.top - box.height * 0.85f, width, height)
}

internal fun drawProps(face: FaceMesh, aspect: Float, prop: Prop, longSide: Int): PropMap? {
    if (prop == Prop.NONE) return null
    val box = propBoxOf(face, aspect)
    val scale = longSide / maxOf(box.width, box.height)
    val bitmap = Bitmap.createBitmap(
        (box.width * scale).toInt().coerceAtLeast(8), (box.height * scale).toInt().coerceAtLeast(8), Bitmap.Config.ARGB_8888,
    )
    PropPainter(face, aspect, box, scale, Canvas(bitmap)).draw(prop)
    return PropMap(face, box, bitmap)
}

private class PropPainter(
    private val face: FaceMesh,
    private val aspect: Float,
    private val box: FaceBox,
    private val scale: Float,
    private val canvas: Canvas,
) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private fun point(i: Int) = PointF((face.x(i) * aspect - box.left) * scale, (face.y(i) - box.top) * scale)

    private fun mid(a: PointF, b: PointF, share: Float = 0.5f) = PointF(a.x + (b.x - a.x) * share, a.y + (b.y - a.y) * share)

    /** Bề ngang mặt, đơn vị đo mọi đạo cụ. */
    private val unit = point(454).let { r -> point(234).let { l -> hypot(r.x - l.x, r.y - l.y) } }

    /** Từ cằm lên trán, nên mặt nghiêng thì đạo cụ nghiêng theo, kể cả khi ảnh lật gương. */
    private val up = point(FacePoint.FOREHEAD).let { top ->
        point(FacePoint.CHIN).let { chin ->
            val length = hypot(top.x - chin.x, top.y - chin.y).coerceAtLeast(1f)
            PointF((top.x - chin.x) / length, (top.y - chin.y) / length)
        }
    }
    private val degrees = Math.toDegrees(atan2(up.x.toDouble(), -up.y.toDouble())).toFloat()

    private fun above(from: PointF, amount: Float) = PointF(from.x + up.x * unit * amount, from.y + up.y * unit * amount)

    /** Vẽ trong hệ trục của mặt: gốc ở [at], x sang phải, y xuống dưới, đơn vị là bề ngang mặt. */
    private fun at(at: PointF, block: Canvas.() -> Unit) {
        canvas.save()
        canvas.translate(at.x, at.y)
        canvas.rotate(degrees)
        canvas.scale(unit, unit)
        canvas.block()
        canvas.restore()
    }

    private fun Canvas.fill(path: Path, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
        drawPath(path, paint)
    }

    private fun Canvas.stroke(path: Path, color: Int, width: Float) {
        paint.style = Paint.Style.STROKE
        paint.color = color
        paint.strokeWidth = width
        drawPath(path, paint)
    }

    private val eyes = FacePoint.EYE_CORNERS.map { (outer, inner) -> mid(point(outer), point(inner)) }

    fun draw(prop: Prop) {
        when (prop) {
            Prop.NONE -> Unit
            Prop.ROUND_GLASSES -> glasses(heart = false)
            Prop.HEART_GLASSES -> glasses(heart = true)
            Prop.PARTY_HAT -> partyHat()
            Prop.BUNNY_EARS -> bunnyEars()
            Prop.MUSTACHE -> mustache()
            Prop.CROWN -> crown()
            Prop.CHEEKS -> cheeks()
        }
    }

    private fun glasses(heart: Boolean) {
        val (a, b) = eyes.sortedBy { it.x * up.y.let { if (it <= 0) 1 else -1 } }
        val apart = hypot(b.x - a.x, b.y - a.y) / unit
        val radius = (apart * 0.42f).coerceIn(0.12f, 0.2f)
        for (eye in listOf(a, b)) {
            at(eye) {
                if (heart) {
                    val shape = heartPath(radius * 2.1f)
                    fill(shape, 0xDDFF4F8B.toInt())
                    stroke(shape, 0xFF8A1030.toInt(), 0.022f)
                } else {
                    val lens = Path().apply { addCircle(0f, 0f, radius, Path.Direction.CW) }
                    fill(lens, 0x3388C8E0)
                    stroke(lens, 0xFF3A2A20.toInt(), 0.03f)
                }
            }
        }
        at(mid(a, b)) {
            val half = apart / 2 - radius * if (heart) 0.75f else 1f
            stroke(Path().apply { moveTo(-half, -0.01f); quadTo(0f, -0.06f, half, -0.01f) }, 0xFF3A2A20.toInt(), 0.025f)
            val side = apart / 2 + radius
            for (sign in listOf(-1f, 1f)) {
                stroke(Path().apply { moveTo(sign * side * 0.98f, -0.02f); lineTo(sign * (side + 0.12f), -0.04f) }, 0xFF3A2A20.toInt(), 0.025f)
            }
        }
    }

    private fun heartPath(size: Float) = Path().apply {
        val s = size / 2
        moveTo(0f, s * 0.75f)
        cubicTo(-s * 1.2f, -s * 0.1f, -s * 0.6f, -s * 0.95f, 0f, -s * 0.35f)
        cubicTo(s * 0.6f, -s * 0.95f, s * 1.2f, -s * 0.1f, 0f, s * 0.75f)
        close()
    }

    private fun partyHat() = at(above(point(FacePoint.FOREHEAD), 0.04f)) {
        val cone = Path().apply {
            moveTo(-0.3f, 0f)
            lineTo(0.06f, -0.88f)
            lineTo(0.3f, 0f)
            quadTo(0f, 0.06f, -0.3f, 0f)
            close()
        }
        save()
        clipPath(cone)
        val colors = intArrayOf(0xFF4FC3F7.toInt(), 0xFFFFD54F.toInt(), 0xFFFF7043.toInt())
        for (i in -4..8) {
            fill(Path().apply { addRect(-0.6f, -0.1f * i - 0.1f, 0.6f, -0.1f * i, Path.Direction.CW) }, colors[(i + 12) % 3])
        }
        restore()
        stroke(cone, 0x55000000, 0.012f)
        fill(Path().apply { addCircle(0.06f, -0.9f, 0.075f, Path.Direction.CW) }, 0xFFFFFFFF.toInt())
        for (x in listOf(-0.2f, 0f, 0.2f)) fill(Path().apply { addCircle(x, 0.01f, 0.035f, Path.Direction.CW) }, 0xFFFFFFFF.toInt())
    }

    private fun bunnyEars() = at(above(point(FacePoint.FOREHEAD), 0.02f)) {
        for (sign in listOf(-1f, 1f)) {
            save()
            rotate(sign * 14f, sign * 0.2f, 0f)
            run {
                val ear = Path().apply { addOval(sign * 0.2f - 0.11f, -0.66f, sign * 0.2f + 0.11f, 0.02f, Path.Direction.CW) }
                fill(ear, 0xFFFAFAFA.toInt())
                stroke(ear, 0xFFD8CFCF.toInt(), 0.015f)
                fill(Path().apply { addOval(sign * 0.2f - 0.06f, -0.58f, sign * 0.2f + 0.06f, -0.06f, Path.Direction.CW) }, 0xFFF8A5C2.toInt())
            }
            restore()
        }
    }

    private fun mustache() = at(mid(point(2), point(FacePoint.LIP_TOP), 0.5f)) {
        val shape = Path()
        for (sign in listOf(-1f, 1f)) {
            fun x(v: Float) = v * 0.22f * sign
            fun y(v: Float) = v * 0.22f
            shape.moveTo(x(0f), y(-0.1f))
            shape.cubicTo(x(0.25f), y(-0.32f), x(0.55f), y(-0.25f), x(0.75f), y(-0.05f))
            shape.cubicTo(x(0.88f), y(0.08f), x(1f), y(0.02f), x(1f), y(-0.12f))
            shape.cubicTo(x(1.08f), y(0.12f), x(0.9f), y(0.32f), x(0.65f), y(0.22f))
            shape.cubicTo(x(0.4f), y(0.12f), x(0.2f), y(0.1f), x(0f), y(0.08f))
            shape.close()
        }
        fill(shape, 0xFF3B2416.toInt())
    }

    private fun crown() = at(above(point(FacePoint.FOREHEAD), 0.1f)) {
        val shape = Path().apply {
            moveTo(-0.32f, 0f)
            lineTo(-0.36f, -0.3f)
            lineTo(-0.17f, -0.12f)
            lineTo(0f, -0.36f)
            lineTo(0.17f, -0.12f)
            lineTo(0.36f, -0.3f)
            lineTo(0.32f, 0f)
            close()
        }
        fill(shape, 0xFFF2C14E.toInt())
        stroke(shape, 0xFFB8860B.toInt(), 0.018f)
        val gems = listOf(Triple(-0.36f, -0.3f, 0xFFE53935.toInt()), Triple(0f, -0.36f, 0xFF1E88E5.toInt()), Triple(0.36f, -0.3f, 0xFFE53935.toInt()))
        for ((x, y, color) in gems) fill(Path().apply { addCircle(x, y, 0.035f, Path.Direction.CW) }, color)
        fill(Path().apply { addCircle(0f, -0.07f, 0.045f, Path.Direction.CW) }, 0xFF43A047.toInt())
    }

    private fun cheeks() {
        for (side in FacePoint.CHEEKS) {
            val points = side.map(::point)
            val center = PointF(points.sumOf { it.x.toDouble() }.toFloat() / points.size, points.sumOf { it.y.toDouble() }.toFloat() / points.size)
            at(center) {
                paint.maskFilter = BlurMaskFilter(unit * 0.03f, BlurMaskFilter.Blur.NORMAL)
                fill(Path().apply { addCircle(0f, 0f, 0.085f, Path.Direction.CW) }, 0x88FF6F91.toInt())
                paint.maskFilter = null
                for ((x, y) in listOf(-0.05f to -0.04f, 0.02f to -0.06f, 0.06f to -0.01f, -0.02f to 0.01f, 0.03f to 0.04f)) {
                    fill(Path().apply { addCircle(x, y, 0.009f, Path.Direction.CW) }, 0xAA7A4A32.toInt())
                }
            }
        }
    }
}
