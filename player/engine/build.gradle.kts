plugins {
    alias(libs.plugins.koi.android.library)
}

android {
    namespace = "io.github.gladtbam.koi.player.engine"
}

dependencies {
    api(libs.media3.exoplayer)

    testImplementation(libs.junit)
}
