package com.alfred.camx.analysis

import android.content.Context
import android.os.SharedMemory
import java.nio.ByteBuffer
import java.nio.channels.Channels

/**
 * Các model, mỗi cái đọc vào bộ nhớ một lần rồi dùng chung cho tới khi app tắt.
 *
 * Không đưa đường dẫn cho MediaPipe tự mở, vì mỗi lần mở nó ghi đè file trong cache. Nếu lúc đó một model khác còn
 * đang đọc chính file đó thì cả app bị văng (SIGBUS). MediaPipe cũng không chép lại bộ nhớ này, nên không được giải phóng.
 */
internal object Models {
    const val POSE = "pose_landmarker_lite.task"
    const val FACE = "face_landmarker.task"
    const val SELFIE = "selfie_segmentation.tflite"
    private val loaded = HashMap<String, ByteBuffer>()

    @Synchronized
    fun load(context: Context, asset: String): ByteBuffer = loaded.getOrPut(asset) { read(context, asset) }

    /** SharedMemory luôn bắt đầu ở đầu trang bộ nhớ, đúng như khi ánh xạ từ file. Bộ nhớ trực tiếp thì không chắc. */
    private fun read(context: Context, name: String): ByteBuffer = context.assets.openFd(name).use { asset ->
        val size = Math.toIntExact(asset.length)
        SharedMemory.create(name, size).use { memory ->
            val buffer = memory.mapReadWrite()
            asset.createInputStream().use { input ->
                val channel = Channels.newChannel(input)
                while (buffer.hasRemaining()) check(channel.read(buffer) >= 0) { "Model is cut short at ${buffer.position()} of $size" }
            }
            buffer.rewind()
            buffer
        }
    }
}
