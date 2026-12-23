package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import io.github.gladtbam.koi.core.model.AudioPassthrough
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.HdrVideoMode
import io.github.gladtbam.koi.core.model.RemoteAction
import io.github.gladtbam.koi.core.model.SecondarySubtitlePosition
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.model.SkipPreferences
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.core.model.TextSubtitleStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.serialization.Serializable

/** 播放相关的设置。新加的项要给默认值，旧版本存下的文件才读得出来。 */
@Serializable
data class PlaybackSettings(
    /** 开始播放前按片源的帧率切换屏幕刷新率，24p 的片子在 60 Hz 屏幕上不会一顿一顿的。 */
    val autoFrameRate: Boolean = true,
    /** 开始播放前按视频的大小切换输出的分辨率，由电视或功放来放大。 */
    val matchResolution: Boolean = false,
    /** 开始播放时用的画质，播放中还可以换。 */
    val defaultQuality: StreamQuality = StreamQuality.AUTO,
    /**
     * 画质是原画时，开始播放前测一下到服务器的网速，原文件码率超出时改用转码的较低画质。
     * 播放中手动选了画质就不再自动调整。
     */
    val lowerQualityOnSlowNetwork: Boolean = true,
    /** 同时显示两条字幕时，第二条放在哪。 */
    val secondarySubtitlePosition: SecondarySubtitlePosition = SecondarySubtitlePosition.AVOID,
    /** SRT 等文字字幕的样式。 */
    val textSubtitleStyle: TextSubtitleStyle = TextSubtitleStyle(),
    /** 字幕的大小和亮度，播放时在字幕面板里调。 */
    val subtitleLook: SubtitleLook = SubtitleLook(),
    /**
     * 这台设备 FFmpeg 软解跟不上的视频，按“编码 + 分辨率档位”记（格式见 player:engine 的 SoftwareDecodeKey）。
     * 以后遇到同类的视频直接交给服务器转码。设置里可以清除。
     */
    val slowSoftwareDecoding: Set<String> = emptySet(),
    /** HDR 视频怎么播。账号不能转码视频时不起作用。 */
    val hdrVideo: HdrVideoMode = HdrVideoMode.AUTO,
    /**
     * 播放页遥控器按键和默认不同的对应：按键码到 [RemoteAction] 的名字。存名字不存枚举，
     * 以后去掉某个操作时旧文件照样读得出来，见 [RemoteKeyBindings.resolve]。
     */
    val remoteKeyBindings: Map<Int, String> = emptyMap(),
    /** 长按和默认不同的对应，格式同 [remoteKeyBindings]，见 [RemoteKeyBindings.resolveLongPress]。 */
    val remoteLongPressBindings: Map<Int, String> = emptyMap(),
    /** 剧集播完后马上播下一集；关掉时播完就退出播放。 */
    val autoPlayNext: Boolean = true,
    /** 电影播完后接着播同一个合集里的下一部。 */
    val autoPlayCollection: Boolean = false,
    /** 暂停一会儿后把画面压暗，显示片名和简介。 */
    val pauseInfo: Boolean = true,
    /** 画面上下有黑边时，把对白放到下方的黑边里；带定位的招牌、特效字不动。 */
    val subtitlesInBlackBar: Boolean = false,
    /** 夜间模式：压低响的、抬高轻的，音量起伏变小。只对本机解码的音频有效，直通给功放的不受影响。 */
    val nightMode: Boolean = false,
    /** 对白增强，见 [DialogueBoost]。 */
    val dialogueBoost: DialogueBoost = DialogueBoost.OFF,
    /** 哪些杜比、DTS 音频直通给电视或功放。 */
    val audioPassthrough: AudioPassthrough = AudioPassthrough(),
    /** 不能直通的多声道音轨编成 AC-3 输出，给只支持杜比数字的功放、回音壁用。设备不支持 AC-3、或者 [audioPassthrough] 关掉了 AC-3 时不起作用。 */
    val dolbyDigitalOutput: Boolean = false,
    /**
     * 声音相对画面的延迟，正数让声音晚出现。蓝牙音箱、回音壁、电视各有各的延迟，跟着设备走，
     * 所以不按片子记，对所有视频都用同一个值。
     */
    val audioDelayMillis: Long = 0,
    /** 首选的音轨和字幕语言，单独为某部剧选过的优先。 */
    val languages: LanguagePreference = LanguagePreference(),
    /** 片头、片尾、预告怎么跳过。 */
    val skipPreferences: SkipPreferences = SkipPreferences(),
    /** 快退、快进一次走几秒。 */
    val seekSeconds: SeekSeconds = SeekSeconds(),
    /** 从上次的位置接着播，或者暂停很久后继续时，往回退几秒；0 表示不退。 */
    val resumeRewindSeconds: Int = 0,
) {
    companion object {
        /** 音画同步最多前后各调这么多，再大就不是设备的延迟了。 */
        const val MAX_AUDIO_DELAY_MILLIS = 1_000L
    }
}

/**
 * 开始播放前要不要量网速：[PlaybackSettings.lowerQualityOnSlowNetwork] 开着、画质是原画、播放中没手动选过画质，
 * 账号也不是确定不能转码视频（降画质要转码视频）。[chosen] 是播放中当前的画质，还没开始播放时为 null，
 * 按默认画质；[canTranscode] 为 null 表示还没从服务器读到，当作能转码。
 */
fun PlaybackSettings.measuresBandwidth(chosen: StreamQuality?, picked: Boolean, canTranscode: Boolean?): Boolean =
    lowerQualityOnSlowNetwork &&
        !picked &&
        canTranscode != false &&
        (chosen ?: defaultQuality) == StreamQuality.AUTO

interface PlaybackSettingsRepository {
    val settings: Flow<PlaybackSettings>

    suspend fun setAutoFrameRate(enabled: Boolean)

    suspend fun setDefaultQuality(quality: StreamQuality)

    suspend fun setLowerQualityOnSlowNetwork(enabled: Boolean)

    suspend fun setSecondarySubtitlePosition(position: SecondarySubtitlePosition)

    /** 在保存着的样式上改：连着改几项时每次都基于上一次改完的，不会互相覆盖。 */
    suspend fun updateTextSubtitleStyle(transform: (TextSubtitleStyle) -> TextSubtitleStyle)

    /** 在保存着的值上改，按住左右键连着调时不会互相覆盖。 */
    suspend fun updateSubtitleLook(transform: (SubtitleLook) -> SubtitleLook)

    suspend fun setHdrVideo(mode: HdrVideoMode)

    /** 把 [keys] 按一下都设成 [action]，见 [RemoteKeyBindings.withAction]。 */
    suspend fun setRemoteKeyAction(keys: Collection<Int>, action: RemoteAction)

    /** 把 [keys] 长按都设成 [action]，见 [RemoteKeyBindings.withLongPressAction]。 */
    suspend fun setRemoteLongPressAction(keys: Collection<Int>, action: RemoteAction)

    suspend fun setAutoPlayNext(enabled: Boolean)

    suspend fun setAutoPlayCollection(enabled: Boolean)

    suspend fun setNightMode(enabled: Boolean)

    suspend fun setDolbyDigitalOutput(enabled: Boolean)

    suspend fun setDialogueBoost(level: DialogueBoost)

    suspend fun setAudioDelay(millis: Long)

    suspend fun setLanguages(languages: LanguagePreference)

    /** 遥控器按键全部恢复默认。 */
    suspend fun resetRemoteKeys()

    /** 记下这台设备软解 [key] 这类视频跟不上，见 [PlaybackSettings.slowSoftwareDecoding]。 */
    suspend fun recordSlowSoftwareDecoding(key: String)

    suspend fun clearSlowSoftwareDecoding()

    /** 一次改几项，导入设置时用。 */
    suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings)
}

/** 用 DataStore 把播放设置存成应用私有目录里的 JSON 文件。 */
internal class DataStorePlaybackSettingsRepository(
    private val dataStore: DataStore<PlaybackSettings>,
) : PlaybackSettingsRepository {

    override val settings: Flow<PlaybackSettings> = dataStore.data.distinctUntilChanged()

    override suspend fun setAutoFrameRate(enabled: Boolean) {
        dataStore.updateData { it.copy(autoFrameRate = enabled) }
    }

    override suspend fun setDefaultQuality(quality: StreamQuality) {
        dataStore.updateData { it.copy(defaultQuality = quality) }
    }

    override suspend fun setLowerQualityOnSlowNetwork(enabled: Boolean) {
        dataStore.updateData { it.copy(lowerQualityOnSlowNetwork = enabled) }
    }

    override suspend fun setSecondarySubtitlePosition(position: SecondarySubtitlePosition) {
        dataStore.updateData { it.copy(secondarySubtitlePosition = position) }
    }

    override suspend fun updateTextSubtitleStyle(transform: (TextSubtitleStyle) -> TextSubtitleStyle) {
        dataStore.updateData { it.copy(textSubtitleStyle = transform(it.textSubtitleStyle)) }
    }

    override suspend fun updateSubtitleLook(transform: (SubtitleLook) -> SubtitleLook) {
        dataStore.updateData { it.copy(subtitleLook = transform(it.subtitleLook)) }
    }

    override suspend fun setHdrVideo(mode: HdrVideoMode) {
        dataStore.updateData { it.copy(hdrVideo = mode) }
    }

    override suspend fun setRemoteKeyAction(keys: Collection<Int>, action: RemoteAction) {
        dataStore.updateData { it.copy(remoteKeyBindings = RemoteKeyBindings.withAction(it.remoteKeyBindings, keys, action)) }
    }

    override suspend fun setRemoteLongPressAction(keys: Collection<Int>, action: RemoteAction) {
        dataStore.updateData {
            it.copy(remoteLongPressBindings = RemoteKeyBindings.withLongPressAction(it.remoteLongPressBindings, keys, action))
        }
    }

    override suspend fun setAutoPlayNext(enabled: Boolean) {
        dataStore.updateData { it.copy(autoPlayNext = enabled) }
    }

    override suspend fun setAutoPlayCollection(enabled: Boolean) {
        dataStore.updateData { it.copy(autoPlayCollection = enabled) }
    }

    override suspend fun setNightMode(enabled: Boolean) {
        dataStore.updateData { it.copy(nightMode = enabled) }
    }

    override suspend fun setDolbyDigitalOutput(enabled: Boolean) {
        dataStore.updateData { it.copy(dolbyDigitalOutput = enabled) }
    }

    override suspend fun setDialogueBoost(level: DialogueBoost) {
        dataStore.updateData { it.copy(dialogueBoost = level) }
    }

    override suspend fun setAudioDelay(millis: Long) {
        dataStore.updateData { it.copy(audioDelayMillis = millis) }
    }

    override suspend fun setLanguages(languages: LanguagePreference) {
        dataStore.updateData { it.copy(languages = languages) }
    }

    override suspend fun resetRemoteKeys() {
        dataStore.updateData { it.copy(remoteKeyBindings = emptyMap(), remoteLongPressBindings = emptyMap()) }
    }

    override suspend fun recordSlowSoftwareDecoding(key: String) {
        dataStore.updateData { it.copy(slowSoftwareDecoding = it.slowSoftwareDecoding + key) }
    }

    override suspend fun clearSlowSoftwareDecoding() {
        dataStore.updateData { it.copy(slowSoftwareDecoding = emptySet()) }
    }

    override suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings) {
        dataStore.updateData { transform(it) }
    }
}

internal object PlaybackSettingsSerializer : Serializer<PlaybackSettings> by StoredJsonSerializer(PlaybackSettings.serializer(), PlaybackSettings(), "播放设置")
