package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.AlignedSubtitle
import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.data.trackPreferenceGroup
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SubtitleTiming
import io.github.gladtbam.koi.core.model.SubtitleTrack

/**
 * 一个文件的字幕各错开多少。手动调的 [shared] 对这个文件的所有字幕都算；按片子里的字幕对齐的只对那一条外挂字幕，
 * 换到别的字幕、同时显示的另一条都不用它：片子里的字幕本来就对得上，跟着错开反而不对。
 */
internal class SubtitleTimings(
    shared: SubtitleTiming = SubtitleTiming(),
    aligned: Map<String, AlignedSubtitle> = emptyMap(),
    shown: SubtitleTrack? = null,
) {
    var shared: SubtitleTiming = shared
        private set
    private val aligned = aligned.toMutableMap()
    private var shown: String? = shown?.timingKey
    private var shownSecond: String? = null

    /** 正在显示的这条字幕用的。 */
    val current: SubtitleTiming get() = own?.timing ?: shared

    /** 同时显示的第二条字幕用的。 */
    val second: SubtitleTiming get() = aligned[shownSecond]?.timing ?: shared

    /** 正在显示的这条自己记着的，没有时为 null。 */
    private val own: AlignedSubtitle? get() = aligned[shown]

    /** 正在显示的字幕的时间是用户自己定的，不再提示对齐。 */
    val settled: Boolean get() = own?.settled == true || (own?.timing == null && shared.delayMillis != 0L)

    /** 正在显示的是单独对齐过的字幕时，存的时候用的键。 */
    val alignedKey: String? get() = shown?.takeIf { own?.timing != null }

    /** 换成显示 [track]；关掉字幕时为 null。 */
    fun show(track: SubtitleTrack?) {
        shown = track?.timingKey
    }

    /** 第二条换成显示 [track]；只显示一条时为 null。 */
    fun showSecond(track: SubtitleTrack?) {
        shownSecond = track?.timingKey
    }

    /** 手动改成 [timing]：正在显示的单独对齐过时只改它，否则所有字幕一起。 */
    fun change(timing: SubtitleTiming) {
        val key = alignedKey
        if (key != null) aligned[key] = AlignedSubtitle(timing, settled = true) else shared = timing
    }

    /** 只把正在显示的这条对齐成 [timing]。没有显示字幕时不改。 */
    fun align(timing: SubtitleTiming) {
        shown?.let { aligned[it] = AlignedSubtitle(timing) }
    }

    /** 正在显示的这条不用对齐，以后不再提示；时间不变，没单独对齐过的仍然和别的字幕一起调。返回要存下的键和内容。 */
    fun settle(): Pair<String, AlignedSubtitle>? {
        val key = shown ?: return null
        val settled = AlignedSubtitle(own?.timing, settled = true)
        aligned[key] = settled
        return key to settled
    }
}

/**
 * 认出一条字幕。服务器上加减字幕后序号会变，删掉一条时别的还会顶上它的序号，所以外挂的认文件名，
 * 一个文件里有好几条的再看编码、语言和名称。服务器没给文件名时才认序号。
 */
internal val SubtitleTrack.timingKey: String get() = listOf(fileName ?: index, codec, language, title).joinToString("|")

/**
 * 开始播 [item] 的 [version] 时各条字幕错开多少，先显示序号是 [subtitle] 的那条。
 * [previous] 是同一部剧里刚播的那一集：快慢照它的，不用重新读，刚调的可能还没存完。
 */
internal suspend fun PlaybackMemoryRepository.subtitleTimings(
    session: Session,
    item: MediaItem,
    version: MediaVersion,
    previous: PlayingItem?,
    subtitle: Int?,
) = SubtitleTimings(
    shared = SubtitleTiming(
        delayMillis = subtitleDelayMillis(session, item.id, version.id),
        driftPpm = previous?.subtitleTimings?.shared?.driftPpm ?: subtitleDriftPpm(session, item.trackPreferenceGroup),
    ),
    aligned = alignedSubtitles(session, item.id, version.id),
    shown = version.subtitleTracks.firstOrNull { it.index == subtitle },
)
