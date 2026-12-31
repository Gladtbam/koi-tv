package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.SegmentType
import io.github.gladtbam.koi.core.model.SkipMode
import io.github.gladtbam.koi.core.model.SkipPreferences

/** 这一集里各种片段怎么跳过。还不知道是不是第一集时先当作是：跳过了就看不到了。 */
internal val PlayerUiState.Ready.skipPreferences: SkipPreferences
    get() = skipSettings.forEpisode(isFirstOfSeason(item, seasonEpisodes) || mayBeFirst)

/** 不是第 1 集，本季剧集又还没读（见 [ItemExtras]）：各季集号连着排的，这一集可能就是第一集。 */
private val PlayerUiState.Ready.mayBeFirst: Boolean
    get() = !seasonKnown && item.type == MediaType.EPISODE && item.seasonNumber != 0 &&
        item.seriesId != null && item.seasonId != null

/** [item] 是不是一季的第一集：第 1 集，或者 [seasonEpisodes] 里这一季最前面的（各季集号连着排，或者缺了前几集）。 */
internal fun isFirstOfSeason(item: MediaItem, seasonEpisodes: List<MediaItem>): Boolean {
    // 特别篇各是各的，不成一季
    if (item.type != MediaType.EPISODE || item.seasonNumber == 0) return false
    return item.episodeNumber == 1 || seasonEpisodes.firstOrNull { it.seasonNumber == item.seasonNumber }?.id == item.id
}

/** 片头、片尾这些可以跳过的片段：服务器标的优先，没有时看章节名。 */
internal object SkipSegments {

    /** 进入片段后、离结束不到这么久时不再提示跳过，跳了也没意义。 */
    const val MIN_REMAINING_MS = 1_000L

    /**
     * 服务器给了片段就用服务器的；没有时从章节名推断。
     * 一直标到片尾的片头和前情回顾是标错了，跳过就等于整集看完、接着播下一集，所以不要。
     */
    fun resolve(
        serverSegments: List<MediaSegment>,
        chapters: List<Chapter>,
        durationMillis: Long?,
    ): List<MediaSegment> = serverSegments.ifEmpty { fromChapters(chapters, durationMillis) }.filterNot {
        (it.type == SegmentType.INTRO || it.type == SegmentType.RECAP) &&
            durationMillis != null && it.endMillis > durationMillis - TO_END_TOLERANCE_MS
    }

    /**
     * 从章节名推断片段。只认明确的片头曲、片尾曲、预告和回顾的名字；“Intro”“アバン”“Prologue”
     * 通常是正片开头，不算片头。章节的结束是下一章的开始，最后一章到 [durationMillis] 为止。
     * 长短不合常理的（比如标成 OP 却有十分钟）不当真。
     */
    fun fromChapters(chapters: List<Chapter>, durationMillis: Long?): List<MediaSegment> {
        val sorted = chapters.sortedBy { it.startMillis }
        return sorted.mapIndexedNotNull { index, chapter ->
            val type = chapter.name?.let(::typeOf) ?: return@mapIndexedNotNull null
            val end = sorted.getOrNull(index + 1)?.startMillis ?: durationMillis ?: return@mapIndexedNotNull null
            val length = end - chapter.startMillis
            if (length < MIN_LENGTH_MS || length > maxLength(type)) return@mapIndexedNotNull null
            MediaSegment(type, chapter.startMillis, end)
        }
    }

    /** [positionMillis] 所在的片段；离片段结束不到 [MIN_REMAINING_MS] 时不算。 */
    fun active(segments: List<MediaSegment>, positionMillis: Long): MediaSegment? =
        segments.firstOrNull { positionMillis >= it.startMillis && positionMillis < it.endMillis - MIN_REMAINING_MS }

    /**
     * [segment] 是不是正常播放时播到的：从上次看的 [previousMillis] 接着播过来，或者刚开始播、片段就在开头。
     * 用户自己跳进来的（按“下一章”正好落在片段开头）、从片段中间续播的不算，那是想看它。
     */
    fun reachedByPlaying(segment: MediaSegment, previousMillis: Long?, positionMillis: Long): Boolean =
        if (previousMillis == null) {
            segment.startMillis < FROM_START_MS && positionMillis < FROM_START_MS
        } else {
            previousMillis < segment.startMillis && positionMillis - previousMillis in 0..MAX_POLL_STEP_MS
        }

    /** 跳过 [segment] 时，紧接着的、设成自动跳过的片段（片尾后面的预告）一起跳，免得连着跳两次。 */
    fun withFollowing(segment: MediaSegment, segments: List<MediaSegment>, preferences: SkipPreferences): MediaSegment {
        var end = segment.endMillis
        while (true) {
            end = segments.firstOrNull {
                it.endMillis > end && it.startMillis - end in -ADJACENT_MS..ADJACENT_MS &&
                    preferences.modeOf(it.type) == SkipMode.AUTO
            }?.endMillis ?: return segment.copy(endMillis = end)
        }
    }

    /** 章节名对应的片段类型，认不出时为 null。名字后面的编号（OP2、Ending 1）不影响。 */
    fun typeOf(name: String): SegmentType? {
        val key = name.trim().lowercase().replace(TRAILING_NUMBER, "").trim()
        return when (key) {
            in INTRO_NAMES -> SegmentType.INTRO
            in OUTRO_NAMES -> SegmentType.OUTRO
            in PREVIEW_NAMES -> SegmentType.PREVIEW
            in RECAP_NAMES -> SegmentType.RECAP
            else -> null
        }
    }

    private fun maxLength(type: SegmentType): Long = when (type) {
        SegmentType.INTRO, SegmentType.RECAP -> 5 * MINUTE_MS
        SegmentType.OUTRO -> 15 * MINUTE_MS
        SegmentType.PREVIEW -> 3 * MINUTE_MS
        SegmentType.COMMERCIAL -> 10 * MINUTE_MS
    }

    /** 片段在这么早就开始时，算是一开始播就到了。服务器的片段要另外读，读到时可能已经播了一会儿。 */
    private const val FROM_START_MS = 5_000L

    /** 两次看进度之间最多播这么久：每隔四分之一秒看一次，两倍速，再留些余地。 */
    private const val MAX_POLL_STEP_MS = 2_000L

    /** 两个片段隔得比这还近就算连着。 */
    private const val ADJACENT_MS = 2_000L
    private const val MINUTE_MS = 60_000L

    /** 离片尾这么近就算标到了片尾。 */
    private const val TO_END_TOLERANCE_MS = 10_000L
    private const val MIN_LENGTH_MS = 5_000L
    private val TRAILING_NUMBER = Regex("""[\s._#-]*\d+$""")
    private val INTRO_NAMES = setOf(
        "op", "opening", "opening theme", "op theme", "opening song", "オープニング", "オープニングテーマ",
        "片头", "片头曲", "片頭", "片頭曲",
    )
    private val OUTRO_NAMES = setOf(
        "ed", "ending", "ending theme", "ed theme", "ending song", "エンディング", "エンディングテーマ",
        "closing", "closing theme", "closing song", "closing credits", "片尾", "片尾曲", "credits", "end credits",
        "staff credits", "staff roll", "スタッフロール",
    )
    private val PREVIEW_NAMES = setOf(
        "preview", "next episode", "next episode preview", "next time", "trailer",
        "次回予告", "予告", "预告", "下集预告", "下回预告",
    )
    private val RECAP_NAMES = setOf("recap", "previously", "previously on", "前回のあらすじ", "前情提要", "前情回顾")
}

/** 章节的查找和跳转。 */
internal object Chapters {

    /** 按“上一章”时，进入本章超过这么久就回到本章开头，否则去上一章。 */
    const val RESTART_THRESHOLD_MS = 3_000L

    fun at(chapters: List<Chapter>, positionMillis: Long): Chapter? =
        chapters.lastOrNull { it.startMillis <= positionMillis }

    fun next(chapters: List<Chapter>, positionMillis: Long): Chapter? =
        chapters.firstOrNull { it.startMillis > positionMillis }

    fun previous(chapters: List<Chapter>, positionMillis: Long): Chapter? {
        val current = chapters.indexOfLast { it.startMillis <= positionMillis }
        if (current < 0) return null
        return if (positionMillis - chapters[current].startMillis > RESTART_THRESHOLD_MS) {
            chapters[current]
        } else {
            chapters.getOrNull(current - 1) ?: chapters[current]
        }
    }

    /** “Chapter 01”“章节 3”这类只是编号的名字，显示了也没用。 */
    fun isGeneric(name: String): Boolean = GENERIC.matches(name.trim())

    private val GENERIC = Regex("""(?i)(chapter|scene|章节|章節|チャプター)\s*\d+""")
}
