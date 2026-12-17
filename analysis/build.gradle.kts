import com.android.build.api.variant.DeviceTest
import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.alfred.camx.analysis"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    androidResources {
        noCompress += listOf("task", "tflite")
    }
}

dependencies {
    api(libs.androidx.camera.core)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.mediapipe.tasks.vision)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
}

/** Tải một file về thư mục assets được sinh ra, từ chối nếu sai mã SHA-256. */
@CacheableTask
abstract class VerifiedDownload : DefaultTask() {
    @get:Input
    abstract val url: Property<String>

    @get:Input
    abstract val sha256: Property<String>

    @get:Input
    abstract val fileName: Property<String>

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun download() {
        val bytes = URI(url.get()).toURL().openStream().use { it.readBytes() }
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        check(actual == sha256.get()) { "${fileName.get()}: SHA-256 là $actual, cần ${sha256.get()}" }
        outputDirectory.file(fileName).get().asFile.writeBytes(bytes)
    }
}

androidComponents {
    onVariants { variant ->
        val suffix = variant.name.replaceFirstChar(Char::uppercase)
        // Model của Google, giấy phép Apache 2.0.
        val model = tasks.register<VerifiedDownload>("downloadPoseModel$suffix") {
            url = "https://huggingface.co/litert-community/MediaPipe-PoseLandmarker-Lite/resolve/" +
                "105f65fd3484e46a25fe517a3722932d4392083c/pose_landmarker_lite.task"
            sha256 = "59929e1d1ee95287735ddd833b19cf4ac46d29bc7afddbbf6753c459690d574a"
            fileName = "pose_landmarker_lite.task"
        }
        variant.sources.assets?.addGeneratedSourceDirectory(model, VerifiedDownload::outputDirectory)

        // 478 điểm trên mặt, để làm đẹp và trang điểm. Cũng của Google, giấy phép Apache 2.0.
        val faceModel = tasks.register<VerifiedDownload>("downloadFaceModel$suffix") {
            url = "https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task"
            sha256 = "64184e229b263107bc2b804c6625db1341ff2bb731874b0bcc2fe6544e0bc9ff"
            fileName = "face_landmarker.task"
        }
        variant.sources.assets?.addGeneratedSourceDirectory(faceModel, VerifiedDownload::outputDirectory)

        // Tách người ở gần máy, dùng để sửa mép quanh đầu khi chụp cận. Cũng của Google, giấy phép Apache 2.0.
        val selfieModel = tasks.register<VerifiedDownload>("downloadSelfieModel$suffix") {
            url = "https://storage.googleapis.com/mediapipe-assets/selfie_segmentation.tflite?generation=1683332563830600"
            sha256 = "9ee168ec7c8f2a16c56fe8e1cfbc514974cbbb7e434051b455635f1bd1462f5c"
            fileName = "selfie_segmentation.tflite"
        }
        variant.sources.assets?.addGeneratedSourceDirectory(selfieModel, VerifiedDownload::outputDirectory)

        // Ảnh mẫu trong bộ test của MediaPipe, chỉ nằm trong APK test.
        variant.nestedComponents.filterIsInstance<DeviceTest>().forEach { test ->
            val photo = tasks.register<VerifiedDownload>("downloadPosePhoto${test.name.replaceFirstChar(Char::uppercase)}") {
                url = "https://storage.googleapis.com/mediapipe-assets/tasks/testdata/vision/pose.jpg" +
                    "?generation=1782185208547605"
                sha256 = "c8a830ed683c0276d713dd5aeda28f415f10cd6291972084a40d0d8b934ed62b"
                fileName = "pose.jpg"
            }
            test.sources.assets?.addGeneratedSourceDirectory(photo, VerifiedDownload::outputDirectory)
        }
    }
}
