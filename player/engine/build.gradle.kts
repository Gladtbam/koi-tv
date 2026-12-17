plugins {
    alias(libs.plugins.koi.android.library)
}

android {
    namespace = "io.github.gladtbam.koi.player.engine"
}

dependencies {
    api(projects.core.model)
    implementation(projects.core.fonts)
    api(libs.media3.exoplayer)
    implementation(libs.ass.media)

    testImplementation(libs.junit)
}
