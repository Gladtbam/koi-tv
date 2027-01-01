package io.github.gladtbam.koi.core.testing

import io.github.gladtbam.koi.core.data.AlignedSubtitle
import io.github.gladtbam.koi.core.data.AudioTrackTraits
import io.github.gladtbam.koi.core.data.DeviceNameSetting
import io.github.gladtbam.koi.core.data.DroppedSeries
import io.github.gladtbam.koi.core.data.DroppedSeriesRepository
import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.LibraryVisit
import io.github.gladtbam.koi.core.data.LibraryVisitRepository
import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.Rewatch
import io.github.gladtbam.koi.core.data.RewatchRepository
import io.github.gladtbam.koi.core.data.ServerPlaybackSettings
import io.github.gladtbam.koi.core.data.StoppedReports
import io.github.gladtbam.koi.core.data.SubtitleTrackTraits
import io.github.gladtbam.koi.core.data.TrackPreference
import io.github.gladtbam.koi.core.data.VersionTraits
import io.github.gladtbam.koi.core.model.Loudness
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.StereoSide
import io.github.gladtbam.koi.core.model.VideoDecoding
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** 存在内存里的播放设置。 */
class FakePlaybackSettingsRepository(initial: PlaybackSettings = PlaybackSettings()) : PlaybackSettingsRepository {
    override val settings = MutableStateFlow(initial)

    val current: PlaybackSettings get() = settings.value

    override suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings) = settings.update(transform)
}

/** 按服务器读这份设置；[away] 为 true 时当作都连的外网地址。 */
fun PlaybackSettingsRepository.forServers(away: Boolean = false) = ServerPlaybackSettings(this) { away }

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

    val loudness = mutableMapOf<String, Loudness>()

    override suspend fun version(session: Session, group: String) = versions["${session.key}/$group"]

    override suspend fun rememberVersion(session: Session, group: String, version: VersionTraits?) {
        val key = "${session.key}/$group"
        if (version == null) versions -= key else versions[key] = version
    }

    val decodings = mutableMapOf<String, VideoDecoding>()

    override suspend fun videoDecoding(session: Session, group: String): VideoDecoding =
        decodings["${session.key}/$group"] ?: VideoDecoding.AUTO

    override suspend fun rememberVideoDecoding(session: Session, group: String, decoding: VideoDecoding) {
        decodings["${session.key}/$group"] = decoding
    }

    override suspend fun subtitleDelayMillis(session: Session, itemId: String, versionId: String) = 0L

    override suspend fun loudness(session: Session, group: String): Loudness? = loudness["${session.key}/$group"]
    override suspend fun rememberLoudness(session: Session, group: String, loudness: Loudness) {
        this.loudness["${session.key}/$group"] = loudness
    }
    override suspend fun clearLoudness(accountKey: String) {
        loudness.keys.removeAll { it.startsWith("$accountKey/") }
    }

    override suspend fun volumeBoostDb(session: Session, group: String): Int = 0
    override suspend fun rememberVolumeBoost(session: Session, group: String, db: Int) = Unit
    override suspend fun stereoSide(session: Session, group: String): StereoSide = StereoSide.BOTH
    override suspend fun rememberStereoSide(session: Session, group: String, side: StereoSide) = Unit
    override suspend fun pictureSize(session: Session, group: String): PictureSize = PictureSize.ORIGINAL
    override suspend fun rememberPictureSize(session: Session, group: String, size: PictureSize) = Unit
    override suspend fun rememberSubtitleDelay(session: Session, itemId: String, versionId: String, delayMillis: Long) =
        Unit
    override suspend fun subtitleDriftPpm(session: Session, group: String): Int = 0
    override suspend fun rememberSubtitleDrift(session: Session, group: String, driftPpm: Int) = Unit
    override suspend fun alignedSubtitles(session: Session, itemId: String, versionId: String) =
        emptyMap<String, AlignedSubtitle>()
    override suspend fun rememberAlignedSubtitle(
        session: Session,
        itemId: String,
        versionId: String,
        subtitle: String,
        aligned: AlignedSubtitle,
    ) = Unit
}

/** 存在内存里的首页布局。 */
class FakeHomeLayoutRepository : HomeLayoutRepository {
    val layouts = MutableStateFlow<Map<String, HomeLayout>>(emptyMap())

    override fun layout(accountKey: String): Flow<HomeLayout> =
        layouts.map { it[accountKey] ?: HomeLayout() }.distinctUntilChanged()

    override suspend fun update(accountKey: String, transform: (HomeLayout) -> HomeLayout) {
        layouts.update { it + (accountKey to transform(it[accountKey] ?: HomeLayout())) }
    }
}

/** 存在内存里的“在重看哪些剧”，按账号。 */
class FakeRewatchRepository : RewatchRepository {
    val accounts = MutableStateFlow<Map<String, List<Rewatch>>>(emptyMap())

    override fun rewatches(accountKey: String): Flow<List<Rewatch>> =
        accounts.map { it[accountKey].orEmpty() }.distinctUntilChanged()

    override suspend fun update(accountKey: String, transform: (List<Rewatch>) -> List<Rewatch>) =
        accounts.update { it + (accountKey to transform(it[accountKey].orEmpty())) }

    override suspend fun clear(accountKey: String) = accounts.update { it - accountKey }
}

/** 只记下哪些条目不用再补报。 */
class FakeStoppedReports : StoppedReports by unused() {
    val forgotten = mutableListOf<String>()

    override suspend fun forget(session: Session, itemId: String) {
        forgotten += itemId
    }
}

/** 存在内存里的“最近几次打开”，按账号。 */
class FakeLibraryVisitRepository : LibraryVisitRepository {
    val accounts = mutableMapOf<String, List<LibraryVisit>>()

    override suspend fun update(
        accountKey: String,
        transform: (List<LibraryVisit>) -> List<LibraryVisit>,
    ): List<LibraryVisit> = transform(accounts[accountKey].orEmpty()).also { accounts[accountKey] = it }

    override suspend fun clear(accountKey: String) {
        accounts -= accountKey
    }
}

/** 存在内存里的“不再追哪些剧”，按账号。 */
class FakeDroppedSeriesRepository : DroppedSeriesRepository {
    val accounts = MutableStateFlow<Map<String, List<DroppedSeries>>>(emptyMap())

    override fun series(accountKey: String): Flow<List<DroppedSeries>> =
        accounts.map { it[accountKey].orEmpty() }.distinctUntilChanged()

    override suspend fun update(accountKey: String, transform: (List<DroppedSeries>) -> List<DroppedSeries>) =
        accounts.update { it + (accountKey to transform(it[accountKey].orEmpty())) }

    override suspend fun clear(accountKey: String) = accounts.update { it - accountKey }
}

/** 存在内存里的电视名字，系统里叫“电视”。 */
class FakeDeviceName : DeviceNameSetting {
    override val custom = MutableStateFlow<String?>(null)
    override val system = "电视"

    override fun set(name: String) {
        custom.value = name.trim().ifEmpty { null }
    }
}
