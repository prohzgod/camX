package com.alfred.camx

import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val viewModel: CameraViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            // Trạng thái camera đổi liên tục, còn ở đây chỉ cần dựng lại khi đổi chủ đề.
            val theme by remember { derivedStateOf { state.settings.theme } }
            LaunchedEffect(theme) { styleSystemBars(theme) }
            CompositionLocalProvider(LocalAppTheme provides theme) {
                MaterialTheme(colorScheme = theme.colorScheme) {
                    CameraPermissionGate { CameraScreen(viewModel) }
                }
            }
        }
    }

    private fun styleSystemBars(theme: AppTheme) {
        val bars = if (theme.isLight) {
            SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        } else {
            SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!isShutterKey(keyCode)) return super.onKeyDown(keyCode, event)
        // Giữ phím lâu thì hệ thống lặp lại sự kiện, chỉ tính lần đầu.
        if (event.repeatCount == 0) viewModel.onShutter()
        return true
    }

    /** Nuốt luôn lúc nhả phím, nếu không hệ thống vẫn kêu tiếng chỉnh âm lượng. */
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = isShutterKey(keyCode) || super.onKeyUp(keyCode, event)

    private fun isShutterKey(keyCode: Int): Boolean {
        val state = viewModel.state.value
        return state.ready && state.settings.volumeShutter &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
    }
}
