package com.alfred.camx.analysis

import android.content.Context
import android.os.SharedMemory
import java.nio.ByteBuffer
import java.nio.channels.Channels

/**
 * Model nhận diện dáng, đọc vào bộ nhớ một lần rồi dùng chung cho tới khi app tắt.
 *
 * Không đưa đường dẫn cho MediaPipe tự mở, vì mỗi lần mở nó ghi đè file trong cache. Nếu lúc đó một model khác còn
 * đang đọc chính file đó thì cả app bị văng (SIGBUS). MediaPipe cũng không chép lại bộ nhớ này, nên không được giải phóng.
 */
internal object PoseModel {
    private const val ASSET = "pose_landmarker_lite.task"
    private var loaded: ByteBuffer? = null

    @Synchronized
    fun load(context: Context): ByteBuffer = loaded ?: read(context).also { loaded = it }

    /** SharedMemory luôn bắt đầu ở đầu trang bộ nhớ, đúng như khi ánh xạ từ file. Bộ nhớ trực tiếp thì không chắc. */
    private fun read(context: Context): ByteBuffer = context.assets.openFd(ASSET).use { asset ->
        val size = Math.toIntExact(asset.length)
        SharedMemory.create("pose-model", size).use { memory ->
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
