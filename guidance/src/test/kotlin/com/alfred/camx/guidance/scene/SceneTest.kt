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

    /** Lối đi: các vạch ở sàn, trần và hai tường cùng chạy về một điểm, còn chính giữa mỗi mặt thì trống. */
    private fun corridor(x: Float, y: Float) = scene { px, py ->
        val (dx, dy) = abs(px - x) to abs(py - y) * 4 / 3
        val bearing = kotlin.math.atan2((py - y) * 4 / 3, px - x)
        if (dx > 2.5f * dy || dy > 2.5f * dx) 130f else if (((bearing + 4) * 5).toInt() % 2 == 0) 190f else 70f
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
    fun aLoneSubjectOrAHorizonCallsForAGrid() {
        val boat = scene { x, y -> if (hypot((x - 0.6f) * 180, (y - 0.55f) * 240) < 14) 235f else 60f }
        val subject = findCompositions(boat).filterIsInstance<Composition.Framed>().first().subject
        assertEquals(0.6f, checkNotNull(subject).x, 0.04f)
        assertEquals(0.55f, subject.y, 0.04f)
        val sea = findCompositions(scene { _, y -> if (y < 0.5f) 210f else 90f }).filterIsInstance<Composition.Framed>().first()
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
        assertEquals(GRIDS, plain.map { it.kind }.toSet())
        assertEquals(0.5f, checkNotNull((plain.first() as Composition.Framed).subject).x, 0.001f)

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

        val golden = Composition.Framed(CompositionKind.GOLDEN_SPIRAL, 0.5f, Vec(0.5f, 0.3f), null)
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
    fun oneBigSlopeIsADiagonalButARoofIsNot() {
        val slope = scene { x, y -> if (y > 0.1f + 0.8f * x) 70f else 200f }
        val found = findCompositions(slope)
        assertEquals(CompositionKind.DIAGONAL, found.first().kind)
        val point = (found.first() as Composition.Diagonal).line.thirdPoint()
        assertEquals((1 / 3f - 0.1f) / 0.8f, point.x, 0.05f)
        val roof = scene { x, y -> if (y > 0.1f + 1.4f * abs(x - 0.5f)) 70f else 200f }
        val kinds = findCompositions(roof).map { it.kind }
        assertTrue("$kinds", CompositionKind.DIAGONAL !in kinds && CompositionKind.V_SHAPE !in kinds)
    }

    @Test
    fun twoSlopesMeetingBelowAreAV() {
        for (apex in listOf(0.35f, 0.5f, 0.62f)) {
            // Triền núi gồ ghề, không phải đường thẳng.
            val valley = scene { x, y -> if (y > 0.65f - 0.9f * abs(x - apex) + 0.015f * kotlin.math.sin(x * 60)) 60f else 205f }
            val found = findCompositions(valley).filterIsInstance<Composition.VShape>().firstOrNull()
            assertEquals("$apex", apex, checkNotNull(found).apex.x, 0.06f)
            assertEquals(0.65f, found.apex.y, 0.1f)
        }
    }

    @Test
    fun spokesAreRadialButACorridorIsNot() {
        val wheel = scene { x, y ->
            val angle = kotlin.math.atan2((y - 0.5f) * 4 / 3, x - 0.5f)
            if (((angle + 4) * 16 / 6.2832f).toInt() % 2 == 0) 200f else 60f
        }
        assertTrue(findCompositions(wheel).any { it.kind == CompositionKind.RADIAL })
        val hall = scene { x, y ->
            val (dx, dy) = abs(x - 0.5f) to abs(y - 0.5f)
            if (dx > dy) (if (dx / (dy + 0.001f) > 2.2f) 170f else 90f) else (if (dy / (dx + 0.001f) > 2.2f) 220f else 130f)
        }
        assertTrue(findCompositions(hall).none { it.kind == CompositionKind.RADIAL })
    }

    @Test
    fun aPostOnTheHorizonIsACrossOrAnL() {
        fun post(x: Float, from: Float, to: Float, level: Float) = scene { px, py ->
            if (abs(px - x) < 0.02f && py in from..to) 20f else if (py < level) 210f else 110f
        }
        val cross = findCompositions(post(0.5f, 0.1f, 0.85f, 0.45f)).filterIsInstance<Composition.Upright>().first()
        assertTrue(cross.cross)
        assertEquals(0.5f, cross.joint.x, 0.04f)
        assertEquals(0.45f, cross.joint.y, 0.03f)
        val corner = findCompositions(post(0.25f, 0.15f, 0.78f, 0.78f)).filterIsInstance<Composition.Upright>().first()
        assertEquals(CompositionKind.L_SHAPE, corner.kind)
    }

    /** Người mẫu là nét đứng, chân trời là nét ngang. */
    @Test
    fun aPersonAgainstTheHorizonIsACrossOrAnL() {
        fun kinds(level: Float) = withPerson(scene { _, y -> if (y < level) 210f else 90f }, center = 0.4f)
            .let { (image, person) -> findCompositions(image, person).map { it.kind } }
        assertTrue(CompositionKind.CROSS in kinds(0.5f))
        assertTrue(CompositionKind.L_SHAPE in kinds(0.85f))
    }

    @Test
    fun aDishOnABareTableIsAFocalMass() {
        val dish = scene { x, y -> if (hypot((x - 0.55f) * 180, (y - 0.45f) * 240) < 42) 235f else 70f }
        val found = findCompositions(dish).filterIsInstance<Composition.FocalMass>().first()
        assertEquals(0.55f, found.center.x, 0.04f)
        assertEquals(0.45f, found.center.y, 0.04f)
    }

    /** Lưới nào gần người nhất thì được chọn, và lúc nào cũng nhường cho bố cục có thật trong cảnh. */
    @Test
    fun gridsFitThePersonAndGiveWayToTheScene() {
        fun first(x: Float, y: Float): CompositionKind {
            val (image, person) = withPerson(scene { _, _ -> 130f }, center = x)
            return findCompositions(image, PersonInScene(person.mask, Vec(x, y))).first().kind
        }
        assertEquals(CompositionKind.THIRDS, first(0.33f, 0.33f))
        assertEquals(CompositionKind.GOLDEN_GRID, first(0.46f, 0.42f))
        assertEquals(CompositionKind.GOLDEN_SPIRAL, first(0.22f, 0.22f))
        val (path, walker) = withPerson(corridor(0.5f, 0.4f), center = 0.33f)
        assertEquals(CompositionKind.LEADING_LINES, findCompositions(path, walker).first().kind)
    }

    /** Trước đây lưới hiện ra trước thì chiếm chỗ mãi, vì có người là lúc nào cũng có lưới. */
    @Test
    fun aClearlyBetterCompositionTakesOverUnlessTheUserChose() {
        val grid = Composition.Framed(CompositionKind.THIRDS, 0.5f, Vec(0.4f, 0.4f), null, fit = 1f)
        val lines = Composition.LeadingLines(0.9f, Vec(0.5f, 0.5f), emptyList())
        fun run(choose: Boolean): List<CompositionKind?> {
            val coach = SceneCoach()
            repeat(4) { coach.update(listOf(grid), it * STEP) }
            if (choose) coach.choose(CompositionKind.THIRDS)
            return (4..14).map { coach.update(listOf(lines, grid), it * STEP)?.composition?.kind }
        }
        val free = run(choose = false)
        assertEquals(CompositionKind.THIRDS, free.first())
        assertEquals(CompositionKind.LEADING_LINES, free.last())
        assertEquals(setOf(CompositionKind.THIRDS), run(choose = true).toSet())
        // Hơn chút ít thì không đáng để đổi.
        val coach = SceneCoach()
        val other = Composition.Framed(CompositionKind.GOLDEN_GRID, 0.5f, Vec(0.4f, 0.4f), null, fit = 0.6f)
        repeat(4) { coach.update(listOf(other), it * STEP) }
        assertEquals(CompositionKind.GOLDEN_GRID, (4..14).map { coach.update(listOf(grid, other), it * STEP) }.last()?.composition?.kind)
    }

    @Test
    fun theFaceIsBroughtToTheRightHeightWithoutCuttingTheFeet() {
        val thirds = Composition.Framed(CompositionKind.THIRDS, 0.5f, Vec(0.3f, 0.5f), null)
        fun at(headY: Float, feetY: Float) = StageCoach().update(thirds, StandingAt(0.33f, 0.33f, headY, feetY))
        assertEquals(StageMove.TILT_DOWN, at(0.55f, 0.95f).move)
        assertEquals(StageMove.TILT_UP, at(0.12f, 0.7f).move)
        assertTrue(at(0.12f, 0.95f).ready)
        assertTrue(at(0.36f, 0.95f).ready)
    }

    @Test
    fun gridLinesMeetAtTheirStrongSpots() {
        for (aspect in listOf(3f / 4f, 4f / 3f)) for (right in listOf(true, false)) for (bottom in listOf(true, false)) {
            val spots = CompositionKind.GOLDEN_TRIANGLES.strongSpots(aspect)
            val focus = Vec(if (right) spots.last() else spots.first(), if (bottom) spots.last() else spots.first())
            val lines = frameLines(CompositionKind.GOLDEN_TRIANGLES, focus, aspect)
            // Điểm mạnh là chỗ hai nét gặp nhau, và hai nét đó vuông góc trên ảnh thật.
            val through = lines.filter { line ->
                val along = line.to - line.from
                val offset = focus - line.from
                abs(along.x * offset.y - along.y * offset.x) / along.length < 0.01f
            }
            assertEquals("$aspect $focus", 2, through.size)
            val (a, b) = through.map { Vec((it.to.x - it.from.x) * aspect, it.to.y - it.from.y) }
            assertEquals(0f, a.x * b.x + a.y * b.y, 0.01f)
        }
        assertEquals(4, frameLines(CompositionKind.THIRDS, Vec(0f, 0f), 1f).size)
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
        val GRIDS = setOf(
            CompositionKind.THIRDS,
            CompositionKind.GOLDEN_GRID,
            CompositionKind.GOLDEN_TRIANGLES,
            CompositionKind.GOLDEN_SPIRAL,
        )
    }
}
