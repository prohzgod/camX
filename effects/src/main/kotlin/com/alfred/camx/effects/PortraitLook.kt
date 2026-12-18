package com.alfred.camx.effects

/** Nền phía sau người. */
enum class Backdrop { NONE, SOFT, DISC, SWIRL, WALL }

enum class PortraitLight {
    NATURAL, STAGE, RIM, SUNSET, MONO;

    /** Chiếu sáng riêng người, nên phải biết người ở đâu. */
    val needsPerson: Boolean get() = this == STAGE || this == RIM
}

/** Một màu trang điểm. @param color 0xRRGGBB. @param amount 0 là không đánh, 1 là đậm nhất. */
data class Tint(val color: Int, val amount: Float = 0f)

/**
 * Mọi thứ làm được với người trong ảnh. Ngắm, quay và ảnh lưu đều đọc cùng một bộ số này nên trông giống nhau.
 * Các mức đều là 0..1, 0 là tắt.
 */
data class PortraitLook(
    val backdrop: Backdrop = Backdrop.NONE,
    val blur: Float = 0.6f,
    val wall: Int = WALLS[0],
    val wallPattern: WallPattern = WallPattern.PLAIN,
    val light: PortraitLight = PortraitLight.NATURAL,
    val lightAmount: Float = 0.7f,
    val skin: Skin = Skin(),
    val makeup: Makeup = Makeup(),
    val shape: FaceShape = FaceShape(),
) {
    val blursBackdrop: Boolean get() = blur > 0f && backdrop in BLURRED
    val touchesFace: Boolean get() = !skin.isOff || !makeup.isOff || !shape.isOff

    /** Cần biết chỗ nào là người. */
    val needsMask: Boolean
        get() = blursBackdrop || backdrop == Backdrop.WALL || light.needsPerson
    val isOff: Boolean get() = !touchesFace && !needsMask && light == PortraitLight.NATURAL

    companion object {
        private val BLURRED = setOf(Backdrop.SOFT, Backdrop.DISC, Backdrop.SWIRL)
        val WALLS = listOf(0x8D9A94, 0xC9A58A, 0x31424F, 0xB4564A, 0xE6DFD2)
    }
}

/** Hiệu ứng vẽ lại cả khung hình. */
enum class Filter { NONE, KEEP_PERSON_COLOR, MINIATURE, PLANET }

/** Toàn bộ những gì làm thay đổi một khung hình. */
data class Look(
    val portrait: PortraitLook = PortraitLook(),
    val filter: Filter = Filter.NONE,
    val prop: Prop = Prop.NONE,
    val tone: Tone = Tone.NONE,
) {
    val needsMask: Boolean get() = portrait.needsMask || filter == Filter.KEEP_PERSON_COLOR

    /** Phải biết khuôn mặt ở đâu. */
    val needsFaces: Boolean get() = portrait.touchesFace || prop != Prop.NONE
    val isOff: Boolean get() = portrait.isOff && filter == Filter.NONE && prop == Prop.NONE && tone == Tone.NONE
}

/** Hoa văn của phông trơn. */
enum class WallPattern { PLAIN, CURTAIN, GLITTER, DOTS }

/** Tông màu phủ lên cả ảnh, như máy chụp ảnh lấy liền ở tiệm. */
enum class Tone { NONE, MONO, FILM }

data class Skin(val smooth: Float = 0f, val bright: Float = 0f, val even: Float = 0f, val bags: Float = 0f) {
    val isOff: Boolean get() = smooth == 0f && bright == 0f && even == 0f && bags == 0f
}

data class Makeup(
    val lips: Tint = Tint(LIP_COLORS[0]),
    val blush: Tint = Tint(BLUSH_COLORS[0]),
    val shadow: Tint = Tint(SHADOW_COLORS[0]),
    val liner: Float = 0f,
    val brows: Float = 0f,
    /** Chỗ bắt sáng ở sống mũi và gò má. */
    val glow: Float = 0f,
) {
    val isOff: Boolean
        get() = lips.amount == 0f && blush.amount == 0f && shadow.amount == 0f && liner == 0f && brows == 0f && glow == 0f

    companion object {
        val LIP_COLORS = listOf(0xB8323C, 0xD9576B, 0xC65B4A, 0x8E2440, 0xE08276, 0xA8484E)
        val BLUSH_COLORS = listOf(0xE8788A, 0xF0926E, 0xC96A78)
        val SHADOW_COLORS = listOf(0xA8664E, 0x8A5A7C, 0x5A4A48, 0xC08A4A)
    }
}

/** Mặc định tắt: người dùng phải tự kéo mới đổi hình khuôn mặt. */
data class FaceShape(val slim: Float = 0f, val eyes: Float = 0f) {
    val isOff: Boolean get() = slim == 0f && eyes == 0f
}

/** Các kiểu trang điểm có sẵn. */
enum class MakeupStyle(val makeup: Makeup) {
    NONE(Makeup()),
    NATURAL(makeup(1, 0.45f, 0, 0.35f, 0, 0.2f, 0.15f, 0.35f)),
    FRESH(makeup(4, 0.55f, 0, 0.55f, 0, 0.3f, 0.25f, 0.3f)),
    PEACH(makeup(2, 0.6f, 1, 0.65f, 3, 0.45f, 0.25f, 0.35f)),
    CLASSIC(makeup(0, 0.88f, 2, 0.3f, 0, 0.3f, 0.7f, 0.5f)),
    SMOKY(makeup(5, 0.55f, 2, 0.25f, 2, 0.85f, 0.85f, 0.55f)),
}

private fun makeup(
    lip: Int, lips: Float, cheek: Int, blush: Float, lid: Int, shadow: Float, liner: Float, brows: Float,
) = Makeup(
    lips = Tint(Makeup.LIP_COLORS[lip], lips),
    blush = Tint(Makeup.BLUSH_COLORS[cheek], blush),
    shadow = Tint(Makeup.SHADOW_COLORS[lid], shadow),
    liner = liner,
    brows = brows,
    glow = 0.7f,
)
