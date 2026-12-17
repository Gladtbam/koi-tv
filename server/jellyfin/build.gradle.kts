plugins {
    alias(libs.plugins.koi.android.library)
}

android {
    namespace = "io.github.gladtbam.koi.server.jellyfin"
}

dependencies {
    api(projects.core.model)
    api(libs.jellyfin.sdk)
}
