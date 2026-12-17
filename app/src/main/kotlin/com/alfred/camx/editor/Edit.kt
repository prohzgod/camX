package com.alfred.camx.editor

import com.alfred.camx.effects.PortraitLook
import com.alfred.camx.imaging.Adjustments
import com.alfred.camx.imaging.Geometry
import com.alfred.camx.imaging.LookTweaks
import com.alfred.camx.stamp.ShotInfo
import com.alfred.camx.stamp.Stamp

/** Mọi chỉnh sửa trên một tấm ảnh. Ảnh gốc không bao giờ bị đụng tới. */
data class Edit(
    val geometry: Geometry = Geometry(),
    val adjustments: Adjustments = Adjustments(),
    /** Id của [BuiltInLook] hoặc [CustomLook]. Null là không dùng bộ lọc. */
    val lookId: String? = null,
    val lookAmount: Float = 1f,
    val tweaks: LookTweaks = LookTweaks(),
    /** Phông, da và trang điểm. Áp trước mọi thứ khác, như thể ảnh được chụp ra đã vậy. */
    val portrait: PortraitLook = PortraitLook(),
    val stamp: Stamp = Stamp(),
    val info: ShotInfo = ShotInfo(),
)

/** Các bước chỉnh để hoàn tác. Bất biến: mỗi thao tác trả về một bản mới. */
data class History(
    val current: Edit,
    private val past: List<Edit> = emptyList(),
    private val future: List<Edit> = emptyList(),
) {
    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()

    /** Ghi thêm một bước. Không đổi gì thì không ghi. */
    fun record(edit: Edit): History =
        if (edit == current) this else History(edit, (past + current).takeLast(MAX_STEPS))

    fun undo(): History =
        if (canUndo) History(past.last(), past.dropLast(1), listOf(current) + future) else this

    fun redo(): History = if (canRedo) History(future.first(), past + current, future.drop(1)) else this

    private companion object {
        const val MAX_STEPS = 60
    }
}
