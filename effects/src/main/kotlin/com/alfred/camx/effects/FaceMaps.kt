package com.alfred.camx.effects

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import com.alfred.camx.analysis.FaceMesh
import kotlin.math.atan2
import kotlin.math.hypot

/** Ba ảnh đánh dấu các vùng trên một khuôn mặt, mỗi kênh màu là một vùng. Xem `beauty.frag`. */
internal class FaceMaps(
    /** Khuôn mặt lúc vẽ các ảnh này. */
    val mesh: FaceMesh,
    val box: FaceBox,
    /** Đỏ: da. Xanh lá: môi. Xanh dương: má. */
    val base: Bitmap,
    /** Đỏ: bầu mắt. Xanh lá: viền mắt. Xanh dương: lông mày. */
    val eyes: Bitmap,
    /** Đỏ: quầng mắt. Xanh lá: chỗ bắt sáng. */
    val light: Bitmap,
    /** Màu da trung bình, để làm đều màu mà không đổi tông da của người đó. */
    val tone: FloatArray,
    /** Đạo cụ vẽ quanh mặt này, nếu có. */
    val props: PropMap? = null,
) {
    fun withProps(props: PropMap?) = FaceMaps(mesh, box, base, eyes, light, tone, props)
}

/**
 * @param aspect chiều rộng chia chiều cao của khung hình có [face].
 * @param longSide cỡ của mỗi ảnh. Lúc ngắm 320 là đủ, ảnh lưu thì nên gấp đôi.
 */
internal fun drawFaceMaps(face: FaceMesh, aspect: Float, tone: FloatArray, longSide: Int): FaceMaps {
    val box = boxOf(face, aspect)
    val scale = longSide / maxOf(box.width, box.height)
    val width = (box.width * scale).toInt().coerceAtLeast(8)
    val height = (box.height * scale).toInt().coerceAtLeast(8)
    val painter = FacePainter(face, aspect, box, width, height, scale)
    return FaceMaps(face, box, painter.base(), painter.eyes(), painter.light(), tone)
}

private class FacePainter(
    private val face: FaceMesh,
    private val aspect: Float,
    private val box: FaceBox,
    private val width: Int,
    private val height: Int,
    private val scale: Float,
) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val adding = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private val faceWidth = point(FacePoint.SIDES[0]).let { l -> point(FacePoint.SIDES[1]).let { r -> hypot(r.x - l.x, r.y - l.y) } }

    /** Gò má dốc về phía mũi, cộng thêm độ nghiêng của đầu. Camera trước lật gương nên bên nào còn tùy. */
    private fun slope(side: Int): Float {
        val (left, right) = FacePoint.SIDES.map(::point).sortedBy { it.x }
        val roll = Math.toDegrees(atan2(right.y - left.y, right.x - left.x).toDouble()).toFloat()
        return roll + if (point(FacePoint.SIDES[side]).x < point(FacePoint.NOSE_TIP).x) 28f else -28f
    }

    private fun point(i: Int) = PointF((face.x(i) * aspect - box.left) * scale, (face.y(i) - box.top) * scale)

    private fun points(ids: IntArray) = ids.map(::point)

    private fun newMap(): Pair<Bitmap, Canvas> {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return bitmap to Canvas(bitmap).apply { drawColor(Color.BLACK) }
    }

    /** @param spread độ nhòe ở mép, tính theo bề ngang khuôn mặt. @param stroke 0 là tô kín. */
    private fun Canvas.add(color: Int, path: Path, spread: Float, stroke: Float = 0f) = draw(color, path, spread, stroke, adds = true)

    private fun Canvas.draw(color: Int, path: Path, spread: Float, stroke: Float, adds: Boolean) {
        paint.color = color
        paint.xfermode = if (adds) adding else null
        paint.style = if (stroke > 0) Paint.Style.STROKE else Paint.Style.FILL
        paint.strokeWidth = stroke
        val radius = faceWidth * spread
        paint.maskFilter = if (radius > 0.5f) BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL) else null
        drawPath(path, paint)
    }

    private fun Canvas.erase(path: Path, spread: Float) = draw(Color.BLACK, path, spread, 0f, adds = false)

    fun base(): Bitmap {
        val (bitmap, canvas) = newMap()
        canvas.add(Color.RED, closed(points(FacePoint.OVAL)), 0.043f)
        for (hole in FacePoint.EYES + listOf(FacePoint.LIPS)) canvas.erase(closed(points(hole)), 0.017f)
        for (brow in FacePoint.BROWS) canvas.erase(closed(points(brow)), 0.013f)
        val lips = closed(points(FacePoint.LIPS)).apply {
            addPath(closed(points(FacePoint.MOUTH)))
            fillType = Path.FillType.EVEN_ODD
        }
        canvas.add(Color.GREEN, lips, 0.012f)
        for (side in 0..1) {
            val cheek = mix(mean(points(FacePoint.CHEEKS[side])), point(FacePoint.SIDES[side]), 0.16f)
            canvas.add(Color.BLUE, ellipse(cheek, 0.1f, 0.06f, slope(side)), 0.147f)
        }
        return bitmap
    }

    fun eyes(): Bitmap {
        val (bitmap, canvas) = newMap()
        for (side in 0..1) {
            val lid = points(FacePoint.UPPER_LIDS[side])
            val brow = mean(points(FacePoint.BROWS[side]))
            val eye = mean(points(FacePoint.EYES[side]))
            val wide = hypot(lid.first().x - lid.last().x, lid.first().y - lid.last().y)
            // Từ mí mắt lên nửa đường tới lông mày, theo đúng độ nghiêng của mặt.
            val up = PointF((brow.x - eye.x) * 0.5f, (brow.y - eye.y) * 0.5f)
            val fold = lid.map { PointF(it.x + (it.x - eye.x) * 0.12f + up.x, it.y + up.y) }
            canvas.add(Color.RED, closed(lid + fold.reversed()), 0.052f)
            // Đuôi mắt kéo dài ra và hơi hất lên.
            val tip = mix(lid[0], lid[1], -1.1f).apply {
                offset((lid[0].x - eye.x) * 0.18f, (lid[0].y - eye.y) * 0.18f - wide * 0.1f)
            }
            canvas.add(Color.GREEN, open(listOf(tip) + lid.take(5)), 0.005f, stroke = wide * 0.062f)
            canvas.add(Color.GREEN, open(lid.drop(3)), 0.005f, stroke = wide * 0.036f)
            canvas.add(Color.BLUE, closed(points(FacePoint.BROWS[side])), 0.017f)
        }
        return bitmap
    }

    fun light(): Bitmap {
        val (bitmap, canvas) = newMap()
        for (side in 0..1) {
            val eye = points(FacePoint.EYES[side])
            val wide = hypot(eye[0].x - eye[8].x, eye[0].y - eye[8].y) / faceWidth
            val under = mean(eye.subList(1, 8)).apply { offset(0f, wide * faceWidth * 0.34f) }
            canvas.add(Color.RED, ellipse(under, wide * 0.42f, wide * 0.15f, 0f), 0.06f)
            val bone = mean(points(FacePoint.CHEEKBONES[side]))
            canvas.add(Color.GREEN, ellipse(bone, 0.06f, 0.025f, slope(side)), 0.07f)
        }
        val nose = open(points(intArrayOf(FacePoint.NOSE_TOP, FacePoint.NOSE_BRIDGE, FacePoint.NOSE_TIP)))
        canvas.add(Color.GREEN, nose, 0.026f, stroke = faceWidth * 0.022f)
        canvas.add(Color.GREEN, ellipse(point(FacePoint.LIP_TOP), 0.02f, 0.01f, 0f), 0.026f)
        return bitmap
    }

    private fun ellipse(center: PointF, across: Float, down: Float, degrees: Float) = Path().apply {
        addOval(-across * faceWidth, -down * faceWidth, across * faceWidth, down * faceWidth, Path.Direction.CW)
        transform(android.graphics.Matrix().apply { setRotate(degrees); postTranslate(center.x, center.y) })
    }
}

private fun mix(a: PointF, b: PointF, share: Float) = PointF(a.x + (b.x - a.x) * share, a.y + (b.y - a.y) * share)

private fun mean(points: List<PointF>) =
    PointF(points.sumOf { it.x.toDouble() }.toFloat() / points.size, points.sumOf { it.y.toDouble() }.toFloat() / points.size)

/** Đường cong kín đi gần các điểm, không gãy góc. */
private fun closed(points: List<PointF>) = Path().apply {
    val start = mix(points.last(), points.first(), 0.5f)
    moveTo(start.x, start.y)
    points.forEachIndexed { i, point ->
        val next = mix(point, points[(i + 1) % points.size], 0.5f)
        quadTo(point.x, point.y, next.x, next.y)
    }
    close()
}

private fun open(points: List<PointF>) = Path().apply {
    moveTo(points.first().x, points.first().y)
    for (i in 1 until points.size - 1) {
        val next = mix(points[i], points[i + 1], 0.5f)
        quadTo(points[i].x, points[i].y, next.x, next.y)
    }
    lineTo(points.last().x, points.last().y)
}

internal fun skinTone(photo: Bitmap, face: FaceMesh): FloatArray {
    val sum = FloatArray(3)
    var count = 0
    for (i in FacePoint.SKIN) {
        val x = (face.x(i) * photo.width).toInt()
        val y = (face.y(i) * photo.height).toInt()
        for (dy in -1..1) {
            for (dx in -1..1) {
                if (x + dx !in 0 until photo.width || y + dy !in 0 until photo.height) continue
                val color = photo.getPixel(x + dx, y + dy)
                sum[0] += red(color)
                sum[1] += green(color)
                sum[2] += blue(color)
                count++
            }
        }
    }
    return if (count == 0) floatArrayOf(0.8f, 0.62f, 0.52f) else FloatArray(3) { sum[it] / count }
}

/** Mặt nạ trắng theo đường viền mặt, mờ dần ở mép, cỡ [width] x [height]. */
internal fun faceMask(face: FaceMesh, width: Int, height: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap).apply { drawColor(Color.BLACK) }
    val points = FacePoint.OVAL.map { PointF(face.x(it) * width, face.y(it) * height) }
    val center = mean(points)
    // Thu vào một chút để mép dán nằm trong mặt, không dính tóc hay nền của tấm kia.
    val inside = points.map { mix(center, it, 0.9f) }
    val faceWidth = hypot(face.x(454) - face.x(234), (face.y(454) - face.y(234)) * height / width) * width
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        maskFilter = BlurMaskFilter((faceWidth * 0.06f).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
    }
    canvas.drawPath(closed(inside), paint)
    return bitmap
}
