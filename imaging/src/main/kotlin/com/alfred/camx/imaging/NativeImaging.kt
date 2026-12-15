package com.alfred.camx.imaging

import android.graphics.Bitmap

internal object NativeImaging {
    init {
        System.loadLibrary("camx_imaging")
    }

    /** Sửa trực tiếp [bitmap]. Trả về 0 nếu thành công, hoặc mã lỗi trong [ImagingException.Reason]. */
    @JvmStatic
    external fun adjustExposure(bitmap: Bitmap, ev: Float): Int
}
