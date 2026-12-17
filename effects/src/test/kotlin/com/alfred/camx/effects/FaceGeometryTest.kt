package com.alfred.camx.effects

import com.alfred.camx.analysis.FaceMesh
import com.alfred.camx.analysis.oriented
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class FaceGeometryTest {
    private val aspect = 0.75f

    /** Các điểm rải theo xoắn ốc, đủ khác nhau để thấy được mọi phép xoay và phóng. */
    private val face = FaceMesh(
        FloatArray(478 * 2) { i ->
            val angle = i / 2 * 0.7f
            val far = 0.05f + i / 2 * 0.0002f
            0.5f + far * if (i % 2 == 0) cos(angle) else sin(angle)
        },
    )

    private fun moved(scale: Float, degrees: Float, dx: Float, dy: Float): FaceMesh {
        val a = scale * cos(Math.toRadians(degrees.toDouble())).toFloat()
        val b = scale * sin(Math.toRadians(degrees.toDouble())).toFloat()
        return FaceMesh(
            FloatArray(face.points.size) { i ->
                val x = face.x(i / 2) * aspect
                val y = face.y(i / 2)
                if (i % 2 == 0) (a * x - b * y + dx) / aspect else b * x + a * y + dy
            },
        )
    }

    @Test
    fun `tim lai dung phep dich chuyen cua khuon mat`() {
        val other = moved(1.4f, 25f, 0.1f, -0.2f)
        val found = fit(face, other, aspect)
        assertEquals(1.4f, found.scale, 0.001f)
        for (point in intArrayOf(0, 61, 152, 400)) {
            assertEquals(other.x(point) * aspect, found.x(face.x(point) * aspect, face.y(point)), 0.001f)
            assertEquals(other.y(point), found.y(face.x(point) * aspect, face.y(point)), 0.001f)
        }
    }

    @Test
    fun `son moi dung cho du mat da di chuyen tu luc ve vung moi`() {
        val drawn = moved(0.8f, -10f, 0.05f, 0.1f)
        val box = boxOf(drawn, aspect)
        val matrix = mapMatrix(fit(face, drawn, aspect), box, aspect)
        for (point in intArrayOf(0, 17, 61, 291)) {
            val x = matrix[0] * face.x(point) + matrix[3] * face.y(point) + matrix[6]
            val y = matrix[1] * face.x(point) + matrix[4] * face.y(point) + matrix[7]
            assertEquals((drawn.x(point) * aspect - box.left) / box.width, x, 0.001f)
            assertEquals((drawn.y(point) - box.top) / box.height, y, 0.001f)
        }
    }

    @Test
    fun `hai nguoi dung canh nhau khong bi nham mat`() {
        val friend = moved(1f, 0f, 0.3f, 0f)
        assertSame(friend, nearest(moved(1f, 0f, 0.31f, 0f), listOf(face, friend)))
        assertNull(nearest(moved(1f, 0f, -0.4f, 0f), listOf(face, friend)))
    }

    @Test
    fun `xoay mot vong bon lan thi ve cho cu`() {
        var turned = face
        repeat(4) { turned = turned.oriented(90, mirrored = false) }
        assertEquals(face.x(10), turned.x(10), 1e-5f)
        assertEquals(1 - face.x(10), face.oriented(0, mirrored = true).x(10), 1e-6f)
    }
}
