plugins {
    alias(libs.plugins.koi.android.library)
    alias(libs.plugins.koi.hilt)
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
    // 自己的 WebSocket 连接（见 JellyfinSocket），SDK 也用它
    implementation(libs.okhttp)

    testImplementation(libs.junit)
    // 测试里从 JSON 读出 SDK 的模型，SDK 的模型参数太多，不便直接构造
    testImplementation(libs.kotlinx.serialization.json)
}
