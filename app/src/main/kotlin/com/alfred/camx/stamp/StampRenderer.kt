package com.alfred.camx.stamp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.PathParser
import androidx.core.graphics.withTranslation
import com.alfred.camx.R
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val AMBER = 0xFFF4B942.toInt()

/** Vàng sẫm hơn, để biểu tượng vẫn rõ trên nền sáng. */
private const val DARK_AMBER = 0xFFD08A00.toInt()

/**
 * Vẽ dấu CamX. Mọi kích thước tính theo cạnh ngắn của ảnh, nên ảnh xem trước và ảnh xuất giống nhau.
 *
 * Không dùng chung một đối tượng cho nhiều luồng.
 */
class StampRenderer(context: Context) {
    private val regular = font(context, R.font.be_vietnam_pro)
    private val bold = font(context, R.font.be_vietnam_pro_semibold)
    private val handwriting = font(context, R.font.patrick_hand)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 4f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    // Cùng nét với biểu tượng app trong ic_launcher_foreground.xml.
    private val corners = PathParser.createPathFromPathData("M32,42v-10h10M66,32h10v10M76,66v10h-10M42,76h-10v-10")
    private val head = PathParser.createPathFromPathData("M54,37m-4,0a4,4 0,1 1,8 0a4,4 0,1 1,-8 0")
    private val body = PathParser.createPathFromPathData(
        "M54,45v13M54,47l8,-4l3,-7M54,47l-7,5l6,5M54,58l-5,13M54,58l6,13",
    )

    private fun font(context: Context, id: Int): Typeface =
        ResourcesCompat.getFont(context, id) ?: Typeface.SANS_SERIF

    /**
     * Trả về ảnh mới có [image] và dấu.
     *
     * @param allocate cấp Bitmap ARGB_8888 theo cỡ cần dùng, nội dung cũ sẽ bị vẽ đè hết.
     */
    fun draw(
        image: Bitmap,
        stamp: Stamp,
        info: ShotInfo,
        allocate: (width: Int, height: Int) -> Bitmap = { width, height ->
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        },
    ): Bitmap = Job(image, stamp, StampText(stamp, info), allocate).run()

    private inner class Job(
        private val image: Bitmap,
        private val stamp: Stamp,
        private val words: StampText,
        private val allocate: (Int, Int) -> Bitmap,
    ) {
        private val width = image.width.toFloat()
        private val height = image.height.toFloat()

        /** 1% cạnh ngắn, dùng cho lề và viền. */
        private val margin = min(width, height) / 100

        /** Như [margin] nhưng theo cỡ dấu người dùng chọn, dùng cho chữ và logo. */
        private val unit = margin * stamp.size
        private val showLogo = StampField.LOGO in stamp.fields
        private lateinit var canvas: Canvas

        fun run(): Bitmap = when (stamp.style) {
            StampStyle.NONE -> canvasOf(0f, 0f, 0f, null)
            StampStyle.STRIP -> strip()
            StampStyle.FRAME -> frame()
            StampStyle.INSTANT -> instant()
            StampStyle.OVERLAY -> overlay()
            StampStyle.FILM_DATE -> filmDate()
        }

        private fun canvasOf(side: Float, top: Float, bottom: Float, paper: Int?): Bitmap {
            val result = allocate((width + 2 * side).roundToInt(), (height + top + bottom).roundToInt())
            canvas = Canvas(result)
            if (paper != null) canvas.drawColor(paper)
            ink.reset()
            ink.flags = Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG
            canvas.drawBitmap(image, side.roundToInt().toFloat(), top.roundToInt().toFloat(), ink)
            return result
        }

        private fun strip(): Bitmap {
            val tones = Tones(paperColor())
            val band = 13 * unit
            val pad = 4.5f * margin
            val result = canvasOf(0f, 0f, band, tones.paper)
            val left = listOf(words.text.ifEmpty { words.device }, joinParts(words.deviceBesideText(), words.moment))
                .filter(String::isNotEmpty)
            val right = listOf(words.shot, joinParts(words.place, words.coordinates)).filter(String::isNotEmpty)
            val logoSize = 5.6f * unit
            val logoTop = height + (band - logoSize) / 2

            if (right.isEmpty()) {
                // Chỉ có một cột chữ thì logo đầy đủ đứng ở mép phải cho cân.
                column(left, pad, (width - 2 * pad) * 0.62f, band, tones)
                if (showLogo) brand(width - pad, logoTop, logoSize, tones.ink, tones.accent, StampAlign.RIGHT)
                return result
            }
            val widest = right.withIndex().maxOf { (index, line) ->
                textWidth(line, if (index == 0) 3.2f * unit else 2.6f * unit, if (index == 0) bold else regular)
            }
            val rightWidth = min(widest, (width - 2 * pad) * 0.46f)
            val rightEdge = width - pad - rightWidth
            var x = pad
            if (showLogo && left.isEmpty()) {
                brand(x, logoTop, logoSize, tones.ink, tones.accent, StampAlign.LEFT)
            } else if (showLogo) {
                logo(x, logoTop, logoSize, tones.ink, tones.accent)
                x += logoSize + 2 * unit
            }
            column(left, x, rightEdge - 4.5f * unit - x, band, tones)
            column(right, rightEdge, rightWidth, band, tones)
            ink.color = tones.line
            val divider = rightEdge - 2 * unit
            canvas.drawRect(divider, height + band * 0.27f, divider + max(1f, 0.18f * unit), height + band * 0.73f, ink)
            return result
        }

        /** Một hoặc hai dòng, căn giữa theo chiều cao của dải. */
        private fun column(lines: List<String>, x: Float, room: Float, band: Float, tones: Tones) {
            val middle = height + band / 2
            val big = 3.2f * unit
            when (lines.size) {
                0 -> Unit
                1 -> write(lines[0], x, middle + big * 0.36f, big, room, tones.ink, bold)
                else -> {
                    write(lines[0], x, middle - 0.5f * unit, big, room, tones.ink, bold)
                    write(lines[1], x, middle + 3.3f * unit, 2.6f * unit, room, tones.quiet, regular)
                }
            }
        }

        private fun frame(): Bitmap {
            val tones = Tones(paperColor())
            val border = 5 * margin
            val shotColor = if (words.text.isEmpty()) tones.ink else tones.quiet
            val lines = listOf(
                Line(words.text, 3.2f, tones.ink, bold),
                Line(joinParts(words.device, words.shot), 2.7f, shotColor, regular),
                Line(joinParts(words.place, words.coordinates), 2.65f, tones.quiet, regular),
                Line(words.moment, 2.65f, tones.quiet, regular),
            ).filter { it.text.isNotEmpty() }
            val logoSize = if (showLogo) 5.4f * unit else 0f
            val gap = if (showLogo && lines.isNotEmpty()) 1.2f * unit else 0f
            val inner = logoSize + gap + lines.sumOf { (it.size * unit * LINE_HEIGHT).toDouble() }.toFloat()
            val bottom = max(border, if (inner > 0) inner + 8 * margin else 0f)
            val result = canvasOf(border, border, bottom, tones.paper)

            val center = result.width / 2f
            var y = border + height + (bottom - inner) / 2
            if (showLogo) brand(center, y, logoSize, tones.ink, tones.accent, StampAlign.CENTER)
            y += logoSize + gap
            for (line in lines) {
                y += line.size * unit * LINE_HEIGHT
                val baseline = y - line.size * unit * 0.4f
                write(line.text, center, baseline, line.size * unit, width, line.color, line.font, StampAlign.CENTER)
            }
            return result
        }

        private fun instant(): Bitmap {
            val tones = Tones(paperColor())
            val border = 6 * margin
            val bottom = 23 * unit
            val result = canvasOf(border, border, bottom, tones.paper)
            val title = words.text.ifEmpty { words.place }.ifEmpty { words.moment }
            val rest = joinParts(
                if (words.text.isNotEmpty()) words.place else "",
                if (title != words.moment) words.moment else "",
                words.coordinates,
                joinParts(words.device, words.shot),
            )
            val logoSize = 5 * unit
            val room = width - if (showLogo) logoSize + 3 * unit else 0f
            val top = border + height
            write(title, border, top + 10.5f * unit, 6.6f * unit, room, tones.ink, handwriting)
            write(rest, border, top + 16 * unit, 2.6f * unit, room, tones.quiet, regular)
            if (showLogo) {
                logo(border + width - logoSize, top + (bottom - logoSize) / 2 - unit, logoSize, tones.ink, tones.accent)
            }
            return result
        }

        private fun overlay(): Bitmap {
            val result = canvasOf(0f, 0f, 0f, null)
            val x = when (stamp.align) {
                StampAlign.LEFT -> 5 * margin
                StampAlign.CENTER -> width / 2
                StampAlign.RIGHT -> width - 5 * margin
            }
            val lines = listOf(
                Line(words.text.ifEmpty { words.device }, 3.5f, Color.WHITE, bold),
                Line(joinParts(words.deviceBesideText(), words.shot), 2.7f, Color.WHITE, regular),
                Line(joinParts(words.place, words.coordinates), 2.5f, Color.WHITE, regular),
                Line(words.moment, 2.5f, Color.WHITE, regular),
            ).filter { it.text.isNotEmpty() }
            withOpacity {
                // Bóng tối phía sau để chữ trắng vẫn đọc được trên nền sáng.
                val shade = Color.argb(160, 0, 0, 0)
                ink.setShadowLayer(1.2f * unit, 0f, 0.2f * unit, shade)
                mark.setShadowLayer(1.2f * unit * LOGO_VIEW / (5 * unit), 0f, 1f, shade)
                var y = height - 5 * margin
                for (line in lines.asReversed()) {
                    write(line.text, x, y, line.size * unit, width - 10 * margin, line.color, line.font, stamp.align)
                    y -= line.size * unit * 1.5f
                }
                if (showLogo) brand(x, y - (if (lines.isEmpty()) 4f else 3.6f) * unit, 5 * unit, Color.WHITE, AMBER, stamp.align)
                ink.clearShadowLayer()
                mark.clearShadowLayer()
            }
            return result
        }

        private fun filmDate(): Bitmap {
            val result = canvasOf(0f, 0f, 0f, null)
            if (words.filmMoment.isNotEmpty()) {
                withOpacity {
                    SevenSegment.draw(canvas, words.filmMoment, width - 6 * margin, height - 6 * margin, 4.2f * unit)
                }
            }
            return result
        }

        private fun withOpacity(block: () -> Unit) {
            val layer = canvas.saveLayerAlpha(null, (stamp.opacity * 255).roundToInt())
            block()
            canvas.restoreToCount(layer)
        }

        /** Viết một dòng, tự thu nhỏ cho vừa [room]. Vẫn không vừa thì cắt bớt bằng dấu ba chấm. */
        private fun write(
            text: String,
            x: Float,
            baseline: Float,
            size: Float,
            room: Float,
            color: Int,
            font: Typeface,
            align: StampAlign = StampAlign.LEFT,
        ) {
            if (text.isEmpty() || room <= 0) return
            val full = textWidth(text, size, font)
            if (full > room) ink.textSize = max(size * 0.68f, size * room / full)
            var shown = text
            while (shown.length > 1 && ink.measureText(shown) > room) shown = shown.removeSuffix("…").dropLast(1) + "…"
            ink.color = color
            val shift = when (align) {
                StampAlign.LEFT -> 0f
                StampAlign.CENTER -> ink.measureText(shown) / 2
                StampAlign.RIGHT -> ink.measureText(shown)
            }
            canvas.drawText(shown, x - shift, baseline, ink)
        }

        private fun textWidth(text: String, size: Float, font: Typeface): Float {
            ink.typeface = font
            ink.textSize = size
            return ink.measureText(text)
        }

        /** Logo kèm chữ CamX. */
        private fun brand(x: Float, top: Float, size: Float, color: Int, accent: Int, align: StampAlign) {
            val full = size * 1.3f + textWidth(BRAND, size * 0.82f, bold)
            val left = when (align) {
                StampAlign.LEFT -> x
                StampAlign.CENTER -> x - full / 2
                StampAlign.RIGHT -> x - full
            }
            logo(left, top, size, color, accent)
            write(BRAND, left + size * 1.3f, top + size * 0.79f, size * 0.82f, full, color, bold)
        }

        private fun logo(x: Float, y: Float, size: Float, color: Int, accent: Int) = canvas.withTranslation(x, y) {
            scale(size / LOGO_VIEW, size / LOGO_VIEW)
            translate(-LOGO_ORIGIN, -LOGO_ORIGIN)
            mark.style = Paint.Style.STROKE
            mark.color = color
            drawPath(corners, mark)
            mark.color = accent
            drawPath(body, mark)
            mark.style = Paint.Style.FILL
            drawPath(head, mark)
        }

        private fun paperColor(): Int {
            stamp.paper.color?.let { return it }
            val samples = (0 until 64).map { index ->
                image.getPixel((index % 8 * 2 + 1) * image.width / 16, (index / 8 * 2 + 1) * image.height / 16)
            }
            // Sẫm lại để chữ sáng luôn đọc được.
            fun channel(of: (Int) -> Int) = (samples.map(of).average() * 0.42).roundToInt()
            return Color.rgb(channel(Color::red), channel(Color::green), channel(Color::blue))
        }
    }

    private class Line(val text: String, val size: Float, val color: Int, val font: Typeface)

    /** Màu chữ đi theo màu nền. */
    private class Tones(val paper: Int) {
        private val dark = ColorUtils.calculateLuminance(paper) < 0.25
        val ink = if (dark) 0xFFF6F4EE.toInt() else 0xFF141414.toInt()
        val quiet = if (dark) 0xFFB9B6AE.toInt() else 0xFF5F5C55.toInt()
        val line = if (dark) 0xFF55524B.toInt() else 0xFFCFCBC2.toInt()
        val accent = if (dark) AMBER else DARK_AMBER
    }

    private companion object {
        const val BRAND = "CamX"
        const val LINE_HEIGHT = 1.55f

        /** Phần có nét của biểu tượng là ô 48 đơn vị bắt đầu từ 30. */
        const val LOGO_VIEW = 48f
        const val LOGO_ORIGIN = 30f
    }
}

/** Tên máy khi dòng chính đã dành cho chữ riêng. Không thì tên máy chính là dòng chính. */
private fun StampText.deviceBesideText(): String = if (text.isNotEmpty()) device else ""
