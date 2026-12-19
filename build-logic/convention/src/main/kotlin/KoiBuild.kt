import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.getByType

/** 全项目共用的 SDK 与 JVM 版本。 */
internal object KoiBuild {
    /** 编译用 SDK 37.2：Compose 1.13 起要求至少 37.1。 */
    const val COMPILE_SDK = 37
    const val COMPILE_SDK_MINOR = 2
    const val TARGET_SDK = 37

    /** Android 8.0。 */
    const val MIN_SDK = 26

    val JAVA_VERSION = JavaVersion.VERSION_17

    /**
     * 界面文字默认是英文（values），中文是翻译（values-zh）。两边不对齐时 Lint 报错：
     * 英文有、中文没有的，和中文有、英文没有的。
     */
    val TRANSLATION_CHECKS = setOf("MissingTranslation", "ExtraTranslation")
}

internal val Project.libs: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

// AGP 内置 Kotlin 支持：Kotlin 的 jvmTarget 默认跟随 compileOptions.targetCompatibility，
// 所以这里只设置 Java 版本。

internal fun ApplicationExtension.configureKoiAndroid() {
    compileSdk = KoiBuild.COMPILE_SDK
    compileSdkMinor = KoiBuild.COMPILE_SDK_MINOR
    defaultConfig.minSdk = KoiBuild.MIN_SDK
    compileOptions {
        sourceCompatibility = KoiBuild.JAVA_VERSION
        targetCompatibility = KoiBuild.JAVA_VERSION
    }
    lint {
        error += KoiBuild.TRANSLATION_CHECKS
    }
}

internal fun LibraryExtension.configureKoiAndroid() {
    compileSdk = KoiBuild.COMPILE_SDK
    compileSdkMinor = KoiBuild.COMPILE_SDK_MINOR
    defaultConfig.minSdk = KoiBuild.MIN_SDK
    compileOptions {
        sourceCompatibility = KoiBuild.JAVA_VERSION
        targetCompatibility = KoiBuild.JAVA_VERSION
    }
    lint {
        error += KoiBuild.TRANSLATION_CHECKS
    }
}
