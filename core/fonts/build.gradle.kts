plugins {
    alias(libs.plugins.koi.android.library)
}

android {
    namespace = "io.github.gladtbam.koi.core.fonts"
}

dependencies {
    testImplementation(libs.junit)
}
