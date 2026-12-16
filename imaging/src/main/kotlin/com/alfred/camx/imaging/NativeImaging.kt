package com.alfred.camx.imaging

import android.graphics.Bitmap

/** Các hàm trong rust/crates/imaging-jni. Đổi chữ ký ở đây thì phải đổi cả bên đó. */
internal object NativeImaging {
    init {
        System.loadLibrary("camx_imaging")
    }

    /** LUT RGB của bộ lọc [id], hoặc null nếu tham số sai. [tweaks] theo thứ tự của [LookTweaks.toFloats]. */
    @JvmStatic
    external fun bakeLook(id: String, tweaks: FloatArray, size: Int): ByteArray?

    /** `[lượng hạt, cỡ hạt, quầng sáng]`, hoặc null nếu tham số sai. */
    @JvmStatic
    external fun lookTexture(id: String, tweaks: FloatArray): FloatArray?

    /** LUT đọc từ nội dung tệp `.cube`, hoặc null nếu tệp không hợp lệ. */
    @JvmStatic
    external fun parseCube(file: ByteArray): ByteArray?

    /** Dựng [source] vào [target]. Trả về 0 nếu thành công, hoặc mã lỗi trong [ImagingException.Reason]. */
    @JvmStatic
    external fun render(
        source: Bitmap,
        target: Bitmap,
        geometry: FloatArray,
        adjustments: FloatArray,
        lut: ByteArray?,
        style: FloatArray,
    ): Int
}
