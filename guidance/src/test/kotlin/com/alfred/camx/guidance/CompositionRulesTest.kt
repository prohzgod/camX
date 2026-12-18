package com.alfred.camx.guidance

import com.alfred.camx.analysis.BrightnessMap
import com.alfred.camx.analysis.PoseJoint
import com.alfred.camx.analysis.PoseLandmark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

private const val PORTRAIT = 3f / 4f

/**
 * Người đứng thẳng, nhìn vào máy, tỉ lệ 7,5 đầu.
 *
 * @param top đỉnh đầu, @param height chiều cao người, đều tính theo chiều cao ảnh.
 * @param facing dịch mũi so với tai, tính theo chiều cao đầu.
 */
internal fun standing(
    centerX: Float = 0.5f,
    top: Float = 0.1f,
    height: Float = 0.8f,
    facing: Float = 0f,
    aspectRatio: Float = PORTRAIT,
    hidden: Set<Int> = emptySet(),
    moved: Map<Int, Pair<Float, Float>> = emptyMap(),
): Person? {
    val head = height / 7.5f
    val points = Array(33) { PoseLandmark(0.5f, 0.5f, 0f) }
    fun put(joint: Int, across: Float, down: Float) {
        points[joint] = PoseLandmark(centerX + across * head / aspectRatio, top + down * head, 1f)
    }
    // Đơn vị là chiều cao đầu. Trái của người là phải của ảnh.
    put(PoseJoint.NOSE, facing, 0.65f)
    put(PoseJoint.LEFT_EYE, 0.15f + facing / 2, 0.55f)
    put(PoseJoint.RIGHT_EYE, -0.15f + facing / 2, 0.55f)
    put(PoseJoint.LEFT_EAR, 0.34f, 0.6f)
    put(PoseJoint.RIGHT_EAR, -0.34f, 0.6f)
    put(PoseJoint.MOUTH_LEFT, 0.1f + facing / 2, 0.85f)
    put(PoseJoint.MOUTH_RIGHT, -0.1f + facing / 2, 0.85f)
    for ((side, joints) in listOf(
        1f to listOf(11, 13, 15, 23, 25, 27, 31),
        -1f to listOf(12, 14, 16, 24, 26, 28, 32),
    )) {
        val (shoulder, elbow, wrist, hip, knee) = joints
        put(shoulder, side * 0.85f, 1.5f)
        put(elbow, side * 1.0f, 2.8f)
        put(wrist, side * 1.0f, 3.9f)
        put(hip, side * 0.45f, 4.0f)
        put(knee, side * 0.45f, 5.6f)
        put(joints[5], side * 0.45f, 7.2f)
        put(joints[6], side * 0.6f, 7.45f)
    }
    for (joint in hidden) points[joint] = points[joint].copy(visibility = 0.1f)
    for ((joint, place) in moved) points[joint] = points[joint].copy(x = place.first, y = place.second)
    return Person.from(points.toList(), aspectRatio)
}

class CompositionRulesTest {
    private fun check(
        person: Person?,
        tilt: Float? = 0f,
        brightness: BrightnessMap? = null,
        frontCamera: Boolean = false,
    ) = checkComposition(Scene(person, tilt, brightness, frontCamera))

    @Test
    fun wellFramedPeopleGetNoSuggestions() {
        assertEquals(emptySet<Suggestion>(), check(standing()))
        assertEquals(emptySet<Suggestion>(), check(standing(centerX = 1 / 3f)))
        assertEquals(emptySet<Suggestion>(), check(standing(centerX = 2 / 3f, aspectRatio = 4f / 3f)))
        // Cắt ở giữa đùi: đầu gối ở ngoài ảnh khá xa.
        assertEquals(emptySet<Suggestion>(), check(standing(top = 0.1f, height = 1.4f)))
    }

    /** Bố cục của cảnh đã chỉ chỗ đứng sát mép, thì không được nhắc ngược lại là người đứng lệch. */
    @Test
    fun theStageDecidesWhereToStand() {
        val person = standing(centerX = 0.2f)
        assertTrue(Suggestion.TURN_LEFT in check(person))
        assertEquals(emptySet<Suggestion>(), checkComposition(Scene(person, 0f, null, frontCamera = false, staged = true)))
    }

    @Test
    fun cutsThroughJointsAreReported() {
        // Đầu gối ở 5,6 đầu: đặt đúng mép dưới.
        assertEquals(setOf(Suggestion.KNEES_CUT), check(standing(top = 0.1f, height = 0.9f * 7.5f / 5.6f)))
        // Mắt cá ở 7,2 đầu.
        assertEquals(setOf(Suggestion.FEET_CUT), check(standing(top = 0.1f, height = 0.88f * 7.5f / 7.2f)))
        assertEquals(setOf(Suggestion.HANDS_CUT), check(standing(moved = mapOf(PoseJoint.LEFT_WRIST to (0.99f to 0.4f)))))
    }

    @Test
    fun guessedJointsAreIgnored() {
        val cutAtKnees = 0.9f * 7.5f / 5.6f
        val legs = setOf(PoseJoint.LEFT_KNEE, PoseJoint.RIGHT_KNEE, PoseJoint.LEFT_ANKLE, PoseJoint.RIGHT_ANKLE)
        assertEquals(emptySet<Suggestion>(), check(standing(top = 0.1f, height = cutAtKnees, hidden = legs)))
        assertNull(standing(hidden = setOf(PoseJoint.LEFT_SHOULDER)))
    }

    @Test
    fun headroom() {
        assertEquals(setOf(Suggestion.HEAD_AT_EDGE), check(standing(top = 0f, height = 0.9f)))
        assertEquals(setOf(Suggestion.TOO_MUCH_HEADROOM), check(standing(top = 0.45f, height = 1.2f)))
        // Đứng xa và thấy cả người: không bảo hạ máy.
        assertEquals(emptySet<Suggestion>(), check(standing(top = 0.45f, height = 0.4f)))
        // Cận mặt.
        assertEquals(emptySet<Suggestion>(), check(standing(top = -0.02f, height = 3.6f)))
    }

    @Test
    fun peopleAtTheEdgeNeedSpace() {
        assertEquals(setOf(Suggestion.TURN_LEFT), check(standing(centerX = 0.2f, height = 0.5f)))
        assertEquals(setOf(Suggestion.TURN_RIGHT), check(standing(centerX = 0.8f, height = 0.5f)))
        assertEquals(setOf(Suggestion.TURN_RIGHT), check(standing(centerX = 0.2f, height = 0.5f), frontCamera = true))
    }

    @Test
    fun peopleNeedSpaceInFrontOfTheirFace() {
        assertEquals(setOf(Suggestion.TURN_LEFT), check(standing(centerX = 1 / 3f, height = 0.6f, facing = -0.4f)))
        assertEquals(emptySet<Suggestion>(), check(standing(centerX = 1 / 3f, height = 0.6f, facing = 0.4f)))
        assertEquals(setOf(Suggestion.TURN_RIGHT), check(standing(centerX = 2 / 3f, height = 0.6f, facing = 0.4f)))
    }

    @Test
    fun tiltIsReportedEvenWithoutAPerson() {
        assertEquals(setOf(Suggestion.LEANING_RIGHT), check(person = null, tilt = 5f))
        assertEquals(setOf(Suggestion.LEANING_LEFT), check(person = null, tilt = -5f))
        assertEquals(emptySet<Suggestion>(), check(person = null, tilt = 1f))
        assertEquals(emptySet<Suggestion>(), check(person = null, tilt = 35f))
        assertEquals(emptySet<Suggestion>(), check(person = null, tilt = null))
    }

    @Test
    fun onlyDarkFacesOnBrightBackgroundsAreBacklit() {
        val person = standing()!!
        val head = person.head!!
        fun map(face: Float, background: Float): BrightnessMap {
            val columns = 48
            val rows = 64
            return BrightnessMap(columns, FloatArray(columns * rows) { index ->
                val x = (index % columns + 0.5f) / columns
                val y = (index / columns + 0.5f) / rows
                if (person.onFace(head, x, y)) face else background
            })
        }
        assertEquals(setOf(Suggestion.BACKLIT), check(person, brightness = map(face = 0.04f, background = 0.6f)))
        // Đủ sáng, da sẫm màu trước tường vừa phải, và cảnh đêm.
        assertEquals(emptySet<Suggestion>(), check(person, brightness = map(face = 0.2f, background = 0.9f)))
        assertEquals(emptySet<Suggestion>(), check(person, brightness = map(face = 0.07f, background = 0.26f)))
        assertEquals(emptySet<Suggestion>(), check(person, brightness = map(face = 0.02f, background = 0.1f)))
    }

    @Test
    fun oneSidedLightOnACloseUpFace() {
        val person = standing(top = 0.05f, height = 1.6f)!!
        val head = person.head!!
        fun map(left: Float, right: Float) = BrightnessMap(48, FloatArray(48 * 64) { index ->
            val x = (index % 48 + 0.5f) / 48
            val y = (index / 48 + 0.5f) / 64
            when {
                !person.onFace(head, x, y) -> 0.3f
                x < head.centerX -> left
                else -> right
            }
        })
        val lit = map(left = 0.3f, right = 0.05f)
        assertTrue(Suggestion.LIGHT_FROM_LEFT in check(person, brightness = lit))
        // Camera trước lật màn hình, nên phía sáng đổi bên.
        assertTrue(Suggestion.LIGHT_FROM_RIGHT in check(person, brightness = lit, frontCamera = true))
        val even = check(person, brightness = map(left = 0.3f, right = 0.2f))
        assertTrue(Suggestion.LIGHT_FROM_LEFT !in even && Suggestion.LIGHT_FROM_RIGHT !in even)
        // Người đứng xa thì mặt quá nhỏ để chia đôi.
        val far = standing()!!
        val farHead = far.head!!
        val farMap = BrightnessMap(48, FloatArray(48 * 64) { index ->
            val x = (index % 48 + 0.5f) / 48
            val y = (index / 48 + 0.5f) / 64
            if (far.onFace(farHead, x, y) && x < farHead.centerX) 0.3f else 0.05f
        })
        assertTrue(Suggestion.LIGHT_FROM_LEFT !in check(far, brightness = farMap))
    }

    @Test
    fun raisingAHandStartsTheTimerOnce() {
        assertTrue(!standing()!!.handRaised())
        val head = 0.8f / 7.5f
        val raised = standing(moved = mapOf(PoseJoint.LEFT_WRIST to (0.6f to 0.1f - 0.5f * head)))!!
        assertTrue(raised.handRaised())
        val trigger = GestureTrigger()
        val second = 1_000_000_000L
        assertTrue(!trigger.update(true, 0))
        assertTrue(trigger.update(true, second))
        assertTrue(!trigger.update(true, 2 * second))
        assertTrue(!trigger.update(false, 3 * second))
        assertTrue(!trigger.update(true, 4 * second))
        assertTrue(!trigger.update(true, 8 * second))
        assertTrue(trigger.update(true, 8 * second + 700_000_000L))
    }
}
