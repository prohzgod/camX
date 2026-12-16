package com.alfred.camx.stamp

import android.content.Context
import android.net.Uri
import com.alfred.camx.PhotoFiles
import java.io.IOException

/** Lưu thêm bản có dấu ngay sau khi chụp. Ảnh gốc giữ nguyên. */
class StampedCopy(context: Context) {
    private val files = PhotoFiles(context)
    private val store = StampStore(context)
    private val renderer by lazy { StampRenderer(context) }

    /** Chậm, không gọi từ main thread, và mỗi lúc chỉ một luồng được gọi. */
    @Throws(IOException::class)
    fun save(photo: Uri) {
        val stamp = store.load()
        val info = files.readInfo(photo).copy(text = store.loadText())
        val image = files.open(photo)
        try {
            val stamped = renderer.draw(image, stamp, info)
            try {
                files.save(stamped, photo)
            } finally {
                stamped.recycle()
            }
        } finally {
            image.recycle()
        }
    }
}
