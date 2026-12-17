package com.alfred.camx.effects

import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Test

class AlignmentTest {
    private fun scene(dx: Int, dy: Int, personAt: Int): GrayImage {
        val width = 192
        val height = 256
        fun person(x: Int, y: Int) = x in personAt until personAt + 40 && y in 100 until 230
        return GrayImage(
            width, height,
            IntArray(width * height) { i ->
                val x = i % width
                val y = i / width
                val u = x - dx
                val v = y - dy
                // Nền có chi tiết to nhỏ khác nhau. Người thì sáng hẳn, nếu bị tính vào sẽ kéo lệch kết quả.
                if (person(x, y)) 255 else (120 + 50 * sin(u * 0.05 + v * 0.02) + 40 * sin(v * 0.11) + 25 * sin(u * 0.31)).toInt()
            },
            IntArray(width * height) { i -> if (person(i % width, i / width)) 0 else 1 },
        )
    }

    @Test
    fun `tim ra do lech vi rung tay du nguoi da di sang cho khac`() {
        val shift = findShift(scene(0, 0, 20), scene(9, -6, 120))
        assertEquals(9f / 192, shift.x, 1.1f / 192)
        assertEquals(-6f / 256, shift.y, 1.1f / 256)
    }

    @Test
    fun `nen tron thi khong xe dich`() {
        val flat = GrayImage(64, 64, IntArray(4096) { 128 }, IntArray(4096) { 1 })
        assertEquals(Shift(0f, 0f), findShift(flat, flat))
    }
}
