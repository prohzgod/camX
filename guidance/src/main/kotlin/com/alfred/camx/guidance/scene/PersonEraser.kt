package com.alfred.camx.guidance.scene

import com.alfred.camx.analysis.PersonMask
import com.alfred.camx.analysis.SceneImage
import com.alfred.camx.guidance.Vec

/** Người đang đứng trong cảnh. @param head giữa đầu, tọa độ 0..1 theo từng chiều. */
class PersonInScene(val mask: PersonMask, val head: Vec)

/** @param hidden những ô đã bị tô lại, nên không được dùng làm bằng chứng cho bố cục nào. */
internal class ErasedScene(val image: SceneImage, val hidden: BooleanArray)

/**
 * Xóa người khỏi cảnh bằng cách kéo hai bên nền lại với nhau theo từng hàng.
 *
 * Không cần đẹp, chỉ cần người không để lại đường nét nào: mép quần áo mà lọt vào thì thành đường dẫn giả, còn một
 * cái lỗ trống thì lại tạo ra viền mới.
 */
internal fun SceneImage.without(mask: PersonMask): ErasedScene {
    val margin = width / 60 + 1
    val covered = BooleanArray(width * height) { at -> mask.at((at % width + 0.5f) / width, (at / width + 0.5f) / height) > 0.3f }
    val hidden = BooleanArray(width * height)
    val channels = listOf(red, green, blue).map { it.copyOf() }
    for (y in 0 until height) {
        val row = y * width
        var x = 0
        while (x < width) {
            if (!covered[row + x]) {
                x++
                continue
            }
            var end = x
            // Hai mảng người cách nhau một khe hẹp, như giữa tay và hông, thì coi là một.
            while (end < width && (end until minOf(width, end + 2 * margin + 1)).any { covered[row + it] }) end++
            val left = x - margin - 1
            val right = end + margin
            hidden.fill(true, row + maxOf(0, left + 1), row + minOf(width, right))
            if (left >= 0 || right < width) {
                for (channel in channels) {
                    val from = channel[row + if (left >= 0) left else right]
                    val to = channel[row + if (right < width) right else left]
                    for (at in maxOf(0, left + 1) until minOf(width, right)) {
                        channel[row + at] = from + (to - from) * (at - left) / (right - left)
                    }
                }
            }
            x = maxOf(end, right)
        }
    }
    return ErasedScene(SceneImage(width, height, channels[0], channels[1], channels[2]), hidden)
}
