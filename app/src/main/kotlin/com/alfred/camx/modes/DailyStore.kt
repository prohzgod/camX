package com.alfred.camx.modes

import android.content.Context
import android.net.Uri
import androidx.core.content.edit

/** Các ảnh "mỗi ngày một tấm", cũ nhất trước. Chỉ nhớ địa chỉ ảnh, ảnh vẫn nằm trong thư viện. */
class DailyStore(context: Context) {
    private val preferences = context.getSharedPreferences("daily", Context.MODE_PRIVATE)

    fun load(): List<Uri> = preferences.getString(KEY, "").orEmpty().lines().filter { it.isNotBlank() }.map(Uri::parse)

    fun add(photo: Uri): List<Uri> = (load() + photo).also(::write)

    /** Bỏ những ảnh đã bị xóa khỏi máy. */
    fun keep(photos: List<Uri>) = write(photos)

    fun clear() = write(emptyList())

    private fun write(photos: List<Uri>) = preferences.edit { putString(KEY, photos.joinToString("\n")) }

    private companion object {
        const val KEY = "photos"
    }
}
