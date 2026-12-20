plugins {
    alias(libs.plugins.koi.android.library)
    alias(libs.plugins.koi.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.gladtbam.koi.core.telemetry"
    defaultConfig {
        // 和 app 的 abiFilters 一致
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
    }
    lint {
        // Koi 面向 ARM 的电视盒子，和 app 一样不编 x86
        disable += "ChromeOsAbiSupport"
    }
    // 单元测试里 android.util.Log 这类调用什么都不做，不报错
    testOptions.unitTests.isReturnDefaultValues = true
}

// 只有标准版的 app 依赖这个模块，无遥测版的安装包里没有它，见 app/build.gradle.kts
dependencies {
    api(projects.core.model)
    implementation(libs.sentry.android.core)
    // libass、FFmpeg 这些原生库里的崩溃
    implementation(libs.sentry.android.ndk)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
}
