plugins {
    alias(libs.plugins.koi.android.library)
}

// FFmpeg 只编 app 打包的 ABI
val ffmpegAbis = KoiAbis.ALL
val ffmpegOutput = layout.buildDirectory.dir("ffmpeg/out")

android {
    namespace = "io.github.gladtbam.koi.player.ffmpeg"

    armOnly()
    defaultConfig {
        externalNativeBuild {
            cmake {
                arguments += "-DFFMPEG_DIR=${ffmpegOutput.get().asFile.absolutePath}"
            }
        }
        consumerProguardFiles("consumer-rules.pro")
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = libs.versions.cmake.get()
        }
    }

}

// 编译 FFmpeg 静态库，供 CMake 链接进 libffmpegJNI.so。
// 结果按脚本内容、NDK 和 minSdk 缓存：本机第一次约 1 分钟，之后直接复用。
val buildFfmpeg = tasks.register<Exec>("buildFfmpeg") {
    description = "编译 FFmpeg 静态库（armeabi-v7a、arm64-v8a）"
    val script = layout.projectDirectory.file("build-ffmpeg.sh")
    val ndkDirectory = androidComponents.sdkComponents.ndkDirectory
    val minSdk = android.defaultConfig.minSdk ?: error("minSdk 未设置")
    val workDirectory = layout.buildDirectory.dir("ffmpeg/work")
    // 配置缓存不能引用脚本对象，下面的参数只用这些局部变量
    val outputDirectory = ffmpegOutput

    inputs.file(script).withPropertyName("script").withPathSensitivity(PathSensitivity.NONE)
    inputs.property("ndk", ndkDirectory.map { it.asFile.name })
    inputs.property("minSdk", minSdk)
    outputs.dir(outputDirectory).withPropertyName("ffmpeg")
    outputs.cacheIf { true }

    executable = "bash"
    argumentProviders += CommandLineArgumentProvider {
        listOf(
            script.asFile.absolutePath,
            ndkDirectory.get().asFile.absolutePath,
            outputDirectory.get().asFile.absolutePath,
            minSdk.toString(),
            workDirectory.get().asFile.absolutePath,
        )
    }
}

tasks.configureEach {
    if (name.startsWith("configureCMake") || name.startsWith("buildCMake")) {
        dependsOn(buildFfmpeg)
    }
}

dependencies {
    api(libs.media3.exoplayer)
    implementation(libs.androidx.annotation)
    compileOnly(libs.checkerframework.qual)

    testImplementation(libs.junit)
}
