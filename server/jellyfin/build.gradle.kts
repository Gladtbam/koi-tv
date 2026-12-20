plugins {
    alias(libs.plugins.koi.android.library)
    alias(libs.plugins.koi.hilt)
}

android {
    namespace = "io.github.gladtbam.koi.server.jellyfin"

    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }
}

dependencies {
    api(projects.core.model)
    api(libs.jellyfin.sdk)

    testImplementation(libs.junit)
    // 测试里从 JSON 读出 SDK 的模型，SDK 的模型参数太多，不便直接构造
    testImplementation(libs.kotlinx.serialization.json)
}
