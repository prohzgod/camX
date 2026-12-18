package com.alfred.camx.modes

import androidx.annotation.StringRes
import com.alfred.camx.R
import com.alfred.camx.effects.Backdrop
import com.alfred.camx.effects.Look
import com.alfred.camx.effects.PortraitLook
import com.alfred.camx.effects.Prop
import com.alfred.camx.effects.Tone
import com.alfred.camx.effects.WallPattern

/** Cách xếp ảnh trên tờ giấy. Kích thước tính bằng điểm ảnh ở 300 dpi. */
enum class BoothLayout(@get:StringRes val label: Int, val shots: Int) {
    STRIP_3(R.string.booth_strip_3, 3),
    STRIP_4(R.string.booth_strip_4, 4),
    GRID_4(R.string.booth_grid_4, 4),
    ROW_3(R.string.booth_row_3, 3),
    POLAROID(R.string.booth_polaroid, 1),
    ;

    val isStrip: Boolean get() = this == STRIP_3 || this == STRIP_4
}

enum class BoothPeople(@get:StringRes val label: Int, val prompts: Int) {
    ONE(R.string.booth_one, R.array.booth_prompts_one),
    TWO(R.string.booth_two, R.array.booth_prompts_two),
    GROUP(R.string.booth_group, R.array.booth_prompts_group),
}

/** Bấm từng tấm bằng đếm giờ, hay đợi người trong khung đứng đúng dáng gợi ý. */
enum class BoothTrigger(@get:StringRes val label: Int) {
    TIMER(R.string.booth_timer),
    POSE(R.string.booth_pose),
}

enum class BoothAnimation(@get:StringRes val label: Int) {
    NONE(R.string.booth_animation_none),

    /** Từng tấm hiện lần lượt, cả khung hình. */
    FLIP(R.string.booth_animation_flip),

    /** Cả tờ giấy, mỗi ô là một đoạn ngắn chạy tới rồi chạy lui. */
    BOOMERANG(R.string.booth_animation_boomerang),
}

/** Phông phía sau. */
enum class BoothBackdrop(@get:StringRes val label: Int) {
    NONE(R.string.booth_backdrop_none),
    BLUR(R.string.booth_backdrop_blur),
    PLAIN(R.string.booth_backdrop_plain),
    CURTAIN(R.string.booth_backdrop_curtain),
    GLITTER(R.string.booth_backdrop_glitter),
    DOTS(R.string.booth_backdrop_dots),
}

data class BoothOptions(
    val layout: BoothLayout = BoothLayout.STRIP_4,
    val people: BoothPeople = BoothPeople.ONE,
    val trigger: BoothTrigger = BoothTrigger.TIMER,
    val seconds: Int = 3,
    /** Màn hình chớp trắng làm đèn khi chụp bằng camera trước. */
    val screenFlash: Boolean = true,
    val paper: Int = PAPERS[0],
    val caption: String = "",
    val date: Boolean = true,
    /** In hai dải cạnh nhau trên một tờ 10×15 cm. */
    val twoOnSheet: Boolean = false,
    val animation: BoothAnimation = BoothAnimation.BOOMERANG,
    val backdrop: BoothBackdrop = BoothBackdrop.NONE,
    val wall: Int = WALL_COLORS[0],
    val prop: Prop = Prop.NONE,
    val tone: Tone = Tone.NONE,
) {
    fun look(): Look {
        val portrait = when (backdrop) {
            BoothBackdrop.NONE -> PortraitLook()
            BoothBackdrop.BLUR -> PortraitLook(Backdrop.DISC, blur = 0.7f)
            else -> PortraitLook(Backdrop.WALL, wall = wall, wallPattern = pattern)
        }
        return Look(portrait, prop = prop, tone = tone)
    }

    private val pattern: WallPattern
        get() = when (backdrop) {
            BoothBackdrop.CURTAIN -> WallPattern.CURTAIN
            BoothBackdrop.GLITTER -> WallPattern.GLITTER
            BoothBackdrop.DOTS -> WallPattern.DOTS
            else -> WallPattern.PLAIN
        }

    companion object {
        /** Trắng, đen, kem, hồng, xanh trời, xanh bạc hà. */
        val PAPERS = listOf(0xFFFFFF, 0x161616, 0xF3E9D2, 0xF7C9D4, 0xBFDDF2, 0xCDEBD8)
        val WALL_COLORS = listOf(0xB4564A, 0xC9A58A, 0x31424F, 0xE8B4C8, 0x6B4E9B, 0x2F6B4F)
    }
}

/** Một ô ảnh trên tờ giấy, tính bằng điểm ảnh. */
data class Cell(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    fun contains(x: Float, y: Float) = x in left..right && y in top..bottom
}

/** Vị trí các ô và chân trang của một tờ. */
data class SheetPlan(val width: Int, val height: Int, val cells: List<Cell>, val footer: Cell)

/**
 * Chia tờ giấy. Dải dọc theo khổ 5×15 cm như máy photobooth ngoài tiệm, lưới và hàng ngang theo khổ 10×15 cm.
 *
 * @param scale 2 là in nét gấp đôi.
 */
fun planSheet(layout: BoothLayout, scale: Float = 1f): SheetPlan {
    fun cell(left: Float, top: Float, width: Float, height: Float) = Cell(left * scale, top * scale, (left + width) * scale, (top + height) * scale)
    return when (layout) {
        BoothLayout.STRIP_3, BoothLayout.STRIP_4 -> {
            val count = layout.shots
            val margin = 36f
            val gap = 18f
            val footer = 170f
            val height = (1800f - margin - footer - gap * (count - 1)) / count
            SheetPlan(
                (600 * scale).toInt(), (1800 * scale).toInt(),
                List(count) { cell(margin, margin + it * (height + gap), 600 - 2 * margin, height) },
                cell(0f, 1800 - footer, 600f, footer),
            )
        }
        BoothLayout.GRID_4 -> {
            val margin = 48f
            val gap = 24f
            val footer = 200f
            val width = (1200 - 2 * margin - gap) / 2
            val height = (1800 - margin - footer - gap) / 2
            SheetPlan(
                (1200 * scale).toInt(), (1800 * scale).toInt(),
                List(4) { cell(margin + it % 2 * (width + gap), margin + it / 2 * (height + gap), width, height) },
                cell(0f, 1800 - footer, 1200f, footer),
            )
        }
        BoothLayout.ROW_3 -> {
            val margin = 48f
            val gap = 24f
            val width = (1800 - 2 * margin - 2 * gap) / 3
            val height = width * 4 / 3
            SheetPlan(
                (1800 * scale).toInt(), (1200 * scale).toInt(),
                List(3) { cell(margin + it * (width + gap), margin, width, height) },
                cell(0f, margin + height, 1800f, 1200 - margin - height),
            )
        }
        BoothLayout.POLAROID -> SheetPlan(
            (1080 * scale).toInt(), (1320 * scale).toInt(),
            listOf(cell(60f, 60f, 960f, 1000f)),
            cell(0f, 1060f, 1080f, 260f),
        )
    }
}

/** Phần ảnh giữ lại khi cắt vừa ô, tính theo 0..1. Giữ quanh khuôn mặt để không cắt mất đầu. */
fun cropFor(photoWidth: Int, photoHeight: Int, cell: Cell, faceY: Float?): Cell {
    val photoAspect = photoWidth.toFloat() / photoHeight
    val cellAspect = cell.width / cell.height
    return if (photoAspect > cellAspect) {
        val share = cellAspect / photoAspect
        Cell((1 - share) / 2, 0f, (1 + share) / 2, 1f)
    } else {
        val share = photoAspect / cellAspect
        // Mặt nằm ở khoảng hai phần năm từ trên xuống trong ô.
        val top = ((faceY ?: 0.42f) - share * 0.4f).coerceIn(0f, 1 - share)
        Cell(0f, top, 1f, top + share)
    }
}

/** Lời nhắc cho từng tấm, không lặp lại trong một lượt chụp. */
fun pickPrompts(all: List<String>, count: Int, seed: Long): List<String> {
    val shuffled = all.shuffled(kotlin.random.Random(seed))
    return List(count) { shuffled[it % shuffled.size] }
}
