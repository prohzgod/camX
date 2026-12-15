plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    // Không áp dụng vào module nào: AGP 9 tự biên dịch Kotlin, dòng này chỉ để chốt phiên bản.
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
