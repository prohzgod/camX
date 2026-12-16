package com.alfred.camx.guidance

import com.alfred.camx.analysis.PoseJoint
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PoseMatchingTest {
    private val library = File("src/main/assets/${PoseLibrary.ASSET}").useLines { PoseLibrary.parse(it) }
    private val stiff = checkNotNull(standing()?.figure()).figure

    private fun pose(id: String) = library.first { it.id == id }

    /** Người có các phần trong [parts] đã đúng như [goal], phần còn lại vẫn như cũ. */
    private fun Figure.adopting(goal: Figure, parts: Set<BodyPart>): Figure {
        fun side(side: Side): SideJoints {
            val (own, wanted) = this[side] to goal[side]
            // Đổi cả thân thì tay chân đi theo, nên phải tính lại từ vai và hông mới.
            val shoulder = if (BodyPart.TORSO in parts) wanted.shoulder else own.shoulder
            val hip = if (BodyPart.TORSO in parts) wanted.hip else own.hip
            val arm = if (parts.any { it.isArm && it.side == side }) wanted else own
            val leg = if (parts.any { it.isLeg && it.side == side }) wanted else own
            return SideJoints(
                shoulder = shoulder,
                elbow = shoulder + (arm.elbow - arm.shoulder),
                wrist = shoulder + (arm.wrist - arm.shoulder),
                hip = hip,
                knee = hip + (leg.knee - leg.hip),
                ankle = hip + (leg.ankle - leg.hip),
            )
        }
        val (left, right) = side(Side.LEFT) to side(Side.RIGHT)
        val head = if (BodyPart.HEAD in parts) goal else this
        val shoulders = middle(left.shoulder, right.shoulder)
        return Figure(left, right, shoulders + (head.face - head.shoulders), head.facing, this.parts)
    }

    @Test
    fun everyPoseInTheAppIsComplete() {
        assertEquals(80, library.size)
        assertEquals(80, library.map { it.id }.toSet().size)
        for (pose in library) {
            assertEquals(pose.id, pose.posture, pose.figure.posture())
            assertEquals(pose.id, 1f, pose.figure.shoulders.length, 0.01f)
            assertTrue(pose.id, misfit(pose.figure, pose.figure).values.all { it < 0.001f })
        }
    }

    @Test
    fun personKeepsTheSameFigureAtAnyDistance() {
        val near = checkNotNull(standing(top = 0.05f, height = 0.9f)?.figure())
        val far = checkNotNull(standing(centerX = 0.3f, top = 0.4f, height = 0.3f)?.figure())
        assertEquals(near.figure.left.wrist.x, far.figure.left.wrist.x, 0.001f)
        assertEquals(near.figure.right.ankle.y, far.figure.right.ankle.y, 0.001f)
        assertEquals(3f, near.torso / far.torso, 0.001f)
        assertEquals(0.3f * 0.75f, far.origin.x, 0.001f)
        assertEquals(Posture.STANDING, near.figure.posture())
    }

    @Test
    fun hiddenHipsOrLegsAreNotGuessed() {
        assertNull(standing(hidden = setOf(PoseJoint.LEFT_HIP))?.figure())
        val half = checkNotNull(standing(hidden = setOf(PoseJoint.LEFT_ANKLE, PoseJoint.RIGHT_ANKLE))?.figure()).figure
        assertNull(half.posture())
        assertTrue(misfit(half, pose("coco-472610").figure).keys.none { it.isLeg })
    }

    @Test
    fun suggestionsFitThePostureAndDifferFromEachOther() {
        val ranked = rankPoses(library, stiff)
        assertEquals(64, ranked.size)
        assertTrue(ranked.all { it.posture == Posture.STANDING })
        for ((a, b) in listOf(0 to 1, 1 to 2, 0 to 2)) {
            assertTrue(distance(ranked[a].figure, ranked[b].figure, withLegs = true) > 0.3f)
        }
        // Dáng bị xếp sau thì không được lọt vào nhóm đầu.
        assertTrue(ranked.take(3).all { it.score >= 58 })
        val seated = rankPoses(library, pose("coco-20742").figure)
        assertTrue(seated.isNotEmpty() && seated.all { it.posture == Posture.CHAIR })
    }

    @Test
    fun theCoachSaysOneThingAtATime() {
        val goal = pose("coco-472610")
        val coach = PoseCoach()
        val first = checkNotNull(coach.update(stiff, goal, 0))
        assertEquals(PoseAction.HAND_ON_HIP, first.tip?.action)
        // Làm xong việc đang nhắc thì chuyển ngay sang việc khác.
        val after = stiff.adopting(goal.figure, setOf(checkNotNull(first.tip).part))
        val second = checkNotNull(coach.update(after, goal, 100_000_000))
        assertNotEquals(first.tip?.part, second.tip?.part)
        assertTrue(second.match > first.match)
    }

    @Test
    fun followingEveryTipAlwaysEndsInAMatch() {
        for (goal in rankPoses(library, stiff)) {
            val coach = PoseCoach()
            var person = stiff
            val done = mutableSetOf<BodyPart>()
            var progress = checkNotNull(coach.update(person, goal, 0))
            while (!progress.matched) {
                val part = checkNotNull(progress.tip).part
                assertTrue("${goal.id} repeats $part", done.add(part))
                person = stiff.adopting(goal.figure, done)
                progress = checkNotNull(coach.update(person, goal, done.size * 100_000_000L))
            }
            assertEquals(goal.id, 1f, progress.match, 0f)
        }
    }

    @Test
    fun mirroringAPoseSwapsLeftAndRightInEveryTip() {
        for (pose in library) {
            for (part in BodyPart.entries) {
                val plain = advise(part, stiff, pose)
                val mirrored = advise(part.mirrored(), stiff.mirrored(), pose.mirrored())
                assertEquals("${pose.id} $part", plain.action, mirrored.action)
                assertEquals("${pose.id} $part", plain.side?.other, mirrored.side)
            }
        }
    }

    @Test
    fun aShakyArmDoesNotFlipTheMatch() {
        val goal = pose("coco-472610")
        val coach = PoseCoach()
        fun turned(radians: Float): Figure {
            val arm = goal.figure.left
            val forearm = arm.wrist - arm.elbow
            val (cos, sin) = kotlin.math.cos(radians) to kotlin.math.sin(radians)
            val wrist = arm.elbow + Vec(forearm.x * cos - forearm.y * sin, forearm.x * sin + forearm.y * cos)
            return Figure(arm.copy(wrist = wrist), goal.figure.right, goal.figure.face, goal.figure.facing)
        }
        assertTrue(coach.update(turned(0.2f), goal, 0)!!.matched)
        assertTrue(coach.update(turned(0.36f), goal, 100_000_000)!!.matched)
        assertEquals(BodyPart.LEFT_ARM, coach.update(turned(0.6f), goal, 200_000_000)!!.tip?.part)
    }

    @Test
    fun losingThePersonBrieflyKeepsTheLastTip() {
        val coach = PoseCoach()
        val goal = library.first()
        val shown = coach.update(stiff, goal, 0)
        assertEquals(shown, coach.update(null, goal, 300_000_000))
        assertNull(coach.update(null, goal, 900_000_000))
    }

    @Test
    fun suggestionsStayPutUntilThePostureChanges() {
        val suggester = PoseSuggester(library)
        fun after(millis: Long, figure: Figure?) = suggester.update(figure, millis * 1_000_000)

        assertTrue(after(0, stiff).isEmpty())
        val first = after(900, stiff)
        assertEquals(3, first.size)
        assertEquals(first, after(1000, pose("coco-404065").figure))
        // Ngồi xuống một thoáng thì chưa đổi, ngồi hẳn mới đổi.
        val seated = pose("coco-20742").figure
        assertEquals(first, after(1100, seated))
        assertTrue(after(2000, seated).all { it.posture == Posture.CHAIR })

        val before = after(2050, seated).map(ModelPose::id)
        suggester.next()
        assertTrue(after(2100, seated).none { it.id in before })
        assertTrue(after(5000, null).isNotEmpty())
        assertTrue(after(7000, null).isEmpty())
    }

    @Test
    fun rankingALibraryIsQuick() {
        repeat(20) { rankPoses(library, stiff) }
        val started = System.nanoTime()
        repeat(20) { assertNotNull(rankPoses(library, stiff)) }
        val millis = (System.nanoTime() - started) / 20 / 1e6
        assertTrue("Ranking took $millis ms", millis < 50)
    }
}
