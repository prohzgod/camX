package com.alfred.camx

import com.alfred.camx.editor.Edit
import com.alfred.camx.editor.History
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTest {
    private fun step(number: Int) = Edit(lookAmount = number / 1000f)

    @Test
    fun undoAndRedoWalkThroughEveryStep() {
        var history = History(step(0)).record(step(1)).record(step(2))
        history = history.undo()
        assertEquals(step(1), history.current)
        history = history.undo()
        assertEquals(step(0), history.current)
        assertFalse(history.canUndo)
        assertEquals(step(0), history.undo().current)
        history = history.redo().redo()
        assertEquals(step(2), history.current)
        assertFalse(history.canRedo)
    }

    @Test
    fun aNewStepDropsTheUndoneOnes() {
        val history = History(step(0)).record(step(1)).undo().record(step(5))
        assertFalse(history.canRedo)
        assertEquals(step(0), history.undo().current)
    }

    @Test
    fun repeatedAndVeryLongHistoriesStaySmall() {
        val start = History(step(0))
        assertFalse(start.record(step(0)).canUndo)
        var history = start
        for (number in 1..200) history = history.record(step(number))
        var steps = 0
        while (history.canUndo) {
            history = history.undo()
            steps++
        }
        assertTrue(steps in 50..60)
    }
}
