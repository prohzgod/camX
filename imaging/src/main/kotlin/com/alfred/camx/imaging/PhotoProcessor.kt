package com.alfred.camx.imaging

import android.graphics.Bitmap

/**
 * Hậu kỳ ảnh bằng lõi Rust. Ảnh gốc luôn giữ nguyên.
 *
 * Mọi hàm chạy ngay trên luồng gọi và có thể mất vài trăm mili giây với ảnh lớn, nên không gọi từ
 * main thread.
 */
object PhotoProcessor {
    /** Cỡ bảng màu khi xuất ảnh. */
    const val FULL_LUT = 33

    /** Cỡ bảng màu khi đang kéo thanh chỉnh hoặc làm ảnh thu nhỏ: dựng nhanh gấp 7 lần. */
    const val FAST_LUT = 17

    fun bakeLook(id: String, tweaks: LookTweaks = LookTweaks(), size: Int = FULL_LUT): Lut =
        Lut(NativeImaging.bakeLook(id, tweaks.toFloats(), size) ?: throw invalidParameter())

    fun lookTexture(id: String, tweaks: LookTweaks = LookTweaks()): LookTexture {
        val values = NativeImaging.lookTexture(id, tweaks.toFloats()) ?: throw invalidParameter()
        return LookTexture(values[0], values[1], values[2])
    }

    /** Đọc tệp `.cube`. Trả về null nếu tệp không phải LUT 3D hợp lệ. */
    fun parseCube(file: ByteArray): Lut? = NativeImaging.parseCube(file)?.let(::Lut)

    /**
     * Dựng [source] vào [target]. Cỡ ảnh xuất do [target] quyết định, xem [Geometry.outputSize].
     *
     * Không luồng nào khác được đụng vào hai Bitmap này cho tới khi hàm trả về.
     *
     * @param amount độ đậm của bộ lọc, 0..1.
     */
    fun render(
        source: Bitmap,
        target: Bitmap,
        geometry: Geometry = Geometry(),
        adjustments: Adjustments = Adjustments(),
        lut: Lut? = null,
        texture: LookTexture = LookTexture(),
        amount: Float = 1f,
    ) {
        val style = floatArrayOf(amount, texture.grain, texture.grainSize, texture.halation)
        checkNativeResult(
            NativeImaging.render(source, target, geometry.toFloats(), adjustments.toFloats(), lut?.bytes, style),
        )
    }

    private fun invalidParameter() = ImagingException(ImagingException.Reason.INVALID_PARAMETER)
}
