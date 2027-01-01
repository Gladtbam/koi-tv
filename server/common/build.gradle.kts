plugins {
    alias(libs.plugins.koi.android.library)
}

android {
    namespace = "io.github.gladtbam.koi.server.common"

    // OkHttp 会写日志，单元测试里没有 Android 的日志实现
    testOptions.unitTests.isReturnDefaultValues = true
}

// Jellyfin 和 Emby 两个适配器共用的小工具：两家的接口同源，很多约定一样
dependencies {
    api(projects.core.model)
    implementation(libs.okhttp)
    implementation(libs.okhttp.dnsoverhttps)
    // DisplayPreferences 按原文改几个键再写回
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
