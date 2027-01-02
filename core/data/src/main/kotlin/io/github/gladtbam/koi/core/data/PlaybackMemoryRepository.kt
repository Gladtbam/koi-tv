package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStore
import io.github.gladtbam.koi.core.model.Loudness
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.StereoSide
import io.github.gladtbam.koi.core.model.SubtitleTiming
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.core.model.VolumeBoost
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

/**
 * 播放时记下的选择：每部剧（电影各算一部）选的音轨、字幕、版本、画面比例和解码方式，每个文件调过的字幕延迟。
 *
 * 只记用户自己选的，服务器默认给的不记：某一集没有记下的语言、用了服务器的默认选择时，不会把记下的覆盖掉。
 * 只有响度是播放时自动记的，退出账号时删掉（[clearLoudness]），免得留下看过什么。
 */
interface PlaybackMemoryRepository {

    /** [session] 的用户在 [group]（见 [io.github.gladtbam.koi.core.model.MediaItem.trackPreferenceGroup]）上选过的音轨和字幕。 */
    suspend fun trackPreference(session: Session, group: String): TrackPreference?

    /** 改 [group] 上记下的音轨和字幕，没记过的从空的改起。 */
    suspend fun rememberTracks(session: Session, group: String, change: (TrackPreference) -> TrackPreference)

    suspend fun rememberAudio(session: Session, group: String, audio: AudioTrackTraits) =
        rememberTracks(session, group) { it.withAudio(audio) }

    /** [subtitle] 为 null 表示选了关闭字幕。 */
    suspend fun rememberSubtitle(session: Session, group: String, subtitle: SubtitleTrackTraits?) =
        rememberTracks(session, group) { it.withSubtitle(subtitle) }

    /** 同时显示的第二条字幕，[subtitle] 为 null 表示不要第二条。 */
    suspend fun rememberSecondarySubtitle(session: Session, group: String, subtitle: SubtitleTrackTraits?) =
        rememberTracks(session, group) { it.withSecondarySubtitle(subtitle) }

    /** [group] 上选过的画面比例，没选过是原比例。 */
    suspend fun pictureSize(session: Session, group: String): PictureSize

    /** 记下画面比例；选回原比例就删掉这条。 */
    suspend fun rememberPictureSize(session: Session, group: String, size: PictureSize)

    /** [group] 以前量到的响度，没量过为 null。 */
    suspend fun loudness(session: Session, group: String): Loudness?

    /** 记下量到的响度，下次一开始就按它调音量。 */
    suspend fun rememberLoudness(session: Session, group: String, loudness: Loudness)

    /** 删掉账号 [accountKey]（会话的 key）的全部响度。 */
    suspend fun clearLoudness(accountKey: String)

    /** [group] 上调过的音量增强（分贝，见 [VolumeBoost]），没调过是 0。 */
    suspend fun volumeBoostDb(session: Session, group: String): Int

    /** 记下音量增强；调回 0 就删掉这条。 */
    suspend fun rememberVolumeBoost(session: Session, group: String, db: Int)

    /** [group] 上选的立体声听哪一边，没选过是两边都放。 */
    suspend fun stereoSide(session: Session, group: String): StereoSide

    /** 记下立体声听哪一边；选回两边就删掉这条。 */
    suspend fun rememberStereoSide(session: Session, group: String, side: StereoSide)

    /** [group] 上选过的视频解码方式，没选过是自动。 */
    suspend fun videoDecoding(session: Session, group: String): VideoDecoding

    /** 记下视频解码方式；选回自动就删掉这条。 */
    suspend fun rememberVideoDecoding(session: Session, group: String, decoding: VideoDecoding)

    /** [group] 上选过的版本（一部片有几个版本时），没选过为 null，自动挑。 */
    suspend fun version(session: Session, group: String): VersionTraits?

    /** 记下选的版本；[version] 为 null 表示改回自动，删掉这条。 */
    suspend fun rememberVersion(session: Session, group: String, version: VersionTraits?)

    /** 这个文件（[itemId] 的 [versionId] 版本）调过的字幕延迟，没调过是 0。 */
    suspend fun subtitleDelayMillis(session: Session, itemId: String, versionId: String): Long

    /** 记下字幕延迟；调回 0 就删掉这条。 */
    suspend fun rememberSubtitleDelay(session: Session, itemId: String, versionId: String, delayMillis: Long)

    /** [group] 的字幕越播越偏多少，见 [SubtitleTiming.driftPpm]，没校正过是 0。 */
    suspend fun subtitleDriftPpm(session: Session, group: String): Int

    /** 记下字幕越播越偏多少；取消校正（0）就删掉这条。 */
    suspend fun rememberSubtitleDrift(session: Session, group: String, driftPpm: Int)

    /** 这个文件里单独对齐过的外挂字幕各错开多少，键是记下时给的 `subtitle`。 */
    suspend fun alignedSubtitles(session: Session, itemId: String, versionId: String): Map<String, AlignedSubtitle>

    /** 记下外挂字幕 [subtitle] 单独错开多少，别的字幕不受影响。 */
    suspend fun rememberAlignedSubtitle(
        session: Session,
        itemId: String,
        versionId: String,
        subtitle: String,
        aligned: AlignedSubtitle,
    )
}

/**
 * 一条外挂字幕单独错开多少，[timing] 为 null 时和别的字幕一样。
 * [settled] 是用户定下来的：不要对齐，或者对齐后又自己调过，以后不再提示。
 */
data class AlignedSubtitle(val timing: SubtitleTiming?, val settled: Boolean = false)

@Serializable
internal data class PlaybackMemory(
    /** 键是"服务器/用户/剧集"，各用户的口味不同。 */
    val tracks: Map<String, RememberedTracks> = emptyMap(),
    /** 键是"服务器/条目/版本"：时间轴对不上是文件本身的问题，同一台服务器上的用户共用。 */
    val subtitleDelays: Map<String, RememberedDelay> = emptyMap(),
    /** 键和 [tracks] 一样：字幕按哪种帧率做的，一部剧各集一般都一样。 */
    val subtitleDrifts: Map<String, RememberedDrift> = emptyMap(),
    /** 键是 [subtitleDelays] 的键后面加上是哪条字幕。 */
    val alignedSubtitles: Map<String, RememberedAlignment> = emptyMap(),
    /** 键和 [tracks] 一样。 */
    val pictureSizes: Map<String, RememberedPictureSize> = emptyMap(),
    /** 键和 [tracks] 一样：声音偏小是片源的问题，一部剧各集一般都一样。 */
    val volumeBoosts: Map<String, RememberedVolumeBoost> = emptyMap(),
    /** 键和 [tracks] 一样，统一各片音量用。 */
    val loudness: Map<String, RememberedLoudness> = emptyMap(),
    /** 键和 [tracks] 一样：哪种语言在哪个声道，一部剧各集一般都一样。 */
    val stereoSides: Map<String, RememberedStereoSide> = emptyMap(),
    /** 键和 [tracks] 一样：设备解不好的多半是整部剧的编码方式，各集都一样。 */
    val videoDecodings: Map<String, RememberedVideoDecoding> = emptyMap(),
    /** 键和 [tracks] 一样。 */
    val versions: Map<String, RememberedVersion> = emptyMap(),
)

/** 记下的一条，[updatedAt] 是什么时候改的。 */
internal interface Remembered {
    val updatedAt: Long
}

@Serializable
internal data class RememberedTracks(val preference: TrackPreference, override val updatedAt: Long) : Remembered

@Serializable
internal data class RememberedPictureSize(
    /** 有默认值，新版本加的档位旧版本读不懂时按原比例，不会整个文件都读不出来。 */
    val size: PictureSize = PictureSize.ORIGINAL,
    override val updatedAt: Long,
) : Remembered

@Serializable
internal data class RememberedVolumeBoost(val db: Int, override val updatedAt: Long) : Remembered

@Serializable
internal data class RememberedLoudness(val lufs: Float, val seconds: Float, override val updatedAt: Long) : Remembered

@Serializable
internal data class RememberedStereoSide(val side: StereoSide = StereoSide.BOTH, override val updatedAt: Long) :
    Remembered

@Serializable
internal data class RememberedVideoDecoding(
    val decoding: VideoDecoding = VideoDecoding.AUTO,
    override val updatedAt: Long,
) : Remembered

@Serializable
internal data class RememberedVersion(val version: VersionTraits = VersionTraits(), override val updatedAt: Long) :
    Remembered

@Serializable
internal data class RememberedDelay(val delayMillis: Long, override val updatedAt: Long) : Remembered

@Serializable
internal data class RememberedDrift(val ppm: Int, override val updatedAt: Long) : Remembered

@Serializable
internal data class RememberedAlignment(
    /** 只是不要对齐、没有单独调过时为 null。 */
    val delayMillis: Long? = null,
    val driftPpm: Int = 0,
    val settled: Boolean = false,
    override val updatedAt: Long,
) : Remembered {
    fun toAligned() = AlignedSubtitle(delayMillis?.let { SubtitleTiming(it, driftPpm) }, settled)
}

/** 用 DataStore 存成应用私有目录里的 JSON 文件；每种最多留 [maxEntries] 条，多了丢掉最久没改的。 */
internal class DataStorePlaybackMemoryRepository(
    private val dataStore: DataStore<PlaybackMemory>,
    private val maxEntries: Int = MAX_ENTRIES,
    private val now: () -> Long = System::currentTimeMillis,
) : PlaybackMemoryRepository {

    override suspend fun trackPreference(session: Session, group: String): TrackPreference? =
        dataStore.data.first().tracks[trackKey(session, group)]?.preference

    override suspend fun pictureSize(session: Session, group: String): PictureSize =
        dataStore.data.first().pictureSizes[trackKey(session, group)]?.size ?: PictureSize.ORIGINAL

    override suspend fun rememberPictureSize(session: Session, group: String, size: PictureSize) {
        val entry = if (size == PictureSize.ORIGINAL) null else RememberedPictureSize(size, now())
        dataStore.updateData { it.copy(pictureSizes = it.pictureSizes.put(trackKey(session, group), entry)) }
    }

    override suspend fun volumeBoostDb(session: Session, group: String): Int =
        VolumeBoost.stepped(dataStore.data.first().volumeBoosts[trackKey(session, group)]?.db ?: 0, steps = 0)

    override suspend fun rememberVolumeBoost(session: Session, group: String, db: Int) {
        val entry = if (db == 0) null else RememberedVolumeBoost(db, now())
        dataStore.updateData { it.copy(volumeBoosts = it.volumeBoosts.put(trackKey(session, group), entry)) }
    }

    override suspend fun loudness(session: Session, group: String): Loudness? =
        dataStore.data.first().loudness[trackKey(session, group)]?.let { Loudness(it.lufs, it.seconds) }

    override suspend fun rememberLoudness(session: Session, group: String, loudness: Loudness) {
        val entry = RememberedLoudness(loudness.lufs, loudness.seconds, now())
        dataStore.updateData { it.copy(loudness = it.loudness.put(trackKey(session, group), entry)) }
    }

    override suspend fun clearLoudness(accountKey: String) {
        dataStore.updateData { memory ->
            memory.copy(loudness = memory.loudness.filterKeys { !it.startsWith("$accountKey/") })
        }
    }

    override suspend fun stereoSide(session: Session, group: String): StereoSide =
        dataStore.data.first().stereoSides[trackKey(session, group)]?.side ?: StereoSide.BOTH

    override suspend fun rememberStereoSide(session: Session, group: String, side: StereoSide) {
        val entry = if (side == StereoSide.BOTH) null else RememberedStereoSide(side, now())
        dataStore.updateData { it.copy(stereoSides = it.stereoSides.put(trackKey(session, group), entry)) }
    }

    override suspend fun videoDecoding(session: Session, group: String): VideoDecoding =
        dataStore.data.first().videoDecodings[trackKey(session, group)]?.decoding ?: VideoDecoding.AUTO

    override suspend fun rememberVideoDecoding(session: Session, group: String, decoding: VideoDecoding) {
        val entry = if (decoding == VideoDecoding.AUTO) null else RememberedVideoDecoding(decoding, now())
        dataStore.updateData { it.copy(videoDecodings = it.videoDecodings.put(trackKey(session, group), entry)) }
    }

    override suspend fun version(session: Session, group: String): VersionTraits? =
        dataStore.data.first().versions[trackKey(session, group)]?.version

    override suspend fun rememberVersion(session: Session, group: String, version: VersionTraits?) {
        val entry = version?.let { RememberedVersion(it, now()) }
        dataStore.updateData { it.copy(versions = it.versions.put(trackKey(session, group), entry)) }
    }

    override suspend fun subtitleDelayMillis(session: Session, itemId: String, versionId: String): Long =
        dataStore.data.first().subtitleDelays[delayKey(session, itemId, versionId)]?.delayMillis ?: 0

    override suspend fun rememberSubtitleDelay(session: Session, itemId: String, versionId: String, delayMillis: Long) {
        val entry = if (delayMillis == 0L) null else RememberedDelay(delayMillis, now())
        dataStore.updateData {
            it.copy(subtitleDelays = it.subtitleDelays.put(delayKey(session, itemId, versionId), entry))
        }
    }

    override suspend fun subtitleDriftPpm(session: Session, group: String): Int =
        dataStore.data.first().subtitleDrifts[trackKey(session, group)]?.ppm ?: 0

    override suspend fun rememberSubtitleDrift(session: Session, group: String, driftPpm: Int) {
        val entry = if (driftPpm == 0) null else RememberedDrift(driftPpm, now())
        dataStore.updateData { it.copy(subtitleDrifts = it.subtitleDrifts.put(trackKey(session, group), entry)) }
    }

    override suspend fun alignedSubtitles(
        session: Session,
        itemId: String,
        versionId: String,
    ): Map<String, AlignedSubtitle> {
        val prefix = delayKey(session, itemId, versionId) + "/"
        return dataStore.data.first().alignedSubtitles
            .filterKeys { it.startsWith(prefix) }
            .entries.associate { (key, value) -> key.removePrefix(prefix) to value.toAligned() }
    }

    override suspend fun rememberAlignedSubtitle(
        session: Session,
        itemId: String,
        versionId: String,
        subtitle: String,
        aligned: AlignedSubtitle,
    ) {
        val key = delayKey(session, itemId, versionId) + "/" + subtitle
        val timing = aligned.timing
        val entry = RememberedAlignment(timing?.delayMillis, timing?.driftPpm ?: 0, aligned.settled, now())
        dataStore.updateData { it.copy(alignedSubtitles = it.alignedSubtitles.put(key, entry)) }
    }

    override suspend fun rememberTracks(session: Session, group: String, change: (TrackPreference) -> TrackPreference) {
        val key = trackKey(session, group)
        dataStore.updateData { memory ->
            val current = memory.tracks[key]?.preference ?: TrackPreference()
            memory.copy(tracks = memory.tracks.put(key, RememberedTracks(change(current), now())))
        }
    }

    /** 记下 [entry]，只留最新的 [maxEntries] 条；为 null 时删掉这条。 */
    private fun <V : Remembered> Map<String, V>.put(key: String, entry: V?): Map<String, V> {
        if (entry == null) return this - key
        val all = this + (key to entry)
        if (all.size <= maxEntries) return all
        return all.entries.sortedByDescending { it.value.updatedAt }.take(maxEntries).associate { it.toPair() }
    }

    private companion object {
        /** 一条几百字节，500 条也不到 0.5 MB。 */
        const val MAX_ENTRIES = 500
    }
}

internal fun trackKey(session: Session, group: String) = "${session.key}/$group"

internal fun delayKey(session: Session, itemId: String, versionId: String) = "${session.server.id}/$itemId/$versionId"

internal val PlaybackMemorySerializer = StoredJsonSerializer(
    PlaybackMemory.serializer(),
    PlaybackMemory(),
    "播放记忆",
)
