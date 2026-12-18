package com.alfred.camx.effects

import android.graphics.Bitmap
import com.alfred.camx.analysis.PersonMask

/** Cộng dồn các khung hình như phơi sáng lâu. */
enum class Stacking {
    /** Giữ điểm sáng nhất: đèn thành vệt, phần còn lại không bị cháy. */
    LIGHT_TRAILS,

    /** Lấy trung bình: nước và mây mịn như lụa, người đi ngang biến mất. */
    SMOOTH_WATER,
}

/** Người cắt ra từ một ảnh đã chụp. */
class Cutout(val photo: Bitmap, val mask: PersonMask)

/** Những gì phải làm với từng khung hình lúc ngắm và quay. */
data class LiveSettings(
    val look: Look = Look(),
    val framing: Framing = Framing.WIDE,
    /** Viền đỏ ở chỗ nét. Chỉ hiện trên màn hình. */
    val focusPeaking: Boolean = false,
    /** Sọc chéo ở chỗ cháy sáng. Chỉ hiện trên màn hình. */
    val zebra: Boolean = false,
    /** Hiện mờ những người đã chụp, để biết chỗ nào còn trống. */
    val ghosts: List<Cutout> = emptyList(),
    /** Khung hình chỉ hiện bên trong bóng người này. */
    val silhouette: Cutout? = null,
    /** Tìm mặt cả khi không vẽ gì lên mặt, để biết có ai đang nhắm mắt. */
    val watchEyes: Boolean = false,
    /** Luôn gửi khung hình cho bộ phân tích dáng, kể cả khi hiệu ứng không cần tới người. */
    val analyzes: Boolean = false,
    /** Cạnh ngắn lớn nhất của khung hình khi xử lý. */
    val maxShortSide: Int = 1080,
) {
    internal val needsPerson: Boolean get() = look.needsMask || framing != Framing.WIDE || look.filter == Filter.MINIATURE

    /** Không có gì để làm thì nên bỏ hẳn bước này ra khỏi camera cho nhẹ máy. */
    val isOff: Boolean
        get() = look.isOff && framing == Framing.WIDE && !focusPeaking && !zebra && ghosts.isEmpty() && silhouette == null
}
