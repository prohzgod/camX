package com.alfred.camx.editor

import android.graphics.Bitmap
import com.alfred.camx.effects.Look
import com.alfred.camx.effects.PhotoStudio
import com.alfred.camx.effects.PortraitLook
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Làm đẹp và xóa phông cho ảnh đang chỉnh. Giữ lại bản gần nhất, vì đổi bộ lọc màu thì phần này không đổi. */
class PortraitLayer(private val studio: PhotoStudio) {
    private val mutex = Mutex()
    private var key: Pair<Bitmap, PortraitLook>? = null
    private var result: Bitmap? = null

    /**
     * @param source một trong các bản của [photo], cỡ nào cũng được vì vị trí người tính theo tỉ lệ.
     * @param keep false với bản đủ cỡ, để không giữ nó trong bộ nhớ.
     */
    suspend fun apply(photo: LoadedPhoto, source: Bitmap, portrait: PortraitLook, keep: Boolean = true): Bitmap {
        if (portrait.isOff) return source
        return mutex.withLock {
            if (key == source to portrait) result?.let { return@withLock it }
            val people = photo.people ?: studio.look(photo.preview).also { photo.people = it }
            val image = studio.render(source, people, Look(portrait))
            if (keep) {
                key = source to portrait
                result = image
            }
            image
        }
    }
}
