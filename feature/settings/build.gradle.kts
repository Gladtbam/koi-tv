plugins {
    alias(libs.plugins.koi.android.library)
    alias(libs.plugins.koi.android.compose)
    alias(libs.plugins.koi.hilt)
}

android {
    namespace = "io.github.gladtbam.koi.feature.settings"
}

/**
 * 把仓库根目录的 LICENSE（GPL-3.0 全文）作为 licenses/gpl-3.0.txt 放进 assets，许可证页里显示。
 * 从构建时复制，仓库里只留一份。
 */
abstract class CopyKoiLicense : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val license: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun copy() {
        val target = outputDirectory.file("licenses/gpl-3.0.txt").get().asFile
        target.parentFile.mkdirs()
        license.get().asFile.copyTo(target, overwrite = true)
    }
}

val copyKoiLicense = tasks.register<CopyKoiLicense>("copyKoiLicense") {
    license.set(layout.settingsDirectory.file("LICENSE"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyKoiLicense, CopyKoiLicense::outputDirectory)
    }
}

dependencies {
    implementation(projects.core.data)
    implementation(projects.core.designsystem)
    implementation(projects.core.fonts)
    implementation(projects.core.icons)
    implementation(projects.core.model)
    implementation(projects.core.ui)

    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    // 文字字幕样式的预览和播放器用同一个 SubtitleView
    implementation(libs.media3.ui)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
