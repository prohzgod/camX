package com.alfred.camx.analysis

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker

/** Những người tìm thấy trong một ảnh, người to nhất trước. [mask] gộp tất cả lại. */
class People(val landmarks: List<List<PoseLandmark>>, val mask: PersonMask?)

/** Tìm người trong ảnh tĩnh. Tạo, gọi và đóng trên cùng một luồng. */
class PersonFinder(context: Context, maxPeople: Int = 5) : AutoCloseable {
    private val closeUp = CloseUpMask(context)
    private val landmarker = PoseLandmarker.createFromOptions(
        context,
        PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(
                BaseOptions.builder()
                    .setModelAssetBuffer(Models.load(context, Models.POSE))
                    .setDelegate(Delegate.CPU)
                    .build(),
            )
            .setRunningMode(RunningMode.IMAGE)
            .setNumPoses(maxPeople)
            .setOutputSegmentationMasks(true)
            .build(),
    )

    /** @param bitmap người trong ảnh phải đứng thẳng. Khoảng 640 điểm ảnh ở cạnh dài là đủ. */
    fun find(bitmap: Bitmap): People {
        val result = landmarker.detect(BitmapImageBuilder(bitmap).build())
        val masks = result.segmentationMasks().orElse(null).orEmpty().map { it.toMask() }
        val merged = masks.firstOrNull()?.let { first ->
            PersonMask(first.width, first.height, FloatArray(first.values.size) { at -> masks.maxOf { it.values[at] } })
        }
        val people = result.landmarks().map { person ->
            person.map { PoseLandmark(it.x(), it.y(), it.visibility().orElse(0f)) }
        }.sortedByDescending { person -> person.maxOf { it.y } - person.minOf { it.y } }
        return People(people, merged?.let { closeUp.refine(bitmap, it) })
    }

    override fun close() {
        landmarker.close()
        closeUp.close()
    }
}
