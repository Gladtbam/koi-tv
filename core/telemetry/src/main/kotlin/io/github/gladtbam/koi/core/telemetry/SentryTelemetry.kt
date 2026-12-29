package io.github.gladtbam.koi.core.telemetry

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.model.PendingCrash
import io.github.gladtbam.koi.core.model.PlaybackIssue
import io.github.gladtbam.koi.core.model.Telemetry
import io.github.gladtbam.koi.core.model.TelemetryConsent
import io.sentry.Sentry
import io.sentry.SentryEvent
import io.sentry.SentryLevel
import io.sentry.SentryOptions
import io.sentry.android.core.SentryAndroid
import io.sentry.android.core.SentryAndroidOptions
import io.sentry.protocol.Message
import io.sentry.protocol.SentryId
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 用 Sentry 的 SDK 把错误报告发到开发者自己部署的 GlitchTip。
 *
 * - 用户同意后：启动时初始化 Sentry，收集 Java 和原生库（libass、FFmpeg）的崩溃、卡死，以及 [reportPlaybackIssue]
 *   报告的播放问题。不统计会话和使用情况，不截图，不记录界面操作。
 * - 没同意时：不初始化 Sentry，只在电视上记下 Java 崩溃（[CrashRecord]），下次打开时问用户要不要发这一份。
 *   原生库的崩溃这时记不到。
 *
 * 所有报告发出前都经过 [ReportScrubber]。
 */
@Singleton
class SentryTelemetry @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val config: TelemetryConfig,
) : Telemetry {

    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val crashFile = File(context.filesDir, "telemetry/pending-crash.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sendLock = Mutex()
    private val playbackIssues = AtomicInteger()

    override val available: Boolean = config.dsn.isNotBlank()

    private val _consent = MutableStateFlow(if (available) readConsent() else TelemetryConsent.DISABLED)
    override val consent: StateFlow<TelemetryConsent> = _consent.asStateFlow()

    private val _pendingCrash = MutableStateFlow<CrashRecord?>(null)
    private val _pendingCrashSummary = MutableStateFlow<PendingCrash?>(null)
    override val pendingCrash: StateFlow<PendingCrash?> = _pendingCrashSummary.asStateFlow()

    /** Sentry 正以收集所有报告的方式运行。 */
    @Volatile
    private var collecting = false

    /** 开、关 Sentry 都在这个锁里做：只发一份的时候用户正好开了错误报告，不能把刚开的关掉。 */
    private val sentryLock = Any()

    override fun start() {
        if (!available) return
        installCrashRecorder()
        if (_consent.value == TelemetryConsent.ENABLED) {
            startCollecting()
            return
        }
        // 读写文件不占启动的时间
        scope.launch {
            sendLock.withLock {
                // 开着的时候发生、还没发出的报告留在 Sentry 的缓存目录里；关掉以后不再发
                synchronized(sentryLock) { if (!collecting) deleteSentryCache() }
                // 读的时候用户正好同意了：之前记下的那一份也一起发，见 setConsent
                setPending(readPending())
            }
            if (_consent.value == TelemetryConsent.ENABLED) sendPendingCrash()
        }
    }

    override fun setConsent(enabled: Boolean) {
        if (!available) return
        val value = if (enabled) TelemetryConsent.ENABLED else TelemetryConsent.DISABLED
        preferences.edit { putString(KEY_CONSENT, value.name) }
        _consent.value = value
        if (enabled) {
            startCollecting()
            // 同意了，没同意之前记下的那一份也一起发
            if (_pendingCrash.value != null) scope.launch { sendPendingCrash() }
        } else {
            stopCollecting()
            discardPendingCrash()
        }
    }

    override fun reportPlaybackIssue(issue: PlaybackIssue) {
        if (!collecting || playbackIssues.incrementAndGet() > MAX_PLAYBACK_ISSUES) return
        val details = issue.details.toSortedMap()
        val event = SentryEvent().apply {
            level = SentryLevel.WARNING
            logger = "playback"
            message = Message().apply { formatted = "Playback issue: ${issue.kind.id}" }
            setTag("playback.kind", issue.kind.id)
            setTag("playback.method", issue.method)
            issue.errorCode?.let { setTag("playback.error", it) }
            details["video.codec"]?.let { setTag("video.codec", it) }
            details["audio.codec"]?.let { setTag("audio.codec", it) }
            // 同一类问题、同一种视频编码、同一个错误归成一组
            fingerprints = listOf("playback", issue.kind.id, details["video.codec"] ?: "-", issue.errorCode ?: "-")
            contexts["playback"] = details
        }
        Sentry.captureEvent(event)
    }

    override suspend fun sendPendingCrash(): Boolean = withContext(Dispatchers.IO) {
        sendLock.withLock {
            val record = _pendingCrash.value ?: return@withLock false
            deletePending()
            val sendOnce = synchronized(sentryLock) {
                if (!collecting) initSentry(collect = false)
                !collecting
            }
            val id = runCatching { Sentry.captureEvent(record.toSentryEvent()) }.getOrDefault(SentryId.EMPTY_ID)
            Sentry.flush(FLUSH_TIMEOUT_MS)
            // 发的时候用户开了错误报告：Sentry 已经换成收集所有报告的那个，不关
            if (sendOnce) synchronized(sentryLock) { if (!collecting) Sentry.close() }
            id != SentryId.EMPTY_ID
        }
    }

    override fun discardPendingCrash() {
        deletePending()
    }

    private fun startCollecting() {
        synchronized(sentryLock) {
            if (collecting) return
            initSentry(collect = true)
            collecting = true
        }
    }

    private fun stopCollecting() {
        synchronized(sentryLock) {
            if (!collecting) return
            collecting = false
            Sentry.close()
            deleteSentryCache()
        }
    }

    /**
     * [collect] 为 false 时只用来发一份电视上记下的崩溃：不接管崩溃处理，不监测卡死，不加载原生库。
     */
    private fun initSentry(collect: Boolean) {
        SentryAndroid.init(context) { options: SentryAndroidOptions ->
            options.dsn = config.dsn
            options.environment = config.environment
            config.tags.forEach { (key, value) -> options.setTag(key, value) }

            options.isSendDefaultPii = false
            options.isEnableAutoSessionTracking = false
            options.isSendClientReports = false
            options.tracesSampleRate = null
            options.isAttachScreenshot = false
            options.isAttachViewHierarchy = false
            options.isEnableUserInteractionBreadcrumbs = false
            options.isEnableUserInteractionTracing = false
            options.isEnableSystemEventBreadcrumbs = false
            options.isEnableNetworkEventBreadcrumbs = false
            options.isEnableAutoActivityLifecycleTracing = false
            options.isEnableFramesTracking = false
            options.isEnableRootCheck = false
            options.isReportHistoricalAnrs = false
            options.isReportHistoricalTombstones = false

            options.isEnableUncaughtExceptionHandler = collect
            options.isAnrEnabled = collect
            options.isEnableNdk = collect
            options.isTombstoneEnabled = collect
            options.isEnableActivityLifecycleBreadcrumbs = collect
            options.isEnableAppLifecycleBreadcrumbs = collect
            options.isEnableAppComponentBreadcrumbs = collect

            options.beforeSend = SentryOptions.BeforeSendCallback { event, _ ->
                ReportScrubber.event(event, context.packageName)
            }
            options.beforeBreadcrumb = SentryOptions.BeforeBreadcrumbCallback { breadcrumb, _ ->
                ReportScrubber.breadcrumb(breadcrumb)
            }
        }
    }

    /**
     * 没开错误报告时把 Java 崩溃记在电视上。开着时 Sentry 自己的崩溃处理排在前面，这里不再记。
     */
    private fun installCrashRecorder() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            if (_consent.value != TelemetryConsent.ENABLED) {
                try {
                    writePending(CrashRecord.of(error, thread.name, System.currentTimeMillis()))
                } catch (e: Exception) {
                    Log.w(TAG, "记不下崩溃", e)
                }
            }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun readConsent(): TelemetryConsent = preferences.getString(KEY_CONSENT, null)
        ?.let { name -> TelemetryConsent.entries.firstOrNull { it.name == name } }
        ?: TelemetryConsent.UNASKED

    private fun readPending(): CrashRecord? =
        runCatching { crashFile.takeIf { it.isFile }?.readText() }.getOrNull()?.let(CrashRecord::fromJson)

    private fun writePending(record: CrashRecord) {
        crashFile.parentFile?.mkdirs()
        val temp = File(crashFile.parentFile, crashFile.name + ".tmp")
        temp.writeText(record.toJson())
        if (!temp.renameTo(crashFile)) {
            crashFile.writeText(record.toJson())
            temp.delete()
        }
    }

    private fun deletePending() {
        crashFile.delete()
        setPending(null)
    }

    private fun setPending(record: CrashRecord?) {
        _pendingCrash.value = record
        _pendingCrashSummary.value = record?.let { PendingCrash(it.timeMillis, it.summary()) }
    }

    /** Sentry 把还没发出的报告存在 cacheDir/sentry 下。 */
    private fun deleteSentryCache() {
        File(context.cacheDir, "sentry").deleteRecursively()
    }

    private companion object {
        const val TAG = "SentryTelemetry"
        const val PREFERENCES = "telemetry"
        const val KEY_CONSENT = "consent"

        /** 每次打开 Koi 最多报告这么多次播放问题，免得一个问题反复报告。 */
        const val MAX_PLAYBACK_ISSUES = 20
        const val FLUSH_TIMEOUT_MS = 10_000L
    }
}
