package com.alfred.camx.effects

import com.alfred.camx.analysis.PersonMask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FramingTest {
    private val frame = 33_333_333L

    private fun run(man: CameraMan, mode: Framing, recording: Boolean = true, frames: Int = 120, person: (Int) -> Subject?): Crop {
        var crop = Crop()
        repeat(frames) { crop = man.frame(mode, person(it), (it + 1) * frame, recording) }
        return crop
    }

    @Test
    fun `di theo nguoi va khong vuot ra ngoai khung`() {
        val crop = run(CameraMan(), Framing.FOLLOW) { Subject(0.6f, 0.5f, 0.2f) }
        assertEquals(0.6f, crop.x, 0.01f)
        val corner = run(CameraMan(), Framing.FOLLOW) { Subject(0.98f, 0.02f, 0.2f) }
        assertEquals(1 - 0.5f / CameraMan.FOLLOW_ZOOM, corner.x, 0.01f)
        assertEquals(0.5f / CameraMan.FOLLOW_ZOOM, corner.y, 0.01f)
    }

    @Test
    fun `mat dau nguoi thi dung yen, khong nhay ve giua`() {
        val man = CameraMan()
        run(man, Framing.FOLLOW) { Subject(0.6f, 0.5f, 0.2f) }
        assertEquals(0.6f, man.frame(Framing.FOLLOW, null, 121 * frame, true).x, 0.01f)
    }

    @Test
    fun `lui ra xa thi phong len de nguoi giu nguyen co va cho dung`() {
        val sizes = { i: Int -> 0.3f - 0.1f * minOf(i, 90) / 90 }
        val crop = run(CameraMan(), Framing.DOLLY) { Subject(0.4f, 0.55f, sizes(it)) }
        assertEquals(1.5f, crop.zoom, 0.02f)
        assertEquals(0.4f, (0.4f - crop.x) * crop.zoom + 0.5f, 0.02f)
    }

    @Test
    fun `chua quay thi chua phong`() {
        assertEquals(1f, run(CameraMan(), Framing.DOLLY, recording = false) { Subject(0.5f, 0.5f, 0.1f) }.zoom, 1e-4f)
    }

    @Test
    fun `quay nhanh gap 8 thi giu mot trong tam khung va xep sat nhau`() {
        val lapse = TimeLapse(8)
        val placed = (0 until 80).mapNotNull { lapse.place(1_000_000 + it * 33_400_000L) }
        assertEquals(10, placed.size)
        assertEquals(33_333_333L, placed[1] - placed[0])
        assertTrue(placed.zipWithNext().all { (a, b) -> b > a })
        assertNull(lapse.place(1_000_000 + 80 * 33_300_000L - 70_000_000L))
    }

    @Test
    fun `mat na xoay dung chieu`() {
        // Một hàng ba cột: nền, nửa, người.
        val mask = PersonMask(3, 1, floatArrayOf(0f, 0.5f, 1f))
        val turned = mask.toBytes(90, mirrored = false)
        assertEquals(1 to 3, turned.width to turned.height)
        // Xoay thuận chiều kim đồng hồ thì mép phải thành mép dưới.
        assertEquals(255, turned.bytes.get(2).toInt() and 0xFF)
        assertEquals(255, mask.toBytes(0, mirrored = true).bytes.get(0).toInt() and 0xFF)
        assertEquals(255, mask.toBytes(270, mirrored = false).bytes.get(0).toInt() and 0xFF)
    }

    @Test
    fun `thay chan thi biet san o dau`() {
        val values = FloatArray(40 * 60) { if (it / 40 in 10 until 45 && it % 40 in 10 until 20) 1f else 0f }
        val standing = standingIn(PersonMask(40, 60, values).toBytes(0, false))
        assertEquals(0.75f, standing.feet, 0.03f)
        val cut = FloatArray(40 * 60) { if (it / 40 >= 10) 1f else 0f }
        assertTrue(standingIn(PersonMask(40, 60, cut).toBytes(0, false)).feet > 1f)
    }
}
