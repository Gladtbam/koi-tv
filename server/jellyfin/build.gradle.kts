plugins {
    alias(libs.plugins.koi.android.library)
    alias(libs.plugins.koi.hilt)
}

android {
    namespace = "io.github.gladtbam.koi.server.jellyfin"

    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }
}

dependencies {
    api(projects.core.model)
    api(libs.jellyfin.sdk)

    testImplementation(libs.junit)
}
