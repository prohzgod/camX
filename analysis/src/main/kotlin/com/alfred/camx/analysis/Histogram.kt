package com.alfred.camx.analysis

import android.graphics.Bitmap

/** Bao nhiêu phần ảnh rơi vào mỗi mức sáng, từ tối tới sáng. Cột cao nhất bằng 1. */
class Histogram(val columns: FloatArray) {
    companion object {
        private const val COLUMNS = 64

        internal fun from(bitmap: Bitmap): Histogram {
            val counts = IntArray(COLUMNS)
            val line = IntArray(bitmap.width)
            for (row in 0 until bitmap.height step 6) {
                bitmap.getPixels(line, 0, bitmap.width, 0, row, bitmap.width, 1)
                for (column in line.indices step 4) {
                    val color = line[column]
                    val light = (color shr 16 and 0xFF) * 77 + (color shr 8 and 0xFF) * 150 + (color and 0xFF) * 29 shr 8
                    counts[light * COLUMNS / 256]++
                }
            }
            return of(counts)
        }

        /** Cột đầu và cột cuối thường dồn rất cao, nên không lấy chúng làm mốc, nếu không phần giữa sẽ bẹp dí. */
        internal fun of(counts: IntArray): Histogram {
            val top = counts.drop(1).dropLast(1).max().coerceAtLeast(1)
            return Histogram(FloatArray(counts.size) { (counts[it].toFloat() / top).coerceAtMost(1f) })
        }
    }
}
