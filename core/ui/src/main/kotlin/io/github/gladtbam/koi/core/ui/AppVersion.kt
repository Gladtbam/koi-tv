package io.github.gladtbam.koi.core.ui

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.os.Build
import android.os.Process
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources

/** 安装包的类型，由 versionCode 的个位得出，规则见 app/build.gradle.kts。 */
enum class ApkVariant { UNIVERSAL, ARM32, ARM64 }

/** versionCode 的个位：0 是通用包，1 是 32 位包，2 是 64 位包；其他值返回 null。 */
fun apkVariantOf(versionCode: Long): ApkVariant? = when (versionCode % 10) {
    0L -> ApkVariant.UNIVERSAL
    1L -> ApkVariant.ARM32
    2L -> ApkVariant.ARM64
    else -> null
}

/**
 * 显示版本用到的信息。
 *
 * @property running64Bit 进程是否以 64 位运行；通用包要靠它说明实际用的是哪一套原生库
 * @property commit 构建时的提交号（已截成 7 位），只有 CI 构建才有
 */
data class AppVersionInfo(
    val versionName: String,
    val variant: ApkVariant?,
    val running64Bit: Boolean,
    val debug: Boolean,
    val commit: String?,
)

/** 清单里记录构建提交号的 meta-data，由 app 模块在构建时写入，见 app/build.gradle.kts。 */
private const val BUILD_COMMIT_KEY = "io.github.gladtbam.koi.BUILD_COMMIT"

private val COMMIT_PATTERN = Regex("[0-9a-f]{7,40}")

/** 把构建时写入的提交号整理成 7 位；不是提交号时返回 null。 */
fun shortCommit(raw: String?): String? = raw?.trim()?.lowercase()?.takeIf { COMMIT_PATTERN.matches(it) }?.take(7)

/** 读取当前安装包的版本信息。 */
fun readAppVersion(context: Context): AppVersionInfo {
    val packageManager = context.packageManager
    val packageInfo = try {
        packageManager.packageInfo(context.packageName)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
    val applicationInfo = context.applicationInfo
    val versionCode = when {
        packageInfo == null -> null
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> packageInfo.longVersionCode
        else -> @Suppress("DEPRECATION") packageInfo.versionCode.toLong()
    }
    val metaData = try {
        packageManager.applicationInfoWithMetaData(context.packageName).metaData
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
    return AppVersionInfo(
        versionName = packageInfo?.versionName.orEmpty(),
        variant = versionCode?.let(::apkVariantOf),
        running64Bit = Process.is64Bit(),
        debug = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
        commit = shortCommit(metaData?.getString(BUILD_COMMIT_KEY)),
    )
}

/**
 * 版本文字，各部分用间隔号连接，比如“0.8.0·64 位”“0.8.0·通用（64 位）·调试版”“0.8.0·64 位·dd3fc36”。
 */
fun appVersionText(resources: Resources, info: AppVersionInfo): String {
    val bits = resources.getString(if (info.running64Bit) R.string.ui_version_64_bit else R.string.ui_version_32_bit)
    val parts = buildList {
        add(info.versionName)
        when (info.variant) {
            ApkVariant.ARM32 -> add(resources.getString(R.string.ui_version_32_bit))
            ApkVariant.ARM64 -> add(resources.getString(R.string.ui_version_64_bit))
            ApkVariant.UNIVERSAL -> add(resources.getString(R.string.ui_version_universal, bits))
            null -> Unit
        }
        if (info.debug) add(resources.getString(R.string.ui_version_debug))
        info.commit?.let(::add)
    }
    return parts.reduce { joined, part -> resources.getString(R.string.ui_joined_with_dot, joined, part) }
}

/** 当前安装包的版本文字，界面语言变化时跟着变。 */
@Composable
fun rememberAppVersionText(): String {
    val context = LocalContext.current
    val resources = LocalResources.current
    val info = remember(context) { readAppVersion(context) }
    return remember(resources, info) { appVersionText(resources, info) }
}

private fun PackageManager.packageInfo(packageName: String): PackageInfo =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        getPackageInfo(packageName, 0)
    }

private fun PackageManager.applicationInfoWithMetaData(packageName: String): ApplicationInfo =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
    } else {
        @Suppress("DEPRECATION")
        getApplicationInfo(packageName, PackageManager.GET_META_DATA)
    }
