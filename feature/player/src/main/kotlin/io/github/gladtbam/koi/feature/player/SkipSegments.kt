package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.SegmentType

/** 片头、片尾这些可以跳过的片段：服务器标的优先，没有时看章节名。 */
internal object SkipSegments {

    /** 进入片段后、离结束不到这么久时不再提示跳过，跳了也没意义。 */
    const val MIN_REMAINING_MS = 1_000L

    /** 服务器给了片段就用服务器的；没有时从章节名推断。 */
    fun resolve(serverSegments: List<MediaSegment>, chapters: List<Chapter>, durationMillis: Long?): List<MediaSegment> =
        serverSegments.ifEmpty { fromChapters(chapters, durationMillis) }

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

    private const val MINUTE_MS = 60_000L
    private const val MIN_LENGTH_MS = 5_000L
    private val TRAILING_NUMBER = Regex("""[\s._#-]*\d+$""")
    private val INTRO_NAMES = setOf(
        "op", "opening", "opening theme", "op theme", "opening song", "オープニング", "オープニングテーマ",
        "片头", "片头曲", "片頭", "片頭曲",
    )
    private val OUTRO_NAMES = setOf(
        "ed", "ending", "ending theme", "ed theme", "ending song", "エンディング", "エンディングテーマ",
        "片尾", "片尾曲", "credits", "end credits", "staff credits", "staff roll", "スタッフロール",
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
