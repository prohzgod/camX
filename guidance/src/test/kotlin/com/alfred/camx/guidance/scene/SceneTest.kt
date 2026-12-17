package com.alfred.camx.guidance.scene

import com.alfred.camx.analysis.PersonMask
import com.alfred.camx.analysis.SceneImage
import com.alfred.camx.guidance.Vec
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cảnh vẽ bằng công thức. Thuật toán đã được chỉnh trên khoảng 190 ảnh thật, không đưa vào repo vì bản quyền. */
class SceneTest {
    /** [shade] nhận tọa độ 0..1, trả về độ sáng 0..255. */
    private fun scene(width: Int = 180, height: Int = 240, shade: (x: Float, y: Float) -> Float): SceneImage {
        val random = Random(7)
        val values = FloatArray(width * height) { at ->
            // Lấy trung bình bốn điểm trong mỗi pixel cho mép mềm như ảnh thật, thêm chút nhiễu của cảm biến.
            var sum = 0f
            for (dx in 0..1) for (dy in 0..1) {
                sum += shade((at % width + 0.25f + dx / 2f) / width, (at / width + 0.25f + dy / 2f) / height)
            }
            (sum / 4 + random.nextFloat() * 3).coerceIn(0f, 255f)
        }
        return SceneImage(width, height, values, values, values)
    }

    /** Lối đi có các vạch cùng chạy về một điểm. */
    private fun corridor(x: Float, y: Float) = scene { px, py ->
        val bearing = kotlin.math.atan2((py - y) * 4 / 3, px - x)
        if (((bearing + 4) * 3.1f).toInt() % 2 == 0) 190f else 70f
    }

    /** Dãy nhà ngẫu nhiên. Khối nhà cao thấp khác nhau nên hai bên không giống nhau. */
    private class Skyline(seed: Int) {
        private val heights = FloatArray(14) { 0.1f + 0.28f * Random(seed * 31 + it).nextFloat() }
        private val shades = FloatArray(14) { 30f + 120f * Random(seed * 17 + it).nextFloat() }

        /** @param up cao hơn chân nhà bao nhiêu. */
        fun shade(x: Float, up: Float): Float {
            val block = (x * 14).toInt().coerceIn(0, 13)
            return if (up < heights[block]) shades[block] else 215f
        }
    }

    private fun lake(axis: Float): SceneImage {
        val town = Skyline(3)
        return scene { x, y -> if (y < axis) town.shade(x, axis - y) else 0.6f * town.shade(x, y - axis) + 10 }
    }

    private fun coachOn(image: SceneImage, frames: Int = 3, coach: SceneCoach = SceneCoach(), start: Int = 0): SceneAdvice? {
        var advice: SceneAdvice? = null
        repeat(frames) { advice = coach.update(findCompositions(image), (start + it) * STEP) }
        return advice
    }

    @Test
    fun linesRunningToOnePointAreLeadingLines() {
        for (point in listOf(Vec(0.5f, 0.45f), Vec(0.3f, 0.5f), Vec(0.72f, 0.35f))) {
            val found = findCompositions(corridor(point.x, point.y)).filterIsInstance<Composition.LeadingLines>().first()
            assertEquals(point.x, found.vanishing.x, 0.03f)
            assertEquals(point.y, found.vanishing.y, 0.03f)
            assertTrue(found.lines.size >= 5)
        }
    }

    @Test
    fun stripesAreParallelButNotLeadingLines() {
        for (degrees in listOf(0, 6, 45, 90)) {
            val (cos, sin) = Math.toRadians(degrees.toDouble()).let { kotlin.math.cos(it).toFloat() to kotlin.math.sin(it).toFloat() }
            val image = scene { x, y -> if (((y * 240 * cos - x * 180 * sin + 1000) / 16).toInt() % 2 == 0) 200f else 80f }
            val kinds = findCompositions(image)
            val found = kinds.filterIsInstance<Composition.ParallelLines>().first()
            assertEquals("$degrees", 0f, lineAngle(found.angle - Math.toRadians(degrees.toDouble()).toFloat()), 0.03f)
            assertTrue(kinds.none { it.kind == CompositionKind.LEADING_LINES || it.kind == CompositionKind.REFLECTION })
        }
    }

    @Test
    fun waterMirrorsTheTown() {
        for (axis in listOf(0.42f, 0.5f, 0.6f)) {
            val found = findCompositions(lake(axis))
            assertEquals(CompositionKind.REFLECTION, found.first().kind)
            assertEquals(axis, (found.first() as Composition.Reflection).axis, 0.02f)
        }
        val town = Skyline(3)
        val onGrass = scene { x, y -> if (y < 0.6f) town.shade(x, 0.6f - y) else 120f }
        assertTrue(findCompositions(onGrass).none { it.kind == CompositionKind.REFLECTION })
    }

    @Test
    fun matchingHalvesAreSymmetry() {
        val town = Skyline(5)
        val image = scene { x, y -> town.shade(abs(x - 0.46f) * 1.8f, 0.8f - y) }
        val found = findCompositions(image).filterIsInstance<Composition.Symmetry>().first()
        assertEquals(0.46f, found.axis, 0.02f)
        assertTrue(findCompositions(scene { x, y -> town.shade(x, 0.8f - y) }).none { it.kind == CompositionKind.SYMMETRY })
    }

    @Test
    fun aLoneSubjectOrAHorizonCallsForTheGoldenRatio() {
        val boat = scene { x, y -> if (hypot((x - 0.6f) * 180, (y - 0.55f) * 240) < 14) 235f else 60f }
        val subject = findCompositions(boat).filterIsInstance<Composition.GoldenRatio>().first().subject
        assertEquals(0.6f, checkNotNull(subject).x, 0.04f)
        assertEquals(0.55f, subject.y, 0.04f)
        val sea = findCompositions(scene { _, y -> if (y < 0.5f) 210f else 90f }).filterIsInstance<Composition.GoldenRatio>().first()
        assertEquals(0.5f, checkNotNull(sea.horizon), 0.02f)
        assertNull(sea.subject)
    }

    @Test
    fun emptyOrMessyScenesStaySilent() {
        val leaves = Random(11)
        val patches = FloatArray(60 * 80) { 40f + 170f * leaves.nextFloat() }
        val images = mapOf(
            "wall" to scene { _, _ -> 130f },
            "sky" to scene { x, y -> 120f + 80 * y + 10 * x },
            "leaves" to scene { x, y -> patches[(y * 79).toInt() * 60 + (x * 59).toInt()] },
        )
        for ((name, image) in images) assertEquals(name, emptyList<CompositionKind>(), findCompositions(image).map { it.kind })
    }

    @Test
    fun theCoachPointsTheCameraTowardsTheTarget() {
        assertEquals(SceneAction.PAN_RIGHT, coachOn(corridor(0.75f, 0.5f))?.action)
        assertEquals(SceneAction.PAN_LEFT, coachOn(corridor(0.25f, 0.5f))?.action)
        assertEquals(SceneAction.TILT_DOWN, coachOn(lake(0.7f))?.action)
        assertEquals(SceneAction.TILT_UP, coachOn(lake(0.3f))?.action)
        val centred = checkNotNull(coachOn(corridor(0.5f, 0.5f)))
        assertTrue(centred.aligned)
        assertEquals(0.5f, checkNotNull(centred.target.x), 0f)
        // Điểm tụ ở đường tỉ lệ vàng cũng đẹp, không bắt về giữa.
        assertTrue(checkNotNull(coachOn(corridor(0.62f, 0.5f))).aligned)
    }

    @Test
    fun slantedWallMeansStepInFrontOfItButDiagonalsAreFine() {
        fun stripes(degrees: Int): SceneImage {
            val slope = kotlin.math.tan(Math.toRadians(degrees.toDouble())).toFloat()
            return scene { x, y -> if (((y * 240 - x * 180 * slope + 1000) / 16).toInt() % 2 == 0) 200f else 80f }
        }
        assertEquals(SceneAction.FACE_SQUARELY, coachOn(stripes(7))?.action)
        assertEquals(true, coachOn(stripes(0))?.aligned)
        assertEquals(true, coachOn(stripes(40))?.aligned)
    }

    @Test
    fun adviceWaitsThenStaysThenGoesAway() {
        val coach = SceneCoach()
        val image = corridor(0.5f, 0.5f)
        assertNull(coachOn(image, frames = 2, coach))
        assertNotNull(coachOn(image, frames = 1, coach, start = 2))
        // Mất dấu một hai khung hình thì vẫn giữ nguyên.
        assertNotNull(coach.update(emptyList(), 4 * STEP))
        assertNull(coach.update(emptyList(), 20 * STEP))
    }

    @Test
    fun theUserCanPickAnotherComposition() {
        val corridor = findCompositions(corridor(0.5f, 0.5f))
        val found = corridor.filter { it.kind == CompositionKind.LEADING_LINES } + Composition.Symmetry(0.9f, 0.4f)
        val coach = SceneCoach()
        fun update(step: Int) = checkNotNull(coach.update(found, step * STEP))
        repeat(2) { coach.update(found, it * STEP) }
        val first = update(2)
        assertEquals(CompositionKind.LEADING_LINES, first.composition.kind)
        assertEquals(listOf(CompositionKind.LEADING_LINES, CompositionKind.SYMMETRY), first.kinds)
        coach.choose(CompositionKind.SYMMETRY)
        val second = update(3)
        assertEquals(CompositionKind.SYMMETRY, second.composition.kind)
        assertEquals(SceneAction.PAN_LEFT, second.action)
        assertEquals(CompositionKind.SYMMETRY, update(4).composition.kind)
    }

    @Test
    fun spiralEndsAtTheTargetOfTheSubject() {
        for (right in listOf(true, false)) for (bottom in listOf(true, false)) for (landscape in listOf(true, false)) {
            val spiral = goldenSpiral(right, bottom, landscape)
            assertTrue(spiral.all { it.x in -0.001f..1.001f && it.y in -0.001f..1.001f })
            assertEquals(if (right) 0.7236f else 0.2764f, spiral.last().x, 0.03f)
            assertEquals(if (bottom) 0.7236f else 0.2764f, spiral.last().y, 0.03f)
            // Không có chỗ nào bị đứt.
            assertTrue(spiral.zipWithNext().all { (a, b) -> (a - b).length < 0.2f })
        }
    }

    /** Người mặc áo sọc ngang, sọc của áo không được tính là đường nét của cảnh. */
    private fun withPerson(image: SceneImage, center: Float, halfWidth: Float = 0.14f): Pair<SceneImage, PersonInScene> {
        fun covers(x: Float, y: Float) = abs(x - center) < halfWidth && y > 0.25f
        val values = FloatArray(image.red.size) { at ->
            val x = (at % image.width + 0.5f) / image.width
            val y = (at / image.width + 0.5f) / image.height
            if (covers(x, y)) (if ((y * 60).toInt() % 2 == 0) 250f else 10f) else image.red[at]
        }
        val mask = PersonMask(60, 80, FloatArray(60 * 80) { if (covers((it % 60 + 0.5f) / 60, (it / 60 + 0.5f) / 80)) 1f else 0f })
        return SceneImage(image.width, image.height, values, values, values) to PersonInScene(mask, Vec(center, 0.3f))
    }

    @Test
    fun aPersonNeitherHidesNorFakesTheComposition() {
        val (path, walker) = withPerson(corridor(0.5f, 0.4f), center = 0.4f)
        val found = findCompositions(path, walker)
        assertEquals(CompositionKind.LEADING_LINES, found.first().kind)
        assertEquals(0.5f, (found.first() as Composition.LeadingLines).vanishing.x, 0.04f)

        val (wall, striped) = withPerson(scene { _, _ -> 130f }, center = 0.5f)
        val plain = findCompositions(wall, striped)
        assertEquals(listOf(CompositionKind.GOLDEN_RATIO), plain.map { it.kind })
        assertEquals(0.5f, checkNotNull((plain.first() as Composition.GoldenRatio).subject).x, 0.001f)

        val (water, bather) = withPerson(lake(0.5f), center = 0.3f, halfWidth = 0.1f)
        assertEquals(CompositionKind.REFLECTION, findCompositions(water, bather).first().kind)
    }

    @Test
    fun theModelIsSentToTheRightSpotAndLeftAloneThere() {
        val path = Composition.LeadingLines(1f, Vec(0.6f, 0.4f), emptyList())
        val coach = StageCoach()
        fun at(x: Float) = StandingAt(head = x, hips = x)
        assertEquals(StageMove.RIGHT, coach.update(path, at(0.4f)).move)
        assertEquals(StageMove.LEFT, coach.update(path, at(0.8f)).move)
        assertTrue(coach.update(path, at(0.63f)).ready)
        // Nhích nhẹ thì không bị nhắc lại.
        assertTrue(coach.update(path, at(0.68f)).ready)
        assertEquals(StageMove.LEFT, coach.update(path, at(0.7f)).move)

        val golden = Composition.GoldenRatio(0.5f, Vec(0.5f, 0.3f), null)
        val centred = coach.update(golden, at(0.5f))
        assertEquals(0.2764f, centred.x, 0.001f)
        assertTrue(centred.byHead)
        // Đổi bên chỉ khi người mẫu đã sang hẳn bên kia.
        assertEquals(0.2764f, coach.update(golden, at(0.62f)).x, 0.001f)
        assertEquals(0.7236f, coach.update(golden, at(0.7f)).x, 0.001f)
        assertEquals(0.7236f, coach.update(golden, at(0.5f)).x, 0.001f)
    }

    @Test
    fun theSpotLeavesRoomForOutstretchedArms() {
        val coach = StageCoach()
        val wall = Composition.ParallelLines(1f, 0f, emptyList())
        assertEquals(0.382f, coach.update(wall, null).x, 0.001f)
        assertEquals(0.53f, coach.update(wall, null, room = -0.5f..0.2f).x, 0.001f)
        // Dáng rộng hơn cả khung hình thì đành để ở giữa.
        assertEquals(0.5f, coach.update(wall, null, room = -0.7f..0.7f).x, 0.001f)
        assertTrue(!coach.update(wall, null).ready)
    }

    @Test
    fun readingASceneIsQuick() {
        val image = corridor(0.5f, 0.5f)
        repeat(30) { findCompositions(image) }
        val started = System.nanoTime()
        repeat(20) { findCompositions(image) }
        val millis = (System.nanoTime() - started) / 20 / 1e6
        assertTrue("Reading took $millis ms", millis < 100)
    }

    private companion object {
        const val STEP = 300_000_000L
    }
}
