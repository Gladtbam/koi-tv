plugins {
    alias(libs.plugins.koi.android.library)
    alias(libs.plugins.koi.android.compose)
}

android {
    namespace = "io.github.gladtbam.koi.core.designsystem"
}

dependencies {
    api(libs.androidx.tv.material)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.ui)

    testImplementation(libs.junit)
}
