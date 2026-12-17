package com.alfred.camx.guidance

/** Một dáng mẫu. [score] càng cao càng đẹp, khoảng 30..100. */
class ModelPose(
    val id: String,
    val posture: Posture,
    val score: Int,
    val figure: Figure,
    /** Tay nằm sau thân người, nên viền dáng không vẽ mép của nó trên thân. */
    val hiddenArms: Set<Side>,
    /** Nằm sẵn trong danh sách yêu thích khi mới cài app. */
    val starter: Boolean = false,
) {
    fun mirrored() =
        ModelPose(id, posture, score, figure.mirrored(), hiddenArms.mapTo(mutableSetOf(), Side::other), starter)
}

object PoseLibrary {
    const val ASSET = "poses.csv"

    /** Đọc file do `tools/pose-pipeline` tạo. Dòng đầu bằng # là chú thích. */
    fun parse(lines: Sequence<String>): List<ModelPose> =
        lines.filter { it.isNotBlank() && !it.startsWith("#") }.map(::parseLine).toList()

    private fun parseLine(line: String): ModelPose {
        val fields = line.split(',')
        val numbers = fields.drop(5).map(String::toFloat)
        require(numbers.size == 27) { "Expected 27 numbers in ${fields[0]}, got ${numbers.size}" }
        val points = (listOf(numbers[0], numbers[1]) + numbers.drop(3)).chunked(2) { (x, y) -> Vec(x, y) }
        return ModelPose(
            id = fields[0],
            posture = Posture.valueOf(fields[1].uppercase()),
            score = fields[2].toInt(),
            figure = Figure(
                left = sideOf(points.subList(1, 7)),
                right = sideOf(points.subList(7, 13)),
                face = points[0],
                facing = numbers[2],
            ),
            hiddenArms = buildSet {
                if ('L' in fields[3]) add(Side.LEFT)
                if ('R' in fields[3]) add(Side.RIGHT)
            },
            starter = fields[4] == "1",
        )
    }

    private fun sideOf(points: List<Vec>) =
        SideJoints(points[0], points[1], points[2], points[3], points[4], points[5])
}
