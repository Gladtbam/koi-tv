package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStore
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.StereoSide
import io.github.gladtbam.koi.core.model.VideoDecoding
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** 为一部剧（电影各算一部）记住的一种选择，和默认的不同才算。 */
sealed interface RememberedChoice {
    data class Version(val traits: VersionTraits) : RememberedChoice

    data class Audio(val traits: AudioTrackTraits) : RememberedChoice

    /** [traits] 为 null 是选了关闭字幕。 */
    data class Subtitle(val traits: SubtitleTrackTraits?) : RememberedChoice

    data class SecondarySubtitle(val traits: SubtitleTrackTraits) : RememberedChoice

    /** 这一个文件的字幕提前或延后了多少；[aligned] 是外挂字幕另外对齐过。 */
    data class SubtitleTime(val delayMillis: Long, val aligned: Boolean) : RememberedChoice

    /** 这一个文件的外挂字幕说过不要对齐，不再提示。 */
    data object NoAlignment : RememberedChoice

    /** 字幕越播越偏的校正。 */
    data object SubtitleDrift : RememberedChoice

    data class Picture(val size: PictureSize) : RememberedChoice

    data class Decoding(val decoding: VideoDecoding) : RememberedChoice

    data class Boost(val db: Int) : RememberedChoice

    data class Side(val side: StereoSide) : RememberedChoice
}

/** 看看为一部剧记住了哪些选择，再一样一样清除。记的时候用 [PlaybackMemoryRepository]。 */
interface RememberedChoices {

    /** 为 [item] 所在的剧记住的选择，和 [item] 这个文件自己的字幕时间，按固定的顺序；没有时是空的。 */
    fun of(session: Session, item: MediaItem): Flow<List<RememberedChoice>>

    /** 清除 [choice] 这一样；为 null 时 [of] 列出来的全部清除。自动量的响度不是用户选的，不动。 */
    suspend fun forget(session: Session, item: MediaItem, choice: RememberedChoice?)
}

internal class DataStoreRememberedChoices(private val dataStore: DataStore<PlaybackMemory>) : RememberedChoices {

    override fun of(session: Session, item: MediaItem): Flow<List<RememberedChoice>> =
        dataStore.data.map { it.choices(session, item) }.distinctUntilChanged()

    override suspend fun forget(session: Session, item: MediaItem, choice: RememberedChoice?) {
        dataStore.updateData { memory ->
            if (choice != null) return@updateData memory.without(choice, session, item)
            memory.choices(session, item).fold(memory) { left, one -> left.without(one, session, item) }
        }
    }

    private fun PlaybackMemory.choices(session: Session, item: MediaItem): List<RememberedChoice> {
        val key = trackKey(session, item.trackPreferenceGroup)
        val files = fileKeys(session, item)
        val preference = tracks[key]?.preference
        val delay = subtitleDelays.entries.firstOrNull { it.key.startsWith(files) }?.value?.delayMillis ?: 0
        val alignments = alignedSubtitles.filterKeys { it.startsWith(files) }.values
        return listOfNotNull(
            versions[key]?.let { RememberedChoice.Version(it.version) },
            preference?.audio?.let { RememberedChoice.Audio(it) },
            when {
                preference == null -> null
                preference.subtitlesOff -> RememberedChoice.Subtitle(null)
                else -> preference.subtitle?.let { RememberedChoice.Subtitle(it) }
            },
            preference?.secondarySubtitle?.let { RememberedChoice.SecondarySubtitle(it) },
            RememberedChoice.SubtitleTime(delay, alignments.any { it.isAligned }).takeIf { delay != 0L || it.aligned },
            RememberedChoice.NoAlignment.takeIf { alignments.any { !it.isAligned } },
            subtitleDrifts[key]?.let { RememberedChoice.SubtitleDrift },
            pictureSizes[key]?.size?.takeIf { it != PictureSize.ORIGINAL }?.let { RememberedChoice.Picture(it) },
            videoDecodings[key]?.decoding?.takeIf { it != VideoDecoding.AUTO }?.let { RememberedChoice.Decoding(it) },
            volumeBoosts[key]?.let { RememberedChoice.Boost(it.db) },
            stereoSides[key]?.side?.takeIf { it != StereoSide.BOTH }?.let { RememberedChoice.Side(it) },
        )
    }

    private fun PlaybackMemory.without(choice: RememberedChoice, session: Session, item: MediaItem): PlaybackMemory {
        val key = trackKey(session, item.trackPreferenceGroup)
        val files = fileKeys(session, item)
        return when (choice) {
            is RememberedChoice.Version -> copy(versions = versions - key)
            is RememberedChoice.Audio -> withTracks(key) { it.copy(audio = null) }
            is RememberedChoice.Subtitle -> withTracks(key) { it.copy(subtitle = null, subtitlesOff = false) }
            is RememberedChoice.SecondarySubtitle -> withTracks(key) { it.copy(secondarySubtitle = null) }
            is RememberedChoice.SubtitleTime -> copy(
                subtitleDelays = subtitleDelays.filterKeys { !it.startsWith(files) },
                alignedSubtitles = alignedSubtitles.filterNot { (key, value) ->
                    key.startsWith(files) && value.isAligned
                },
            )
            RememberedChoice.NoAlignment -> copy(
                alignedSubtitles = alignedSubtitles.filterNot { (key, value) ->
                    key.startsWith(files) && !value.isAligned
                },
            )
            RememberedChoice.SubtitleDrift -> copy(subtitleDrifts = subtitleDrifts - key)
            is RememberedChoice.Picture -> copy(pictureSizes = pictureSizes - key)
            is RememberedChoice.Decoding -> copy(videoDecodings = videoDecodings - key)
            is RememberedChoice.Boost -> copy(volumeBoosts = volumeBoosts - key)
            is RememberedChoice.Side -> copy(stereoSides = stereoSides - key)
        }
    }

    /** 对齐过。提示时说了不要对齐的没有单独的时间，对齐后又自己调回 0 的也一样，都只是不再提示。 */
    private val RememberedAlignment.isAligned: Boolean
        get() = delayMillis != null && (delayMillis != 0L || driftPpm != 0)

    /** 什么都没剩时整条删掉。 */
    private fun PlaybackMemory.withTracks(key: String, change: (TrackPreference) -> TrackPreference): PlaybackMemory {
        val remembered = tracks[key] ?: return this
        val left = change(remembered.preference)
        return copy(
            tracks = if (left ==
                TrackPreference()
            ) {
                tracks - key
            } else {
                tracks + (key to remembered.copy(preference = left))
            },
        )
    }

    /** [item] 的各个版本按文件记的东西，键都从这里开头。 */
    private fun fileKeys(session: Session, item: MediaItem) = delayKey(session, item.id, versionId = "")
}
