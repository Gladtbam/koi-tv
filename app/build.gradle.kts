plugins {
    alias(libs.plugins.koi.android.application)
    alias(libs.plugins.koi.android.compose)
    alias(libs.plugins.koi.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.gladtbam.koi"

    defaultConfig {
        applicationId = "io.github.gladtbam.koi"
        versionCode = 1
        versionName = "0.1.0-dev"

        // 电视盒子只有 ARM，很多低端盒子还是 32 位系统；不打包 x86 的原生库
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    androidResources {
        // 内置字体不压缩：界面直接从安装包里映射，不占内存；复制给 libass 时也能直接拿到文件长度
        noCompress += "ttc"
    }

    buildTypes {
        debug {
            // 调试版可以和正式版同时装在一台设备上
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}

dependencies {
    implementation(projects.core.data)
    implementation(projects.core.designsystem)
    implementation(projects.core.icons)
    implementation(projects.core.model)
    implementation(projects.feature.detail)
    implementation(projects.feature.home)
    implementation(projects.feature.library)
    implementation(projects.feature.login)
    implementation(projects.feature.player)
    implementation(projects.feature.search)
    implementation(projects.feature.settings)
    implementation(projects.player.engine)
    implementation(projects.server.jellyfin)

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.kotlinx.serialization.core)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
