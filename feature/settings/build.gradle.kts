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

/**
 * 把 docs/legal 里的隐私政策和使用条款放进 assets 的 legal/ 目录，设置里显示。仓库里只留一份，
 * GitHub 上看到的和应用里显示的是同一份。
 */
abstract class CopyLegalDocs : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val source: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun copy() {
        val target = outputDirectory.dir("legal").get().asFile
        target.deleteRecursively()
        target.mkdirs()
        source.get().asFile.listFiles { file -> file.extension == "md" }.orEmpty().forEach { file ->
            file.copyTo(target.resolve(file.name), overwrite = true)
        }
    }
}

val copyLegalDocs = tasks.register<CopyLegalDocs>("copyLegalDocs") {
    source.set(layout.settingsDirectory.dir("docs/legal"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyKoiLicense, CopyKoiLicense::outputDirectory)
        variant.sources.assets?.addGeneratedSourceDirectory(copyLegalDocs, CopyLegalDocs::outputDirectory)
    }
}

dependencies {
    implementation(projects.core.data)
    implementation(projects.core.designsystem)
    implementation(projects.core.fonts)
    implementation(projects.core.icons)
    implementation(projects.core.model)
    implementation(projects.core.ui)
    // 设备能力页：能解码哪些格式，和播放时用同一套判断
    implementation(projects.player.engine)

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.coil.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    // 文字字幕样式的预览和播放器用同一个 SubtitleView
    implementation(libs.media3.ui)

    testImplementation(projects.core.testing)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
