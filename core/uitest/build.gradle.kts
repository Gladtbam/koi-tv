plugins {
    alias(libs.plugins.koi.android.library)
    alias(libs.plugins.koi.android.compose)
}

android {
    namespace = "io.github.gladtbam.koi.core.uitest"
    // 这个模块本身就是测试用的
    lint.disable += "VisibleForTests"
}

// 界面测试共用的工具，由 koi.android.uitest 插件加到 androidTestImplementation 里，不要在别处引用
dependencies {
    api(libs.androidx.compose.ui.test.junit4)
    api(libs.androidx.compose.ui.test.manifest)
    implementation(projects.core.designsystem)
    implementation(libs.androidx.activity.compose)
}
