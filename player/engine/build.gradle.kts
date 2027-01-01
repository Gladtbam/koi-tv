plugins {
    alias(libs.plugins.koi.android.library)
    alias(libs.plugins.koi.android.uitest)
}

android {
    namespace = "io.github.gladtbam.koi.player.engine"

    armOnly()
    // CI 的模拟器是 x86 的：跑设备测试时给 libass 加上它的 ABI。只有带上这个参数才加，安装包不受影响
    providers.gradleProperty("koi.testAbi").orNull?.let { defaultConfig.ndk.abiFilters += it }
    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }

    // libkoiass.so：记下 libass 选字体的结果，见 src/main/cpp
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = libs.versions.cmake.get()
        }
    }

    // 单元测试里 android.util.Log 这类调用什么都不做，不报错
    testOptions.unitTests.isReturnDefaultValues = true
}

dependencies {
    api(projects.core.model)
    // 公开接口里用到字形类型
    api(projects.core.fonts)
    api(libs.media3.exoplayer)
    implementation(libs.androidx.core.ktx)
    // 服务器转码出来的是 HLS 流；DefaultMediaSourceFactory 发现有这个模块就能播
    implementation(libs.media3.exoplayer.hls)
    implementation(projects.player.ffmpeg)
    implementation(libs.ass.media)
    implementation(libs.ass.kt)

    testImplementation(projects.core.testing)
    testImplementation(libs.junit)
    androidTestImplementation(projects.core.testing)
    // koi.android.uitest 带来的界面测试库要靠它们定版本，这个模块自己没有界面
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.activity.compose)
}
