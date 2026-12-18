plugins {
    alias(libs.plugins.koi.android.library)
}

android {
    namespace = "io.github.gladtbam.koi.player.engine"

    defaultConfig {
        // 和 app 的 abiFilters 一致
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
        consumerProguardFiles("consumer-rules.pro")
    }

    // libkoiass.so：记下 libass 选字体的结果，见 src/main/cpp
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }

    lint {
        // Koi 面向 ARM 的电视盒子，和 app 一样不编 x86
        disable += "ChromeOsAbiSupport"
    }
    // 单元测试里 android.util.Log 这类调用什么都不做，不报错
    testOptions.unitTests.isReturnDefaultValues = true
}

dependencies {
    api(projects.core.model)
    // 公开接口里用到字形类型
    api(projects.core.fonts)
    api(libs.media3.exoplayer)
    // 服务器转码出来的是 HLS 流；DefaultMediaSourceFactory 发现有这个模块就能播
    implementation(libs.media3.exoplayer.hls)
    implementation(projects.player.ffmpeg)
    implementation(libs.ass.media)
    implementation(libs.ass.kt)

    testImplementation(libs.junit)
}
