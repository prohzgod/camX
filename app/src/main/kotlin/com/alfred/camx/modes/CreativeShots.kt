package com.alfred.camx.modes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import com.alfred.camx.PhotoFiles
import com.alfred.camx.VideoFiles
import com.alfred.camx.analysis.PoseLandmark
import com.alfred.camx.analysis.PersonMask
import com.alfred.camx.effects.Cutout
import com.alfred.camx.effects.LiveEffects
import com.alfred.camx.effects.Merge
import com.alfred.camx.effects.VideoWriter
import com.alfred.camx.effects.alignedToEyes
import com.alfred.camx.effects.mergeBurst
import com.alfred.camx.effects.Look
import com.alfred.camx.effects.PhotoStudio
import com.alfred.camx.effects.changes
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Những ảnh đã chụp cho một tấm ghép dở dang. */
data class UnfinishedShot(
    val photos: List<Uri> = emptyList(),
    /** Người trong từng ảnh, để hiện mờ lúc ngắm. */
    val cutouts: List<Cutout> = emptyList(),
)

/** Không thấy ai trong ảnh, mà chế độ này cần có người. */
class NobodyFoundException : Exception()

/** Phần xử lý của các chế độ sáng tạo và chân dung, từ ảnh vừa chụp tới ảnh cuối cùng trong thư viện. */
class CreativeShots(context: Context, private val studio: PhotoStudio) {
    private val files = PhotoFiles(context)

    private suspend fun open(photo: Uri, maxSide: Int = MAX_SIDE) =
        withContext(Dispatchers.IO) { files.open(photo, maxSide = maxSide) }

    private suspend fun save(image: Bitmap, original: Uri?) = withContext(Dispatchers.IO) { files.save(image, original) }

    /** Lưu thêm một bản đã áp [look]. Null nếu trong ảnh không có gì để áp, khi đó ảnh gốc là đủ. */
    suspend fun applyLook(photo: Uri, look: Look): Uri? {
        val image = open(photo)
        val people = studio.look(image, withFaces = look.portrait.touchesFace)
        if (!look.changes(people)) return null
        return save(studio.render(image, people, look), photo)
    }

    /**
     * Cắt người ra khỏi khung hình đang ngắm.
     *
     * @param turn hướng cầm máy. Model cần người đứng thẳng, còn khung ngắm thì luôn theo chiều màn hình.
     */
    suspend fun cutOut(effects: LiveEffects, turn: Int): Cutout {
        val frame = effects.grabFrame() ?: throw IOException("No frame to cut a person from")
        val mask = studio.look(frame.turned(turn), withFaces = false).mask ?: throw NobodyFoundException()
        return Cutout(frame, mask.turned(-turn))
    }

    suspend fun joinClones(photos: List<Uri>): Uri {
        val openers = photos.map { photo -> { files.open(photo, maxSide = JOIN_SIDE) } }
        return save(studio.clones(openers), photos.first())
    }

    suspend fun doubleExposure(person: Uri, scene: Uri): Uri {
        val image = open(person, JOIN_SIDE)
        val mask = studio.look(image, withFaces = false).mask ?: throw NobodyFoundException()
        return save(studio.doubleExposure(image, mask, open(scene, JOIN_SIDE)), scene)
    }

    /** Lấy một loạt khung hình trong lúc người đi ngang qua. @param onFrame phần đã lấy, 0..1. */
    suspend fun trail(effects: LiveEffects, turn: Int, onFrame: (Float) -> Unit): Uri {
        val frames = ArrayList<Bitmap>(TRAIL_FRAMES)
        repeat(TRAIL_FRAMES) { index ->
            effects.grabFrame()?.let(frames::add)
            onFrame((index + 1f) / TRAIL_FRAMES)
            if (index < TRAIL_FRAMES - 1) delay(TRAIL_EVERY_MILLIS)
        }
        if (frames.isEmpty()) throw IOException("No frames for the trail")
        val upright = frames.map { it.turned(turn) }
        if (!studio.look(upright.last(), withFaces = false).hasPerson) throw NobodyFoundException()
        return save(studio.trail(upright), original = null)
    }

    /**
     * Chụp liền [count] tấm vào bộ nhớ.
     *
     * @param onShot phần đã chụp, 0..1.
     */
    suspend fun burst(count: Int, gapMillis: Long, capture: suspend () -> Bitmap, onShot: (Float) -> Unit): List<Bitmap> {
        val frames = ArrayList<Bitmap>(count)
        repeat(count) { index ->
            frames += capture()
            onShot((index + 1f) / count)
            if (index < count - 1) delay(gapMillis)
        }
        return frames
    }

    /** Gộp kiểu trung vị: người đi ngang qua biến mất, cảnh đứng yên còn lại. */
    suspend fun cleanPlate(frames: List<Bitmap>): Uri = save(mergeBurst(frames, Merge.MEDIAN), original = null)

    /** Gộp kiểu trung bình cho ảnh tối đỡ nhiễu. */
    suspend fun night(frames: List<Bitmap>): Uri = save(mergeBurst(frames, Merge.MEAN), original = null)

    suspend fun bestTake(frames: List<Bitmap>): Uri {
        if (studio.faces(frames.first()).isEmpty()) throw NobodyFoundException()
        return save(studio.bestTake(frames), original = null)
    }

    /** Ảnh vừa đủ để hiện mờ trên khung ngắm. */
    suspend fun thumbnail(photo: Uri): Bitmap = open(photo, THUMBNAIL_SIDE)

    /** Ảnh mẫu và dáng của người trong đó, nếu có. */
    suspend fun reference(photo: Uri): Pair<Bitmap, List<PoseLandmark>?> {
        val image = open(photo, REFERENCE_SIDE)
        return image to studio.pose(image)
    }

    /**
     * Ghép các ảnh "mỗi ngày một tấm" thành video, hai mắt luôn ở một chỗ.
     *
     * @return video, và những ảnh còn mở được.
     */
    suspend fun dailyVideo(photos: List<Uri>, videos: VideoFiles, writer: VideoWriter): Pair<Uri, List<Uri>> {
        val usable = photos.filter { runCatching { withContext(Dispatchers.IO) { files.readInfo(it) } }.isSuccess }
        if (usable.isEmpty()) throw IOException("No daily photos left")
        // Ít ảnh thì mỗi ảnh đứng lâu hơn, để video không ngắn tới mức chưa kịp xem.
        val hold = (DAILY_MIN_FRAMES / usable.size).coerceIn(1, DAILY_FPS)
        var current = -1
        var frame: Bitmap? = null
        val video = videos.save { output ->
            writer.write(output, DAILY_WIDTH, DAILY_HEIGHT, DAILY_FPS, usable.size * hold) { index ->
                val photo = index / hold
                if (photo != current) {
                    current = photo
                    frame?.recycle()
                    frame = kotlinx.coroutines.runBlocking {
                        val image = open(usable[photo], DAILY_HEIGHT * 2)
                        val face = studio.faces(image).maxByOrNull { it.x(454) - it.x(234) }
                        alignedToEyes(image, face, DAILY_WIDTH, DAILY_HEIGHT).also { image.recycle() }
                    }
                }
                checkNotNull(frame)
            }
        }
        return video to usable
    }

    suspend fun finishStacking(effects: LiveEffects, turn: Int): Uri {
        val image = effects.finishStacking() ?: throw IOException("Nothing was stacked")
        return save(image.turned(turn), original = null)
    }

    private companion object {
        /** Nhiều GPU không nhận ảnh có cạnh dài hơn 4096. */
        const val MAX_SIDE = 4096

        /** Ghép nhiều ảnh thì mỗi ảnh nhỏ lại một chút cho đủ bộ nhớ. */
        const val JOIN_SIDE = 3200
        const val TRAIL_FRAMES = 8
        const val TRAIL_EVERY_MILLIS = 170L
        const val REFERENCE_SIDE = 1600
        const val THUMBNAIL_SIDE = 1440
        const val DAILY_WIDTH = 720
        const val DAILY_HEIGHT = 960
        const val DAILY_FPS = 8
        const val DAILY_MIN_FRAMES = 40
    }
}

/** Xoay thuận chiều kim đồng hồ, bội của 90 độ. */
private fun Bitmap.turned(degrees: Int): Bitmap {
    if (degrees.mod(360) == 0) return this
    return Bitmap.createBitmap(this, 0, 0, width, height, Matrix().apply { setRotate(degrees.toFloat()) }, false)
}

private fun PersonMask.turned(degrees: Int): PersonMask {
    if (degrees.mod(360) == 0) return this
    val bytes = toBytes(degrees, mirrored = false)
    return PersonMask(bytes.width, bytes.height, FloatArray(bytes.width * bytes.height) { (bytes.bytes.get(it).toInt() and 0xFF) / 255f })
}
