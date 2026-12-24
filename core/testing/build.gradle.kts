plugins {
    alias(libs.plugins.koi.android.library)
}

android {
    namespace = "io.github.gladtbam.koi.core.testing"
}

// 几个模块的单元测试共用的替身，只能用 testImplementation 引用
dependencies {
    api(projects.core.data)
    api(projects.core.model)

    api(libs.junit)
    api(libs.kotlinx.coroutines.test)
}
