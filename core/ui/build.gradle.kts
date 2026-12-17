plugins {
    alias(libs.plugins.koi.android.library)
    alias(libs.plugins.koi.android.compose)
}

android {
    namespace = "io.github.gladtbam.koi.core.ui"
}

dependencies {
    // 公开接口里用到这两个模块的类型
    api(projects.core.designsystem)
    api(projects.core.model)

    implementation(libs.androidx.compose.foundation)
    implementation(libs.coil.compose)

    testImplementation(libs.junit)
}
