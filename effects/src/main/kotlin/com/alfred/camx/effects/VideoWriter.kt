package com.alfred.camx.effects

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.FileDescriptor
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/** Ghép một loạt ảnh thành video MP4 không tiếng, bằng bộ mã hóa phần cứng của máy. */
class VideoWriter(context: Context) {
    private val context = context.applicationContext

    /**
     * @param width, height nên là bội của 16, vài bộ mã hóa không nhận cỡ khác.
     * @param frame ảnh của khung thứ i. Cỡ khác video thì bị kéo cho vừa. Ảnh trả về có thể bị giải phóng ngay sau đó.
     */
    suspend fun write(
        output: FileDescriptor,
        width: Int,
        height: Int,
        fps: Int,
        frames: Int,
        frame: (Int) -> Bitmap,
    ) {
        val executor = Executors.newSingleThreadExecutor { Thread(it, "video-writer") }
        try {
            withContext(executor.asCoroutineDispatcher()) { encode(output, width, height, fps, frames, frame) }
        } finally {
            executor.shutdown()
        }
    }

    private fun encode(output: FileDescriptor, width: Int, height: Int, fps: Int, frames: Int, frame: (Int) -> Bitmap) {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, (width * height * 8).coerceAtMost(20_000_000))
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(output, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var egl: Egl? = null
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = codec.createInputSurface()
            codec.start()
            val context = Egl().also { egl = it }
            val window = context.windowFor(surface)
            val gl = Gl(this.context)
            val drain = Drain(codec, muxer)
            for (i in 0 until frames) {
                check(context.drawOn(window)) { "Cannot draw video frame $i" }
                val texture = gl.upload(frame(i))
                gl.drawToWindow(texture, width, height, FLIP)
                gl.delete(texture)
                context.show(window, i * 1_000_000_000L / fps)
                drain.run(end = false)
            }
            codec.signalEndOfInputStream()
            drain.run(end = true)
            context.rest()
            context.release(window)
            surface.release()
        } finally {
            runCatching { codec.stop() }
            codec.release()
            runCatching { muxer.release() }
            egl?.close()
        }
    }

    private class Drain(private val codec: MediaCodec, private val muxer: MediaMuxer) {
        private val info = MediaCodec.BufferInfo()
        private var track = -1

        fun run(end: Boolean) {
            while (true) {
                val index = codec.dequeueOutputBuffer(info, if (end) 10_000 else 0)
                when {
                    index == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!end) return
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                    }
                    index >= 0 -> {
                        val buffer = checkNotNull(codec.getOutputBuffer(index))
                        val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (!config && info.size > 0 && track >= 0) muxer.writeSampleData(track, buffer, info)
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            if (track >= 0) muxer.stop()
                            return
                        }
                    }
                }
            }
        }
    }

    private companion object {
        val FLIP = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f)
    }
}
