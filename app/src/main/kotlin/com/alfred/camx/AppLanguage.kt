package com.alfred.camx

import android.content.Context
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import java.util.Locale

/** Ngôn ngữ của app, không theo ngôn ngữ máy. Tên viết bằng chính ngôn ngữ đó để ai cũng tìm được. */
enum class AppLanguage(val tag: String, val label: String) {
    VIETNAMESE("vi", "Tiếng Việt"),
    ENGLISH("en", "English"),
    ;

    val locale: Locale get() = Locale.forLanguageTag(tag)
}

/** Màn hình hiện theo [AppLanguage] đã chọn. Đổi ngôn ngữ xong phải gọi `recreate()`. */
abstract class LocalizedActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        val language = CameraSettingsStore(newBase).load().language
        applyOverrideConfiguration(
            Configuration().apply {
                // 0 nghĩa là không ghi đè, nếu không app sẽ bỏ qua cỡ chữ người dùng đặt trong máy.
                fontScale = 0f
                setLocale(language.locale)
            },
        )
    }
}
