plugins {
    alias(libs.plugins.koi.jvm.library)
}

// Jellyfin 和 Emby 两个适配器共用的小工具：两家的接口同源，很多约定一样
dependencies {
    api(projects.core.model)

    testImplementation(libs.junit)
}
