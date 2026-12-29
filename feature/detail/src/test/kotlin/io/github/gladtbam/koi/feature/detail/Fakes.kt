package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.data.PlaybackPrefetch
import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.MissingEpisode
import io.github.gladtbam.koi.core.model.PersonDetail
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.core.model.WatchHistoryPage
import io.github.gladtbam.koi.core.testing.unused
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job

fun audio(index: Int, isDefault: Boolean = false) = AudioTrack(
    index = index,
    codec = "aac",
    profile = null,
    language = "jpn",
    title = null,
    channels = 2,
    isDefault = isDefault,
)

fun subtitle(index: Int) = SubtitleTrack(
    index = index,
    codec = "ass",
    language = "chi",
    title = null,
    isDefault = false,
    isForced = false,
    isExternal = false,
    isHearingImpaired = false,
)

fun version(
    id: String,
    audio: List<AudioTrack> = listOf(audio(1), audio(2)),
    subtitles: List<SubtitleTrack> = listOf(subtitle(3), subtitle(4)),
    defaultAudio: Int? = 2,
    defaultSubtitle: Int? = 4,
) = MediaVersion(
    id = id, name = id, container = "mkv", sizeBytes = null, bitrate = null, video = null,
    audioTracks = audio, subtitleTracks = subtitles, defaultAudioIndex = defaultAudio,
    defaultSubtitleIndex = defaultSubtitle,
)

fun detail(item: MediaItem, versions: List<MediaVersion> = emptyList()) = ItemDetail(
    item = item, originalTitle = null, overview = null, genres = emptyList(), officialRating = null,
    communityRating = null, endYear = null, continuing = false, backdrop = null, versions = versions,
)

fun season(id: String, number: Int) =
    MediaItem(id = id, type = MediaType.SEASON, name = "第 $number 季", seriesId = "series", seasonNumber = number)

fun episode(id: String, seasonId: String, resume: Long? = null) = MediaItem(
    id = id,
    type = MediaType.EPISODE,
    name = "集 $id",
    seriesId = "series",
    seasonId = seasonId,
    seasonNumber = 1,
    episodeNumber = 1,
    resumePositionMillis = resume,
)

class FakeMediaLibraryService : MediaLibraryService by unused() {
    val details = mutableMapOf<String, ServerResult<ItemDetail>>()
    var seasons: ServerResult<List<MediaItem>> = ServerResult.Success(emptyList())
    var nextUp: ServerResult<MediaItem?> = ServerResult.Success(null)
    val episodes = mutableMapOf<String, ServerResult<List<MediaItem>>>()
    val episodesRequested = mutableListOf<String>()

    /** 不为空时等它完成才给出单集，模拟还在读。 */
    var episodesGate: CompletableDeferred<Unit>? = null

    /** 整部剧缺失的集，以及请求过几次。 */
    var missing: ServerResult<List<MissingEpisode>> = ServerResult.Success(emptyList())
    var missingRequests = 0

    /** 收藏和标记看过的结果，以及收到的请求：(条目, 新的值)。 */
    var userDataResult: ServerResult<Unit> = ServerResult.Success(Unit)

    /** 不为空时存收藏、看过要等它完成，模拟网络慢。 */
    var savingGate: CompletableDeferred<Unit>? = null
    val favoriteRequests = mutableListOf<Pair<String, Boolean>>()
    val playedRequests = mutableListOf<Pair<String, Boolean>>()

    /** 人物页：人物资料和作品，按人物 ID 查；没有的当作找不到。 */
    val persons = mutableMapOf<String, ServerResult<PersonDetail>>()
    val personWorks = mutableMapOf<String, ServerResult<List<MediaItem>>>()
    var personItemRequests = 0

    /** 合集和它们的内容、相似条目、按 ID 取的条目。默认都是空的，详情页下面就不显示那几行。 */
    var collections: ServerResult<List<MediaItem>> = ServerResult.Success(emptyList())

    /** 不为空时等它完成才给出合集，模拟合集很多、还在读。 */
    var collectionsGate: CompletableDeferred<Unit>? = null
    val collectionContents = mutableMapOf<String, ServerResult<List<String>>>()
    val similar = mutableMapOf<String, ServerResult<List<MediaItem>>>()
    val itemsById = mutableMapOf<String, MediaItem>()
    val extras = mutableMapOf<String, ServerResult<List<MediaItem>>>()

    override suspend fun resumeItems(session: Session, limit: Int): ServerResult<List<MediaItem>> = error("详情页用不到")
    override suspend fun watchHistory(session: Session, startIndex: Int, limit: Int): ServerResult<WatchHistoryPage> =
        error("详情页用不到")

    override suspend fun setFavorite(session: Session, itemId: String, favorite: Boolean): ServerResult<Unit> {
        favoriteRequests += itemId to favorite
        savingGate?.await()
        return userDataResult
    }

    override suspend fun setPlayed(session: Session, itemId: String, played: Boolean): ServerResult<Unit> {
        playedRequests += itemId to played
        savingGate?.await()
        return userDataResult
    }

    override suspend fun itemDetail(session: Session, itemId: String) =
        details[itemId] ?: ServerResult.Failure(ServerError.ITEM_NOT_FOUND)

    override suspend fun seasons(session: Session, seriesId: String) = seasons

    override suspend fun seriesNextUp(session: Session, seriesId: String) = nextUp
    override suspend fun episodes(session: Session, seriesId: String, seasonId: String): ServerResult<List<MediaItem>> {
        episodesRequested += seasonId
        episodesGate?.await()
        return episodes[seasonId] ?: ServerResult.Success(emptyList())
    }

    /** 每一集的下一集；没写的当作最后一集。 */
    val nextEpisodes = mutableMapOf<String, ServerResult<MediaItem?>>()

    override suspend fun nextEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?> =
        nextEpisodes[episodeId] ?: ServerResult.Success(null)

    override suspend fun missingEpisodes(session: Session, seriesId: String): ServerResult<List<MissingEpisode>> {
        missingRequests++
        return missing
    }

    override suspend fun itemsByIds(session: Session, ids: List<String>): ServerResult<List<MediaItem>> =
        ServerResult.Success(ids.mapNotNull(itemsById::get))

    override suspend fun person(session: Session, personId: String): ServerResult<PersonDetail> =
        persons[personId] ?: ServerResult.Failure(ServerError.ITEM_NOT_FOUND)

    override suspend fun personItems(session: Session, personId: String, limit: Int): ServerResult<List<MediaItem>> {
        personItemRequests++
        return personWorks[personId] ?: ServerResult.Failure(ServerError.ITEM_NOT_FOUND)
    }

    override suspend fun collections(session: Session): ServerResult<List<MediaItem>> {
        collectionsGate?.await()
        return collections
    }

    override suspend fun collectionItemIds(session: Session, collectionId: String): ServerResult<List<String>> =
        collectionContents[collectionId] ?: ServerResult.Failure(ServerError.ITEM_NOT_FOUND)

    override suspend fun similarItems(session: Session, itemId: String, limit: Int): ServerResult<List<MediaItem>> =
        similar[itemId] ?: ServerResult.Success(emptyList())

    override suspend fun extras(session: Session, itemId: String): ServerResult<List<MediaItem>> =
        extras[itemId] ?: ServerResult.Success(emptyList())
}

/** 接口里测试用不到的方法，调用就报错。 */
private inline fun <reified T : Any> unused(): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
        error("测试里用不到 ${method.name}")
    } as T

/** 记下详情页告诉它显示了哪些条目。 */
class FakePlaybackPrefetch : PlaybackPrefetch {
    val shown = mutableListOf<String>()

    /** 在后台量网速的任务。 */
    var measuring: Job = Job().apply { complete() }

    override fun itemShown(session: Session, detail: ItemDetail): Job {
        shown += detail.item.id
        return measuring
    }

    override fun recentDetail(session: Session, itemId: String): ItemDetail? = null
}
