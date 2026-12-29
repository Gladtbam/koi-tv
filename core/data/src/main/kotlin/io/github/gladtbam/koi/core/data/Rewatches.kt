package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import java.time.Instant
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 重看看过的剧。
 *
 * 两种服务器的“接下来”都不列已经看完的剧，清掉看过的标记又会丢掉记录，所以由 Koi 自己记着在重看哪部、看到哪一集
 * （[RewatchRepository]），服务器上的标记不动。最近放的那一集说了算：中间跳到别的集，就从那里接着。
 * 特别篇（第 0 季）不算。手机上看的 Koi 不知道，不影响这里记的。
 *
 * 播放结束时只记下放了哪一集（[played]），接下来是哪一集等页面要的时候再问服务器，断网时也不会记错。
 */
@Singleton
class Rewatches internal constructor(
    private val store: RewatchRepository,
    private val sessions: SessionRepository,
    private val library: MediaLibraryService,
    private val events: PlaybackEvents,
    private val scope: CoroutineScope,
    private val nowMillis: () -> Long,
) {
    @Inject
    constructor(
        store: RewatchRepository,
        sessions: SessionRepository,
        library: MediaLibraryService,
        events: PlaybackEvents,
        @ApplicationScope scope: CoroutineScope,
    ) : this(store, sessions, library, events, scope, System::currentTimeMillis)

    /** 当前账号重看的各部剧接下来（或者刚看了一半）的那一集的 ID。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    val episodeIds: Flow<Set<String>> = sessions.activeSession.flatMapLatest { session ->
        if (session == null) {
            flowOf(emptySet())
        } else {
            store.rewatches(session.key).map { all ->
                all.mapTo(mutableSetOf()) { it.episodeId }
            }
        }
    }

    /** 开始重看 [seriesId]，返回要播放的第一集正片；一集都没有时算 [ServerError.ITEM_NOT_FOUND]。 */
    suspend fun start(seriesId: String): ServerResult<MediaItem> {
        val session = sessions.activeSession.first() ?: return ServerResult.Failure(ServerError.SESSION_EXPIRED)
        val first = when (val result = library.firstRegularEpisode(session, seriesId)) {
            is ServerResult.Success -> result.value ?: return ServerResult.Failure(ServerError.ITEM_NOT_FOUND)
            is ServerResult.Failure -> {
                if (result.error == ServerError.SESSION_EXPIRED) sessions.expire(session.key)
                return result
            }
        }
        val rewatch = first.toRewatch(seriesId, finished = false)
        store.update(session.key) { all -> all.filterNot { it.seriesId == seriesId } + rewatch }
        events.onUserDataChanged(seriesId)
        return ServerResult.Success(first)
    }

    /** 不再重看 [seriesId]。在应用级作用域里存，按完马上离开页面也能存上。 */
    fun stop(seriesId: String) {
        scope.launch {
            val session = sessions.activeSession.first() ?: return@launch
            store.update(session.key) { all -> all.filterNot { it.seriesId == seriesId } }
            events.onUserDataChanged(seriesId)
        }
    }

    /** 放了 [item]，[finished] 是看完了没有。不是正在重看的剧、或者是特别篇时什么也不做。 */
    suspend fun played(session: Session, item: MediaItem, finished: Boolean) {
        val seriesId = item.seriesId ?: return
        if (item.type != MediaType.EPISODE || !item.isRegular) return
        store.update(session.key) { all ->
            if (all.none { it.seriesId == seriesId }) return@update all
            all.filterNot { it.seriesId == seriesId } + item.toRewatch(seriesId, finished)
        }
    }

    /** 重看 [seriesId] 接下来该看的一集，看了一半的就是它；没有在重看、或者已经看到最后时为 null。 */
    suspend fun next(session: Session, seriesId: String): ServerResult<MediaItem?> {
        val rewatch = store.rewatches(session.key).first().firstOrNull {
            it.seriesId == seriesId
        } ?: return ServerResult.Success(null)
        if (!rewatch.finished) {
            when (val result = library.itemsByIds(session, listOf(rewatch.episodeId))) {
                is ServerResult.Success -> result.value.firstOrNull()?.let { return ServerResult.Success(it) }
                is ServerResult.Failure -> return result
            }
        }
        return locate(session, rewatch)
    }

    /**
     * 首页的“接下来”：服务器给的，加上重看的各部剧接下来的一集，最近看的在前。看了一半的已经在“继续观看”里，不重复。
     *
     * 正在重看的剧只列重看的那一集，服务器说的下一集（比如刚更新的）不列，一部剧不占两张卡片。
     * 很久没接着看的排到最后，不一直占着第一个。
     */
    suspend fun nextUp(session: Session, limit: Int): ServerResult<List<MediaItem>> = coroutineScope {
        val fromServer = async { library.nextUp(session, limit) }
        val all = store.rewatches(session.key).first().asReversed()
        if (all.isEmpty()) return@coroutineScope fromServer.await()
        val episodes = nextEpisodes(session, all)
        when (val result = fromServer.await()) {
            is ServerResult.Failure -> result
            is ServerResult.Success -> {
                val shown = all.mapNotNull { rewatch -> episodes[rewatch.seriesId]?.let { rewatch to it } }
                    .filter { (_, episode) -> episode.resumePositionMillis == null }
                val oldest = nowMillis() - RECENT_MS
                val (recent, old) = shown.partition { (rewatch, _) -> rewatch.watchedAtMillis >= oldest }
                val others = result.value.filter { it.seriesId !in episodes.keys }
                ServerResult.Success(
                    (recent.map { it.second } + others + old.map { it.second }).distinctBy { it.id }.take(limit),
                )
            }
        }
    }

    /** 正在重看的各部剧最近是什么时候看的，按剧的 ID。 */
    suspend fun watchedAt(session: Session): Map<String, Instant> =
        store.rewatches(session.key).first().associate { it.seriesId to Instant.ofEpochMilli(it.watchedAtMillis) }

    /** 各部剧接下来的一集，按剧的 ID。读不到的、已经看完的没有。 */
    private suspend fun nextEpisodes(session: Session, all: List<Rewatch>): Map<String, MediaItem> = coroutineScope {
        val waiting = all.filterNot { it.finished }
        val byId = if (waiting.isEmpty()) {
            emptyMap()
        } else {
            when (val result = library.itemsByIds(session, waiting.map { it.episodeId })) {
                is ServerResult.Success -> result.value.associateBy { it.id }
                // 连不上服务器，其余的也不用试了
                is ServerResult.Failure -> return@coroutineScope emptyMap()
            }
        }
        all.map { rewatch ->
            async {
                val episode = byId[rewatch.episodeId].takeUnless { rewatch.finished }
                    ?: (locate(session, rewatch) as? ServerResult.Success)?.value
                episode?.let { rewatch.seriesId to it }
            }
        }.awaitAll().filterNotNull().toMap()
    }

    /** 上一集看完了，或者那一集在服务器上找不到了：找到接下来的一集记下。后面没有了、整部剧都不在了时，重看结束。 */
    private suspend fun locate(session: Session, rewatch: Rewatch): ServerResult<MediaItem?> {
        val found = if (rewatch.finished) {
            nextRegular(session, rewatch)
        } else {
            library.regularEpisodeAfter(
                session,
                rewatch.seriesId,
                rewatch,
                orItself = true,
            )
        }
        val episode = when {
            found is ServerResult.Success -> found.value
            found is ServerResult.Failure && found.error == ServerError.ITEM_NOT_FOUND -> null
            else -> return found
        }
        store.update(session.key) { all ->
            // 问服务器的时候又放了别的集：以那个为准
            all.mapNotNull {
                if (it == rewatch) {
                    episode?.toRewatch(rewatch.seriesId, finished = false, rewatch.watchedAtMillis)
                } else {
                    it
                }
            }
        }
        return ServerResult.Success(episode)
    }

    private suspend fun nextRegular(session: Session, rewatch: Rewatch): ServerResult<MediaItem?> {
        val next = library.nextEpisode(session, rewatch.seriesId, rewatch.episodeId)
        return when {
            next is ServerResult.Success && next.value?.isRegular == true -> next
            next is ServerResult.Failure && next.error != ServerError.ITEM_NOT_FOUND -> next
            // 后面是特别篇，或者服务器说没有了：Emby 只往后看几集，中间缺得多时也会说没有，按季再找一遍
            else -> library.regularEpisodeAfter(session, rewatch.seriesId, rewatch, orItself = false)
        }
    }

    private fun MediaItem.toRewatch(seriesId: String, finished: Boolean, watchedAtMillis: Long = nowMillis()) = Rewatch(
        seriesId = seriesId,
        episodeId = part?.filmId ?: id,
        seasonNumber = seasonNumber,
        // 看完了一个有几集的文件，接下来是最后一集的后面
        episodeNumber = if (finished) episodeNumbers?.last else episodeNumber,
        finished = finished,
        watchedAtMillis = watchedAtMillis,
    )

    private companion object {
        /** 这么久没接着看的，在“接下来”里排到最后。 */
        val RECENT_MS = TimeUnit.DAYS.toMillis(14)
    }
}
