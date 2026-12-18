package com.alfred.camx

import com.alfred.camx.modes.BoothLayout
import com.alfred.camx.modes.Cell
import com.alfred.camx.modes.cropFor
import com.alfred.camx.modes.pickPrompts
import com.alfred.camx.modes.planSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoothTest {
    @Test
    fun `moi kieu giay du o, khong o nao de len nhau hay ra ngoai giay`() {
        for (layout in BoothLayout.entries) {
            val plan = planSheet(layout, scale = 2f)
            assertEquals(layout.shots, plan.cells.size)
            for (cell in plan.cells) {
                assertTrue("$layout $cell", cell.left >= 0 && cell.top >= 0 && cell.right <= plan.width && cell.bottom <= plan.height)
                assertTrue("$layout chân trang đè lên ảnh", cell.bottom <= plan.footer.top + 0.5f)
            }
            for (a in plan.cells) for (b in plan.cells) if (a !== b) {
                assertTrue("$layout", a.right <= b.left || b.right <= a.left || a.bottom <= b.top || b.bottom <= a.top)
            }
        }
        // Dải dọc đúng khổ 5×15 cm.
        val strip = planSheet(BoothLayout.STRIP_4)
        assertEquals(3f, strip.height.toFloat() / strip.width, 0.01f)
    }

    @Test
    fun `cat anh doc vao o ngang thi giu lai khuon mat`() {
        val cell = Cell(0f, 0f, 400f, 300f)
        val crop = cropFor(900, 1200, cell, faceY = 0.2f)
        assertEquals(1f, crop.width, 1e-4f)
        assertEquals(400f / 300f, 900f / (1200f * crop.height), 1e-3f)
        assertTrue(0.2f in crop.top..crop.bottom)
        assertEquals(0f, crop.top, 1e-4f)
        val wide = cropFor(1600, 900, Cell(0f, 0f, 300f, 400f), faceY = null)
        assertEquals(0.5f, (wide.left + wide.right) / 2, 1e-4f)
    }

    @Test
    fun `loi nhac khong lap lai khi con du`() {
        val prompts = pickPrompts(listOf("a", "b", "c", "d", "e"), 4, seed = 7)
        assertEquals(4, prompts.toSet().size)
        assertEquals(3, pickPrompts(listOf("a"), 3, seed = 1).size)
    }
}
