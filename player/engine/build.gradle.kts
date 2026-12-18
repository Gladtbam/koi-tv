plugins {
    alias(libs.plugins.koi.android.library)
}

android {
    namespace = "io.github.gladtbam.koi.player.engine"
}

dependencies {
    api(projects.core.model)
    // 公开接口里用到字形类型
    api(projects.core.fonts)
    api(libs.media3.exoplayer)
    implementation(projects.player.ffmpeg)
    implementation(libs.ass.media)
    implementation(libs.ass.kt)

    testImplementation(libs.junit)
}
