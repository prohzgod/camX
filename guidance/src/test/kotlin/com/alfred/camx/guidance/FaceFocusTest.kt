package com.alfred.camx.guidance

import org.junit.Assert.assertEquals
import org.junit.Test

class FaceFocusTest {
    private val focus = FaceFocus()
    private var millis = 0L

    /** Giữ [face] trong [duration] mili giây, 10 lần mỗi giây, và trả về mọi hành động. */
    private fun hold(face: Face?, duration: Int): List<FaceFocus.Action> = (1..duration / 100).mapNotNull {
        millis += 100
        focus.update(face, millis * 1_000_000)
    }

    private val center = Face(0.5f, 0.3f, 0.15f)

    @Test
    fun focusesOnceOnAStillFace() {
        assertEquals(listOf(FaceFocus.Action.Focus(center)), hold(center, 3000))
        // Nhúc nhích nhẹ không làm ống kính dò lại.
        assertEquals(emptyList<FaceFocus.Action>(), hold(center.copy(x = 0.55f), 3000))
    }

    @Test
    fun refocusesWhenTheFaceSettlesSomewhereElse() {
        hold(center, 1000)
        // Đang đi ngang khung hình: mỗi lần cập nhật một vị trí khác.
        for (step in 1..20) assertEquals(emptyList<FaceFocus.Action>(), hold(center.copy(x = 0.1f + step * 0.045f), 100))
        val settled = center.copy(x = 0.8f)
        assertEquals(listOf(FaceFocus.Action.Focus(settled)), hold(settled, 1000))
    }

    @Test
    fun refocusesWhenThePersonComesCloserButNotTooOften() {
        hold(center, 500)
        val closer = center.copy(size = 0.25f)
        assertEquals(emptyList<FaceFocus.Action>(), hold(closer, 1000))
        assertEquals(listOf(FaceFocus.Action.Focus(closer)), hold(closer, 2000))
    }

    @Test
    fun releasesAfterTheFaceIsGone() {
        hold(center, 1000)
        assertEquals(emptyList<FaceFocus.Action>(), hold(null, 1000))
        assertEquals(listOf(FaceFocus.Action.Release), hold(null, 2000))
    }
}
