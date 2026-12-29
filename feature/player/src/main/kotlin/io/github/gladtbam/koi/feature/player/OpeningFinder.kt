package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.SeriesSoundsRepository
import io.github.gladtbam.koi.core.model.EpisodePrint
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.RepeatedSound
import io.github.gladtbam.koi.core.model.SegmentType
import io.github.gladtbam.koi.core.model.SeriesSounds
import io.github.gladtbam.koi.core.model.SkipMode
import io.github.gladtbam.koi.core.model.SoundPrint
import io.github.gladtbam.koi.player.engine.EpisodeSound
import io.github.gladtbam.koi.player.engine.HeardSound
import io.github.gladtbam.koi.player.engine.SoundComparison
import kotlin.math.max
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 服务器没有片头或片尾的数据、章节名也看不出来时，自己听出来：同一部剧每集都有的那一段声音就是片头或片尾。
 *
 * 播完一集，把它和上一集比（[SeriesSoundLearning]），两集都有的一段记下来；以后的集里一播到它就提示跳过，
 * 所以看过两集后才开始提示。可能碰巧认错（两集用了同一段配乐），所以设成自动跳过时也先提示，
 * 用户按过一次确认键以后才自动跳。
 */
internal class OpeningFinder(
    private val stage: PlayerStage,
    private val scope: CoroutineScope,
    private val sounds: SeriesSoundsRepository,
    /** 自动跳过；暂停着、跟着一起看的组、还没确认过（[HeardEpisode.mayAutoSkip]）时不跳。 */
    private val autoSkip: (MediaSegment) -> Unit,
) {
    /** 开始播 [playing] 之前调用：需要自己听时给它一个 [HeardEpisode]。 */
    fun listen(playing: PlayingItem, detail: ItemDetail, settings: PlaybackSettings) {
        val duration = playing.item.runTimeMillis ?: return
        if (!settings.recognizeOpenings) return
        if (playing.item.type != MediaType.EPISODE || duration < SHORTEST_EPISODE_MS) return
        val marked = SkipSegments.resolve(detail.segments.orEmpty(), detail.chapters, duration)
        val useful = HeardEpisode.TYPES.any { type ->
            settings.skipPreferences.modeOf(type) != SkipMode.NEVER && marked.none { it.type == type }
        }
        if (!useful) return
        val sound = EpisodeSound(duration) { heard -> scope.launch { onHeard(playing, heard, duration) } }
        playing.heard = HeardEpisode(sound)
        scope.launch { sound.known = sounds.load(playing.session, playing.group).repeated }
    }

    /** 播到了记过的一段：和服务器标的片段一样提示。 */
    private fun onHeard(playing: PlayingItem, heard: HeardSound, durationMillis: Long) {
        val episode = playing.heard ?: return
        val ready = stage.ready
        if (stage.playing !== playing || ready == null) return
        // 最后一集常拿片头曲当片尾，所以按它在这一集里的位置算
        val type = if (heard.startMillis < durationMillis / 2) SegmentType.INTRO else SegmentType.OUTRO
        val segment = MediaSegment(type, heard.startMillis, heard.endMillis.coerceAtMost(durationMillis))
        // 服务器或章节名标了的以它们为准。听到了还是要记下，不然播完后会当成新的一段再学一遍
        if (ready.skipSegments.any { it.type == type && it !in episode.segments }) {
            episode.segments[segment] = heard.sound
            return
        }
        // 同一首曲子记了两个长短不同的，或者跳回去又听了一遍
        if (ready.skipSegments.any { it.startMillis < segment.endMillis && segment.startMillis < it.endMillis }) return
        episode.segments[segment] = heard.sound
        stage.update { it.copy(skipSegments = (it.skipSegments + segment).sortedBy(MediaSegment::startMillis)) }
        // 认出来时已经播了 3 秒，界面上会当作是用户自己跳进来的，不会自动跳，所以在这里跳
        val automatic = ready.skipPreferences.modeOf(type) == SkipMode.AUTO
        if (automatic && heard.fromStart) autoSkip(segment)
    }

    private companion object {
        /** 几分钟的短片没有必要，前后两段也分不开。 */
        const val SHORTEST_EPISODE_MS = 5 * 60_000L
    }
}

/** 一集里听到的：[sound] 边播边记，[segments] 是认出来的片段和它对应的声音。 */
internal class HeardEpisode(val sound: EpisodeSound) {
    val segments = mutableMapOf<MediaSegment, RepeatedSound>()

    /** 用户按提示跳过了的。 */
    private val skipped = mutableSetOf<RepeatedSound>()

    /** 自动跳过后被用户撤销了的。 */
    private val undone = mutableSetOf<RepeatedSound>()

    /** 服务器标的 [marked] 加上听出来的：两种都有时以服务器的为准，也不用再听了。 */
    fun addTo(marked: List<MediaSegment>): List<MediaSegment> {
        val types = marked.map { it.type }
        if (types.containsAll(TYPES)) sound.stop()
        val found = segments.keys.filter { segment ->
            segment.type !in types &&
                marked.none { it.startMillis < segment.endMillis && segment.startMillis < it.endMillis }
        }
        return (marked + found).sortedBy(MediaSegment::startMillis)
    }

    /** 按提示跳过了 [segment]：是听出来的那一段时，以后可以自动跳。 */
    fun onSkipped(segment: MediaSegment) {
        segments[segment]?.let(skipped::add)
    }

    /** 自动跳过 [sound] 后用户撤销了：这一集里再播到时也只提示。 */
    fun onUndone(sound: RepeatedSound) {
        undone += sound
    }

    /** 能不能自动跳过 [segment]：听出来的要用户先按提示跳过一次，之后也没有撤销过。 */
    fun mayAutoSkip(segment: MediaSegment): Boolean {
        val sound = segments[segment] ?: return true
        return sound.confirmed && sound !in undone
    }

    /** 到现在为止听到的，在主线程上取。 */
    fun result(itemId: String): Result = Result(
        itemId = itemId,
        opening = sound.opening.without(SegmentType.INTRO, firstFrame = 0),
        ending = sound.ending.without(SegmentType.OUTRO, sound.endingStart),
        knownOpenings = segments.filterKeys { it.type == SegmentType.INTRO }.values.toList(),
        knownEndings = segments.filterKeys { it.type == SegmentType.OUTRO }.values.toList(),
        skipped = skipped.toSet(),
    )

    /** 去掉认出来的片段：再和别的集比时，找的是另外一段。这些帧从片子的第 [firstFrame] 帧开始。 */
    private fun IntArray.without(type: SegmentType, firstFrame: Int): IntArray {
        val known = segments.keys.filter { it.type == type }
        if (known.isEmpty()) return this
        val rest = copyOf()
        for (segment in known) {
            val from = (SoundPrint.frameAt(segment.startMillis) - firstFrame).coerceIn(0, size)
            val until = (SoundPrint.frameAt(segment.endMillis) - firstFrame).coerceIn(from, size)
            rest.fill(SoundPrint.UNKNOWN, from, until)
        }
        return rest
    }

    /** 指纹还是每一帧的，去掉了认出来的那些；[knownOpenings]、[knownEndings] 是在前后两半认出来的。 */
    class Result(
        val itemId: String,
        val opening: IntArray,
        val ending: IntArray,
        val knownOpenings: List<RepeatedSound> = emptyList(),
        val knownEndings: List<RepeatedSound> = emptyList(),
        val skipped: Set<RepeatedSound> = emptySet(),
    ) {
        /** 刚开始播就退出、一直没听的，没有可记的。 */
        val isEmpty: Boolean
            get() = knownOpenings.isEmpty() && knownEndings.isEmpty() && !opening.isEnough() && !ending.isEnough()

        private fun IntArray.isEnough() = SoundComparison.sparse(this).heard >= SoundComparison.SHORTEST
    }

    companion object {
        /** 听得出来的只有这两种。 */
        val TYPES = listOf(SegmentType.INTRO, SegmentType.OUTRO)
    }
}

/** 听到了多少帧。 */
private val IntArray.heard: Int get() = count { it != SoundPrint.UNKNOWN }

/** 播完一集后和上一集比，更新这部剧记下的声音。 */
internal class SeriesSoundLearning(
    private val sounds: SeriesSoundsRepository,
    /** 应用级的：退出播放页以后也要比完。 */
    private val applicationScope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    /** 一个播放器放掉了。同一集换过播放器时会调用几次。 */
    fun keep(playing: PlayingItem) {
        val result = playing.heard?.result(playing.id)?.takeUnless { it.isEmpty } ?: return
        applicationScope.launch {
            sounds.update(playing.session, playing.group) { saved -> withContext(dispatcher) { learn(saved, result) } }
        }
    }

    /** 自动跳过 [sound] 后用户撤销了，多半是认错了：以后只提示，不再自动跳，按提示跳过了才又自动。 */
    fun doubt(playing: PlayingItem, sound: RepeatedSound) {
        applicationScope.launch {
            sounds.update(playing.session, playing.group) { saved ->
                val repeated = saved.repeated.map { if (it.sameAs(sound)) it.confirm(false) else it }
                SeriesSounds(repeated, saved.opening, saved.ending)
            }
        }
    }

    companion object {
        /** 一部剧最多记几段：每季换片头片尾，中间也可能换。 */
        const val MAX_SOUNDS = 8

        /** 一段里听到了这么多才留着和下一集比。已经留着别的集时还要听到一半以上：只看了几分钟的，不能盖掉完整的。 */
        const val ENOUGH_FRAMES = 60 * SoundPrint.FRAMES_PER_SECOND / RepeatedSound.SPARSE

        /** [saved] 加上刚听完的 [heard]。 */
        fun learn(saved: SeriesSounds, heard: HeardEpisode.Result): SeriesSounds {
            val known = heard.knownOpenings + heard.knownEndings
            // 这一集听到了的排到前面，记满时去掉的是很久没听到的
            val (recent, older) = saved.repeated.partition { it.isIn(known) }
            val updated = recent.map { sound -> if (sound.isIn(heard.skipped)) sound.confirm() else sound }
            val opening =
                Half(heard.itemId, heard.opening, saved.opening, updated.filter { it.isIn(heard.knownOpenings) })
            val ending = Half(heard.itemId, heard.ending, saved.ending, updated.filter { it.isIn(heard.knownEndings) })
            val right = updated.filterNot { it.isIn(opening.wrong + ending.wrong) }
            return SeriesSounds(
                repeated = (listOfNotNull(opening.found, ending.found) + right + older).take(MAX_SOUNDS),
                opening = opening.kept,
                ending = ending.kept,
            )
        }

        private fun RepeatedSound.isIn(sounds: Collection<RepeatedSound>) = sounds.any { it.sameAs(this) }

        private fun RepeatedSound.sameAs(other: RepeatedSound) = frames.contentEquals(other.frames)
    }

    /**
     * 前半段或后半段：[found] 是和上一集 [before] 都有的一段；[kept] 是留着和下一集比的。
     *
     * 这一段里认出了记过的 [recognized]，用户也确认过时，不用再比。没确认过的可能认错了，比如两集碰巧用了同一段配乐：
     * 其余的部分（[now] 里已经去掉认出来的）接着比，找到更长的一段时换成它，原来的是 [wrong]。
     */
    private class Half(itemId: String, now: IntArray, before: EpisodePrint?, recognized: List<RepeatedSound>) {
        private val settled = recognized.any { it.confirmed }
        private val frames = SoundComparison.sparse(now)
        private val heard = frames.heard

        val found: RepeatedSound? =
            if (settled || before == null || before.itemId == itemId || heard < SoundComparison.SHORTEST) {
                null
            } else {
                SoundComparison.repeated(now, before.frames)
                    ?.takeIf { sound -> recognized.all { sound.size > it.frames.size } }
                    ?.let { RepeatedSound(it) }
            }

        val wrong: List<RepeatedSound> = if (found == null) emptyList() else recognized

        val kept: EpisodePrint? = run {
            val enough = if (before == null) ENOUGH_FRAMES else max(ENOUGH_FRAMES, frames.size / 2)
            when {
                settled -> before
                // 同一集分几次看完：拼起来
                before?.itemId == itemId -> EpisodePrint(itemId, joined(before.frames, frames))
                heard >= enough -> EpisodePrint(itemId, frames)
                else -> before
            }
        }

        private fun joined(before: IntArray, now: IntArray) = IntArray(now.size) { index ->
            if (now[index] != SoundPrint.UNKNOWN) now[index] else before.getOrElse(index) { SoundPrint.UNKNOWN }
        }
    }
}
