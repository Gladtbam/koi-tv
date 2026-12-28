plugins {
    alias(libs.plugins.koi.android.library)
    alias(libs.plugins.koi.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.gladtbam.koi.server.jellyfin"

    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }

    testOptions.unitTests.isReturnDefaultValues = true
}

dependencies {
    api(projects.core.model)
    implementation(projects.server.common)
    api(libs.jellyfin.sdk)
    // SDK 自己就带着它，这里只为了调它的日志级别，见 KoiJellyfin
    implementation(libs.kotlin.logging)
    // 自己的 WebSocket 连接（见 JellyfinSocket），SDK 也用它
    implementation(libs.okhttp)

    // 列表的回应只解析用到的字段，见 JellyfinDtos
    implementation(libs.kotlinx.serialization.json)

    testImplementation(projects.core.testing)
}
