package io.github.gladtbam.koi.core.data.fonts

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.data.ReadySession
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.StoredJson
import io.github.gladtbam.koi.core.fonts.FontDirs
import io.github.gladtbam.koi.core.fonts.FontFileInfo
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.RemoteFile
import io.github.gladtbam.koi.core.model.RemoteFont
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.openServerConnection
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/** 一台服务器的后备字体同步情况，设置页显示。 */
data class FallbackFontStatus(
    /** 已同步到设备上的字体。 */
    val fonts: List<LocalFont> = emptyList(),
    /** 服务器上有、因为超过 [FallbackFonts.CAP_BYTES] 没同步的文件名。 */
    val skippedForSize: List<String> = emptyList(),
    /** 服务器上有、格式不支持（WOFF/WOFF2）的文件名。 */
    val unsupported: List<String> = emptyList(),
    /** 最近一次成功同步的时间；从没同步过时为 null。 */
    val lastSyncMillis: Long? = null,
    val syncing: Boolean = false,
    /** 最近一次同步失败的原因；Emby 是 [ServerError.NOT_SUPPORTED]。 */
    val error: ServerError? = null,
    /** 最近一次同步有几个字体没下载成功（保留了旧文件的不算）。 */
    val failedDownloads: Int = 0,
    /** 最近一次同步有几个因为存储空间不够没有下载。 */
    val skippedForSpace: Int = 0,
)

/**
 * Jellyfin 的后备字体：管理员在服务器上指定一个字体文件夹，客户端下载后给字幕用，字幕指定的字体
 * 片子里没带、设备上也没有时就能用上原字体。Jellyfin 网页端的做法也是全部下载，所以这个文件夹通常不大。
 *
 * 每台服务器一个文件夹（[FontDirs.fallback]），libass 创建播放器时扫描当前服务器的那个。按服务器给的顺序同步，
 * 合计不超过 [CAP_BYTES]，超出的跳过；只下载新增和改过的，服务器上删掉的也从设备上删掉。
 * 应用启动和换账号时在后台同步一次，设置页也可以手动同步。
 */
@Singleton
class FallbackFonts internal constructor(
    private val root: File,
    private val playbackService: PlaybackService,
    private val sessionRepository: SessionRepository,
    private val readySession: ReadySession,
    private val download: (RemoteFile, File) -> Unit,
    private val now: () -> Long,
    private val freeBytes: (File) -> Long,
) {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        playbackService: PlaybackService,
        sessionRepository: SessionRepository,
        readySession: ReadySession,
        routes: ServerRoutes,
    ) : this(
        FontDirs.fallbackRoot(context),
        playbackService,
        sessionRepository,
        readySession,
        { file, target -> httpDownload(file, routes, target) },
        System::currentTimeMillis,
        ImportedFonts.allocatableBytes(context),
    )

    private val mutex = Mutex()
    private val json = StoredJson

    private val _status = MutableStateFlow<Map<String, FallbackFontStatus>>(emptyMap())

    /** 按服务器 ID。还没读过的服务器不在里面，见 [load]。 */
    val status: StateFlow<Map<String, FallbackFontStatus>> = _status.asStateFlow()

    /** 应用启动时调用：换到 Jellyfin 账号时过一会儿同步，删掉已经没有账号的服务器的字体。 */
    fun start(scope: CoroutineScope) {
        scope.launch {
            sessionRepository.sessions.collectLatest { sessions ->
                withContext(Dispatchers.IO) { removeOtherServers(sessions.map { it.server.id }.toSet()) }
            }
        }
        scope.launch {
            readySession.session.collectLatest { session ->
                if (session == null) return@collectLatest
                // 让首页先加载
                delay(START_DELAY_MS)
                sync(session)
            }
        }
    }

    /** 读出设备上记下的同步情况（不连服务器）。 */
    suspend fun load(serverId: String) {
        if (serverId in _status.value) return
        val loaded = withContext(Dispatchers.IO) { statusFromDisk(serverId) }
        _status.update { if (serverId in it) it else it + (serverId to loaded) }
    }

    /**
     * 和服务器同步一次。同一时间只有一次同步。
     * 切换账号时同步会被取消：每下载完一个字体看一次，不再接着下载旧账号的字体，也不再显示“同步中”。
     */
    suspend fun sync(session: Session) = mutex.withLock {
        val serverId = session.server.id
        load(serverId)
        _status.update { it + (serverId to (it[serverId] ?: FallbackFontStatus()).copy(syncing = true)) }
        try {
            val result = playbackService.fallbackFonts(session)
            val status = withContext(Dispatchers.IO) {
                when (result) {
                    is ServerResult.Success -> syncFiles(session, result.value)
                    // 连不上时保留已经同步的字体
                    is ServerResult.Failure -> statusFromDisk(serverId).copy(error = result.error)
                }
            }
            _status.update { it + (serverId to status) }
        } finally {
            if (_status.value[serverId]?.syncing == true) {
                val onDisk = withContext(NonCancellable + Dispatchers.IO) { statusFromDisk(serverId) }
                _status.update { it + (serverId to onDisk) }
            }
        }
    }

    /** 删掉设备上所有服务器的后备字体。下次打开 Koi 或手动同步时重新下载。正在同步时等它结束。 */
    suspend fun clear() = mutex.withLock {
        withContext(Dispatchers.IO) { root.listFiles().orEmpty().forEach { it.deleteRecursively() } }
        // 记下的同步情况也没了，打开过的服务器改成没同步过
        _status.update { status -> status.mapValues { FallbackFontStatus() } }
    }

    private suspend fun syncFiles(session: Session, remote: List<RemoteFont>): FallbackFontStatus {
        val serverId = session.server.id
        val dir = FontDirs.fallbackDir(root, serverId)
        val staging = FontDirs.staging(dir)
        val previous = readIndex(serverId)
        val plan = planFallbackSync(remote, CAP_BYTES)
        val kept = mutableListOf<IndexEntry>()
        var failed = 0
        var noSpace = 0
        dir.mkdirs()
        staging.mkdirs()
        for (font in plan.wanted) {
            currentCoroutineContext().ensureActive()
            val local = File(dir, ImportedFonts.safeFileName(font.name))
            val old = previous?.fonts?.firstOrNull { it.name == font.name }
            val entry = IndexEntry(font.name, local.name, font.sizeBytes, font.modifiedMillis)
            if (old == entry && local.length() == font.sizeBytes) {
                kept += entry
                continue
            }
            // 旧文件还在时，这次没换成新的就先接着用旧的
            val keepOld = { if (old != null && local.exists()) kept += old }
            if (freeBytes(staging) < ImportedFonts.RESERVED_SPACE_BYTES + font.sizeBytes) {
                noSpace++
                keepOld()
                continue
            }
            val temp = try {
                File.createTempFile("fallback", ".tmp", staging)
            } catch (e: IOException) {
                Log.w(TAG, "建不了临时文件", e)
                failed++
                keepOld()
                continue
            }
            try {
                download(playbackService.fallbackFontFile(session, font.name), temp)
                if (FontFileInfo.read(temp) == null) {
                    Log.w(TAG, "不是能用的字体：${font.name}")
                    failed++
                    keepOld()
                    continue
                }
                // 改名会直接替换旧文件；先删旧的的话，改名失败时旧的也没了
                if (temp.renameTo(local)) {
                    kept += entry
                } else {
                    failed++
                    keepOld()
                }
            } catch (e: IOException) {
                Log.w(TAG, "下载失败：${font.name}", e)
                failed++
                keepOld()
            } finally {
                temp.delete()
            }
        }
        val keptFiles = kept.map { it.file }.toSet()
        dir.listFiles().orEmpty().filter { it.name !in keptFiles }.forEach { it.delete() }
        val index = FallbackIndex(
            fonts = kept,
            skippedForSize = plan.skippedForSize.map { it.name },
            unsupported = plan.unsupported.map { it.name },
            lastSyncMillis = now(),
        )
        writeIndex(serverId, index)
        return index.toStatus(dir).copy(failedDownloads = failed, skippedForSpace = noSpace)
    }

    private fun statusFromDisk(serverId: String): FallbackFontStatus =
        readIndex(serverId)?.toStatus(FontDirs.fallbackDir(root, serverId)) ?: FallbackFontStatus()

    private fun FallbackIndex.toStatus(dir: File) = FallbackFontStatus(
        fonts = ImportedFonts.listFonts(dir),
        skippedForSize = skippedForSize,
        unsupported = unsupported,
        lastSyncMillis = lastSyncMillis,
    )

    private fun removeOtherServers(serverIds: Set<String>) {
        val keep = serverIds.map { FontDirs.fallbackDir(root, it).name }.toSet()
        val staging = FontDirs.staging(FontDirs.fallbackDir(root, "_")).name
        root.listFiles().orEmpty().forEach { file ->
            val name = file.name.removeSuffix(INDEX_SUFFIX)
            if (file.name != staging && name !in keep) file.deleteRecursively()
        }
    }

    /** 放在字体文件夹外面，fontconfig 不用去读它。 */
    private fun indexFile(serverId: String) = File(root, FontDirs.fallbackDir(root, serverId).name + INDEX_SUFFIX)

    private fun readIndex(serverId: String): FallbackIndex? =
        try {
            indexFile(serverId).takeIf { it.exists() }?.readText()?.let { json.decodeFromString<FallbackIndex>(it) }
        } catch (e: IOException) {
            Log.w(TAG, "同步记录读不了", e)
            null
        } catch (e: SerializationException) {
            Log.w(TAG, "同步记录损坏", e)
            null
        }

    private fun writeIndex(serverId: String, index: FallbackIndex) {
        try {
            root.mkdirs()
            val file = indexFile(serverId)
            val temp = File(root, file.name + ".tmp")
            temp.writeText(json.encodeToString(FallbackIndex.serializer(), index))
            if (!temp.renameTo(file)) temp.delete()
        } catch (e: IOException) {
            Log.w(TAG, "同步记录写不了", e)
        }
    }

    @Serializable
    internal data class IndexEntry(val name: String, val file: String, val size: Long, val modified: Long?)

    @Serializable
    internal data class FallbackIndex(
        val fonts: List<IndexEntry>,
        val skippedForSize: List<String> = emptyList(),
        val unsupported: List<String> = emptyList(),
        val lastSyncMillis: Long? = null,
    )

    companion object {
        private const val TAG = "FallbackFonts"

        /** 每台服务器最多同步这么多。 */
        const val CAP_BYTES = 100L * 1024 * 1024

        private const val START_DELAY_MS = 10_000L
        private const val INDEX_SUFFIX = ".json"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000

        private fun httpDownload(file: RemoteFile, routes: ServerRoutes, target: File) {
            val connection = openServerConnection(URL(file.url), file.headers, routes) {
                it.connectTimeout = CONNECT_TIMEOUT_MS
                it.readTimeout = READ_TIMEOUT_MS
            }.connection
            try {
                val code = connection.responseCode
                if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
                connection.inputStream.use { input ->
                    target.outputStream().use { output ->
                        val copied = ImportedFonts.copyAtMost(input, output, ImportedFonts.MAX_FONT_BYTES + 1)
                        if (copied > ImportedFonts.MAX_FONT_BYTES) throw IOException("字体太大")
                    }
                }
            } finally {
                connection.disconnect()
            }
        }
    }
}

internal data class FallbackPlan(
    val wanted: List<RemoteFont>,
    val skippedForSize: List<RemoteFont>,
    val unsupported: List<RemoteFont>,
)

/**
 * 按服务器给的顺序挑要同步的字体：格式支持、合计不超过 [capBytes]。放不下的跳过，后面更小的仍然可能放得下。
 * 同名的只取第一个。
 */
internal fun planFallbackSync(remote: List<RemoteFont>, capBytes: Long): FallbackPlan {
    val wanted = mutableListOf<RemoteFont>()
    val skipped = mutableListOf<RemoteFont>()
    val unsupported = mutableListOf<RemoteFont>()
    val names = mutableSetOf<String>()
    var total = 0L
    for (font in remote) {
        if (!names.add(ImportedFonts.safeFileName(font.name).lowercase())) continue
        val extension = font.name.substringAfterLast('.', "").lowercase()
        when {
            extension !in ImportedFonts.FONT_EXTENSIONS -> unsupported += font
            font.sizeBytes > ImportedFonts.MAX_FONT_BYTES || total + font.sizeBytes > capBytes -> skipped += font
            else -> {
                wanted += font
                total += font.sizeBytes
            }
        }
    }
    return FallbackPlan(wanted, skipped, unsupported)
}
