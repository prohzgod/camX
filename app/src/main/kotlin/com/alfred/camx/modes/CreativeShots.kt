package com.alfred.camx.modes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import com.alfred.camx.PhotoFiles
import com.alfred.camx.analysis.PersonMask
import com.alfred.camx.effects.Cutout
import com.alfred.camx.effects.LiveEffects
import com.alfred.camx.effects.Look
import com.alfred.camx.effects.PhotoStudio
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
        val useless = (look.needsMask && !people.hasPerson) && !people.hasFace
        if (useless) return null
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
