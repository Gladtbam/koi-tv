package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import io.github.gladtbam.koi.core.model.AudioDelays
import io.github.gladtbam.koi.core.model.AudioPassthrough
import io.github.gladtbam.koi.core.model.BufferSize
import io.github.gladtbam.koi.core.model.BufferVolume
import io.github.gladtbam.koi.core.model.ControlBarLayout
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.HdrVideoMode
import io.github.gladtbam.koi.core.model.LeadingSilence
import io.github.gladtbam.koi.core.model.LoadingDisplay
import io.github.gladtbam.koi.core.model.NightSchedule
import io.github.gladtbam.koi.core.model.PcmChannels
import io.github.gladtbam.koi.core.model.PictureBrightness
import io.github.gladtbam.koi.core.model.PlayingClock
import io.github.gladtbam.koi.core.model.RemoteAction
import io.github.gladtbam.koi.core.model.ScreenMargin
import io.github.gladtbam.koi.core.model.SecondarySubtitlePosition
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.model.SkipPreferences
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.core.model.SubtitleResolution
import io.github.gladtbam.koi.core.model.TextSubtitleStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.serialization.Serializable

/** 播放相关的设置。新加的项要给默认值，旧版本存下的文件才读得出来；还要在 [SettingScope] 里定好同步和导入时换不换。 */
@Serializable
data class PlaybackSettings(
    /** 开始播放前按片源的帧率切换屏幕刷新率，24p 的片子在 60 Hz 屏幕上不会一顿一顿的。 */
    val autoFrameRate: Boolean = true,
    /** 开始播放前按视频的大小切换输出的分辨率，由电视或功放来放大。 */
    val matchResolution: Boolean = false,
    /** 开始播放时用的画质，播放中还可以换。 */
    val defaultQuality: StreamQuality = StreamQuality.AUTO,
    /** 连的是服务器的外网地址时，代替 [defaultQuality]；null 表示两边一样。见 [ServerPlaybackSettings]。 */
    val awayQuality: StreamQuality? = null,
    /**
     * 画质是原画时，开始播放前测一下到服务器的网速，原文件码率超出时改用转码的较低画质。
     * 播放中手动选了画质就不再自动调整。
     */
    val lowerQualityOnSlowNetwork: Boolean = true,
    /** 播放时提前下载多少。 */
    val bufferSize: BufferSize = BufferSize.AUTO,
    /** 直接播放时，把视频提前下载到存储空间里，退出播放后清除。 */
    val bufferToStorage: Boolean = false,
    /** 上面那些放在哪个 U 盘或存储卡上；为 null 时放在自带的存储空间里。 */
    val bufferVolume: BufferVolume? = null,
    /** 同时显示两条字幕时，第二条放在哪。 */
    val secondarySubtitlePosition: SecondarySubtitlePosition = SecondarySubtitlePosition.AVOID,
    /** SRT 等文字字幕的样式。 */
    val textSubtitleStyle: TextSubtitleStyle = TextSubtitleStyle(),
    /** 字幕的大小和亮度，播放时在字幕面板里调。 */
    val subtitleLook: SubtitleLook = SubtitleLook(),
    /** ASS 字幕渲染的分辨率。 */
    val subtitleResolution: SubtitleResolution = SubtitleResolution.AUTO,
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
    /** 连播和按“上一集”“下一集”时只到正片，不放特别篇。自己选了特别篇来看时不跳。 */
    val skipSpecials: Boolean = false,
    /** 电影播完后接着播同一个合集里的下一部。 */
    val autoPlayCollection: Boolean = false,
    /** 电影或一部剧的最后一集播完后，列出同一合集的其他作品和相似的影片，见 [AfterPlay]。 */
    val suggestAfterPlay: Boolean = true,
    /** 剧集的详情页列出服务器从资料里知道、但没有文件的单集。只改显示，不影响播放。 */
    val showMissingEpisodes: Boolean = false,
    /** 换页面、打开面板、显示图片时的过渡。只改界面，不影响播放。 */
    val animations: Boolean = true,
    /** 简洁界面：给老人和孩子用，只留最常用的按钮。 */
    val simpleInterface: Boolean = false,
    /** 选中的卡片用更粗、更显眼的边框。 */
    val strongFocus: Boolean = false,
    /** 首页和媒体库的右上角显示时间。 */
    val headerClock: Boolean = true,
    /** 首页、媒体库这些页面的背景图，跟着焦点所在的卡片换。 */
    val backdropFollowsFocus: Boolean = true,
    /** 详情页的按钮和进度条用海报里的颜色。 */
    val posterColors: Boolean = true,
    /** 海报下面的年份旁边写评分。 */
    val posterRatings: Boolean = false,
    /** 页面离屏幕四周多远，百分比，见 [ScreenMargin]。影片画面不变。 */
    val screenMarginPercent: Int = ScreenMargin.DEFAULT,
    /** 浏览时用遥控器移动焦点、按确认键会轻响。电视系统里关掉了按键音时也不响。 */
    val keySounds: Boolean = true,
    /** 暂停一会儿后把画面压暗，显示片名和简介。 */
    val pauseInfo: Boolean = true,
    /** 自动接着放下一集，或者按了上一集、下一集时，左上角写几秒第几集和片名。 */
    val newEpisodeTitle: Boolean = true,
    /** 播放时截的图带字幕。 */
    val screenshotSubtitles: Boolean = true,
    /** 播放时右上角的小时钟什么时候显示。 */
    val playingClock: PlayingClock = PlayingClock.OFF,
    /** 控制栏右边的按钮。 */
    val controlBar: ControlBarLayout = ControlBarLayout(),
    /** 几秒没有按键就收起控制栏，0 是一直显示到按返回键。 */
    val controlBarSeconds: Int = 5,
    /** 播放时右上角的网速和缓冲什么时候显示。 */
    val loadingDisplay: LoadingDisplay = LoadingDisplay.OFF,
    /** 接收手机投来的视频（DLNA），见 dlna 包的 CastReceiver。打开后局域网里的设备都能投，所以默认关着。 */
    val castReceiver: Boolean = false,
    /** 打开 Koi 时接着上次看的播放，见 [ResumeOnOpen]。 */
    val resumeOnOpen: Boolean = false,
    val screensaver: ScreensaverSettings = ScreensaverSettings(),
    /** 画面上下有黑边时，把对白放到下方的黑边里；带定位的招牌、特效字不动。 */
    val subtitlesInBlackBar: Boolean = false,
    /** 外挂字幕和片子里的字幕时间对不上时提示调整。 */
    val alignSubtitles: Boolean = true,
    /** 画面调暗到百分之几，字幕和控制栏一起，见 [PictureBrightness]。 */
    val pictureBrightnessPercent: Int = PictureBrightness.DEFAULT_PERCENT,
    /** 夜里播放时自动调暗画面、打开夜间模式。 */
    val nightSchedule: NightSchedule = NightSchedule(),
    /** 统一各片音量：边播边量响度，把不同影片慢慢调到相近的音量。只对本机解码的音频有效。 */
    val volumeLeveling: Boolean = false,
    /** 夜间模式：压低响的、抬高轻的，音量起伏变小。只对本机解码的音频有效，直通给功放的不受影响。 */
    val nightMode: Boolean = false,
    /** 对白增强，见 [DialogueBoost]。 */
    val dialogueBoost: DialogueBoost = DialogueBoost.OFF,
    /** 哪些杜比、DTS 音频直通给电视或功放。 */
    val audioPassthrough: AudioPassthrough = AudioPassthrough(),
    /** 不能直通的多声道音轨编成 AC-3 输出，给只支持杜比数字的功放、回音壁用。设备不支持 AC-3、或者 [audioPassthrough] 关掉了 AC-3 时不起作用。 */
    val dolbyDigitalOutput: Boolean = false,
    /** 解码后的声音最多输出几个声道，直通和编成 AC-3 的不受影响。 */
    val pcmChannels: PcmChannels = PcmChannels.AUTO,
    /** 高于 16 位的音轨（24 位的 FLAC、TrueHD 等）不降成 16 位输出。音效、变速要按 16 位处理，用着时不起作用。 */
    val fullDepthAudio: Boolean = true,
    /** 开始播放、跳转后先送多久静音再出声。 */
    val leadingSilence: LeadingSilence = LeadingSilence.OFF,
    /** 从前不分输出设备时调的音画同步，没单独调过的设备还用它，见 [audioDelays]。现在只读不写。 */
    val audioDelayMillis: Long = 0,
    /** 按输出设备记的音画同步，见 [audioDelays]。 */
    val audioDelayByOutput: Map<String, Long> = emptyMap(),
    /** 首选的音轨和字幕语言，单独为某部剧选过的优先。 */
    val languages: LanguagePreference = LanguagePreference(),
    /** 同一种语言有几条字幕时，优先用标题里有这些词的，见 [SubtitleKeywords]。 */
    val subtitleKeywords: List<String> = emptyList(),
    /** 片头、片尾、预告怎么跳过。 */
    val skipPreferences: SkipPreferences = SkipPreferences(),
    /** 服务器没有片头片尾的数据时，比较同一部剧各集的声音自己认。只对本机解码的音频有效。 */
    val recognizeOpenings: Boolean = true,
    /** 快退、快进一次走几秒。 */
    val seekSeconds: SeekSeconds = SeekSeconds(),
    /** 快进快退、拖动进度条时停在附近的关键帧：画面出来得更快，位置差几秒。 */
    val fasterSeeking: Boolean = false,
    /** 从上次的位置接着播，或者暂停很久后继续时，往回退几秒；0 表示不退。 */
    val resumeRewindSeconds: Int = 0,
) {
    /** 音画同步。跟着输出设备走，不按片子记，对所有视频都一样。 */
    val audioDelays: AudioDelays get() = AudioDelays(audioDelayByOutput, audioDelayMillis)

    fun withAudioDelays(delays: AudioDelays) =
        copy(audioDelayByOutput = delays.byOutput, audioDelayMillis = delays.otherwise)

    /** 从文件或服务器读来的，超出范围的数值改到范围里。 */
    internal fun coerced() = copy(
        subtitleLook = subtitleLook.coerced(),
        pictureBrightnessPercent = PictureBrightness.coerced(pictureBrightnessPercent),
        nightSchedule = nightSchedule.coerced(),
        screensaver = screensaver.coerced(),
    ).withAudioDelays(audioDelays.coerced())

    /** 把 [keys] 按一下都设成 [action]，见 [RemoteKeyBindings.withAction]。 */
    fun withRemoteKeyAction(keys: Collection<Int>, action: RemoteAction) =
        copy(remoteKeyBindings = RemoteKeyBindings.withAction(remoteKeyBindings, keys, action))

    /** 把 [keys] 长按都设成 [action]，见 [RemoteKeyBindings.withLongPressAction]。 */
    fun withRemoteLongPressAction(keys: Collection<Int>, action: RemoteAction) =
        copy(remoteLongPressBindings = RemoteKeyBindings.withLongPressAction(remoteLongPressBindings, keys, action))

    /** 遥控器按键全部恢复默认。 */
    fun withDefaultRemoteKeys() = copy(remoteKeyBindings = emptyMap(), remoteLongPressBindings = emptyMap())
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

    /** 在保存着的设置上改：连着改几次（比如按住左右键调）时每次都基于上一次改完的，不会互相覆盖。 */
    suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings)
}

/** 用 DataStore 把播放设置存成应用私有目录里的 JSON 文件。 */
internal class DataStorePlaybackSettingsRepository(private val dataStore: DataStore<PlaybackSettings>) :
    PlaybackSettingsRepository {

    override val settings: Flow<PlaybackSettings> = dataStore.data.distinctUntilChanged()

    override suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings) {
        dataStore.updateData { transform(it) }
    }
}

internal object PlaybackSettingsSerializer : Serializer<PlaybackSettings> by StoredJsonSerializer(
    PlaybackSettings.serializer(),
    PlaybackSettings(),
    "播放设置",
)
