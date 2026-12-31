plugins {
    alias(libs.plugins.koi.android.library)
    alias(libs.plugins.koi.android.compose)
    alias(libs.plugins.koi.android.uitest)
    alias(libs.plugins.koi.hilt)
}

android {
    namespace = "io.github.gladtbam.koi.feature.home"
}

dependencies {
    implementation(projects.core.data)
    implementation(projects.core.designsystem)
    implementation(projects.core.icons)
    implementation(projects.core.model)
    implementation(projects.core.ui)

    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    testImplementation(projects.core.testing)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.androidx.activity.compose)
}
