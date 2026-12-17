package com.alfred.camx.guidance.outline

import com.alfred.camx.analysis.PersonMask
import com.alfred.camx.guidance.BodyPart
import com.alfred.camx.guidance.Figure
import com.alfred.camx.guidance.ModelPose
import com.alfred.camx.guidance.PoseLibrary
import com.alfred.camx.guidance.SeenFigure
import com.alfred.camx.guidance.Side
import com.alfred.camx.guidance.SideJoints
import com.alfred.camx.guidance.Vec
import com.alfred.camx.guidance.scene.CompositionKind
import com.alfred.camx.guidance.scene.StageAdvice
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class OutlineTest {
    private val library = File("src/main/assets/${PoseLibrary.ASSET}").useLines { PoseLibrary.parse(it) }

    private fun side(sign: Float) = SideJoints(
        shoulder = Vec(0.35f * sign, -1f),
        elbow = Vec(0.62f * sign, -0.5f),
        wrist = Vec(0.85f * sign, -0.05f),
        hip = Vec(0.2f * sign, 0f),
        knee = Vec(0.24f * sign, 0.85f),
        ankle = Vec(0.27f * sign, 1.65f),
    )

    private val person = Figure(left = side(1f), right = side(-1f), face = Vec(0f, -1.42f), facing = 0f)
    private val seen = SeenFigure(person, origin = Vec(0.36f, 0.5f), torso = 0.2f)

    /** Người vẽ bằng mã: thân, tay chân có bề dày, và một búi tóc lệch sang phải ảnh để nhận ra đúng người đó. */
    private fun maskOf(legWidth: Float = 0.16f): PersonMask {
        val (width, height) = 240 to 320
        fun segment(x: Float, y: Float, a: Vec, b: Vec) = distanceTo(x, y, a, b)
        return PersonMask(
            width,
            height,
            FloatArray(width * height) { at ->
                val x = ((at % width + 0.5f) / width * ASPECT - seen.origin.x) / seen.torso
                val y = ((at / width + 0.5f) / height - seen.origin.y) / seen.torso
                val inside = hypot(x, y + 1.42f) < 0.2f ||
                    hypot(x - 0.2f, y + 1.62f) < 0.12f ||
                    segment(x, y, Vec(0f, -1.3f), Vec(0f, -1f)) < 0.1f ||
                    segment(x, y, Vec(-0.2f, -0.9f), Vec(0.2f, -0.9f)) < 0.15f ||
                    (abs(x) < 0.3f && y in -0.9f..0.05f) ||
                    listOf(person.left, person.right).any { joints ->
                        segment(x, y, joints.shoulder, joints.elbow) < 0.09f ||
                            segment(x, y, joints.elbow, joints.wrist) < 0.07f ||
                            segment(x, y, joints.hip, joints.knee) < legWidth ||
                            segment(x, y, joints.knee, joints.ankle) < legWidth
                    }
                if (inside) 1f else 0f
            },
        )
    }

    private fun shape() = checkNotNull(BodyShape.trace(seen, maskOf(), ASPECT))

    private fun posed(goal: Figure, hidden: Set<Side> = emptySet()) =
        ModelPose("test", com.alfred.camx.guidance.Posture.STANDING, 80, goal, hidden)

    private operator fun PoseOutline.contains(point: Vec): Boolean {
        // Đếm số lần một tia ngang cắt các vòng: lẻ là nằm trong.
        var crossings = 0
        for (loop in loops) {
            for (index in loop.indices) {
                val a = loop[index]
                val b = loop[(index + 1) % loop.size]
                if ((a.y > point.y) != (b.y > point.y) && point.x < a.x + (point.y - a.y) / (b.y - a.y) * (b.x - a.x)) crossings++
            }
        }
        return crossings % 2 == 1
    }

    @Test
    fun theSamePoseGivesBackTheSamePerson() {
        val outline = shape().outline(person)
        for (point in listOf(Vec(0f, -0.5f), Vec(0f, -1.42f), person.left.elbow, person.right.wrist, person.left.knee, Vec(0.24f, -1.66f))) {
            assertTrue("$point", point in outline)
        }
        for (point in listOf(Vec(0f, 1f), Vec(0.55f, -1.2f), Vec(-0.27f, -1.66f), Vec(1.1f, 0f))) assertTrue("$point", point !in outline)
        // Một vòng ngoài duy nhất, không vụn.
        assertEquals(1, outline.loops.size)
    }

    @Test
    fun theirOwnShapeFollowsThemIntoTheNewPose() {
        val raised = person.left.copy(elbow = Vec(0.55f, -1.5f), wrist = Vec(0.45f, -2.05f))
        val goal = Figure(left = raised, right = person.right, face = person.face, facing = 0f)
        val outline = shape().inPose(posed(goal), BodyPart.LEFT_ARM)
        assertTrue(raised.elbow in outline && Vec(0.48f, -1.95f) in outline)
        assertTrue(person.left.wrist !in outline)
        // Búi tóc vẫn còn, dáng mẫu đâu có búi tóc nào.
        assertTrue(Vec(0.24f, -1.66f) in outline)
        val arm = outline.marked.flatten()
        assertTrue(arm.isNotEmpty() && arm.all { it.x > 0.2f && it.y < -0.8f })
    }

    @Test
    fun longLegsStayLong() {
        val shape = shape()
        val short = person.left.copy(knee = Vec(0.24f, 0.75f), ankle = Vec(0.27f, 1.45f))
        val goal = Figure(short, SideJoints(short.shoulder.mirrored(), short.elbow.mirrored(), short.wrist.mirrored(), short.hip.mirrored(), short.knee.mirrored(), short.ankle.mirrored()), person.face, 0f)
        assertEquals(1.65f, shape.fit(goal).left.ankle.y, 0.03f)
    }

    @Test
    fun armsAcrossTheChestAreDrawnOverTheBody() {
        val folded = person.left.copy(elbow = Vec(0.42f, -0.5f), wrist = Vec(-0.1f, -0.55f))
        val goal = Figure(left = folded, right = person.right, face = person.face, facing = 0f)
        assertTrue(shape().inPose(posed(goal)).arms.flatten().any { abs(it.x) < 0.25f && it.y in -0.8f..-0.3f })
        // Tay giấu sau lưng thì không ai thấy mép của nó.
        assertTrue(shape().inPose(posed(goal, setOf(Side.LEFT))).arms.flatten().none { abs(it.x) < 0.2f })
    }

    @Test
    fun everyLibraryPoseCanBeDrawnForAnyone() {
        for (shape in listOf(shape(), BodyShape.generic)) {
            for (pose in library) {
                val outline = shape.inPose(pose)
                val fitted = shape.fit(pose.figure)
                assertTrue(pose.id, outline.loops.isNotEmpty())
                // Thân và đầu luôn nằm trong viền, và không có gì vượt khỏi lưới tính.
                assertTrue(pose.id, fitted.shoulders * 0.5f in outline)
                assertTrue(pose.id, outline.loops.flatten().all { it.x in -2.1f..2.1f && it.y in -2.5f..2.75f })
            }
        }
    }

    @Test
    fun aMaskThatDoesNotFitTheSkeletonIsRejected() {
        val elsewhere = SeenFigure(person, origin = Vec(0.1f, 0.5f), torso = 0.2f)
        assertNull(BodyShape.trace(elsewhere, maskOf(), ASPECT))
        assertNull(BodyShape.trace(seen, PersonMask(24, 32, FloatArray(24 * 32) { 1f }), ASPECT))
        assertNull(BodyShape.trace(seen, PersonMask(24, 32, FloatArray(24 * 32)), ASPECT))
    }

    @Test
    fun limbsSwingInsteadOfShrinking() {
        val raised = person.left.copy(elbow = Vec(0.55f, -1.55f), wrist = Vec(0.5f, -2.1f))
        val goal = Figure(left = raised, right = person.right, face = person.face, facing = 0f)
        val middle = person.towards(goal, 0.5f)
        val length = (middle.left.wrist - middle.left.elbow).length
        val ends = listOf(person.left, raised).map { (it.wrist - it.elbow).length }
        assertTrue("$length of $ends", length in ends.min() - 0.01f..ends.max() + 0.01f)
        assertEquals(raised.wrist.y, person.towards(goal, 1f).left.wrist.y, 0.001f)
        assertEquals(person.left.wrist.x, person.towards(goal, 0f).left.wrist.x, 0.001f)
    }

    @Test
    fun theClearestShapeIsKeptUntilSomeoneElseMayHaveCome() {
        val keeper = ShapeKeeper()
        assertSame(BodyShape.generic, keeper.update(null, personSeen = false, SECOND * 10))
        val clear = shape()
        assertSame(clear, keeper.update(clear, personSeen = true, SECOND * 11))
        assertTrue(keeper.isSatisfied(SECOND * 12))
        assertSame(clear, keeper.update(shape(), personSeen = true, SECOND * 13))
        assertSame(clear, keeper.update(null, personSeen = false, SECOND * 15))
        assertTrue(!keeper.isSatisfied(SECOND * 20))
        val next = shape()
        assertSame(next, keeper.update(next, personSeen = true, SECOND * 20))
    }

    @Test
    fun theGuideStandsOnTheGroundWhereTheCompositionWantsIt() {
        val anchor = GuideAnchor()
        val waiting = anchor.stand(person, StageAdvice(CompositionKind.LEADING_LINES, 0.5f, byHead = false, null, false))
        assertEquals(0.375f, waiting.origin.x, 0.001f)
        assertNull(anchor.person)

        val placed = GuideAnchor().apply { see(seen) }
        assertNotNull(placed.person)
        val ground = seen.origin.y + 1.65f * seen.torso
        val crouched = person.left.copy(ankle = Vec(0.27f, 1.2f))
        val goal = Figure(crouched, crouched, person.face, 0f)
        val here = placed.stand(goal, null)
        assertEquals(seen.origin.x, here.origin.x, 0.001f)
        assertEquals(ground, here.origin.y + 1.2f * here.torso, 0.001f)

        val byFace = GuideAnchor().apply { see(seen) }
            .stand(Figure(person.left, person.right, Vec(0.3f, -1.4f), 0.3f), StageAdvice(CompositionKind.GOLDEN_SPIRAL, 0.2764f, byHead = true, null, false))
        assertEquals(0.2764f * ASPECT, byFace.origin.x + 0.3f * byFace.torso, 0.001f)
    }

    private fun GuideAnchor.stand(goal: Figure, stage: StageAdvice?) = place(goal, standingX(goal, stage, ASPECT))

    private companion object {
        const val ASPECT = 0.75f
        const val SECOND = 1_000_000_000L
    }
}
