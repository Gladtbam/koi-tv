package io.github.gladtbam.koi.core.data.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import android.util.Log
import androidx.core.content.edit
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.gladtbam.koi.core.data.httpConnection
import io.github.gladtbam.koi.core.data.openDownload
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.security.MessageDigest

// GitHubUpdates 用到的 Android 和网络部分，单元测试里换成假的。

/** 检查更新的设置和记录。 */
internal interface UpdatePrefs {
    var autoCheck: Boolean

    /** 收不收测试版；没选过时为 null。 */
    var testChannel: Boolean?

    /** 上次检查的时间（毫秒），没检查过时为 0。 */
    var lastCheckAt: Long

    /** 跳过的版本，见 [AvailableUpdate.key]。 */
    var skipped: String?
}

/** 存在 SharedPreferences 里：几个零散的值，用不着 DataStore。 */
internal class SharedUpdatePrefs(context: Context) : UpdatePrefs {
    private val prefs = context.getSharedPreferences("koi_update", Context.MODE_PRIVATE)

    override var autoCheck: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CHECK, true)
        set(value) = prefs.edit { putBoolean(KEY_AUTO_CHECK, value) }

    override var testChannel: Boolean?
        get() = if (prefs.contains(KEY_TEST_CHANNEL)) prefs.getBoolean(KEY_TEST_CHANNEL, false) else null
        set(value) = prefs.edit { if (value == null) remove(KEY_TEST_CHANNEL) else putBoolean(KEY_TEST_CHANNEL, value) }

    override var lastCheckAt: Long
        get() = prefs.getLong(KEY_LAST_CHECK, 0)
        set(value) = prefs.edit { putLong(KEY_LAST_CHECK, value) }

    override var skipped: String?
        get() = prefs.getString(KEY_SKIPPED, null)
        set(value) = prefs.edit { putString(KEY_SKIPPED, value) }

    private companion object {
        const val KEY_AUTO_CHECK = "auto_check"
        const val KEY_TEST_CHANNEL = "test_channel"
        const val KEY_LAST_CHECK = "last_check_at"
        const val KEY_SKIPPED = "skipped"
    }
}

internal interface UpdateHttp {
    /** 读一个接口或文本文件；404 时返回 null，其他失败抛 [IOException]。 */
    fun getText(url: String): String?

    /** 打开要下载的文件；不是 200 时抛 [IOException]。 */
    fun open(url: String): InputStream
}

internal object GitHubHttp : UpdateHttp {

    /** 接口返回的内容不会这么大，超过时当作出错，不全读进内存。 */
    private const val MAX_TEXT_BYTES = 2 * 1024 * 1024

    override fun getText(url: String): String? {
        val connection = connect(url)
        try {
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) return null
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
            val bytes = connection.inputStream.use { it.readNBytesCompat(MAX_TEXT_BYTES + 1) }
            if (bytes.size > MAX_TEXT_BYTES) throw IOException("返回的内容过大")
            return bytes.decodeToString()
        } finally {
            connection.disconnect()
        }
    }

    override fun open(url: String): InputStream = connect(url).openDownload()

    private fun connect(url: String): HttpURLConnection =
        httpConnection(url).apply {
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }

    /** InputStream.readNBytes 要 Android 13，这里自己读。 */
    private fun InputStream.readNBytesCompat(limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (output.size() < limit) {
            val read = read(buffer, 0, minOf(buffer.size, limit - output.size()))
            if (read < 0) break
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }
}

/** 安装包里写着的版本。[edition] 和 [commitTime] 是构建时写进清单的，v0.22 和更早的没有。 */
internal data class ApkStamp(
    val versionCode: Long,
    val versionName: String?,
    /** 标准版还是无遥测版。 */
    val edition: String?,
    /** 构建所用提交的时间，秒。 */
    val commitTime: Long?,
)

/**
 * 下载的安装包 [archive] 是不是检查更新时说的 [announced] 版，能不能换掉现在装的 [installed]。
 *
 * 签名只说明是开发者发布过的。经过下载镜像时，版本、校验值都是镜像说的，它可以拿以前发布的、或者另一种
 * 安装包来冒充新版本；测试版的版本号常常不变，要看提交的时间。
 */
internal fun isExpectedApk(installed: ApkStamp, archive: ApkStamp, announced: String): Boolean = when {
    archive.versionName != announced || archive.versionCode < installed.versionCode -> false
    installed.edition != null && archive.edition != installed.edition -> false
    archive.versionCode > installed.versionCode || installed.commitTime == null -> true
    else -> archive.commitTime != null && archive.commitTime >= installed.commitTime
}

/**
 * 核对下载的安装包：包名相同、是说好的那个版本（见 [isExpectedApk]）、签名证书是现在装的这一份（或者它轮换后的证书）。
 * 签名不同的安装包系统本来也不让覆盖安装，在这里先查出来，免得用户确认后才失败。
 */
internal object ApkVerifier {
    /** [announced] 是检查更新时说的版本号。 */
    fun verify(context: Context, file: File, announced: String): UpdateError? {
        val packageManager = context.packageManager
        val archive = packageManager.archiveInfo(file.path) ?: return UpdateError.INVALID_APK
        if (archive.packageName != context.packageName) return UpdateError.INVALID_APK
        val installed = try {
            packageManager.installedInfo(context.packageName)
        } catch (_: PackageManager.NameNotFoundException) {
            return UpdateError.INVALID_APK
        }
        if (!isExpectedApk(installed.stamp(), archive.stamp(), announced)) return UpdateError.INVALID_APK
        val current = installed.currentSigners()
        val accepted = archive.acceptedSigners()
        if (current.isEmpty() || accepted.isEmpty()) Log.w(TAG, "读不到签名证书，由系统安装时核对")
        return signatureError(current, accepted)
    }

    /**
     * [current] 是现在装的这一份的证书，[accepted] 是下载的安装包认可的证书。
     * 有一边读不到时不当成签名不同：系统安装时会再核对，签名真的不同装不上。
     */
    fun signatureError(current: Set<String>, accepted: Set<String>): UpdateError? = when {
        current.isEmpty() || accepted.isEmpty() -> null
        accepted.containsAll(current) -> null
        else -> UpdateError.SIGNATURE
    }

    private const val TAG = "AppUpdates"

    private val signatureFlags: Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

    /**
     * 读还没安装的 APK 用的标志。Android 9、10 的 getPackageArchiveInfo 只看旧的 GET_SIGNATURES 来决定
     * 读不读证书，只给 GET_SIGNING_CERTIFICATES 时 signingInfo 是 null，所以两个一起给。
     */
    private val archiveFlags: Int =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            @Suppress("DEPRECATION")
            signatureFlags or PackageManager.GET_SIGNATURES
        } else {
            signatureFlags
        }

    private fun PackageManager.archiveInfo(path: String): PackageInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of((archiveFlags or PackageManager.GET_META_DATA).toLong()))
        } else {
            @Suppress("DEPRECATION")
            getPackageArchiveInfo(path, archiveFlags or PackageManager.GET_META_DATA)
        }

    private fun PackageManager.installedInfo(packageName: String): PackageInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getPackageInfo(packageName, PackageManager.PackageInfoFlags.of((signatureFlags or PackageManager.GET_META_DATA).toLong()))
        } else {
            @Suppress("DEPRECATION")
            getPackageInfo(packageName, signatureFlags or PackageManager.GET_META_DATA)
        }

    private fun PackageInfo.stamp(): ApkStamp {
        val metaData = applicationInfo?.metaData
        return ApkStamp(
            versionCode = longVersion(),
            versionName = versionName,
            edition = metaData?.getString(EDITION_KEY),
            commitTime = metaData?.getInt(COMMIT_TIME_KEY)?.takeIf { it > 0 }?.toLong(),
        )
    }

    // 键在 app 的清单里
    private const val EDITION_KEY = "io.github.gladtbam.koi.EDITION"
    private const val COMMIT_TIME_KEY = "io.github.gladtbam.koi.COMMIT_TIME"

    private fun PackageInfo.longVersion(): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) longVersionCode else @Suppress("DEPRECATION") versionCode.toLong()

    /** 现在给安装包签名的证书。 */
    private fun PackageInfo.currentSigners(): Set<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            signingInfo?.apkContentsSigners.digests()
        } else {
            @Suppress("DEPRECATION")
            signatures.digests()
        }

    /** 安装包认可的证书：现在的签名证书，加上轮换签名时证明过的旧证书。 */
    private fun PackageInfo.acceptedSigners(): Set<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = signingInfo ?: return emptySet()
            val history = if (info.hasMultipleSigners()) null else info.signingCertificateHistory
            info.apkContentsSigners.digests() + history.digests()
        } else {
            @Suppress("DEPRECATION")
            signatures.digests()
        }

    private fun Array<Signature>?.digests(): Set<String> = orEmpty().mapTo(HashSet()) { signature ->
        MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

/**
 * 用 PackageInstaller 的安装会话把安装包交给系统。系统弹出确认界面时由 [UpdateInstallReceiver] 打开；
 * 第一次安装时，系统会先要求允许 Koi 安装应用。
 */
internal object ApkInstaller {
    private const val WAITING_MS = 60L * 60 * 1000

    /**
     * 作废之前交给系统、还没有结果的会话。用户关掉系统的安装界面（比如在“不允许安装未知应用”的提示上
     * 按了取消）时系统不会结束会话，里面暂存的安装包会占着几十 MB 空间，等系统几天后才清理。
     *
     * [keepRecent] 为 true 时留下最近一小时里的：Android 11 起，用户在安装界面上允许 Koi 安装应用时系统会
     * 关掉 Koi，这时重新打开的 Koi 不能把还等着用户按“安装”的那一个作废，不然按了没反应。
     */
    fun abandonSessions(context: Context, keepRecent: Boolean = false) {
        val installer = context.packageManager.packageInstaller
        for (stale in installer.mySessions) {
            if (keepRecent && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                System.currentTimeMillis() - stale.createdMillis in 0 until WAITING_MS
            ) {
                continue
            }
            try {
                installer.abandonSession(stale.sessionId)
            } catch (_: SecurityException) {
                // 已经结束的会话
            }
        }
    }

    /** 返回安装会话的编号，安装结果按它对应。 */
    fun install(context: Context, file: File): Int {
        abandonSessions(context)
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
        }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                file.inputStream().use { input ->
                    session.openWrite("koi.apk", 0, file.length()).use { output ->
                        input.copyTo(output, 64 * 1024)
                        session.fsync(output)
                    }
                }
                // 系统要往里面填安装结果，Android 12 起必须是可变的；指向自己的接收器，别的应用拿不到
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val result = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    Intent(context, UpdateInstallReceiver::class.java),
                    flags,
                )
                session.commit(result.intentSender)
            }
            return sessionId
        } catch (e: IOException) {
            installer.abandonSession(sessionId)
            throw e
        } catch (e: RuntimeException) {
            installer.abandonSession(sessionId)
            throw IOException(e)
        }
    }
}

/** 接收系统安装的结果：需要用户确认时打开系统的确认界面，其他结果转给 [GitHubUpdates]。 */
class UpdateInstallReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    internal interface UpdatesEntryPoint {
        fun appUpdates(): GitHubUpdates
    }

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_INTENT)
            }
            confirm?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        EntryPointAccessors.fromApplication(context, UpdatesEntryPoint::class.java)
            .appUpdates()
            .onInstallResult(
                intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1),
                status,
                intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE),
            )
    }
}
