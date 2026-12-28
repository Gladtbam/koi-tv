plugins {
    alias(libs.plugins.koi.android.library)
    alias(libs.plugins.koi.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.gladtbam.koi.server.emby"

    // 接口出错时会写日志，单元测试里没有 Android 的日志实现
    testOptions.unitTests.isReturnDefaultValues = true
}

dependencies {
    api(projects.core.model)
    implementation(projects.server.common)
    // Emby 没有维护中的 Kotlin SDK，接口用 OkHttp 直接请求，只解析用到的字段
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(projects.core.testing)
}
