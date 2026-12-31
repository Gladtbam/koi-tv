plugins {
    alias(libs.plugins.koi.android.library)
    alias(libs.plugins.koi.android.compose)
    alias(libs.plugins.koi.android.uitest)
}

android {
    namespace = "io.github.gladtbam.koi.core.ui"
}

dependencies {
    // 公开接口里用到这两个模块的类型
    api(projects.core.designsystem)
    api(projects.core.fonts)
    api(projects.core.model)

    // 系统的权限询问
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.coil.compose)
    // 文字字幕样式用到 Media3 的 SubtitleView（播放器和设置页的预览共用）
    implementation(libs.media3.ui)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
