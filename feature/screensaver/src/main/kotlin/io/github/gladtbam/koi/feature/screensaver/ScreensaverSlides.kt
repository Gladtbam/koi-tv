package io.github.gladtbam.koi.feature.screensaver

import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.MediaLibraries
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.ScreensaverSettings
import io.github.gladtbam.koi.core.data.ServerAddresses
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * 屏保的一页。[item] 为 null 表示还没有图可放（没登录、服务器连不上、媒体库里没有背景图），只显示时钟。
 * [index] 每页加一，用来换文字的位置，免得一直显示在同一处烧屏。
 */
data class ScreensaverSlide(val item: MediaItem?, val index: Int)

/**
 * 屏保轮流显示的内容：从当前账号的媒体库里（设置里可以去掉几个）随机取一批有背景图的电影和剧集，一张张放，放完再取一批。
 * 每张图先下载好再换上，换的时候不会先黑一下；下载失败的跳过。
 * 账号有 PIN 而还没输入过、或者离开 Koi 太久又上了锁时只显示时钟，不在客厅里放出这个账号的内容。
 */
class ScreensaverSlides @Inject constructor(
    private val sessionRepository: SessionRepository,
    private val gate: AccountGate,
    private val addresses: ServerAddresses,
    private val libraryService: MediaLibraryService,
    private val libraries: MediaLibraries,
    private val homeLayouts: HomeLayoutRepository,
    private val playbackSettings: PlaybackSettingsRepository,
) {
    val settings: Flow<ScreensaverSettings> = playbackSettings.settings.map { it.screensaver }.distinctUntilChanged()

    /**
     * 每隔 [ScreensaverSettings.slideSeconds] 给出下一页。[preload] 下载一张图，成功时返回 true。
     *
     * 一张图都还没放过时取不到就给出只有时钟的一页，隔 [RETRY_MILLIS] 再试；放过图以后取不到（比如网络断了一下）
     * 就继续显示上一张，不换成只有时钟。
     */
    fun slides(preload: suspend (ItemImage) -> Boolean): Flow<ScreensaverSlide> = flow {
        val queue = ArrayDeque<MediaItem>()
        var index = 0
        var lastId: String? = null
        while (true) {
            // 每一页都看一次：取来的一批能放很久，中间账号可能上锁或者退出了
            if (openAccount() == null) {
                queue.clear()
                lastId = null
            }
            val item = next(queue, lastId, preload)
            when {
                item != null -> {
                    emit(ScreensaverSlide(item, index++))
                    lastId = item.id
                    delay(settings.first().slideSeconds * 1000L)
                }
                lastId == null -> {
                    emit(ScreensaverSlide(null, index++))
                    delay(RETRY_MILLIS)
                }
                else -> delay(RETRY_MILLIS)
            }
        }
    }

    /** 下一张下载好了的图；最多试 [MAX_ATTEMPTS] 张，都不行时返回 null。 */
    private suspend fun next(
        queue: ArrayDeque<MediaItem>,
        lastId: String?,
        preload: suspend (ItemImage) -> Boolean,
    ): MediaItem? {
        repeat(MAX_ATTEMPTS) {
            if (queue.isEmpty() && !refill(queue)) return null
            val item = queue.removeFirst()
            // 新的一批是重新随机的，第一张可能正好是刚放过的那张
            if (item.id == lastId) return@repeat
            val image = item.backdrop ?: return@repeat
            if (preload(image)) return item
        }
        return null
    }

    /** 取一批新的；没登录、出错或一张都没有时返回 false。 */
    private suspend fun refill(queue: ArrayDeque<MediaItem>): Boolean {
        val key = openAccount() ?: return false
        // 屏保启动时 Koi 可能没在运行，服务器有几个地址时先选一个
        addresses.prepare(key)
        val session = sessionRepository.activeSession.first()?.takeIf { it.key == key } ?: return false
        queue.addAll(batch(session).filter { it.backdrop != null })
        return queue.isNotEmpty()
    }

    /**
     * 去掉了几个媒体库时，向其余的各要几张再打乱：服务器一次只能限定一个媒体库。
     * 读不到有哪些媒体库时一张都不放，不冒险放出去掉的那几个的。
     */
    private suspend fun batch(session: Session): List<MediaItem> {
        val excluded = homeLayouts.layout(session.key).first().screensaverExcluded
        if (excluded.isEmpty()) return libraryService.randomBackdrops(session, BATCH_SIZE).orNone()
        val all = (libraries.get(session) as? ServerResult.Success)?.value.orEmpty()
        val used = all.filter { it.type.hasBackdrops && it.id !in excluded }
        if (used.isEmpty()) return emptyList()
        val each = (BATCH_SIZE + used.size - 1) / used.size
        return coroutineScope {
            used.map { async { libraryService.randomBackdrops(session, each, it.id).orNone() } }.awaitAll()
        }.flatten().distinctBy { it.id }.shuffled()
    }

    private fun ServerResult<List<MediaItem>>.orNone(): List<MediaItem> =
        (this as? ServerResult.Success)?.value.orEmpty()

    /** 当前账号的 key；没登录或者上着锁时为 null。 */
    private suspend fun openAccount(): String? =
        sessionRepository.activeSession.first()?.key?.takeIf { gate.isOpen(it) }

    internal companion object {
        /** 取不到图时隔多久再试。 */
        const val RETRY_MILLIS = 30_000L

        /** 一次取多少项：每张 20 秒时一批大约放 10 分钟。 */
        const val BATCH_SIZE = 30

        /** 连着下载失败几张就先不试了，免得服务器出问题时一直请求。 */
        const val MAX_ATTEMPTS = 5
    }
}
