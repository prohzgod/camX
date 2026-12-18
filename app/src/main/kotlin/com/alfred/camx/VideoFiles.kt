package com.alfred.camx

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.FileDescriptor
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Tạo video mới trong Movies/CamX. App khác chỉ thấy khi đã ghi xong. */
class VideoFiles(context: Context) {
    private val resolver = context.applicationContext.contentResolver

    suspend fun save(write: suspend (FileDescriptor) -> Unit): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "CamX_" + LocalDateTime.now().format(NAME))
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CamX")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = withContext(Dispatchers.IO) { resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) }
            ?: throw IOException("Cannot create a video in the gallery")
        try {
            val file = withContext(Dispatchers.IO) { resolver.openFileDescriptor(uri, "rw") }
                ?: throw IOException("Cannot open $uri")
            file.use { write(it.fileDescriptor) }
            withContext(Dispatchers.IO) {
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            }
            return uri
        } catch (e: Exception) {
            withContext(Dispatchers.IO) { resolver.delete(uri, null, null) }
            throw e
        }
    }

    private companion object {
        val NAME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS")
    }
}
