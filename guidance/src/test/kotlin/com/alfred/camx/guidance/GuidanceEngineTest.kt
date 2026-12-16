package com.alfred.camx.guidance

import org.junit.Assert.assertEquals
import org.junit.Test

class GuidanceEngineTest {
    private val engine = GuidanceEngine()
    private var millis = 0L

    /** Giữ nguyên cảnh trong [duration] mili giây, cập nhật 10 lần mỗi giây, và trả về gợi ý cuối. */
    private fun hold(scene: Scene, duration: Int): Guidance {
        var last: Guidance = Guidance.None
        repeat(duration / 100) {
            millis += 100
            last = engine.update(scene, millis * 1_000_000)
        }
        return last
    }

    private fun scene(person: Person? = null, tilt: Float = 0f) = Scene(person, tilt, null, frontCamera = false)

    private val tilted = scene(tilt = 6f)
    private val level = scene()
    private val leaning = Guidance.Fix(Suggestion.LEANING_RIGHT)

    @Test
    fun shortMistakesStayHidden() {
        assertEquals(Guidance.None, hold(tilted, 400))
        assertEquals(Guidance.None, hold(level, 500))
        assertEquals(Guidance.None, hold(tilted, 400))
        assertEquals(leaning, hold(tilted, 300))
    }

    @Test
    fun oneBadReadingDoesNotHideTheSuggestion() {
        assertEquals(leaning, hold(tilted, 700))
        assertEquals(leaning, hold(level, 200))
        assertEquals(leaning, hold(tilted, 100))
        assertEquals(Guidance.None, hold(level, 500))
    }

    @Test
    fun moreImportantSuggestionsWaitUntilTheCurrentOneWasReadable() {
        val cutHead = scene(person = standing(top = 0f, height = 0.9f), tilt = 6f)
        assertEquals(leaning, hold(tilted, 600))
        assertEquals(leaning, hold(cutHead, 1000))
        assertEquals(Guidance.Fix(Suggestion.HEAD_AT_EDGE), hold(cutHead, 1000))
        // Sửa xong lỗi quan trọng thì lỗi còn lại hiện ra.
        assertEquals(leaning, hold(scene(person = standing(), tilt = 6f), 600))
    }

    @Test
    fun goodFramingIsConfirmedOnlyWithAPerson() {
        assertEquals(Guidance.None, hold(level, 2000))
        assertEquals(Guidance.None, hold(scene(person = standing()), 500))
        assertEquals(Guidance.Good, hold(scene(person = standing()), 600))
        assertEquals(Guidance.None, hold(scene(person = standing(), tilt = 6f), 200))
    }
}
