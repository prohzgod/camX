package com.alfred.camx.guidance.outline

import com.alfred.camx.analysis.PersonMask
import com.alfred.camx.guidance.BodyPart
import com.alfred.camx.guidance.Figure
import com.alfred.camx.guidance.ModelPose
import com.alfred.camx.guidance.SeenFigure
import com.alfred.camx.guidance.Side
import com.alfred.camx.guidance.SideJoints
import com.alfred.camx.guidance.Vec
import com.alfred.camx.guidance.middle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sign
import kotlin.math.sin

/**
 * Nét vẽ một người. Gốc tọa độ ở giữa hai hông, đơn vị là chiều dài thân, y hướng xuống.
 *
 * @param figure các khớp của hình này.
 * @param loops các vòng kín bao quanh người, vòng dài nhất đứng đầu.
 * @param arms mép cánh tay ở chỗ nó nằm đè lên thân, nơi chỉ nhìn viền ngoài thì không thấy.
 * @param marked các vòng bao quanh phần cơ thể cần tô đậm.
 */
class PoseOutline(
    val figure: Figure,
    val loops: List<List<Vec>>,
    val arms: List<List<Vec>>,
    val marked: List<List<Vec>>,
)

/**
 * Vóc dáng của một người: phần ảnh có người, cắt rời theo từng đoạn xương. Xếp các mảnh theo khung xương của dáng
 * khác rồi vẽ đường bao, ta được viền của chính người đó trong dáng ấy, còn nguyên kiểu tóc và ống quần.
 *
 * @property quality thấy rõ tới đâu, 0..1. 0 là hình chung chung, không phải của ai cả.
 */
class BodyShape private constructor(
    private val figure: Figure,
    private val mask: FloatArray,
    private val usableArms: Set<Side>,
    val quality: Float,
) {
    private val bones = bonesOf(figure)
    private val labels = label()
    private val legReach = maxOf(figure.left.legLength, figure.right.legLength)

    /** Mỗi ô thuộc về đoạn xương gần nhất, tính theo bề dày của đoạn đó. */
    private fun label() = ByteArray(Raster.SIZE) { at ->
        if (mask[at] <= 0.5f) return@ByteArray NOBODY
        val x = (at % Raster.WIDTH).toFloat()
        val y = (at / Raster.WIDTH).toFloat()
        var best = Float.MAX_VALUE
        var owner = NOBODY
        bones.forEachIndexed { index, bone ->
            val distance = if (bone.segment == Segment.TORSO) distanceToTorso(x, y) else distanceTo(x, y, bone.from, bone.to) / bone.girth
            if (distance < best) {
                best = distance
                owner = index.toByte()
            }
        }
        owner
    }

    /** Thân là tứ giác vai và hông, không phải một đoạn thẳng. */
    private fun distanceToTorso(x: Float, y: Float): Float {
        val spine = bones.first { it.segment == Segment.TORSO }
        val down = spine.to - spine.from
        val along = (((x - spine.from.x) * down.x + (y - spine.from.y) * down.y) / (down.length * down.length)).coerceIn(0f, 1f)
        fun edge(side: SideJoints) = Raster.toCell(side.shoulder + (side.hip - side.shoulder) * along)
        return distanceTo(x, y, edge(figure.left), edge(figure.right)) / (0.16f * Raster.UNIT) + 0.02f
    }

    /**
     * Đặt dáng mẫu theo tầm vóc của người này: thân dài bằng thân họ, chân dài theo chân họ.
     */
    fun fit(goal: Figure): Figure {
        val stretch = if (!figure.seesLegs) 1f else {
            (legReach / maxOf(goal.left.legLength, goal.right.legLength)).coerceIn(0.85f, 1.18f)
        }
        fun side(joints: SideJoints): SideJoints {
            val knee = joints.hip + (joints.knee - joints.hip) * stretch
            return joints.copy(knee = knee, ankle = knee + (joints.ankle - joints.knee) * stretch)
        }
        return Figure(side(goal.left), side(goal.right), goal.face, goal.facing, goal.parts)
    }

    fun inPose(goal: ModelPose, marked: BodyPart? = null): PoseOutline = outline(fit(goal.figure), goal.hiddenArms, marked)

    /**
     * Viền của người này khi các khớp nằm ở [to].
     *
     * @param hiddenArms tay nằm sau thân, nên không vẽ mép của nó trên thân.
     */
    fun outline(to: Figure, hiddenArms: Set<Side> = emptySet(), marked: BodyPart? = null): PoseOutline {
        val whole = FloatArray(Raster.SIZE)
        val arms = mapOf(Side.LEFT to FloatArray(Raster.SIZE), Side.RIGHT to FloatArray(Raster.SIZE))
        val highlight = marked?.let { FloatArray(Raster.SIZE) }
        val targets = bonesOf(to)
        for (index in bones.indices) {
            val bone = targets[index]
            val layers = listOfNotNull(
                whole,
                bone.part.side?.takeIf { bone.part.isArm }?.let(arms::getValue),
                highlight?.takeIf { bone.part == marked },
            )
            if (bone.segment == Segment.HEAD) moveHead(index, bone, layers) else moveBone(index, bone, to, layers)
        }
        // Bịt khe hở ở khớp: hai mảnh cứng xoay khác nhau luôn hở một góc.
        for (side in listOf(to.left, to.right)) {
            fill(whole, side.shoulder, 0.12f)
            fill(whole, side.elbow, 0.085f)
            fill(whole, side.hip, 0.2f)
            fill(whole, side.knee, 0.14f)
        }
        val soft = blurred(whole, radius = 2)
        return PoseOutline(
            figure = to,
            loops = contours(soft, minLength = 24).map(::finish),
            arms = (Side.entries - hiddenArms).flatMap { armEdges(arms.getValue(it), soft, to[it]) },
            marked = highlight?.let { layer -> contours(blurred(layer, radius = 1), minLength = 10).map(::finish) }.orEmpty(),
        )
    }

    private fun finish(loop: List<Vec>) = smoothed(loop).map { Raster.fromCell(it.x, it.y) }

    /** Đầu giữ nguyên cỡ và kiểu tóc, neo ở giữa sọ, và chỉ nghiêng theo cổ một phần. */
    private fun moveHead(index: Int, target: Bone, layers: List<FloatArray>) {
        val source = bones[index]
        val turn = wrap((target.to - target.from).bearing - (source.to - source.from).bearing) * 0.4f
        val (cos, sin) = cos(-turn) to sin(-turn)
        val reach = 0.47f * Raster.UNIT
        Raster.around(target.to, target.to, reach) { x, y ->
            val dx = x - target.to.x
            val dy = y - target.to.y
            if (hypot(dx, dy) < reach && owns(index, source.to.x + dx * cos - dy * sin, source.to.y + dx * sin + dy * cos)) {
                for (layer in layers) layer[y * Raster.WIDTH + x] = 1f
            }
        }
        val neck = 0.12f * Raster.UNIT
        Raster.around(target.from, target.to, neck) { x, y ->
            if (distanceTo(x.toFloat(), y.toFloat(), target.from, target.to) < neck) {
                for (layer in layers) layer[y * Raster.WIDTH + x] = 1f
            }
        }
    }

    private fun moveBone(index: Int, target: Bone, to: Figure, layers: List<FloatArray>) {
        val source = bones[index]
        val before = (source.to - source.from).length
        val after = (target.to - target.from).length
        val from = if (before < 0.01f) Vec(0f, 1f) else (source.to - source.from) * (1 / before)
        val into = if (after < 0.01f) from else (target.to - target.from) * (1 / after)
        // Thân người quay nghiêng thì hẹp lại, nhưng không bao giờ mỏng như tờ giấy.
        val across = if (source.segment != Segment.TORSO) 1f else {
            ((abs(to.left.shoulder.x - to.right.shoulder.x) + 0.3f) / (abs(figure.left.shoulder.x - figure.right.shoulder.x) + 0.3f))
                .coerceIn(0.6f, 1.5f)
        }
        val usable = isUsable(source, before)
        val core = source.segment.core * Raster.UNIT
        Raster.around(target.from, target.to, source.girth * 3.2f) { x, y ->
            val dx = x - target.from.x
            val dy = y - target.from.y
            val along = dx * into.x + dy * into.y
            val aside = (dy * into.x - dx * into.y) / across
            // Phần nhô ra hai đầu xương, như bàn tay và bàn chân, giữ nguyên cỡ. Chỉ khúc giữa được co giãn.
            val reach = when {
                along > after -> before + along - after
                along > 0 -> along * before / after
                else -> along
            }
            val inside = usable &&
                owns(index, source.from.x + reach * from.x - aside * from.y, source.from.y + reach * from.y + aside * from.x)
            // Lõi của tay chân luôn có, vì trong ảnh gốc nó có thể bị che mất.
            if (inside || (core > 0 && distanceTo(x.toFloat(), y.toFloat(), target.from, target.to) < core)) {
                for (layer in layers) layer[y * Raster.WIDTH + x] = 1f
            }
        }
    }

    /** Tay chân chĩa về phía máy trông rất ngắn, kéo dài hình của nó ra sẽ thành méo mó. */
    private fun isUsable(bone: Bone, length: Float): Boolean = when (bone.segment) {
        Segment.TORSO, Segment.HEAD -> true
        Segment.UPPER_ARM, Segment.FOREARM -> bone.part.side in usableArms && length > 0.25f * Raster.UNIT
        Segment.THIGH, Segment.SHIN -> bone.part in figure.parts && length > 0.36f * Raster.UNIT
    }

    private fun owns(index: Int, x: Float, y: Float): Boolean {
        val column = (x + 0.5f).toInt()
        val row = (y + 0.5f).toInt()
        return x >= 0 && y >= 0 && column < Raster.WIDTH && row < Raster.HEIGHT &&
            labels[row * Raster.WIDTH + column] == index.toByte()
    }

    private fun fill(layer: FloatArray, at: Vec, radius: Float) {
        val center = Raster.toCell(at)
        val reach = radius * Raster.UNIT
        Raster.around(center, center, reach) { x, y ->
            if (hypot(x - center.x, y - center.y) <= reach) layer[y * Raster.WIDTH + x] = 1f
        }
    }

    private fun armEdges(arm: FloatArray, whole: FloatArray, joints: SideJoints): List<List<Vec>> {
        val deep = blurred(whole, radius = 2)
        val shoulder = Raster.toCell(joints.shoulder)
        val lines = mutableListOf<List<Vec>>()
        for (loop in contours(blurred(arm, radius = 1), minLength = 10)) {
            var line = mutableListOf<Vec>()

            fun close() {
                if (line.size > MIN_ARM_LINE) lines += line
                line = mutableListOf()
            }
            for (point in smoothed(loop)) {
                val column = point.x.toInt().coerceIn(0, Raster.WIDTH - 1)
                val row = point.y.toInt().coerceIn(0, Raster.HEIGHT - 1)
                val overBody = deep[row * Raster.WIDTH + column] > 0.93f
                // Tay và vai liền một khối, vẽ một vạch ngang ở đó trông như tay bị cắt rời.
                if (overBody && (point - shoulder).length > 0.17f * Raster.UNIT) line += Raster.fromCell(point.x, point.y) else close()
            }
            close()
        }
        return lines
    }

    companion object {
        private const val NOBODY: Byte = -1
        private const val MIN_ARM_LINE = 7

        /**
         * Lấy vóc dáng của người trong ảnh.
         *
         * @param aspectRatio chiều rộng chia chiều cao của ảnh.
         * @return null khi phần có người không khớp với khung xương, ví dụ có người khác đứng che.
         */
        fun trace(seen: SeenFigure, mask: PersonMask, aspectRatio: Float): BodyShape? {
            val cells = FloatArray(Raster.SIZE) { at ->
                val onPhoto = seen.origin + Raster.fromCell((at % Raster.WIDTH).toFloat(), (at / Raster.WIDTH).toFloat()) * seen.torso
                mask.at(onPhoto.x / aspectRatio, onPhoto.y)
            }
            val figure = seen.figure
            fun covers(point: Vec) = Raster.toCell(point).let { at ->
                val (x, y) = at.x.toInt() to at.y.toInt()
                x in 0 until Raster.WIDTH && y in 0 until Raster.HEIGHT && cells[y * Raster.WIDTH + x] > 0.5f
            }
            val core = listOf(figure.shoulders, figure.shoulders * 0.5f, Vec(0f, 0f), figure.skull)
            val area = cells.count { it > 0.5f } / (Raster.UNIT * Raster.UNIT).toFloat()
            if (!core.all(::covers) || area !in 0.6f..7f) return null

            val arms = Side.entries.filterTo(mutableSetOf()) { side ->
                figure.partOf(side, arm = true) in figure.parts && covers(figure[side].elbow) && covers(figure[side].wrist)
            }
            // Tay buông xa thân thì cắt ra gọn, tay khoanh hay đút túi thì dính cả áo.
            fun clear(side: Side) = side in arms &&
                (figure[side].elbow.x - figure.shoulders.x).let { abs(it) } > 0.3f &&
                angleOf(figure[side].elbow - figure[side].shoulder, figure[side].wrist - figure[side].elbow) < 0.7f
            val quality = 0.2f +
                (if (figure.seesLegs) 0.3f else 0f) +
                0.15f * Side.entries.count(::clear) +
                (if (figure.shoulderWidth > 0.5f && !figure.fromBehind) 0.2f else 0f)
            return BodyShape(figure, cells, arms, quality)
        }

        /** Hình người chung chung, dùng khi chưa thấy ai. */
        val generic: BodyShape by lazy {
            val figure = standing()
            val cells = FloatArray(Raster.SIZE)
            fun limb(from: Vec, to: Vec, start: Float, end: Float) {
                val (a, b) = Raster.toCell(from) to Raster.toCell(to)
                val down = b - a
                Raster.around(a, b, maxOf(start, end) * Raster.UNIT) { x, y ->
                    val along = (((x - a.x) * down.x + (y - a.y) * down.y) / (down.length * down.length)).coerceIn(0f, 1f)
                    val radius = (start + (end - start) * along) * Raster.UNIT
                    if (hypot(x - a.x - down.x * along, y - a.y - down.y * along) <= radius) cells[y * Raster.WIDTH + x] = 1f
                }
            }
            for (side in listOf(figure.left, figure.right)) {
                val outward = side.shoulder.x.sign
                limb(side.shoulder, side.elbow, 0.1f, 0.08f)
                limb(side.elbow, side.wrist, 0.075f, 0.05f)
                limb(side.wrist, side.wrist + Vec(0f, 0.13f), 0.055f, 0.04f)
                limb(side.hip, side.knee, 0.17f, 0.12f)
                limb(side.knee, side.ankle, 0.12f, 0.08f)
                limb(side.ankle, side.ankle + Vec(0.06f * outward, 0.12f), 0.075f, 0.065f)
                limb(side.shoulder * 0.8f + Vec(0f, -0.18f), side.hip, 0.14f, 0.16f)
            }
            limb(Vec(0f, -0.95f), Vec(0f, 0f), 0.2f, 0.2f)
            limb(figure.skull + Vec(0f, -0.07f), figure.skull + Vec(0f, 0.06f), 0.18f, 0.15f)
            limb(figure.skull, figure.shoulders, 0.09f, 0.1f)
            BodyShape(figure, cells, Side.entries.toSet(), quality = 0f)
        }

        private fun standing(): Figure {
            fun side(sign: Float) = SideJoints(
                shoulder = Vec(0.36f * sign, -1f),
                elbow = Vec(0.5f * sign, -0.42f),
                wrist = Vec(0.56f * sign, 0.08f),
                hip = Vec(0.2f * sign, 0f),
                knee = Vec(0.24f * sign, 0.86f),
                ankle = Vec(0.26f * sign, 1.68f),
            )
            return Figure(left = side(1f), right = side(-1f), face = Vec(0f, -1.42f), facing = 0f)
        }
    }
}

/** Một đoạn của cơ thể, gắn với một khúc xương. [core] là nửa bề dày tối thiểu theo chiều dài thân. */
private enum class Segment(val girth: Float, val core: Float) {
    TORSO(0.34f, 0f),
    HEAD(0.24f, 0f),
    UPPER_ARM(0.14f, 0.085f),
    FOREARM(0.1f, 0.06f),
    THIGH(0.2f, 0.15f),
    SHIN(0.14f, 0.11f),
}

private class Bone(val segment: Segment, val part: BodyPart, start: Vec, end: Vec) {
    val from = Raster.toCell(start)
    val to = Raster.toCell(end)
    val girth = segment.girth * Raster.UNIT
}

/** Luôn cùng một thứ tự, để đoạn thứ n của dáng này ứng với đoạn thứ n của dáng kia. */
private fun bonesOf(figure: Figure): List<Bone> = buildList {
    add(Bone(Segment.TORSO, BodyPart.TORSO, figure.shoulders, middle(figure.left.hip, figure.right.hip)))
    add(Bone(Segment.HEAD, BodyPart.HEAD, figure.shoulders, figure.skull))
    for (side in Side.entries) {
        val joints = figure[side]
        val arm = figure.partOf(side, arm = true)
        val leg = figure.partOf(side, arm = false)
        add(Bone(Segment.UPPER_ARM, arm, joints.shoulder, joints.elbow))
        add(Bone(Segment.FOREARM, arm, joints.elbow, joints.wrist))
        add(Bone(Segment.THIGH, leg, joints.hip, joints.knee))
        add(Bone(Segment.SHIN, leg, joints.knee, joints.ankle))
    }
}

private fun Figure.partOf(side: Side, arm: Boolean): BodyPart = when (side) {
    Side.LEFT -> if (arm) BodyPart.LEFT_ARM else BodyPart.LEFT_LEG
    Side.RIGHT -> if (arm) BodyPart.RIGHT_ARM else BodyPart.RIGHT_LEG
}

private val SideJoints.legLength: Float get() = (knee - hip).length + (ankle - knee).length

private val Vec.bearing: Float get() = atan2(y, x)

/** Góc rẽ ngắn nhất, -π..π. */
internal fun wrap(radians: Float): Float {
    val turn = (2 * PI).toFloat()
    return (radians + turn / 2).mod(turn) - turn / 2
}

private fun angleOf(a: Vec, b: Vec): Float = abs(wrap(a.bearing - b.bearing))

/**
 * Dáng ở giữa [this] và [goal]. Tay chân xoay quanh khớp như người thật, thay vì đi thẳng từ chỗ này sang chỗ kia
 * và ngắn lại giữa chừng.
 *
 * @param progress 0 là [this], 1 là [goal].
 */
fun Figure.towards(goal: Figure, progress: Float): Figure {
    fun mix(a: Vec, b: Vec) = a + (b - a) * progress
    fun swing(a: Vec, b: Vec): Vec {
        val angle = a.bearing + wrap(b.bearing - a.bearing) * progress
        val length = a.length + (b.length - a.length) * progress
        return Vec(cos(angle) * length, sin(angle) * length)
    }
    fun side(a: SideJoints, b: SideJoints): SideJoints {
        val shoulder = mix(a.shoulder, b.shoulder)
        val elbow = shoulder + swing(a.elbow - a.shoulder, b.elbow - b.shoulder)
        val hip = mix(a.hip, b.hip)
        val knee = hip + swing(a.knee - a.hip, b.knee - b.hip)
        return SideJoints(
            shoulder = shoulder,
            elbow = elbow,
            wrist = elbow + swing(a.wrist - a.elbow, b.wrist - b.elbow),
            hip = hip,
            knee = knee,
            ankle = knee + swing(a.ankle - a.knee, b.ankle - b.knee),
        )
    }
    return Figure(
        left = side(left, goal.left),
        right = side(right, goal.right),
        face = mix(face, goal.face),
        facing = facing + (goal.facing - facing) * progress,
        parts = goal.parts,
    )
}
