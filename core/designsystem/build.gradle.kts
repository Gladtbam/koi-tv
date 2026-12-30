plugins {
    alias(libs.plugins.koi.android.library)
    alias(libs.plugins.koi.android.compose)
}

android {
    namespace = "io.github.gladtbam.koi.core.designsystem"
    // 单元测试里 Context 这类系统的类什么都不做，不报错
    testOptions.unitTests.isReturnDefaultValues = true
}

dependencies {
    api(libs.androidx.tv.material)
    implementation(projects.core.fonts)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.ui)
    // 按时间切换主题只在页面显示着时看时间
    implementation(libs.androidx.lifecycle.runtime.compose)

    testImplementation(projects.core.testing)
    testImplementation(libs.junit)
}
