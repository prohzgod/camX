import com.android.build.api.variant.DeviceTest
import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.alfred.camx.effects"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testInstrumentationRunnerArguments["timeout_msec"] = "120000"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    androidResources {
        // APK test của module này chứa luôn các model, mà model nén lại thì không mở thẳng được.
        noCompress += listOf("task", "tflite")
    }
}

dependencies {
    api(project(":analysis"))
    api(libs.androidx.camera.core)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)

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
        // Ảnh mẫu trong bộ test của MediaPipe, chỉ nằm trong APK test.
        variant.nestedComponents.filterIsInstance<DeviceTest>().forEach { test ->
            val photo = tasks.register<VerifiedDownload>("downloadPhoto${test.name.replaceFirstChar(Char::uppercase)}") {
                url = "https://storage.googleapis.com/mediapipe-assets/tasks/testdata/vision/pose.jpg" +
                    "?generation=1782185208547605"
                sha256 = "c8a830ed683c0276d713dd5aeda28f415f10cd6291972084a40d0d8b934ed62b"
                fileName = "pose.jpg"
            }
            test.sources.assets?.addGeneratedSourceDirectory(photo, VerifiedDownload::outputDirectory)
            val face = tasks.register<VerifiedDownload>("downloadFace${test.name.replaceFirstChar(Char::uppercase)}") {
                url = "https://storage.googleapis.com/mediapipe-assets/portrait.jpg?generation=1674261630039907"
                sha256 = "a6f11efaa834706db23f275b6115058fa87fc7f14362681e6abe14e82749de3e"
                fileName = "portrait.jpg"
            }
            test.sources.assets?.addGeneratedSourceDirectory(face, VerifiedDownload::outputDirectory)
        }
    }
}
