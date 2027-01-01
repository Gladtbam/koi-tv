plugins {
    alias(libs.plugins.koi.android.library)
    alias(libs.plugins.koi.android.compose)
    alias(libs.plugins.koi.android.uitest)
    alias(libs.plugins.koi.hilt)
}

android {
    namespace = "io.github.gladtbam.koi.feature.player"
    testOptions.unitTests.isReturnDefaultValues = true
}

dependencies {
    implementation(projects.core.data)
    implementation(projects.core.designsystem)
    implementation(projects.core.fonts)
    implementation(projects.core.icons)
    implementation(projects.core.model)
    implementation(projects.core.ui)
    implementation(projects.player.engine)

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.coil.compose)
    // 向系统登记正在播放的内容，耳机按键、语音助手和手机遥控才能控制
    implementation(libs.media3.session)
    implementation(libs.media3.ui)
    implementation(libs.media3.ui.compose)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(projects.core.testing)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(projects.core.testing)
}
