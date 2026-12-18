package com.alfred.camx.modes

import androidx.annotation.StringRes
import com.alfred.camx.R
import com.alfred.camx.camera.Lens
import com.alfred.camx.camera.VideoChoice
import com.alfred.camx.camera.VideoQuality
import com.alfred.camx.camera.VideoSpec
import com.alfred.camx.effects.Backdrop
import com.alfred.camx.effects.Cutout
import com.alfred.camx.effects.Filter
import com.alfred.camx.effects.Framing
import com.alfred.camx.effects.LiveSettings
import com.alfred.camx.effects.Look
import com.alfred.camx.effects.Makeup
import com.alfred.camx.effects.PortraitLook
import com.alfred.camx.effects.Skin
import com.alfred.camx.effects.Stacking
import com.alfred.camx.effects.Tint

/** Thứ tự cũng là thứ tự trên màn hình. App luôn mở ở [PHOTO]. */
enum class CaptureMode(@get:StringRes val label: Int) {
    PRO(R.string.mode_pro),
    CREATIVE(R.string.mode_creative),
    VIDEO(R.string.mode_video),
    PHOTO(R.string.mode_photo),
    PORTRAIT(R.string.mode_portrait),
    BOOTH(R.string.mode_booth),
}

/**
 * @param films quay được chứ không chỉ chụp.
 * @param filter hiệu ứng phủ cả khung hình, nếu có.
 */
enum class Creative(
    @get:StringRes val label: Int,
    @get:StringRes val hint: Int,
    val filter: Filter = Filter.NONE,
    val films: Boolean = false,
) {
    CLONE(R.string.creative_clone, R.string.creative_clone_hint),
    DOLLY(R.string.creative_dolly, R.string.creative_dolly_hint, films = true),
    LIGHT(R.string.creative_light, R.string.creative_light_hint),
    DOUBLE(R.string.creative_double, R.string.creative_double_hint),
    KEEP_COLOR(R.string.creative_color, R.string.creative_color_hint, Filter.KEEP_PERSON_COLOR, films = true),
    TRAIL(R.string.creative_trail, R.string.creative_trail_hint),
    MINIATURE(R.string.creative_miniature, R.string.creative_miniature_hint, Filter.MINIATURE, films = true),
    PLANET(R.string.creative_planet, R.string.creative_planet_hint, Filter.PLANET),
    CLEAN_PLATE(R.string.creative_clean, R.string.creative_clean_hint),
    GROUP(R.string.creative_group, R.string.creative_group_hint),
    COPY(R.string.creative_copy, R.string.creative_copy_hint),
    DAILY(R.string.creative_daily, R.string.creative_daily_hint),
}

enum class VideoStyle(@get:StringRes val label: Int) {
    NORMAL(R.string.video_normal),
    SLOW(R.string.video_slow),
    LAPSE(R.string.video_lapse),
}

data class VideoOptions(
    val quality: VideoQuality = VideoQuality.FHD,
    val fps: Int = 30,
    val style: VideoStyle = VideoStyle.NORMAL,
    /** Quay nhanh gấp mấy lần. */
    val speedUp: Int = 8,
    val stabilized: Boolean = true,
    val sound: Boolean = true,
    val followPerson: Boolean = false,
    /** Quay cả camera trước và sau cùng lúc. */
    val dual: Boolean = false,
)

data class ProOptions(
    val focusPeaking: Boolean = false,
    val zebra: Boolean = false,
    val histogram: Boolean = true,
    val raw: Boolean = false,
) {
    val drawsAids: Boolean get() = focusPeaking || zebra
}

/** Những cách quay camera này làm được, rỗng khi chưa hỏi xong. */
data class VideoAbilities(
    val normal: List<VideoChoice> = emptyList(),
    val slow: List<VideoChoice> = emptyList(),
    /** Quay được camera trước và sau cùng lúc. */
    val dual: Boolean = false,
)

data class ModeState(
    val mode: CaptureMode = CaptureMode.PHOTO,
    val creative: Creative = Creative.CLONE,
    /** Chế độ sáng tạo này đang quay thay vì chụp. */
    val creativeFilms: Boolean = false,
    val stacking: Stacking = Stacking.LIGHT_TRAILS,
    /** Làm đẹp nhẹ trong chế độ chụp ảnh thường. */
    val lightBeauty: Boolean = false,
    val video: VideoOptions = VideoOptions(),
    val abilities: VideoAbilities = VideoAbilities(),
    /** Video đang có phông mờ, làm đẹp hoặc ánh sáng. */
    val videoLook: Boolean = false,
    val pro: ProOptions = ProOptions(),
    /** GPU của máy này không chạy nổi hiệu ứng lúc ngắm. Ảnh vẫn được xử lý sau khi chụp. */
    val effectsBroken: Boolean = false,
    /** Chụp đêm trong chế độ Ảnh. */
    val night: Boolean = false,
    /** Null khi chưa hỏi máy. */
    val nightNative: Boolean? = null,
    val booth: BoothOptions = BoothOptions(),
    /** Cử chỉ giơ tay hoặc remote đang bật, nên phải luôn thấy người kể cả khi chế độ này không cần. */
    val watchesPeople: Boolean = false,
) {
    val films: Boolean
        get() = mode == CaptureMode.VIDEO || (mode == CaptureMode.CREATIVE && (creative == Creative.DOLLY || (creative.films && creativeFilms)))

    /** Các gợi ý dáng và bố cục chỉ có ích khi chụp ảnh bình thường. */
    val guides: Boolean
        get() = when (mode) {
            CaptureMode.PHOTO -> !night
            CaptureMode.PORTRAIT, CaptureMode.PRO -> true
            CaptureMode.CREATIVE -> creative == Creative.COPY
            CaptureMode.BOOTH -> booth.trigger == BoothTrigger.POSE
            CaptureMode.VIDEO -> false
        }
}

/** Camera phải được mở thế nào. Khác đi thì phải mở lại, nên chỉ chứa những gì thật sự cần mở lại. */
data class CameraPlan(
    val lens: Lens,
    val video: VideoSpec? = null,
    val effects: Boolean = false,
    val raw: Boolean = false,
    val largePreview: Boolean = false,
    val night: Boolean = false,
    val dual: Boolean = false,
)

fun ModeState.plan(lens: Lens): CameraPlan {
    val wantsEffects = when (mode) {
        CaptureMode.PHOTO -> lightBeauty
        CaptureMode.PORTRAIT, CaptureMode.BOOTH -> true
        // Những kiểu chụp nhiều tấm thật thì không cần vẽ gì lên khung ngắm.
        CaptureMode.CREATIVE -> creative !in setOf(Creative.CLEAN_PLATE, Creative.GROUP, Creative.COPY, Creative.DAILY)
        CaptureMode.PRO -> pro.drawsAids
        // Quay chậm chạy ở chế độ riêng của camera, không chèn được gì vào giữa.
        CaptureMode.VIDEO -> !dualVideo &&
            (video.style == VideoStyle.LAPSE || (video.style == VideoStyle.NORMAL && (videoLook || video.followPerson || watchesPeople)))
    }
    val effects = wantsEffects && !effectsBroken
    return CameraPlan(
        lens = lens,
        video = if (films) videoSpec(effects) else null,
        effects = effects,
        raw = mode == CaptureMode.PRO && pro.raw,
        largePreview = mode == CaptureMode.CREATIVE && (creative == Creative.LIGHT || creative == Creative.TRAIL),
        night = mode == CaptureMode.PHOTO && night,
        dual = dualVideo,
    )
}

/** Quay hai camera chỉ khi máy làm được và đang ở chế độ quay thường. */
val ModeState.dualVideo: Boolean
    get() = mode == CaptureMode.VIDEO && video.dual && abilities.dual && video.style == VideoStyle.NORMAL

/** Hiệu ứng được tính ở 1080p, nên quay cao hơn chỉ tốn pin mà không nét hơn. Quay nhanh không vẽ gì thì giữ nguyên. */
private fun ModeState.videoSpec(effects: Boolean): VideoSpec {
    if (mode == CaptureMode.CREATIVE || dualVideo) return VideoSpec(limited(VideoQuality.FHD, abilities.normal), 30)
    if (video.style == VideoStyle.SLOW) {
        val choice = abilities.slow.firstOrNull { it.quality == video.quality } ?: abilities.slow.lastOrNull()
        if (choice != null) {
            return VideoSpec(choice.quality, choice.fps.firstOrNull { it == video.fps } ?: choice.fps.first(), slowMotion = true)
        }
    }
    val paints = effects && (videoLook || video.followPerson)
    val quality = limited(if (paints) minOf(video.quality, VideoQuality.FHD) else video.quality, abilities.normal)
    val speeds = abilities.normal.firstOrNull { it.quality == quality }?.fps ?: listOf(30)
    val fps = if (effects) 30 else video.fps.takeIf { it in speeds } ?: 30
    return VideoSpec(quality, fps, stabilized = video.stabilized)
}

/** Độ phân giải cao nhất máy có mà không vượt quá [wanted]. */
private fun limited(wanted: VideoQuality, choices: List<VideoChoice>): VideoQuality {
    if (choices.isEmpty()) return minOf(wanted, VideoQuality.FHD)
    return choices.map { it.quality }.filter { it <= wanted }.maxOrNull() ?: choices.minOf { it.quality }
}

/** Kiểu làm đẹp và trang điểm cho từng nơi dùng. Tách khỏi [ModeState] vì đổi liên tục khi kéo thanh trượt. */
data class Looks(val portrait: PortraitLook = PORTRAIT, val video: PortraitLook = PortraitLook()) {
    companion object {
        val PORTRAIT = PortraitLook(backdrop = Backdrop.DISC, blur = 0.6f, skin = Skin(smooth = 0.35f))

        /** Vừa đủ để da đỡ bóng và đỡ thâm, không ai nhận ra là đã chỉnh. */
        val LIGHT_BEAUTY = PortraitLook(
            skin = Skin(smooth = 0.4f, bright = 0.12f, even = 0.2f, bags = 0.35f),
            makeup = Makeup(lips = Tint(Makeup.LIP_COLORS[1], 0.18f)),
        )
    }
}

/** Thứ được vẽ lên ảnh sau khi chụp. Không có gì thì ảnh gốc là ảnh cuối cùng. */
fun ModeState.photoLook(looks: Looks): Look = when (mode) {
    CaptureMode.PHOTO -> if (lightBeauty) Look(Looks.LIGHT_BEAUTY) else Look()
    CaptureMode.PORTRAIT -> Look(looks.portrait)
    CaptureMode.CREATIVE -> Look(filter = creative.filter)
    CaptureMode.BOOTH -> booth.look()
    CaptureMode.VIDEO, CaptureMode.PRO -> Look()
}

/** Việc phải làm với từng khung hình lúc ngắm. */
fun ModeState.liveSettings(
    looks: Looks,
    ghosts: List<Cutout>,
    silhouette: Cutout?,
): LiveSettings = LiveSettings(
    look = if (mode == CaptureMode.VIDEO) Look(looks.video) else photoLook(looks),
    framing = when {
        mode == CaptureMode.VIDEO && video.followPerson -> Framing.FOLLOW
        mode == CaptureMode.CREATIVE && creative == Creative.DOLLY -> Framing.DOLLY
        else -> Framing.WIDE
    },
    focusPeaking = mode == CaptureMode.PRO && pro.focusPeaking,
    zebra = mode == CaptureMode.PRO && pro.zebra,
    ghosts = ghosts,
    silhouette = silhouette,
    analyzes = guides || watchesPeople,
    watchEyes = mode == CaptureMode.BOOTH,
    maxShortSide = when {
        mode == CaptureMode.CREATIVE && !films -> 1440
        mode == CaptureMode.VIDEO && !videoLook && !video.followPerson -> 2160
        else -> 1080
    },
)
