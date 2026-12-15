import javax.inject.Inject

plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.alfred.camx.imaging"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.kotlinx.coroutines.android)

    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
}

/** Build lõi hậu kỳ trong `rust/` thành thư viện .so cho từng ABI. */
abstract class CargoNdkBuild : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Input
    abstract val abis: ListProperty<String>

    @get:Input
    abstract val minSdk: Property<String>

    @get:Input
    abstract val ndkVersion: Property<String>

    @get:Internal
    abstract val ndkDirectory: DirectoryProperty

    @get:Internal
    abstract val workspace: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:Inject
    abstract val execOperations: ExecOperations

    @get:Inject
    abstract val fileOperations: FileSystemOperations

    @TaskAction
    fun build() {
        fileOperations.delete { delete(outputDirectory) }
        val cargoBin = File(System.getProperty("user.home"), ".cargo/bin")
        // Android Studio mở từ Dock hoặc Start Menu thường không thấy ~/.cargo/bin trong PATH.
        val cargo = listOf("cargo", "cargo.exe").map(cargoBin::resolve).firstOrNull(File::exists)
        execOperations.exec {
            workingDir(workspace)
            environment("ANDROID_NDK_HOME", ndkDirectory.get().asFile.path)
            environment("PATH", listOfNotNull(cargoBin.path, System.getenv("PATH")).joinToString(File.pathSeparator))
            commandLine(
                listOf(cargo?.path ?: "cargo", "ndk") +
                    abis.get().flatMap { listOf("--target", it) } +
                    listOf("--platform", minSdk.get(), "--output-dir", outputDirectory.get().asFile.path) +
                    listOf("build", "--release", "--locked", "--package", "imaging-jni"),
            )
        }
    }
}

androidComponents {
    onVariants { variant ->
        val rustWorkspace = rootProject.layout.projectDirectory.dir("rust")
        val cargoBuild = tasks.register<CargoNdkBuild>(
            "cargoNdkBuild${variant.name.replaceFirstChar(Char::uppercase)}",
        ) {
            sources.from(rustWorkspace.asFileTree.matching { exclude("target/**") })
            workspace = rustWorkspace
            abis = listOf("arm64-v8a", "x86_64")
            minSdk = libs.versions.minSdk
            ndkVersion = libs.versions.ndk
            ndkDirectory = sdkComponents.ndkDirectory
        }
        variant.sources.jniLibs?.addGeneratedSourceDirectory(cargoBuild, CargoNdkBuild::outputDirectory)
    }
}
