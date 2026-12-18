plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.alfred.camx"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = "com.alfred.camx"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 12
        versionName = "1.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Bài nào treo thì báo hỏng kèm chỗ đang đứng, thay vì giữ máy ảo tới hết giờ.
        testInstrumentationRunnerArguments["timeout_msec"] = "120000"
        // Khớp với các ABI mà lõi Rust được build, để máy 32-bit không cài nhầm bản thiếu thư viện.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }
    signingConfigs {
        // Khóa công khai, chỉ để bản cài thử sau đè được lên bản trước. Bản lên Google Play phải
        // ký bằng khóa riêng, không nằm trong repo.
        create("trial") {
            storeFile = rootProject.file("signing/trial.keystore")
            storePassword = "android"
            keyAlias = "trial"
            keyPassword = "android"
        }
    }
    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("trial")
        }
        release {
            signingConfig = signingConfigs.getByName("trial")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    bundle {
        // Ngôn ngữ chọn trong app có thể khác ngôn ngữ máy, nên bản cài phải có đủ cả hai.
        language { enableSplit = false }
    }
    androidResources {
        // Để MediaPipe đọc thẳng model từ APK, không phải giải nén ra bộ nhớ.
        noCompress += listOf("task", "tflite")
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":analysis"))
    implementation(project(":camera"))
    implementation(project(":effects"))
    implementation(project(":guidance"))
    implementation(project(":imaging"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.camera.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.runner)
}
