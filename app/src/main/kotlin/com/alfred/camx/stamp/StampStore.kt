package com.alfred.camx.stamp

import android.content.Context
import androidx.core.content.edit

/** Nhớ kiểu dấu và chữ riêng dùng gần nhất, để lần sau và lúc chụp dùng lại. */
class StampStore(context: Context) {
    private val preferences = context.getSharedPreferences("stamp", Context.MODE_PRIVATE)

    fun load(): Stamp {
        val defaults = Stamp(style = StampStyle.STRIP)
        fun <T : Enum<T>> pick(key: String, entries: List<T>, default: T): T =
            entries.firstOrNull { it.name == preferences.getString(key, null) } ?: default
        val names = preferences.getStringSet(FIELDS, null)
        return Stamp(
            style = pick(STYLE, StampStyle.entries, defaults.style),
            fields = names?.let { saved -> StampField.entries.filterTo(mutableSetOf()) { it.name in saved } }
                ?: defaults.fields,
            paper = pick(PAPER, StampPaper.entries, defaults.paper),
            align = pick(ALIGN, StampAlign.entries, defaults.align),
            size = preferences.getFloat(SIZE, defaults.size).coerceIn(Stamp.SIZES),
            opacity = preferences.getFloat(OPACITY, defaults.opacity).coerceIn(Stamp.OPACITIES),
            dateStyle = pick(DATE_STYLE, DateStyle.entries, defaults.dateStyle),
        )
    }

    fun loadText(): String = preferences.getString(TEXT, null).orEmpty()

    /** Bỏ qua khi đang tắt dấu: kiểu cần nhớ là kiểu cuối cùng thật sự được dùng. */
    fun save(stamp: Stamp, text: String) {
        if (stamp.style == StampStyle.NONE) return
        preferences.edit {
            putString(STYLE, stamp.style.name)
            putStringSet(FIELDS, stamp.fields.mapTo(mutableSetOf()) { it.name })
            putString(PAPER, stamp.paper.name)
            putString(ALIGN, stamp.align.name)
            putFloat(SIZE, stamp.size)
            putFloat(OPACITY, stamp.opacity)
            putString(DATE_STYLE, stamp.dateStyle.name)
            putString(TEXT, text)
        }
    }

    private companion object {
        const val STYLE = "style"
        const val FIELDS = "fields"
        const val PAPER = "paper"
        const val ALIGN = "align"
        const val SIZE = "size"
        const val OPACITY = "opacity"
        const val DATE_STYLE = "date_style"
        const val TEXT = "text"
    }
}
