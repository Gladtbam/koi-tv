package io.github.gladtbam.koi.core.data.update

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.data.ApplicationScope
import io.github.gladtbam.koi.core.data.DownloadCheck
import io.github.gladtbam.koi.core.data.DownloadMirror
import io.github.gladtbam.koi.core.data.MirroredRequests
import io.github.gladtbam.koi.core.data.fonts.ImportedFonts
import io.github.gladtbam.koi.core.model.Connections
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/**
 * 从 GitHub 的发布里找新版本，下载、核对后交给系统安装。
 *
 * 正式版渠道看最新的正式发布，按版本号比较；测试版渠道看标签为 [TEST_RELEASE_TAG] 的预发布（CI 每次构建
 * main 后替换），按提交的先后比较。CI 构建默认收测试版，其他安装包默认收正式版，设置里可以改。
 *
 * 自动检查默认开，打开 Koi 时距上次检查满 24 小时才检查。自动检查找到的新版本放进 [prompt]，进首页后
 * 提示一次；用户跳过的版本不再提示。下载的安装包核对过 SHA-256、包名、版本、标准版或无遥测版和签名才交给系统安装。
 */
@Singleton
class GitHubUpdates internal constructor(
    private val target: UpdateTarget,
    private val prefs: UpdatePrefs,
    private val scope: CoroutineScope,
    private val io: CoroutineContext,
    private val http: UpdateHttp,
    private val requests: MirroredRequests,
    private val dir: File,
    private val allocatableBytes: (File) -> Long,
    /** 核对下载的安装包，它应该是 [AvailableUpdate] 说的那一个。 */
    private val verify: (File, AvailableUpdate) -> UpdateError?,
    /** 打开系统的安装界面；打不开时抛 [IOException]。 */
    private val install: (File) -> Unit,
    private val now: () -> Long,
    private val log: (String, Throwable?) -> Unit,
) : AppUpdates {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        target: UpdateTarget,
        @ApplicationScope scope: CoroutineScope,
        mirror: DownloadMirror,
        connections: Connections,
    ) : this(
        target,
        SharedUpdatePrefs(context),
        scope,
        Dispatchers.IO,
        GitHubHttp(connections),
        MirroredRequests({ mirror.address.value }, { message, error -> Log.w(TAG, message, error) }),
        File(context.cacheDir, "updates"),
        ImportedFonts.allocatableBytes(context),
        { file, update -> ApkVerifier.verify(context, file, update.versionName) },
        { ApkInstaller.install(context, it) },
        System::currentTimeMillis,
        { message, error -> Log.w(TAG, message, error) },
    )

    override val available: Boolean get() = target.apiBase != null

    override val currentVersion: String = target.versionName

    override val currentCommit: String? = target.commit?.take(7)

    private val _autoCheck = MutableStateFlow(prefs.autoCheck)

    override val autoCheck: StateFlow<Boolean> = _autoCheck.asStateFlow()

    private val _testChannel = MutableStateFlow(prefs.testChannel ?: (target.buildChannel == UpdateChannel.TEST))

    override val testChannel: StateFlow<Boolean> = _testChannel.asStateFlow()

    private val _status = MutableStateFlow(initialStatus())
    override val status: StateFlow<UpdateStatus> = _status.asStateFlow()

    private val _download = MutableStateFlow<UpdateDownload>(UpdateDownload.None)
    override val download: StateFlow<UpdateDownload> = _download.asStateFlow()

    private val _prompt = MutableStateFlow<AvailableUpdate?>(null)

    override val prompt: StateFlow<AvailableUpdate?> = _prompt.asStateFlow()

    private var checkJob: Job? = null

    /** 正在下载，或者正在打开系统的安装界面。取消以后马上换成 null，见 [ifCurrent]。 */
    private var downloadJob: Job? = null
    private var downloads = 0

    /** 等着删掉交给过系统的安装包，见 [cancelDownload]。 */
    private var cleanupJob: Job? = null

    /** 下载、核对过的安装包，打开系统的安装界面后留到用户关掉提示，或者下次打开 Koi。 */
    private val apkFile = File(dir, "update.apk")

    init {
        // 上次下载的安装包：装上后这个进程已经是新版本，没装的下次再下载
        scope.launch(io) { clearDownloads() }
    }

    override fun checkIfDue() {
        if (!available || !_autoCheck.value) return
        val last = prefs.lastCheckAt
        if (last > 0 && now() - last in 0 until CHECK_INTERVAL_MS) return
        launchCheck(auto = true)
    }

    override fun check() {
        if (available) launchCheck(auto = false)
    }

    override fun setAutoCheck(enabled: Boolean) {
        prefs.autoCheck = enabled
        _autoCheck.value = enabled
    }

    override fun setTestChannel(enabled: Boolean) {
        if (_testChannel.value == enabled) return
        prefs.testChannel = enabled
        _testChannel.value = enabled
        synchronized(this) { checkJob?.cancel() }
        cancelDownload()
        _prompt.value = null
        _status.value = initialStatus()
        check()
    }

    override fun dismissPrompt() {
        _prompt.value = null
    }

    override fun skip(update: AvailableUpdate) {
        prefs.skipped = update.key
        _prompt.value = null
    }

    override fun startDownload(update: AvailableUpdate) {
        synchronized(this) {
            if (downloadJob?.isActive == true) return
            cleanupJob?.cancel()
            _download.value = UpdateDownload.Downloading(0, update.apk.sizeBytes)
            val temp = File(dir, "update-${downloads++}.apk.part")
            downloadJob = scope.launch(io) {
                val job = coroutineContext.job
                val result = try {
                    fetchAndInstall(update, temp, job)
                } catch (e: IOException) {
                    log("下载更新 ${update.apk.name} 失败", e)
                    UpdateDownload.Failed(UpdateError.NETWORK)
                }
                ifCurrent(job) { _download.value = result }
            }
        }
    }

    /**
     * [job] 没有取消时才做 [block]。取消以后它可能还卡在网络上，要过一会儿才结束，这时用户也许又开始下载了：
     * 不能动新的那次的文件和进度。
     */
    private inline fun <T> ifCurrent(job: Job, block: () -> T): T? =
        synchronized(this) { if (downloadJob === job) block() else null }

    override fun reinstall() {
        synchronized(this) {
            if (downloadJob?.isActive == true || _download.value != UpdateDownload.Installing) return
            downloadJob = scope.launch(io) {
                if (apkFile.isFile) {
                    handToSystem(coroutineContext.job)
                } else {
                    ifCurrent(coroutineContext.job) { _download.value = UpdateDownload.Failed(UpdateError.INSTALL) }
                }
            }
        }
    }

    /** 已经交给系统的安装包过一会儿才删：按下取消时界面上可能还是“正在核对”，系统的安装界面却刚打开，正要读它。 */
    override fun cancelDownload() {
        synchronized(this) {
            val handedToSystem = _download.value == UpdateDownload.Installing
            downloadJob?.cancel()
            downloadJob = null
            _download.value = UpdateDownload.None
            if (!handedToSystem) {
                // 已经排好过一会儿再删的，系统可能还在读：取消后接着按返回键会再来一次
                if (cleanupJob?.isActive != true) apkFile.delete()
                return
            }
            cleanupJob = scope.launch(io) {
                delay(HANDOVER_MS)
                synchronized(this@GitHubUpdates) { if (isActive) apkFile.delete() }
            }
        }
    }

    private fun initialStatus(): UpdateStatus =
        if (available) UpdateStatus.Idle(prefs.lastCheckAt.takeIf { it > 0 }) else UpdateStatus.Unavailable

    private fun launchCheck(auto: Boolean) {
        synchronized(this) {
            if (checkJob?.isActive == true) return
            _status.value = UpdateStatus.Checking
            val test = _testChannel.value
            checkJob = scope.launch(io) {
                val status = try {
                    find(test)
                } catch (e: IOException) {
                    log("检查更新失败", e)
                    UpdateStatus.Failed(UpdateError.NETWORK)
                } catch (e: IllegalArgumentException) {
                    // 返回的内容认不出（包括 JSON 解析失败）
                    log("检查更新失败：返回的内容认不出", e)
                    UpdateStatus.Failed(UpdateError.NETWORK)
                }
                currentCoroutineContext().ensureActive()
                // 连不上不算检查过：电视刚开机网络还没好时，下次打开再查，不用等一天
                if (status !is UpdateStatus.Failed || status.error !in TRY_AGAIN) prefs.lastCheckAt = now()
                _status.value = status
                if (auto && status is UpdateStatus.Available && status.update.key != prefs.skipped) {
                    _prompt.value = status.update
                }
            }
        }
    }

    private fun find(test: Boolean): UpdateStatus {
        val api = checkNotNull(target.apiBase)
        val checkedAt = now()
        return if (test) {
            val release = release("$api/releases/tags/$TEST_RELEASE_TAG")
                // CI 换安装包时会先删掉旧的，这一小会儿查不到，不算没有新版本
                ?: return UpdateStatus.Failed(UpdateError.TEST_UNAVAILABLE)
            val candidate = testCandidate(release, target)
            if (candidate is Candidate.Found && !isAhead(api, target.ref, checkNotNull(candidate.commit))) {
                return UpdateStatus.UpToDate(checkedAt)
            }
            resolve(candidate, release, UpdateChannel.TEST, checkedAt)
        } else {
            val release = release("$api/releases/latest") ?: return UpdateStatus.UpToDate(checkedAt)
            val candidate = releaseCandidate(release, target)
            if (candidate is Candidate.Found && needsComparison(candidate.versionName, target) &&
                !isAhead(api, target.ref, release.tagName)
            ) {
                return UpdateStatus.UpToDate(checkedAt)
            }
            resolve(candidate, release, UpdateChannel.RELEASE, checkedAt)
        }
    }

    /** 读一个发布；GitHub 说没有时为 null。 */
    private fun release(url: String): GitHubRelease? = read(url) { body, viaMirror ->
        GitHubJson.decodeFromString(GitHubRelease.serializer(), body).let { if (viaMirror) it.withGitHubUrls() else it }
    }

    /**
     * 读 [url] 的内容，用 [parse] 认出来；GitHub 说没有，或者 [parse] 认不出返回 null 时为 null。
     * 很多镜像只管下载文件，不转发接口：它说没有不等于 GitHub 没有，给的认不出时也算连不上，换一条路。
     */
    private inline fun <T : Any> read(url: String, parse: (body: String, viaMirror: Boolean) -> T?): T? =
        requests.run(url) { address, viaMirror ->
            val body = http.getText(address)
            if (!viaMirror) return@run body?.let { parse(it, false) }
            if (body == null) throw IOException("镜像不支持检查更新")
            try {
                parse(body, true)
            } catch (e: IllegalArgumentException) {
                throw IOException("镜像返回的内容认不出", e)
            } ?: throw IOException("镜像返回的内容认不出")
        }

    /**
     * 问 GitHub [head] 是否在 [base] 之后。GitHub 不认识 [base] 时（比如正式版的版本标签已删除）
     * 无从比较，当作新版本。回答里默认带着两者之间的每个提交和文件，隔得久了有好几 MB；从第二页看起、每页一个提交，
     * 就只有十几 KB。
     */
    private fun isAhead(api: String, base: String, head: String): Boolean {
        val comparison =
            read("$api/compare/$base...$head?per_page=1&page=2") { body, _ ->
                GitHubJson.decodeFromString(GitHubComparison.serializer(), body)
            }
        return comparison == null || comparison.status == "ahead"
    }

    private fun resolve(
        candidate: Candidate,
        release: GitHubRelease,
        channel: UpdateChannel,
        checkedAt: Long,
    ): UpdateStatus = when (candidate) {
        Candidate.None -> UpdateStatus.UpToDate(checkedAt)
        is Candidate.Error -> UpdateStatus.Failed(candidate.error)
        is Candidate.Found -> {
            val asset = candidate.asset
            val sha256 = sha256Of(asset, checksums = null)
                ?: release.assets.firstOrNull { it.name == CHECKSUMS_FILE }
                    ?.let { file -> read(file.url) { body, _ -> sha256Of(asset, body) } }
            if (sha256 == null) {
                UpdateStatus.Failed(UpdateError.NO_CHECKSUM)
            } else {
                UpdateStatus.Available(
                    AvailableUpdate(
                        channel = channel,
                        versionName = candidate.versionName,
                        commit = candidate.commit?.take(7),
                        publishedAt = parseTime(release.publishedAt),
                        apk = UpdateApk(candidate.asset.name, candidate.asset.url, candidate.asset.size, sha256),
                    ),
                )
            }
        }
    }

    /** 先下载到 [temp]，[job] 是这次下载。 */
    private suspend fun fetchAndInstall(update: AvailableUpdate, temp: File, job: Job): UpdateDownload {
        val apk = update.apk
        dir.mkdirs()
        // 系统安装时还要再复制一份
        if (allocatableBytes(dir) < apk.sizeBytes * 2 + RESERVE_BYTES) {
            return UpdateDownload.Failed(UpdateError.NO_SPACE)
        }
        var handedToSystem = false
        try {
            val check = requests.download(apk.url, http::open, temp, apk.sizeBytes, apk.sha256) { received ->
                ifCurrent(job) { _download.value = UpdateDownload.Downloading(received, apk.sizeBytes) }
            }
            when (check) {
                DownloadCheck.OK -> Unit
                DownloadCheck.WRITE_FAILED -> return UpdateDownload.Failed(UpdateError.NO_SPACE)
                DownloadCheck.MISMATCH -> {
                    log("更新 ${apk.name} 和发布的 SHA-256 对不上", null)
                    return UpdateDownload.Failed(UpdateError.CHECKSUM)
                }
            }
            val renamed = ifCurrent(job) {
                _download.value = UpdateDownload.Verifying
                temp.renameTo(apkFile)
            } ?: throw CancellationException("已经取消")
            if (!renamed) return UpdateDownload.Failed(UpdateError.NO_SPACE)
            verify(apkFile, update)?.let { return UpdateDownload.Failed(it) }
            val result = handToSystem(job) ?: throw CancellationException("已经取消")
            handedToSystem = result == UpdateDownload.Installing
            return result
        } finally {
            temp.delete()
            // 交给系统后先留着：系统的安装界面被关掉时可以重新打开，见 reinstall；下次打开 Koi 时删掉
            if (!handedToSystem) ifCurrent(job) { apkFile.delete() }
        }
    }

    /**
     * 打开系统的安装界面。[job] 已经取消时不打开，返回 null。和取消用同一把锁：要么没有打开，
     * 要么打开了、[download] 也已经是 [UpdateDownload.Installing]，这时取消不会马上删掉安装包。
     */
    private fun handToSystem(job: Job): UpdateDownload? =
        ifCurrent(job) { openInstaller().also { _download.value = it } }

    private fun openInstaller(): UpdateDownload = try {
        install(apkFile)
        UpdateDownload.Installing
    } catch (e: IOException) {
        log("打不开系统的安装界面", e)
        UpdateDownload.Failed(UpdateError.INSTALL)
    } catch (e: RuntimeException) {
        // 厂商改过的系统可能不让打开；不接住的话会一直停在“正在核对”
        log("打不开系统的安装界面", e)
        UpdateDownload.Failed(UpdateError.INSTALL)
    }

    private fun clearDownloads() {
        synchronized(this) {
            if (downloadJob?.isActive != true) dir.listFiles()?.forEach { it.delete() }
        }
    }

    companion object {
        private const val TAG = "AppUpdates"

        /** 自动检查的间隔：每天最多一次。 */
        const val CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000

        /** 这些不算检查过，下次打开 Koi 再查。 */
        private val TRY_AGAIN = setOf(UpdateError.NETWORK, UpdateError.TEST_UNAVAILABLE)

        /** 系统的安装界面打开后马上会把安装包复制一份，慢的盒子上要等一会儿。 */
        const val HANDOVER_MS = 30_000L

        /** 下载并安装后至少还要留这么多空间。 */
        private const val RESERVE_BYTES = 50L * 1024 * 1024
    }
}
