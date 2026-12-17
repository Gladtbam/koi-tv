plugins {
    alias(libs.plugins.koi.android.library)
    alias(libs.plugins.koi.android.compose)
}

android {
    namespace = "io.github.gladtbam.koi.core.icons"
}

dependencies {
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.tv.material)
}
