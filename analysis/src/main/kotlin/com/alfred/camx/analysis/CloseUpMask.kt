package com.alfred.camx.analysis

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter
import kotlin.math.sqrt

/**
 * Sửa mép mặt nạ khi người ở gần máy. Model nhận diện dáng hay lấy thừa một mảng nền quanh đầu lúc chụp cận, còn model
 * selfie thì đúng ở đó nhưng lại hỏng khi người đứng xa. Vì vậy chỉ ghép hai kết quả khi người chiếm phần lớn khung hình.
 *
 * Mọi lời gọi phải trên cùng một luồng, trừ [close].
 */
internal class CloseUpMask(private val context: Context) : AutoCloseable {
    private var segmenter: ImageSegmenter? = null
    private var closed = false

    /** @param bitmap ảnh mà [mask] được tính ra, cùng chiều. Trả về chính [mask] nếu người ở xa. */
    @Synchronized
    fun refine(bitmap: Bitmap, mask: PersonMask): PersonMask {
        if (closed || mask.coverage() < CLOSE_UP) return mask
        val segmenter = segmenter ?: open().also { segmenter = it }
        val near = segmenter.segment(BitmapImageBuilder(bitmap).build())
            .confidenceMasks().orElse(null)?.lastOrNull()?.toMask() ?: return mask
        return combine(mask, near)
    }

    private fun open(): ImageSegmenter = ImageSegmenter.createFromOptions(
        context,
        ImageSegmenter.ImageSegmenterOptions.builder()
            .setBaseOptions(
                BaseOptions.builder()
                    .setModelAssetBuffer(Models.load(context, Models.SELFIE))
                    .setDelegate(Delegate.CPU)
                    .build(),
            )
            .setRunningMode(RunningMode.IMAGE)
            .setOutputConfidenceMasks(true)
            .setOutputCategoryMask(false)
            .build(),
    )

    @Synchronized
    override fun close() {
        closed = true
        segmenter?.close()
        segmenter = null
    }

    internal companion object {
        /** Người chiếm hơn chừng này phần khung hình là chụp cận. Đứng thấy cả người chỉ chiếm khoảng một phần mười. */
        const val CLOSE_UP = 0.2f
    }
}

internal fun PersonMask.coverage(): Float = values.count { it > 0.5f }.toFloat() / values.size

/** Chỗ nào cả hai cùng cho là người mới chắc chắn là người. */
internal fun combine(first: PersonMask, second: PersonMask): PersonMask {
    val sameShape = first.width == second.width && first.height == second.height
    return PersonMask(
        first.width,
        first.height,
        FloatArray(first.values.size) { at ->
            val other = if (sameShape) second.values[at] else {
                second.at((at % first.width + 0.5f) / first.width, (at / first.width + 0.5f) / first.height)
            }
            sqrt((first.values[at] * other).coerceIn(0f, 1f))
        },
    )
}
