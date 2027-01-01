package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.ApplicationScope
import io.github.gladtbam.koi.core.data.BandwidthEstimator
import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.data.RecentBandwidth
import io.github.gladtbam.koi.core.data.ServerPlaybackSettings
import io.github.gladtbam.koi.core.data.TranscodePermission
import io.github.gladtbam.koi.core.data.preferredAudio
import io.github.gladtbam.koi.core.data.trackPreferenceGroup
import io.github.gladtbam.koi.core.model.Bandwidth
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.core.model.allowsServerStream
import io.github.gladtbam.koi.core.model.qualityOptions
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 现在用什么画质、账号有哪些权限。开始播放、换播放方式、提前读下一集时都从这里拿 [PlayPlan]，交给 [SourceChooser] 判断怎么播。
 * 选的画质这次观看内一直有效，换集也不变。
 */
class PlayPlans internal constructor(
    private val stage: PlayerStage,
    private val applicationScope: CoroutineScope,
    private val settings: ServerPlaybackSettings,
    private val memory: PlaybackMemoryRepository,
    private val recentBandwidth: RecentBandwidth,
    private val estimateBandwidth: suspend (Session) -> Bandwidth?,
    private val rememberDenied: suspend (Session) -> Unit,
    private val measureNow: suspend (session: Session, parallel: Boolean) -> Long? = { _, _ -> null },
) {
    class Factory @Inject constructor(
        private val settings: ServerPlaybackSettings,
        private val memory: PlaybackMemoryRepository,
        private val bandwidth: BandwidthEstimator,
        private val permission: TranscodePermission,
        @param:ApplicationScope private val applicationScope: CoroutineScope,
    ) {
        internal fun create(stage: PlayerStage) = PlayPlans(
            stage,
            applicationScope,
            settings,
            memory,
            bandwidth,
            bandwidth::estimate,
            permission::denied,
            bandwidth::measureNow,
        )
    }

    /** 选的画质；没有选过时，每一集开始播放时取设置里的默认画质，见 [qualityFor]。 */
    var quality: StreamQuality? = null

    /** 服务器转出来的 HEVC 出过错：这次观看内都只要 H.264，下一集也不再试。 */
    var avoidHevc = false

    /** 播放中在“画质”里手动选过：之后不再按网速自动调整，自动播放的下一集也一样。 */
    var qualityPicked = false

    /** 接下来要播的用什么画质：选过的，没选过时是设置里的默认画质。中途换成了外网的地址时，和上一集用的可能不同。 */
    suspend fun qualityFor(session: Session): StreamQuality? =
        if (qualityPicked) quality else settings.of(session).defaultQuality

    /**
     * 账号让服务器转封装、转码的权限，请服务器之前按 [allowsServerStream] 判断。不能转码视频时不给选画质，
     * 设置里的默认画质和按网速降画质也不用。登录时就读好存在会话里（[Session.permissions]）；
     * 还没读到时为 null，当作都允许，真不允许时服务器会拒绝。
     */
    private var permissions: PlaybackPermissions? = null

    /** 能不能让服务器转码视频；null 表示还没读到，当作能。 */
    val canTranscodeVideo: Boolean? get() = permissions?.videoTranscoding

    /**
     * 直接播放时，设备解不了的音轨和外挂音轨能不能请服务器转：视频正在本地解码，只要原样复制，
     * 三项权限有一项就行；请求过、服务器拒绝过的不再试。
     */
    val canSwitchViaServer: Boolean
        get() = stage.playing?.serverRefused != true && permissions.allowsServerStream(reencodeVideo = false)

    val currentQuality: StreamQuality
        get() = if (canTranscodeVideo == false || stage.playing?.originalOnly == true) {
            StreamQuality.AUTO
        } else {
            QualityChoice(quality, stage.playing?.autoQuality).current
        }

    /** 现在的画质是按网速降下来的。 */
    val loweredForBandwidth: Boolean get() = stage.playing?.let { it.autoQuality != null && !it.originalOnly } == true

    fun qualityOptions(version: MediaVersion): List<StreamQuality> =
        if (canTranscodeVideo == false) emptyList() else version.qualityOptions()

    /** 要播 [session] 的条目了。播放中服务器连流都不肯给过时，就算会话里还没记下也不再试。 */
    fun useAccount(session: Session) {
        permissions = permissions.takeIf { it == PlaybackPermissions.NONE } ?: session.permissions
    }

    /** 服务器不肯给这个账号转出来的流：之后都直接播放，也记进会话，下次不用再试。 */
    fun transcodeDenied(session: Session) {
        permissions = PlaybackPermissions.NONE
        applicationScope.launch { rememberDenied(session) }
    }

    /** 播放中卡住时现在就量一次到服务器的网速，[parallel] 时同时用几个连接。不当作以后选画质的依据。 */
    suspend fun networkNow(session: Session, parallel: Boolean): Long? = measureNow(session, parallel)

    /** 到服务器的网速，条件见 [AutoQuality.shouldMeasure]。正在播放时（[whilePlaying]）只用量过的：再去量会和播放抢网速。 */
    suspend fun measureBandwidth(session: Session, whilePlaying: Boolean = false): Bandwidth? {
        val quality = if (whilePlaying) quality else qualityFor(session)
        if (!AutoQuality.shouldMeasure(settings.of(session), quality, qualityPicked, canTranscodeVideo)) {
            return null
        }
        return if (whilePlaying) recentBandwidth.recent(session) else estimateBandwidth(session)
    }

    /** 按现在选的画质、解码方式播 [playing]。 */
    internal suspend fun of(playing: PlayingItem, audioIndex: Int?) = PlayPlan(
        version = playing.version,
        audioIndex = audioIndex,
        quality = currentQuality,
        streamQuality = if (currentQuality != StreamQuality.AUTO) {
            null
        } else {
            AutoQuality.chooseForStream(
                playing.version,
                measureBandwidth(playing.session, whilePlaying = true),
                canTranscodeVideo,
            )
        },
        loweredForBandwidth = loweredForBandwidth,
        decoding = if (playing.softwareFallback) VideoDecoding.SOFTWARE else playing.videoDecoding,
        hdrMode = settings.hdrVideo(),
        permissions = permissions,
        serverRefused = playing.serverRefused,
        failure = playing.decodeFailure,
        avoidHevc = avoidHevc,
    )

    /** 接下来播 [detail] 的 [version] 时会怎么播，和真的开始播放时一样选。 */
    internal suspend fun ahead(session: Session, detail: ItemDetail, version: MediaVersion): PlayPlan {
        val settings = settings.of(session)
        val group = detail.item.trackPreferenceGroup
        val lowered = AutoQuality.choose(version, measureBandwidth(session, whilePlaying = true), canTranscodeVideo)
        return PlayPlan(
            version = version,
            audioIndex = version.preferredAudio(
                listOfNotNull(memory.trackPreference(session, group)),
                settings.languages,
            ),
            quality = if (canTranscodeVideo == false) {
                StreamQuality.AUTO
            } else {
                lowered ?: qualityFor(session) ?: settings.defaultQuality
            },
            decoding = memory.videoDecoding(session, group),
            hdrMode = settings.hdrVideo,
            permissions = permissions,
            avoidHevc = avoidHevc,
        )
    }
}
