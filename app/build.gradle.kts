import com.android.build.api.variant.FilterConfiguration
import com.android.build.api.variant.HostTestBuilder
import java.util.Properties

plugins {
    alias(libs.plugins.koi.android.application)
    alias(libs.plugins.koi.android.compose)
    alias(libs.plugins.koi.android.uitest)
    alias(libs.plugins.koi.hilt)
    alias(libs.plugins.kotlin.serialization)
}

/** 打包的 ABI 和它在 versionCode 个位上的编号：armeabi-v7a 是 1，arm64-v8a 是 2。 */
val KOI_ABIS = KoiAbis.ALL.withIndex().associate { (index, abi) -> abi to index + 1 }

/** 设备测试的模拟器用的 ABI，比如 CI 上的 x86；这时只打一个包，不按 ABI 分。正式的安装包不要带这个属性。 */
val testAbi: String? = providers.gradleProperty("koi.testAbi").orNull

/**
 * 由 versionName 算出 versionCode：主.次.修订 → (主 × 10000 + 次 × 100 + 修订) × 10，
 * 个位留给 ABI。比如 0.8.0 → 8000，0.8.1 → 8010，1.0.0 → 100000。
 */
fun versionCodeOf(versionName: String): Int {
    val parts = versionName.split(".")
    val (major, minor, patch) = parts.map { it.toIntOrNull() }
    require(parts.size == 3 && major != null && minor != null && patch != null) {
        "versionName 必须是 主.次.修订 三段数字：$versionName"
    }
    require(minor < 100 && patch < 100) { "次版本号和修订号都要小于 100：$versionName" }
    return (major * 10_000 + minor * 100 + patch) * 10
}

/** 本机的 local.properties，没有时为 null。 */
val localProperties: Properties? = providers.fileContents(rootProject.layout.projectDirectory.file("local.properties"))
    .asText.orNull
    ?.let { text -> Properties().apply { load(text.reader()) } }

/**
 * 是否打包错误报告（Sentry SDK，只发往开发者的 GlitchTip）。默认打包；`-Pkoi.telemetry=false` 构建无遥测版，
 * 安装包里没有发送报告的代码。两种安装包的包名和签名相同，可以互相覆盖安装。
 */
val telemetryBuild: Boolean = providers.gradleProperty("koi.telemetry").map { it.trim() != "false" }.getOrElse(true)

/**
 * 错误报告发往的 GlitchTip 项目 DSN：先找环境变量 `KOI_TELEMETRY_DSN`（CI 用仓库变量传入），再找本机
 * `local.properties` 里的 `koi.telemetry.dsn`。没有时这个安装包不发报告，也不询问用户。
 */
val telemetryDsn: String = (
    providers.environmentVariable("KOI_TELEMETRY_DSN").orNull
        ?: localProperties?.getProperty("koi.telemetry.dsn")
    )
    ?.trim().orEmpty()
    .also { dsn ->
        if (dsn.isNotEmpty() && !Regex("""https?://[^\s"]+@[^\s"]+/\d+""").matches(dsn)) {
            throw GradleException("koi.telemetry.dsn（或 KOI_TELEMETRY_DSN）不是有效的 DSN")
        }
    }

/**
 * CI 构建的提交号：CI 通过环境变量 `KOI_BUILD_COMMIT` 传入完整的 40 位提交号；发版构建和本机构建为空。
 * 带提交号的安装包是测试版，检查更新时默认收测试版，见 core/data 的 update/AppUpdates.kt。
 */
val buildCommit: String = providers.environmentVariable("KOI_BUILD_COMMIT")
    .map { it.trim().lowercase() }
    .filter { Regex("[0-9a-f]{40}").matches(it) }
    .getOrElse("")

/**
 * 构建所用提交的时间（秒）：CI 和发版构建通过环境变量 `KOI_COMMIT_TIME` 传入，本机构建为 0。
 * 应用内更新时用来认出版本号相同但更旧的安装包，见 core/data 的 update/UpdatePlatform.kt。
 */
val commitTime: Int = providers.environmentVariable("KOI_COMMIT_TIME").map { it.trim().toInt() }.getOrElse(0)

/** 正式版检查更新用的 GitHub 仓库接口。 */
val releaseUpdateApi = "https://api.github.com/repos/Gladtbam/koi-tv"

/**
 * 调试版检查更新用的接口：默认为空，不检查更新（调试版和正式版签名不同，装不上正式版的更新）。
 * 测试应用内更新时用 `-Pkoi.update.api=<地址>` 指向本机模拟发布接口的服务器。
 */
val debugUpdateApi: String = providers.gradleProperty("koi.update.api").map { it.trim() }.getOrElse("")
    .also { api ->
        val valid = (api.startsWith("http://") || api.startsWith("https://")) &&
            api.none { it.isWhitespace() || it == '"' || it == '\\' || it == '$' }
        if (api.isNotEmpty() && !valid) throw GradleException("koi.update.api 不是有效的地址：$api")
    }

/** 正式版的签名信息，见 CONTRIBUTING.md 的「正式版签名」。 */
class ReleaseSigning(val storeFile: File, val storePassword: String, val keyAlias: String, val keyPassword: String)

/**
 * 每一项先找环境变量 `KOI_SIGNING_*`，再找本机 `local.properties` 里的 `koi.signing.*`。
 * 一项都没有时返回 null，正式版不签名（CI 就是这样）；只配了一部分或密钥库文件不存在时直接报错，
 * 免得以为签了名、实际打出来的是没签名的包。
 */
val releaseSigning: ReleaseSigning? = run {
    fun value(key: String, env: String): String? =
        (providers.environmentVariable(env).orNull ?: localProperties?.getProperty("koi.signing.$key"))
            ?.trim()?.takeIf { it.isNotEmpty() }

    val storePath = value("storeFile", "KOI_SIGNING_STORE_FILE")
    val storePassword = value("storePassword", "KOI_SIGNING_STORE_PASSWORD")
    val keyAlias = value("keyAlias", "KOI_SIGNING_KEY_ALIAS")
    val keyPassword = value("keyPassword", "KOI_SIGNING_KEY_PASSWORD")
    if (listOf(storePath, storePassword, keyAlias, keyPassword).all { it == null }) return@run null

    if (storePath == null || storePassword == null) {
        throw GradleException(
            "正式版签名只配置了一部分：至少要有 koi.signing.storeFile 和 koi.signing.storePassword" +
                "（或环境变量 KOI_SIGNING_STORE_FILE、KOI_SIGNING_STORE_PASSWORD）",
        )
    }
    val home = providers.systemProperty("user.home").get()
    val storeFile = rootProject.file(if (storePath.startsWith("~/")) home + storePath.drop(1) else storePath)
    if (!storeFile.isFile) throw GradleException("找不到正式版签名用的密钥库：$storeFile")

    // PKCS12 密钥库的密钥和密钥库共用一个密码，别名默认是 keytool 生成时用的 koi
    ReleaseSigning(storeFile, storePassword, keyAlias ?: "koi", keyPassword ?: storePassword)
}

android {
    namespace = "io.github.gladtbam.koi"

    defaultConfig {
        applicationId = "io.github.gladtbam.koi"
        // 发版只改 versionName，versionCode 由它算出，见文件末尾的 versionCodeOf
        versionName = "0.37.0"
        versionCode = versionCodeOf(versionName!!)

        // 构建时的提交号写进清单，设置页和播放诊断报告的版本里显示，检查更新时用来区分测试版。
        // 用完整的 40 位：截短后可能全是数字，会被当成整数
        manifestPlaceholders["koiBuildCommit"] = buildCommit
        // 应用内更新时核对用的：下载的安装包不能更旧，也不能换成另一种
        manifestPlaceholders["koiCommitTime"] = commitTime
        manifestPlaceholders["koiEdition"] = if (telemetryBuild) "standard" else "no-telemetry"

        // 无遥测版为空，标准版没配置时也为空
        buildConfigField("String", "TELEMETRY_DSN", "\"${if (telemetryBuild) telemetryDsn else ""}\"")
        // 检查更新时按它选标准版或无遥测版的安装包
        buildConfigField("boolean", "TELEMETRY_BUILD", telemetryBuild.toString())

        // 依赖里有 x86 的原生库（libass），电视盒子用不到，不打包
        ndk {
            abiFilters += testAbi?.let(::setOf) ?: KOI_ABIS.keys
        }
    }

    // 电视盒子只有 ARM，很多低端盒子还是 32 位系统。按 ABI 分别打包：
    // 32 位（armeabi-v7a）、64 位（arm64-v8a），再加一个两者都含的通用包
    splits {
        abi {
            isEnable = testAbi == null
            reset()
            include(*KOI_ABIS.keys.toTypedArray())
            isUniversalApk = true
        }
    }

    buildFeatures {
        buildConfig = true
    }

    // 标准版和无遥测版各自提供 Telemetry 的实现，见 src/telemetry 和 src/noTelemetry
    sourceSets.getByName("main") {
        kotlin.srcDir(if (telemetryBuild) "src/telemetry/kotlin" else "src/noTelemetry/kotlin")
    }

    androidResources {
        // 内置字体不压缩：界面直接从安装包里映射，不占内存；复制给 libass 时也能直接拿到文件长度
        noCompress += "ttc"
    }

    signingConfigs {
        if (releaseSigning != null) {
            create("release") {
                storeFile = releaseSigning.storeFile
                storePassword = releaseSigning.storePassword
                keyAlias = releaseSigning.keyAlias
                keyPassword = releaseSigning.keyPassword
            }
        }
    }

    buildTypes {
        debug {
            // 调试版可以和正式版同时装在一台设备上
            applicationIdSuffix = ".debug"
            buildConfigField("String", "UPDATE_API", "\"$debugUpdateApi\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseSigning != null) signingConfig = signingConfigs.getByName("release")
            buildConfigField("String", "UPDATE_API", "\"$releaseUpdateApi\"")
        }
        // 整个应用一起测的（src/androidTest）装的是单独的一份：跑完会卸载被测的应用，连同登录信息和设置，
        // 不能是平时用的调试版
        create("e2e") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".e2e"
            matchingFallbacks += "debug"
        }
    }
    testBuildType = "e2e"
}

// 每个 ABI 的包 versionCode 个位不同：通用包为 0，32 位为 1，64 位为 2。
// 同一版本里 64 位最高，装了 32 位或通用包的设备可以直接覆盖安装 64 位的包
androidComponents {
    // 单元测试照样跑在调试版上：默认只给 testBuildType 建
    beforeVariants { variant ->
        variant.hostTests[HostTestBuilder.UNIT_TEST_TYPE]?.enable = variant.buildType == "debug"
    }
    onVariants { variant ->
        val baseVersionCode = checkNotNull(android.defaultConfig.versionCode)
        variant.outputs.forEach { output ->
            val abi = output.filters.firstOrNull { it.filterType == FilterConfiguration.FilterType.ABI }?.identifier
            val offset = if (abi == null) 0 else KOI_ABIS[abi] ?: throw GradleException("未知的 ABI：$abi")
            output.versionCode.set(baseVersionCode + offset)
        }
    }
}

dependencies {
    implementation(projects.core.data)
    implementation(projects.core.designsystem)
    implementation(projects.core.icons)
    implementation(projects.core.model)
    implementation(projects.core.ui)
    if (telemetryBuild) implementation(projects.core.telemetry)
    implementation(projects.feature.detail)
    implementation(projects.feature.home)
    implementation(projects.feature.library)
    implementation(projects.feature.login)
    implementation(projects.feature.player)
    implementation(projects.feature.screensaver)
    implementation(projects.feature.search)
    implementation(projects.feature.settings)
    implementation(projects.player.engine)
    implementation(projects.server.common)
    implementation(projects.server.emby)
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

    testImplementation(projects.core.testing)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

// FileSizeTest 看所有模块的源文件，改了哪个都要重新跑
tasks.withType<Test>().configureEach {
    inputs.files(fileTree(rootDir) { include("*/src/main/kotlin/**", "*/*/src/main/kotlin/**") })
        .withPropertyName("sourcesOfAllModules")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
