package com.alfred.camx.pose

import android.content.Context
import androidx.core.content.edit
import com.alfred.camx.guidance.ModelPose

/**
 * Nhớ dáng yêu thích. Chỉ lưu những gì người dùng đổi so với danh sách có sẵn, nên bản app sau thêm dáng
 * yêu thích mới thì chúng vẫn hiện ra, còn dáng đã bỏ thì không tự quay lại.
 */
class FavoritePoses(context: Context) {
    private val preferences = context.getSharedPreferences("favorite_poses", Context.MODE_PRIVATE)

    fun load(library: List<ModelPose>): Set<String> =
        library.filter { it.starter }.mapTo(mutableSetOf()) { it.id } + read(ADDED) - read(REMOVED)

    fun set(id: String, favorite: Boolean) = preferences.edit {
        putStringSet(ADDED, if (favorite) read(ADDED) + id else read(ADDED) - id)
        putStringSet(REMOVED, if (favorite) read(REMOVED) - id else read(REMOVED) + id)
    }

    private fun read(key: String): Set<String> = preferences.getStringSet(key, null).orEmpty()

    private companion object {
        const val ADDED = "added"
        const val REMOVED = "removed"
    }
}
