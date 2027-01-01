package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.HdrVideoMode
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.VersionSupport
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.core.model.allowsServerStream
import io.github.gladtbam.koi.core.model.isHdr
import io.github.gladtbam.koi.core.model.qualityForBandwidth
import io.github.gladtbam.koi.core.model.resolutionTier
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

/** 判断一个版本怎么播时，和片子无关的条件。 */
data class VersionConditions(
    val quality: StreamQuality,
    val hdrVideo: HdrVideoMode,
    val decoding: VideoDecoding,
    /** 账号能不能让服务器转码视频。 */
    val serverTranscodes: Boolean,
)

/** 问这台设备能怎么播一个版本，由播放器那边实现。 */
fun interface VersionSupportCheck {
    suspend fun check(version: MediaVersion, audioIndex: Int?, conditions: VersionConditions): VersionSupport
}

/** 认版本用的特征。每集各有各的文件，版本的 ID 对不上，按名称或者分辨率和 HDR 找。 */
@Serializable
data class VersionTraits(val name: String = "", val resolution: Int? = null, val hdr: Boolean = false)

fun MediaVersion.versionTraits(): VersionTraits =
    VersionTraits(name, video?.resolutionTier, video?.dynamicRange?.isHdr == true)

/** 在 [versions] 里找和这个特征一样的：先看名称，再看分辨率和是不是 HDR；几个版本同名时两样都要对上。都没有时为 null。 */
internal fun VersionTraits.findIn(versions: List<MediaVersion>): MediaVersion? {
    val alike =
        versions.filter { version -> version.versionTraits().let { it.resolution == resolution && it.hdr == hdr } }
    return alike.firstOrNull { it.name == name }
        ?: versions.firstOrNull { it.name == name }
        ?: alike.firstOrNull().takeIf { resolution != null }
}

/**
 * 一部片有几个版本（比如 4K 和 1080p）时选哪个播：为这部剧选过的优先，没选过时自动挑这台设备能直接播放的
 * 最高画质，见 [bestVersion]。服务器列出的第一个常常是 4K，弱设备可能放不了。
 *
 * 开着按网速降画质时，量过的网速不够直接播放的版本也算不能直接播放：播 1080p 的原文件比让服务器转 4K 好。
 */
class VersionChooser @Inject constructor(
    private val playbackMemory: PlaybackMemoryRepository,
    private val playbackSettings: ServerPlaybackSettings,
    private val support: VersionSupportCheck,
    private val bandwidth: RecentBandwidth,
) {
    /**
     * [quality] 是播放时的画质，null 表示按设置；[qualityPicked] 是它是不是用户在播放中选的，选了就不看网速。
     * 没有可以播放的版本时返回 null。
     */
    suspend fun choose(
        session: Session,
        detail: ItemDetail,
        quality: StreamQuality? = null,
        qualityPicked: Boolean = false,
    ): MediaVersion? {
        if (detail.versions.size <= 1) return detail.versions.firstOrNull()
        return playbackMemory.version(session, detail.item.trackPreferenceGroup)?.findIn(detail.versions)
            ?: best(session, detail, quality, qualityPicked)
    }

    /** 用户选了 [version]，按剧记下；选的正是自动会挑的那个时不记，以后照旧自动挑。返回记下的，不记时为 null。 */
    suspend fun remember(session: Session, detail: ItemDetail, version: MediaVersion): VersionTraits? {
        val automatic = best(session, detail).id == version.id
        val traits = version.versionTraits().takeUnless { automatic }
        playbackMemory.rememberVersion(session, detail.item.trackPreferenceGroup, traits)
        return traits
    }

    private suspend fun best(
        session: Session,
        detail: ItemDetail,
        quality: StreamQuality? = null,
        qualityPicked: Boolean = false,
    ): MediaVersion {
        val settings = playbackSettings.of(session)
        val group = detail.item.trackPreferenceGroup
        val preferences = listOfNotNull(playbackMemory.trackPreference(session, group))
        val transcodes = session.permissions.allowsServerStream(reencodeVideo = true)
        val conditions = VersionConditions(
            // 账号不能转码时画质上限不起作用
            quality = if (transcodes) quality ?: settings.defaultQuality else StreamQuality.AUTO,
            hdrVideo = settings.hdrVideo,
            decoding = playbackMemory.videoDecoding(session, group),
            serverTranscodes = transcodes,
        )
        val measured = if (settings.measuresBandwidth(quality, qualityPicked, transcodes)) {
            bandwidth.recent(session)
        } else {
            null
        }
        return bestVersion(
            detail.versions.map { version ->
                val lowered = measured?.let(version::qualityForBandwidth)
                val audio = version.preferredAudio(preferences, settings.languages)
                version to support.check(
                    version,
                    audio,
                    if (lowered != null) conditions.copy(quality = lowered) else conditions,
                )
            },
        )
    }
}

/**
 * 挑一个版本，[versions] 不能为空，一样好时用排在前面的：
 * 1. 能直接播放的里面分辨率最高的，一样高时设备能硬解的优先。电视显示不了 HDR 而有至少 1080p 的 SDR 版本时，不用 HDR 版本：转出来的颜色不如 SDR 的准。
 * 2. 都不能直接播放时，用视频能原样转发的（只换容器），服务器负担小。
 * 3. 都要服务器重新编码时，转出来最高 1080p 左右，用刚够 1080p 的那个，不让服务器去解 4K。
 */
internal fun bestVersion(versions: List<Pair<MediaVersion, VersionSupport>>): MediaVersion {
    val direct = versions.filter { (_, support) -> support.direct }
    if (direct.isNotEmpty()) return direct.sharpest()
    val copied = versions.filterNot { (_, support) -> support.reencodes }
    if (copied.isNotEmpty()) return copied.sharpest()
    val sdr = versions.filterNot { (version, _) -> version.isHdr }.ifEmpty { versions }.map { it.first }
    return sdr.filter { it.tier >= FULL_HD }.minByOrNull { it.tier } ?: sdr.maxBy { it.tier }
}

private fun List<Pair<MediaVersion, VersionSupport>>.sharpest(): MediaVersion =
    filterNot { (_, support) -> support.losesHdr }
        .takeIf { proper -> proper.any { (version, _) -> version.tier >= FULL_HD } }
        .orEmpty()
        .ifEmpty { this }
        .maxWith(compareBy({ it.first.tier }, { !it.second.software }, { it.first.isHdr }, { it.first.bitrate ?: 0 }))
        .first

private val MediaVersion.tier: Int get() = video?.resolutionTier ?: 0
private val MediaVersion.isHdr: Boolean get() = video?.dynamicRange?.isHdr == true

private const val FULL_HD = 1080
