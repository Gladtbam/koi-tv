package io.github.gladtbam.koi.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/** 演职人员在一个条目里的分工。服务器还有作词、编曲等，视频里少见，都算 [OTHER]。 */
enum class PersonKind {
    ACTOR,
    GUEST_STAR,
    DIRECTOR,
    WRITER,
    PRODUCER,
    COMPOSER,
    CREATOR,
    OTHER,
}

/**
 * 条目的一位演职人员。同一个人兼任几种分工时只列一次，[kinds] 按服务器给的顺序。
 * [character] 是演员演的角色（动画里常带“(voice)”），没写时为 null。
 */
data class CastMember(
    val personId: String,
    val name: String,
    val kinds: List<PersonKind>,
    val character: String?,
    /** 竖版头像，2:3。 */
    val image: ItemImage?,
)

/**
 * 把服务器逐条列出的演职人员合并成每人一项，顺序按每个人第一次出现的位置。
 * 角色取第一个写了的；同一种分工重复出现时只留一个。
 */
fun List<CastMember>.mergedByPerson(): List<CastMember> =
    groupBy { it.personId }.values.map { entries ->
        entries.first().copy(
            kinds = entries.flatMap { it.kinds }.distinct(),
            character = entries.firstNotNullOfOrNull { it.character },
            image = entries.firstNotNullOfOrNull { it.image },
        )
    }

/** 搜索结果里的一个人。 */
data class Person(
    val id: String,
    val name: String,
    /** 竖版头像，2:3。 */
    val image: ItemImage?,
)

/** 人物页需要的资料。生卒日期用 [toCalendarDate] 从服务器记的时刻还原。 */
data class PersonDetail(
    val id: String,
    val name: String,
    val overview: String?,
    val birthDate: LocalDate?,
    val deathDate: LocalDate?,
    val birthPlace: String?,
    /** 竖版头像，2:3。 */
    val image: ItemImage?,
)

/**
 * 服务器把只有日期的生卒日记成服务器所在时区当天零点的时刻，比如东八区的 6 月 22 日记成 6 月 21 日 16:00 UTC。
 * 换算到设备时区会差一天，这里不管设备在哪个时区：零点换到 UTC 后前后差不到 12 小时，
 * 加 12 小时再取 UTC 的日期就是原来的日期（服务器在 UTC−11 到 UTC+12 之间都对）。
 */
fun Instant.toCalendarDate(): LocalDate = plus(12, ChronoUnit.HOURS).atOffset(ZoneOffset.UTC).toLocalDate()
