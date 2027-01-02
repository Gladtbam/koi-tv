plugins {
    alias(libs.plugins.koi.android.library)
    alias(libs.plugins.koi.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.gladtbam.koi.core.data"
    // 单元测试里 android.util.Log 这类调用什么都不做，不报错
    testOptions.unitTests.isReturnDefaultValues = true
}

dependencies {
    api(projects.core.model)
    api(projects.core.fonts)

    implementation(libs.androidx.datastore)
    // 只用来读手机浏览器上传的文件；连服务器用 Connections
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(projects.core.testing)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
