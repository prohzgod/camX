package com.alfred.camx.imaging

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Hậu kỳ ảnh bằng lõi Rust. Luôn trả về ảnh mới, ảnh gốc giữ nguyên. */
object PhotoProcessor {
    /** Chỉnh sáng theo EV: +1 gấp đôi lượng sáng, -1 giảm một nửa. */
    suspend fun adjustExposure(source: Bitmap, ev: Float): Bitmap = withContext(Dispatchers.Default) {
        val result = checkNotNull(source.copy(Bitmap.Config.ARGB_8888, true)) { "Cannot copy bitmap" }
        checkNativeResult(NativeImaging.adjustExposure(result, ev))
        result
    }
}
