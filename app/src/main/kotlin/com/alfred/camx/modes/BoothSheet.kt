package com.alfred.camx.modes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.alfred.camx.R
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Một tấm đã chụp, kèm đoạn ngắn ngay trước lúc bấm cho ảnh động. */
class BoothShot(val photo: Bitmap, val clip: List<Bitmap>, val faceY: Float?)

/** Vẽ tờ ảnh photobooth: giấy, các ô ảnh, chữ ở chân. */
class BoothSheet(private val context: Context) {
    private val font: Typeface = ResourcesCompat.getFont(context, R.font.patrick_hand) ?: Typeface.DEFAULT
    private val brand: Typeface = ResourcesCompat.getFont(context, R.font.be_vietnam_pro_semibold) ?: Typeface.DEFAULT_BOLD
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /**
     * @param frame ảnh cho ô thứ i, null là ô trống. Dùng để vẽ cả tờ ảnh lẫn từng khung của ảnh động.
     * @param date ngày in ở chân, null là không in.
     */
    fun draw(options: BoothOptions, scale: Float, date: LocalDate?, frame: (Int) -> Pair<Bitmap, Float?>?): Bitmap {
        val single = drawOne(options, if (options.twoOnSheet && options.layout.isStrip) scale else scale * stripScale(options), date, frame)
        if (!(options.twoOnSheet && options.layout.isStrip)) return single
        // Hai dải giống hệt nhau trên tờ 10×15 cm, cắt đôi là được hai tấm.
        val sheet = Bitmap.createBitmap(single.width * 2, single.height, Bitmap.Config.ARGB_8888)
        Canvas(sheet).apply {
            drawBitmap(single, 0f, 0f, null)
            drawBitmap(single, single.width.toFloat(), 0f, null)
        }
        single.recycle()
        return sheet
    }

    /** Dải dọc lưu riêng thì gấp đôi cho nét, vì nó chỉ rộng 5 cm. */
    private fun stripScale(options: BoothOptions) = if (options.layout.isStrip) 2f else 1f

    private fun drawOne(options: BoothOptions, scale: Float, date: LocalDate?, frame: (Int) -> Pair<Bitmap, Float?>?): Bitmap {
        val plan = planSheet(options.layout, scale)
        val sheet = Bitmap.createBitmap(plan.width, plan.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.rgb(options.paper shr 16 and 0xFF, options.paper shr 8 and 0xFF, options.paper and 0xFF))
        plan.cells.forEachIndexed { index, cell ->
            val (photo, faceY) = frame(index) ?: return@forEachIndexed
            val crop = cropFor(photo.width, photo.height, cell, faceY)
            val source = Rect(
                (crop.left * photo.width).toInt(), (crop.top * photo.height).toInt(),
                (crop.right * photo.width).toInt(), (crop.bottom * photo.height).toInt(),
            )
            canvas.drawBitmap(photo, source, RectF(cell.left, cell.top, cell.right, cell.bottom), paint)
        }
        drawFooter(canvas, plan.footer, options, scale, date)
        return sheet
    }

    private fun drawFooter(canvas: Canvas, footer: Cell, options: BoothOptions, scale: Float, date: LocalDate?) {
        val dark = luminance(options.paper) > 0.5f
        val ink = if (dark) Color.rgb(34, 30, 28) else Color.rgb(245, 240, 232)
        val soft = if (dark) Color.argb(150, 34, 30, 28) else Color.argb(170, 245, 240, 232)
        val wide = footer.width > 700 * scale
        val caption = options.caption.trim()
        val dateText = date?.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))
        paint.textAlign = Paint.Align.CENTER
        var y = footer.top + footer.height * if (caption.isEmpty()) 0.42f else 0.38f
        if (caption.isNotEmpty()) {
            paint.typeface = font
            paint.color = ink
            paint.textSize = fit(caption, (if (wide) 76f else 54f) * scale, footer.width * 0.88f)
            canvas.drawText(caption, footer.left + footer.width / 2, y, paint)
            y += paint.textSize * 0.95f
        }
        paint.typeface = brand
        paint.textSize = (if (wide) 30f else 24f) * scale
        paint.color = soft
        val line = listOfNotNull(dateText, "CamX").joinToString("  ·  ")
        canvas.drawText(line, footer.left + footer.width / 2, y + if (caption.isEmpty()) 0f else paint.textSize * 0.4f, paint)
    }

    /** Cỡ chữ lớn nhất không vượt quá [maxWidth]. */
    private fun fit(text: String, size: Float, maxWidth: Float): Float {
        paint.textSize = size
        val width = paint.measureText(text)
        return if (width <= maxWidth) size else size * maxWidth / width
    }

    private fun luminance(rgb: Int) = ((rgb shr 16 and 0xFF) * 0.299f + (rgb shr 8 and 0xFF) * 0.587f + (rgb and 0xFF) * 0.114f) / 255f
}
