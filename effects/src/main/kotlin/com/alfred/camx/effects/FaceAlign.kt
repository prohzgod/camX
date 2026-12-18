package com.alfred.camx.effects

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import com.alfred.camx.analysis.FaceMesh
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Vẽ [photo] vào khung [width] x [height] sao cho hai mắt luôn nằm đúng một chỗ, để ảnh của nhiều ngày ghép lại
 * thành video không bị nhảy. Không có mặt thì cắt giữa ảnh cho vừa.
 *
 * @param face tọa độ 0..1 theo [photo].
 */
fun alignedToEyes(photo: Bitmap, face: FaceMesh?, width: Int, height: Int): Bitmap {
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out).apply { drawColor(Color.BLACK) }
    val matrix = Matrix()
    if (face == null) {
        val scale = maxOf(width.toFloat() / photo.width, height.toFloat() / photo.height)
        matrix.postScale(scale, scale)
        matrix.postTranslate((width - photo.width * scale) / 2, (height - photo.height * scale) / 2)
    } else {
        val (a, b) = FacePoint.EYE_CORNERS.map { (outer, inner) ->
            ((face.x(outer) + face.x(inner)) / 2 * photo.width) to ((face.y(outer) + face.y(inner)) / 2 * photo.height)
        }.sortedBy { it.first }
        val apart = hypot(b.first - a.first, b.second - a.second).coerceAtLeast(1f)
        val scale = width * EYES_APART / apart
        val degrees = Math.toDegrees(atan2((b.second - a.second).toDouble(), (b.first - a.first).toDouble())).toFloat()
        matrix.postTranslate(-(a.first + b.first) / 2, -(a.second + b.second) / 2)
        matrix.postRotate(-degrees)
        matrix.postScale(scale, scale)
        matrix.postTranslate(width / 2f, height * EYES_HEIGHT)
    }
    canvas.drawBitmap(photo, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    return out
}

private const val EYES_APART = 0.26f
private const val EYES_HEIGHT = 0.42f
