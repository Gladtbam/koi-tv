package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.data.AudioTrackTraits
import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.data.PlaybackPrefetch
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.SubtitleTrackTraits
import io.github.gladtbam.koi.core.data.TrackPreference
import io.github.gladtbam.koi.core.data.VersionTraits
import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseName
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.FilterOptions
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.ItemPage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PersonDetail
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.SearchName
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.core.model.UpcomingEpisode
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.core.model.WatchHistoryPage
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

val testSession = Session(
    server = ServerInfo(
        id = "server-1",
        name = "家里的 NAS",
        version = "12.0.0",
        type = ServerType.JELLYFIN,
        baseUrl = "http://192.168.1.10:8096",
    ),
    userId = "user-1",
    userName = "小明",
    accessToken = "token-1",
)

fun audio(index: Int, isDefault: Boolean = false) = AudioTrack(
    index = index, codec = "aac", profile = null, language = "jpn", title = null, channels = 2, isDefault = isDefault,
)

fun subtitle(index: Int) = SubtitleTrack(
    index = index, codec = "ass", language = "chi", title = null,
    isDefault = false, isForced = false, isExternal = false, isHearingImpaired = false,
)

fun version(
    id: String,
    audio: List<AudioTrack> = listOf(audio(1), audio(2)),
    subtitles: List<SubtitleTrack> = listOf(subtitle(3), subtitle(4)),
    defaultAudio: Int? = 2,
    defaultSubtitle: Int? = 4,
) = MediaVersion(
    id = id, name = id, container = "mkv", sizeBytes = null, bitrate = null, video = null,
    audioTracks = audio, subtitleTracks = subtitles, defaultAudioIndex = defaultAudio, defaultSubtitleIndex = defaultSubtitle,
)

fun detail(item: MediaItem, versions: List<MediaVersion> = emptyList()) = ItemDetail(
    item = item, originalTitle = null, overview = null, genres = emptyList(), officialRating = null,
    communityRating = null, endYear = null, continuing = false, backdrop = null, versions = versions,
)

fun season(id: String, number: Int) =
    MediaItem(id = id, type = MediaType.SEASON, name = "第 $number 季", seriesId = "series", seasonNumber = number)

fun episode(id: String, seasonId: String, resume: Long? = null) = MediaItem(
    id = id, type = MediaType.EPISODE, name = "集 $id", seriesId = "series", seasonId = seasonId,
    seasonNumber = 1, episodeNumber = 1, resumePositionMillis = resume,
)

class FakeMediaLibraryService : MediaLibraryService {
    val details = mutableMapOf<String, ServerResult<ItemDetail>>()
    var seasons: ServerResult<List<MediaItem>> = ServerResult.Success(emptyList())
    var nextUp: ServerResult<MediaItem?> = ServerResult.Success(null)
    val episodes = mutableMapOf<String, ServerResult<List<MediaItem>>>()
    val episodesRequested = mutableListOf<String>()

    /** 收藏和标记看过的结果，以及收到的请求：(条目, 新的值)。 */
    var userDataResult: ServerResult<Unit> = ServerResult.Success(Unit)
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

    override suspend fun libraries(session: Session): ServerResult<List<MediaLibrary>> = error("详情页用不到")
    override suspend fun resumeItems(session: Session, limit: Int): ServerResult<List<MediaItem>> = error("详情页用不到")
    override suspend fun nextUp(session: Session, limit: Int): ServerResult<List<MediaItem>> = error("详情页用不到")
    override suspend fun watchHistory(session: Session, startIndex: Int, limit: Int): ServerResult<WatchHistoryPage> =
        error("详情页用不到")

    override suspend fun upcomingEpisodes(session: Session, libraryId: String, limit: Int): ServerResult<List<UpcomingEpisode>> =
        error("详情页用不到")

    override suspend fun randomBackdrops(session: Session, limit: Int): ServerResult<List<MediaItem>> = error("详情页用不到")

    override suspend fun favorites(session: Session, limit: Int): ServerResult<List<MediaItem>> = error("详情页用不到")

    override suspend fun setFavorite(session: Session, itemId: String, favorite: Boolean): ServerResult<Unit> {
        favoriteRequests += itemId to favorite
        return userDataResult
    }

    override suspend fun removeFromResume(session: Session, itemId: String): ServerResult<Unit> = error("详情页用不到")

    override suspend fun setPlayed(session: Session, itemId: String, played: Boolean): ServerResult<Unit> {
        playedRequests += itemId to played
        return userDataResult
    }
    override suspend fun latestItems(session: Session, library: MediaLibrary, limit: Int): ServerResult<List<MediaItem>> =
        error("详情页用不到")

    override suspend fun browse(
        session: Session,
        parentId: String,
        kind: BrowseKind,
        sort: BrowseSort,
        filter: BrowseFilter,
        startIndex: Int,
        limit: Int,
    ): ServerResult<ItemPage> = error("详情页用不到")

    override suspend fun browseNames(
        session: Session,
        parentId: String,
        kind: BrowseKind,
        sort: BrowseSort,
        filter: BrowseFilter,
    ): ServerResult<List<BrowseName>> = error("详情页用不到")

    override suspend fun filterOptions(session: Session, parentId: String, kind: BrowseKind): ServerResult<FilterOptions> =
        error("详情页用不到")

    override suspend fun itemDetail(session: Session, itemId: String) =
        details[itemId] ?: ServerResult.Failure(ServerError.ITEM_NOT_FOUND)

    override suspend fun seasons(session: Session, seriesId: String) = seasons
    override suspend fun nextEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?> =
        error("详情页用不到")

    override suspend fun previousEpisode(session: Session, seriesId: String, episodeId: String): ServerResult<MediaItem?> =
        error("详情页用不到")
    override suspend fun seriesNextUp(session: Session, seriesId: String) = nextUp
    override suspend fun episodes(session: Session, seriesId: String, seasonId: String): ServerResult<List<MediaItem>> {
        episodesRequested += seasonId
        return episodes[seasonId] ?: ServerResult.Success(emptyList())
    }
    override suspend fun search(
        session: Session,
        query: String,
        category: SearchCategory,
        limit: Int,
    ): ServerResult<List<MediaItem>> = error("详情页用不到")

    override suspend fun searchNames(session: Session): ServerResult<List<SearchName>> = error("详情页用不到")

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

    override suspend fun suggestions(session: Session, limit: Int): ServerResult<List<MediaItem>> = error("测试里用不到")

    override suspend fun similarItems(session: Session, itemId: String, limit: Int): ServerResult<List<MediaItem>> =
        similar[itemId] ?: ServerResult.Success(emptyList())

    override suspend fun extras(session: Session, itemId: String): ServerResult<List<MediaItem>> =
        extras[itemId] ?: ServerResult.Success(emptyList())
}

class FakeSessionRepository(initial: Session? = testSession) : SessionRepository {
    override val activeSession = MutableStateFlow(initial)
    override val sessions = MutableStateFlow(emptyList<Session>())

    override suspend fun setActive(session: Session) {
        activeSession.value = session
    }

    override suspend fun expire(key: String) {
        activeSession.value = null
    }

    override suspend fun switchTo(key: String) = error("测试里用不到")

    override suspend fun update(key: String, transform: (Session) -> Session) = error("测试里用不到")

    override suspend fun remove(key: String, next: String?) = error("测试里用不到")
}

/** 只有读设置有用，详情页不改设置。 */
class FakePlaybackSettingsRepository(
    initial: PlaybackSettings = PlaybackSettings(),
) : PlaybackSettingsRepository by unused() {
    override val settings = MutableStateFlow(initial)
}

/** 接口里测试用不到的方法，调用就报错。 */
private inline fun <reified T : Any> unused(): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> error("测试里用不到 ${method.name}") } as T

/** 存在内存里的播放记忆，键和真实实现一样按用户和剧集分开。 */
class FakePlaybackMemoryRepository : PlaybackMemoryRepository {
    val tracks = mutableMapOf<String, TrackPreference>()

    override suspend fun trackPreference(session: Session, group: String) = tracks["${session.key}/$group"]

    override suspend fun rememberAudio(session: Session, group: String, audio: AudioTrackTraits) {
        val key = "${session.key}/$group"
        tracks[key] = (tracks[key] ?: TrackPreference()).withAudio(audio)
    }

    override suspend fun rememberSubtitle(session: Session, group: String, subtitle: SubtitleTrackTraits?) {
        val key = "${session.key}/$group"
        tracks[key] = (tracks[key] ?: TrackPreference()).withSubtitle(subtitle)
    }

    override suspend fun rememberSecondarySubtitle(session: Session, group: String, subtitle: SubtitleTrackTraits?) {
        val key = "${session.key}/$group"
        tracks[key] = (tracks[key] ?: TrackPreference()).withSecondarySubtitle(subtitle)
    }

    val versions = mutableMapOf<String, VersionTraits>()

    override suspend fun version(session: Session, group: String) = versions["${session.key}/$group"]

    override suspend fun rememberVersion(session: Session, group: String, version: VersionTraits?) {
        val key = "${session.key}/$group"
        if (version == null) versions -= key else versions[key] = version
    }

    override suspend fun subtitleDelayMillis(session: Session, itemId: String, versionId: String) = 0L

    override suspend fun volumeBoostDb(session: Session, group: String): Int = 0
    override suspend fun rememberVolumeBoost(session: Session, group: String, db: Int) = Unit
    override suspend fun videoDecoding(session: Session, group: String): VideoDecoding = VideoDecoding.AUTO
    override suspend fun rememberVideoDecoding(session: Session, group: String, decoding: VideoDecoding) = Unit
    override suspend fun pictureSize(session: Session, group: String): PictureSize = PictureSize.ORIGINAL
    override suspend fun rememberPictureSize(session: Session, group: String, size: PictureSize) = Unit
    override suspend fun rememberSubtitleDelay(session: Session, itemId: String, versionId: String, delayMillis: Long) = Unit
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    private val dispatcher: TestDispatcher = UnconfinedTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}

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

/** 页面正显示着：有人在收集界面状态。盖在下面的页面要晚一些才刷新，见 PlaybackEvents.refreshOnChange。 */
internal fun showing(state: StateFlow<*>) {
    CoroutineScope(Dispatchers.Unconfined).launch { state.collect {} }
}
