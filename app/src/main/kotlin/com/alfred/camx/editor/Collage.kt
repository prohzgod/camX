package com.alfred.camx.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.annotation.StringRes
import androidx.core.graphics.withClip
import com.alfred.camx.R
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** @param aspect rộng chia cao của cả ảnh ghép. @param cells từng ô theo tỉ lệ 0..1. */
enum class CollageLayout(@get:StringRes val label: Int, val aspect: Float, val cells: List<RectF>) {
    TWO_COLUMNS(R.string.collage_two_columns, 1f, listOf(RectF(0f, 0f, 0.5f, 1f), RectF(0.5f, 0f, 1f, 1f))),
    TWO_ROWS(R.string.collage_two_rows, 0.8f, listOf(RectF(0f, 0f, 1f, 0.5f), RectF(0f, 0.5f, 1f, 1f))),
    ONE_AND_TWO(
        R.string.collage_one_and_two,
        1f,
        listOf(RectF(0f, 0f, 0.62f, 1f), RectF(0.62f, 0f, 1f, 0.5f), RectF(0.62f, 0.5f, 1f, 1f)),
    ),
    THREE_ROWS(
        R.string.collage_three_rows,
        9 / 16f,
        listOf(RectF(0f, 0f, 1f, 1 / 3f), RectF(0f, 1 / 3f, 1f, 2 / 3f), RectF(0f, 2 / 3f, 1f, 1f)),
    ),
    GRID(
        R.string.collage_grid,
        1f,
        listOf(
            RectF(0f, 0f, 0.5f, 0.5f),
            RectF(0.5f, 0f, 1f, 0.5f),
            RectF(0f, 0.5f, 0.5f, 1f),
            RectF(0.5f, 0.5f, 1f, 1f),
        ),
    ),
    COVER(
        R.string.collage_cover,
        0.8f,
        listOf(
            RectF(0f, 0f, 1f, 0.62f),
            RectF(0f, 0.62f, 1 / 3f, 1f),
            RectF(1 / 3f, 0.62f, 2 / 3f, 1f),
            RectF(2 / 3f, 0.62f, 1f, 1f),
        ),
    ),
}

enum class CollagePaper(@get:StringRes val label: Int, val color: Int) {
    WHITE(R.string.paper_white, Color.WHITE),
    BLACK(R.string.paper_black, Color.BLACK),
    CREAM(R.string.paper_cream, 0xFFF1E9DA.toInt()),
}

/** @param panX dời ảnh trong ô, -1..1, 0 là giữa. */
data class CollageCell(val image: Bitmap? = null, val panX: Float = 0f, val panY: Float = 0f, val zoom: Float = 1f)

data class Collage(
    val layout: CollageLayout = CollageLayout.TWO_COLUMNS,
    /** Khoảng cách giữa các ô và độ bo góc, 0..1. */
    val gap: Float = 0.25f,
    val corner: Float = 0.15f,
    val background: Int = CollagePaper.WHITE.color,
    val cells: List<CollageCell> = List(MAX_CELLS) { CollageCell() },
    val selected: Int = 0,
) {
    val isFull: Boolean get() = cells.take(layout.cells.size).all { it.image != null }

    fun withCell(index: Int, change: (CollageCell) -> CollageCell): Collage =
        copy(cells = cells.mapIndexed { at, cell -> if (at == index) change(cell) else cell })

    /** Vị trí từng ô trên ảnh ghép rộng [width]. */
    fun cellBounds(width: Float): List<RectF> {
        val height = width / layout.aspect
        val space = gap * min(width, height) * 0.06f
        // Nửa khoảng cách ở mỗi phía của ô, cộng nửa khoảng cách ở viền ngoài.
        val (innerWidth, innerHeight) = width - space to height - space
        return layout.cells.map {
            RectF(
                space + it.left * innerWidth,
                space + it.top * innerHeight,
                it.right * innerWidth,
                it.bottom * innerHeight,
            )
        }
    }

    /** Dời ảnh trong ô [index] theo quãng kéo trên ảnh ghép rộng [width]. */
    fun panned(index: Int, dx: Float, dy: Float, width: Float): Collage {
        val bounds = cellBounds(width)[index]
        return withCell(index) { cell ->
            val image = cell.image ?: return@withCell cell
            val scale = coverScale(image, bounds) * cell.zoom
            val spareX = (image.width * scale - bounds.width()) / 2
            val spareY = (image.height * scale - bounds.height()) / 2
            cell.copy(
                panX = if (spareX > 1) (cell.panX + dx / spareX).coerceIn(-1f, 1f) else 0f,
                panY = if (spareY > 1) (cell.panY + dy / spareY).coerceIn(-1f, 1f) else 0f,
            )
        }
    }

    /** Vẽ kín vùng rộng [width], cao `width / layout.aspect`. */
    fun draw(canvas: Canvas, width: Float) {
        val height = width / layout.aspect
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.color = background
        canvas.drawRect(0f, 0f, width, height, paint)
        val radius = corner * min(width, height) * 0.12f
        cellBounds(width).forEachIndexed { index, bounds ->
            paint.color = EMPTY_CELL
            canvas.drawRoundRect(bounds, radius, radius, paint)
            val cell = cells[index]
            val image = cell.image ?: return@forEachIndexed
            val scale = coverScale(image, bounds) * cell.zoom
            val (imageWidth, imageHeight) = image.width * scale to image.height * scale
            val left = bounds.centerX() - imageWidth / 2 + cell.panX * (imageWidth - bounds.width()) / 2
            val top = bounds.centerY() - imageHeight / 2 + cell.panY * (imageHeight - bounds.height()) / 2
            val shape = Path().apply { addRoundRect(bounds, radius, radius, Path.Direction.CW) }
            canvas.withClip(shape) {
                drawBitmap(image, null, RectF(left, top, left + imageWidth, top + imageHeight), paint)
            }
        }
    }

    fun toBitmap(width: Int): Bitmap {
        val height = (width / layout.aspect).roundToInt()
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        draw(Canvas(result), width.toFloat())
        return result
    }

    companion object {
        const val MAX_CELLS = 4
        val ZOOMS = 1f..3f
        private const val EMPTY_CELL = 0xFF333333.toInt()

        private fun coverScale(image: Bitmap, bounds: RectF): Float =
            max(bounds.width() / image.width, bounds.height() / image.height)
    }
}
