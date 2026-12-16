package com.alfred.camx.editor

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.alfred.camx.CamXTheme
import com.alfred.camx.CameraSettingsStore
import com.alfred.camx.LocalizedActivity

/** Chỉnh ảnh trong `intent.data`. Không có ảnh thì mở bảng chọn ảnh. */
class EditorActivity : LocalizedActivity() {
    private val viewModel: EditorViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val photo = intent.data
        val state = viewModel.state.value
        // Màn hình bị dựng lại thì view model vẫn còn giữ ảnh, không mở lại để khỏi mất chỉnh sửa.
        if (photo != null && !state.hasPhoto && !state.loading) viewModel.open(photo)
        val theme = CameraSettingsStore(this).load().theme
        setContent {
            CamXTheme(theme) {
                EditorScreen(viewModel, pickPhotoFirst = photo == null && savedInstanceState == null, onClose = ::finish)
            }
        }
    }
}
