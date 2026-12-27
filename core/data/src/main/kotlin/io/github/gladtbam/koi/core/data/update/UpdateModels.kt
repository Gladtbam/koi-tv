package io.github.gladtbam.koi.core.data.update

/** 更新渠道：正式版只收正式发布的版本；测试版收 main 分支每次改动后 CI 自动构建的版本。 */
enum class UpdateChannel { RELEASE, TEST }

/**
 * 这个安装包检查更新要用的信息，由 app 模块按构建配置提供。
 *
 * @property apiBase GitHub 仓库接口的地址，比如 `https://api.github.com/repos/Gladtbam/koi-tv`；
 *   为 null 时不检查更新（本机构建的调试版）
 * @property commit CI 构建的提交号；正式版和本机构建为 null
 * @property assetSuffix 安装包文件名里版本号后面的部分，按这个安装包的位数和版本（标准版、无遥测版）选出，
 *   比如 `-arm64-v8a.apk`、`-no-telemetry-universal.apk`
 */
data class UpdateTarget(
    val apiBase: String?,
    val versionName: String,
    val commit: String?,
    val assetSuffix: String,
) {
    /** 安装包本身属于哪个渠道：CI 构建是测试版。设置里没选过时，按它决定收不收测试版。 */
    val buildChannel: UpdateChannel get() = if (commit != null) UpdateChannel.TEST else UpdateChannel.RELEASE

    /** 和测试版比较新旧时用的引用：CI 构建用提交号，正式版用版本标签。 */
    internal val ref: String get() = commit ?: "v$versionName"
}

/** 找到的新版本。 */
data class AvailableUpdate(
    val channel: UpdateChannel,
    val versionName: String,
    /** 测试版的提交号（7 位）；正式版为 null。 */
    val commit: String?,
    /** 发布时间（毫秒）；GitHub 没给时为 null。 */
    val publishedAt: Long?,
    val apk: UpdateApk,
) {
    /** 跳过时记下的键：正式版按版本号，测试版按提交号。 */
    internal val key: String get() = commit?.let { "test:$it" } ?: "release:$versionName"
}

/** 要下载的安装包。 */
data class UpdateApk(val name: String, val url: String, val sizeBytes: Long, val sha256: String)

enum class UpdateError {
    /** 连不上 GitHub，或者下到一半断了。 */
    NETWORK,

    /** 测试版正在换新，这会儿查不到。 */
    TEST_UNAVAILABLE,

    /** 新版本里没有适合这台设备的安装包。 */
    NO_APK,

    /** 发布里没有 SHA-256，没法核对下载的文件。 */
    NO_CHECKSUM,

    /** 下载的文件和 SHA-256 对不上。 */
    CHECKSUM,

    /** 存储空间不够。 */
    NO_SPACE,

    /** 下载的不是 Koi 的安装包，或者版本比现在装的旧。 */
    INVALID_APK,

    /** 签名和现在装的 Koi 不同，系统也不会让它覆盖安装。 */
    SIGNATURE,

    /** 交给系统安装时出错。 */
    INSTALL,
}

/** 检查更新的状态。 */
sealed interface UpdateStatus {
    /** 这个安装包不检查更新（本机构建的调试版）。 */
    data object Unavailable : UpdateStatus

    /** 这次打开以后还没检查过；[lastCheckedAt] 是以前最后一次检查的时间。 */
    data class Idle(val lastCheckedAt: Long?) : UpdateStatus

    data object Checking : UpdateStatus

    data class UpToDate(val checkedAt: Long) : UpdateStatus

    data class Available(val update: AvailableUpdate) : UpdateStatus

    data class Failed(val error: UpdateError) : UpdateStatus
}

/** 下载、核对和安装新版本的进度。 */
sealed interface UpdateDownload {
    data object None : UpdateDownload

    data class Downloading(val bytes: Long, val total: Long) : UpdateDownload

    /** 下完了，正在核对 SHA-256 和签名。 */
    data object Verifying : UpdateDownload

    /** 已打开系统的安装界面。之后由系统安装，装不装得上 Koi 都不知道；装上后 Koi 会被系统结束。 */
    data object Installing : UpdateDownload

    data class Failed(val error: UpdateError) : UpdateDownload
}
