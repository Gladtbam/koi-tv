plugins {
    `kotlin-dsl`
}

dependencies {
    compileOnly(libs.android.gradlePlugin)
    compileOnly(libs.compose.compiler.gradlePlugin)
    compileOnly(libs.kotlin.gradlePlugin)
}

gradlePlugin {
    plugins {
        register("androidApplication") {
            id = libs.plugins.koi.android.application.get().pluginId
            implementationClass = "KoiAndroidApplicationPlugin"
        }
        register("androidLibrary") {
            id = libs.plugins.koi.android.library.get().pluginId
            implementationClass = "KoiAndroidLibraryPlugin"
        }
        register("androidCompose") {
            id = libs.plugins.koi.android.compose.get().pluginId
            implementationClass = "KoiAndroidComposePlugin"
        }
        register("androidUiTest") {
            id = libs.plugins.koi.android.uitest.get().pluginId
            implementationClass = "KoiAndroidUiTestPlugin"
        }
        register("jvmLibrary") {
            id = libs.plugins.koi.jvm.library.get().pluginId
            implementationClass = "KoiJvmLibraryPlugin"
        }
        register("format") {
            id = libs.plugins.koi.format.get().pluginId
            implementationClass = "KoiFormatPlugin"
        }
        register("hilt") {
            id = libs.plugins.koi.hilt.get().pluginId
            implementationClass = "KoiHiltPlugin"
        }
    }
}
