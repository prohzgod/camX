package com.alfred.camx.analysis

import android.content.Context
import androidx.core.content.edit

/**
 * Nhớ máy này có chạy được model trên GPU không.
 *
 * Driver lỗi có thể làm văng cả app ngay trong mã native, không bắt được bằng try/catch. Vì vậy mỗi
 * lần thử GPU được ghi lại trước, và chỉ xóa khi có kết quả đầu tiên. Cập nhật app thì thử lại từ đầu.
 */
internal class GpuHealth(context: Context) {
    private val preferences = context.getSharedPreferences("gpu_health", Context.MODE_PRIVATE)
    private val installId = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime

    private val failures: Int
        get() = if (preferences.getLong(KEY_INSTALL, 0) == installId) preferences.getInt(KEY_FAILURES, 0) else 0

    val usable: Boolean get() = failures < MAX_FAILURES

    /** Gọi ngay trước khi mở GPU. Ghi đồng bộ, vì app có thể văng ở dòng kế tiếp. */
    fun onAttempt() = save(failures + 1)

    fun onSuccess() = save(0)

    fun onFailure() = save(MAX_FAILURES)

    private fun save(failures: Int) = preferences.edit(commit = true) {
        putLong(KEY_INSTALL, installId)
        putInt(KEY_FAILURES, failures)
    }

    private companion object {
        const val KEY_INSTALL = "install"
        const val KEY_FAILURES = "failures"

        /** Cho phép một lần hỏng, vì người dùng có thể tắt app đúng lúc model đang mở. */
        const val MAX_FAILURES = 2
    }
}
