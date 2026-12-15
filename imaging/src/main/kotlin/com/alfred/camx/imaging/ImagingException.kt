package com.alfred.camx.imaging

class ImagingException internal constructor(val reason: Reason) :
    RuntimeException("Native imaging failed: $reason") {

    /** Giữ khớp với các hằng ERR_* trong rust/crates/imaging-jni/src/android.rs. */
    enum class Reason(internal val code: Int) {
        UNSUPPORTED_BITMAP(1),
        INVALID_LAYOUT(2),
        INVALID_PARAMETER(3),
        NATIVE_PANIC(4),
        UNKNOWN(-1),
    }
}

internal fun checkNativeResult(code: Int) {
    if (code == 0) return
    val reason = ImagingException.Reason.entries.firstOrNull { it.code == code }
    throw ImagingException(reason ?: ImagingException.Reason.UNKNOWN)
}
