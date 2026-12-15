package com.alfred.camx.camera

import androidx.camera.core.CameraSelector

enum class Lens(internal val selector: CameraSelector) {
    BACK(CameraSelector.DEFAULT_BACK_CAMERA),
    FRONT(CameraSelector.DEFAULT_FRONT_CAMERA),
}
