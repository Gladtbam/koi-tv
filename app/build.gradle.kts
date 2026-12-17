plugins {
    alias(libs.plugins.koi.android.application)
    alias(libs.plugins.koi.android.compose)
    alias(libs.plugins.koi.hilt)
}

android {
    namespace = "io.github.gladtbam.koi"

    defaultConfig {
        applicationId = "io.github.gladtbam.koi"
        versionCode = 1
        versionName = "0.1.0-dev"
    }

    buildFeatures {
        buildConfig = true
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
    implementation(projects.core.designsystem)
    implementation(projects.core.model)
    implementation(projects.player.engine)
    implementation(projects.server.jellyfin)

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
}
