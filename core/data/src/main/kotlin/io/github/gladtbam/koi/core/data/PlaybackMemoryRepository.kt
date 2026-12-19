package io.github.gladtbam.koi.core.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

/**
 * 播放时记下的选择：每部剧（电影各算一部）选的音轨和字幕，每个文件调过的字幕延迟。
 *
 * 只记用户自己选的，服务器默认给的不记：某一集没有记下的语言、用了服务器的默认选择时，不会把记下的覆盖掉。
 */
interface PlaybackMemoryRepository {

    /** [session] 的用户在 [group]（见 [io.github.gladtbam.koi.core.model.MediaItem.trackPreferenceGroup]）上选过的音轨和字幕。 */
    suspend fun trackPreference(session: Session, group: String): TrackPreference?

    suspend fun rememberAudio(session: Session, group: String, audio: AudioTrackTraits)

    /** [subtitle] 为 null 表示选了关闭字幕。 */
    suspend fun rememberSubtitle(session: Session, group: String, subtitle: SubtitleTrackTraits?)

    /** 同时显示的第二条字幕，[subtitle] 为 null 表示不要第二条。 */
    suspend fun rememberSecondarySubtitle(session: Session, group: String, subtitle: SubtitleTrackTraits?)

    /** 这个文件（[itemId] 的 [versionId] 版本）调过的字幕延迟，没调过是 0。 */
    suspend fun subtitleDelayMillis(session: Session, itemId: String, versionId: String): Long

    /** 记下字幕延迟；调回 0 就删掉这条。 */
    suspend fun rememberSubtitleDelay(session: Session, itemId: String, versionId: String, delayMillis: Long)
}

@Serializable
internal data class PlaybackMemory(
    /** 键是"服务器/用户/剧集"，各用户的口味不同。 */
    val tracks: Map<String, RememberedTracks> = emptyMap(),
    /** 键是"服务器/条目/版本"：时间轴对不上是文件本身的问题，同一台服务器上的用户共用。 */
    val subtitleDelays: Map<String, RememberedDelay> = emptyMap(),
)

@Serializable
internal data class RememberedTracks(val preference: TrackPreference, val updatedAt: Long)

@Serializable
internal data class RememberedDelay(val delayMillis: Long, val updatedAt: Long)

/** 用 DataStore 存成应用私有目录里的 JSON 文件；每种最多留 [maxEntries] 条，多了丢掉最久没改的。 */
internal class DataStorePlaybackMemoryRepository(
    private val dataStore: DataStore<PlaybackMemory>,
    private val maxEntries: Int = MAX_ENTRIES,
    private val now: () -> Long = System::currentTimeMillis,
) : PlaybackMemoryRepository {

    override suspend fun trackPreference(session: Session, group: String): TrackPreference? =
        dataStore.data.first().tracks[trackKey(session, group)]?.preference

    override suspend fun rememberAudio(session: Session, group: String, audio: AudioTrackTraits) =
        updateTracks(session, group) { it.withAudio(audio) }

    override suspend fun rememberSubtitle(session: Session, group: String, subtitle: SubtitleTrackTraits?) =
        updateTracks(session, group) { it.withSubtitle(subtitle) }

    override suspend fun rememberSecondarySubtitle(session: Session, group: String, subtitle: SubtitleTrackTraits?) =
        updateTracks(session, group) { it.withSecondarySubtitle(subtitle) }

    override suspend fun subtitleDelayMillis(session: Session, itemId: String, versionId: String): Long =
        dataStore.data.first().subtitleDelays[delayKey(session, itemId, versionId)]?.delayMillis ?: 0

    override suspend fun rememberSubtitleDelay(session: Session, itemId: String, versionId: String, delayMillis: Long) {
        val key = delayKey(session, itemId, versionId)
        dataStore.updateData { memory ->
            val delays = if (delayMillis == 0L) {
                memory.subtitleDelays - key
            } else {
                (memory.subtitleDelays + (key to RememberedDelay(delayMillis, now()))).newest(maxEntries) { it.updatedAt }
            }
            memory.copy(subtitleDelays = delays)
        }
    }

    private suspend fun updateTracks(session: Session, group: String, change: (TrackPreference) -> TrackPreference) {
        val key = trackKey(session, group)
        dataStore.updateData { memory ->
            val current = memory.tracks[key]?.preference ?: TrackPreference()
            val tracks = memory.tracks + (key to RememberedTracks(change(current), now()))
            memory.copy(tracks = tracks.newest(maxEntries) { it.updatedAt })
        }
    }

    private fun trackKey(session: Session, group: String) = "${session.key}/$group"

    private fun delayKey(session: Session, itemId: String, versionId: String) = "${session.server.id}/$itemId/$versionId"

    private companion object {
        /** 一条几百字节，500 条也不到 0.5 MB。 */
        const val MAX_ENTRIES = 500
    }
}

/** 只留最新的 [limit] 条。 */
private inline fun <V> Map<String, V>.newest(limit: Int, crossinline updatedAt: (V) -> Long): Map<String, V> =
    if (size <= limit) this else entries.sortedByDescending { updatedAt(it.value) }.take(limit).associate { it.toPair() }

internal object PlaybackMemorySerializer : Serializer<PlaybackMemory> {

    private val json = Json { ignoreUnknownKeys = true }

    override val defaultValue: PlaybackMemory = PlaybackMemory()

    override suspend fun readFrom(input: InputStream): PlaybackMemory = try {
        json.decodeFromString(PlaybackMemory.serializer(), input.readBytes().decodeToString())
    } catch (e: SerializationException) {
        throw CorruptionException("无法解析保存的播放记忆", e)
    } catch (e: IllegalArgumentException) {
        throw CorruptionException("无法解析保存的播放记忆", e)
    }

    override suspend fun writeTo(t: PlaybackMemory, output: OutputStream) {
        output.write(json.encodeToString(PlaybackMemory.serializer(), t).encodeToByteArray())
    }
}
