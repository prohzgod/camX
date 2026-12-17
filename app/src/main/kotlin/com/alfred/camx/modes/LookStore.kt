package com.alfred.camx.modes

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.alfred.camx.camera.VideoQuality
import com.alfred.camx.effects.Backdrop
import com.alfred.camx.effects.FaceShape
import com.alfred.camx.effects.Makeup
import com.alfred.camx.effects.PortraitLight
import com.alfred.camx.effects.PortraitLook
import com.alfred.camx.effects.Skin
import com.alfred.camx.effects.Tint

/** Nhớ kiểu chân dung, kiểu video và cách quay giữa các lần mở app. */
class LookStore(context: Context) {
    private val preferences = context.getSharedPreferences("looks", Context.MODE_PRIVATE)

    fun loadLooks() = Looks(read("portrait", Looks.PORTRAIT), read("video", PortraitLook()))

    fun save(looks: Looks) = preferences.edit {
        write("portrait", looks.portrait)
        write("video", looks.video)
    }

    fun loadVideo(): VideoOptions {
        val default = VideoOptions()
        return default.copy(
            quality = VideoQuality.entries.firstOrNull { it.name == preferences.getString("quality", null) } ?: default.quality,
            fps = preferences.getInt("fps", default.fps),
            speedUp = preferences.getInt("speed_up", default.speedUp),
            stabilized = preferences.getBoolean("stabilized", default.stabilized),
            sound = preferences.getBoolean("sound", default.sound),
        )
    }

    fun save(video: VideoOptions) = preferences.edit {
        putString("quality", video.quality.name)
        putInt("fps", video.fps)
        putInt("speed_up", video.speedUp)
        putBoolean("stabilized", video.stabilized)
        putBoolean("sound", video.sound)
    }

    var lightBeauty: Boolean
        get() = preferences.getBoolean("light_beauty", false)
        set(value) = preferences.edit { putBoolean("light_beauty", value) }

    private fun read(name: String, default: PortraitLook): PortraitLook {
        fun number(key: String, fallback: Float) = preferences.getFloat("$name.$key", fallback)
        fun tint(key: String, fallback: Tint) =
            Tint(preferences.getInt("$name.$key.color", fallback.color), number(key, fallback.amount))
        return PortraitLook(
            backdrop = Backdrop.entries.firstOrNull { it.name == preferences.getString("$name.backdrop", null) } ?: default.backdrop,
            blur = number("blur", default.blur),
            wall = preferences.getInt("$name.wall", default.wall),
            light = PortraitLight.entries.firstOrNull { it.name == preferences.getString("$name.light", null) } ?: default.light,
            lightAmount = number("light_amount", default.lightAmount),
            skin = Skin(
                number("smooth", default.skin.smooth),
                number("bright", default.skin.bright),
                number("even", default.skin.even),
                number("bags", default.skin.bags),
            ),
            makeup = Makeup(
                tint("lips", default.makeup.lips),
                tint("blush", default.makeup.blush),
                tint("shadow", default.makeup.shadow),
                number("liner", default.makeup.liner),
                number("brows", default.makeup.brows),
                number("glow", default.makeup.glow),
            ),
            shape = FaceShape(number("slim", default.shape.slim), number("eyes", default.shape.eyes)),
        )
    }

    private fun SharedPreferences.Editor.write(name: String, look: PortraitLook) {
        putString("$name.backdrop", look.backdrop.name)
        putInt("$name.wall", look.wall)
        putString("$name.light", look.light.name)
        val numbers = mapOf(
            "blur" to look.blur,
            "light_amount" to look.lightAmount,
            "smooth" to look.skin.smooth,
            "bright" to look.skin.bright,
            "even" to look.skin.even,
            "bags" to look.skin.bags,
            "lips" to look.makeup.lips.amount,
            "blush" to look.makeup.blush.amount,
            "shadow" to look.makeup.shadow.amount,
            "liner" to look.makeup.liner,
            "brows" to look.makeup.brows,
            "glow" to look.makeup.glow,
            "slim" to look.shape.slim,
            "eyes" to look.shape.eyes,
        )
        for ((key, value) in numbers) putFloat("$name.$key", value)
        putInt("$name.lips.color", look.makeup.lips.color)
        putInt("$name.blush.color", look.makeup.blush.color)
        putInt("$name.shadow.color", look.makeup.shadow.color)
    }
}
