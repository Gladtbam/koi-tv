import com.android.build.api.dsl.CommonExtension
import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.variant.AndroidComponentsExtension
import com.android.build.api.variant.HasDeviceTestsBuilder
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

    /** Android 17。从 37 起访问局域网要用户允许，新加的功能要连局域网时先问 LocalNetworkAccess。 */
    const val TARGET_SDK = 37

    /** Android 8.0。 */
    const val MIN_SDK = 26

    val JAVA_VERSION = JavaVersion.VERSION_17

    /**
     * 界面文字默认是英文（values），简体中文（values-zh）和繁体中文（values-b+zh+Hant）是翻译。
     * 对不齐时 Lint 报错：英文有、翻译没有的，和翻译有、英文没有的。
     */
    val TRANSLATION_CHECKS = setOf("MissingTranslation", "ExtraTranslation")
}

internal val Project.libs: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

// AGP 内置 Kotlin 支持：Kotlin 的 jvmTarget 默认跟随 compileOptions.targetCompatibility，
// 所以这里只设置 Java 版本。

internal fun CommonExtension.configureKoiAndroid() {
    compileSdk = KoiBuild.COMPILE_SDK
    compileSdkMinor = KoiBuild.COMPILE_SDK_MINOR
    defaultConfig.minSdk = KoiBuild.MIN_SDK
    compileOptions.sourceCompatibility = KoiBuild.JAVA_VERSION
    compileOptions.targetCompatibility = KoiBuild.JAVA_VERSION
    lint.error += KoiBuild.TRANSLATION_CHECKS
}

/**
 * 只有加了 koi.android.uitest 的模块才有界面测试。别的模块不建测试安装包，尤其是 app：
 * connectedDebugAndroidTest 跑完会卸载被测的应用，连同那台设备上 Koi 的登录信息和设置。
 */
internal fun Project.uiTestsOnlyWhereWritten(components: AndroidComponentsExtension<*, *, *>) {
    components.beforeVariants { variant ->
        if (!pluginManager.hasPlugin("koi.android.uitest")) {
            (variant as? HasDeviceTestsBuilder)?.deviceTests?.values?.forEach { it.enable = false }
        }
    }
}

/**
 * 电视盒子只有 ARM，很多低端盒子还是 32 位系统：原生库只编这两个 ABI，app 按它们分包。
 * 顺序就是 app 的 versionCode 个位上的编号（1、2），不要改。
 */
object KoiAbis {
    val ALL = listOf("armeabi-v7a", "arm64-v8a")
}

/** 带原生库的模块：只编、只打包 [KoiAbis.ALL]，也就不用 Lint 提醒没有 x86 的 ChromeOS 设备。 */
fun LibraryExtension.armOnly() {
    defaultConfig.ndk.abiFilters += KoiAbis.ALL
    lint.disable += "ChromeOsAbiSupport"
}

/**
 * 间接依赖有安全问题、上游还没升级时，在这里把版本抬高。Koi 不直接用这些库，只加约束：
 * 没有模块依赖它们时什么也不加。上游自己用上修好的版本后，删掉对应的一条和版本目录里的版本。
 */
internal fun Project.addSecurityConstraints() {
    val guava = libs.findLibrary("guava").get().get()
    dependencies.constraints.add("implementation", "${guava.module}:${guava.versionConstraint.requiredVersion}") {
        because("GHSA-xxph-c9ww-hj94：Media3 1.11 带进来的 Guava 33.3.1 反序列化时按流里的数字分配内存")
    }
}
