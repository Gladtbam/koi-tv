package io.github.gladtbam.koi.core.model

import java.time.Instant

/** Jellyfin 和 Emby 默认都把看过 90% 当作看完。 */
private const val WATCHED_PERCENT = 90

/** 放到第 [positionMillis] 时退出，服务器会不会当作看完了。不知道片长时算没看完。 */
fun isWatchedThrough(positionMillis: Long, durationMillis: Long?): Boolean =
    durationMillis != null && durationMillis > 0 && positionMillis >= durationMillis * WATCHED_PERCENT / 100

/** 分段影片里这是第几段。 */
data class PartNumber(
    /** 整部片的 id，也就是第一段的。 */
    val filmId: String,
    val number: Int,
    val count: Int,
)

/** 分段影片第一段以外的一段，在服务器上是单独的条目，有自己的进度。 */
data class FilmPart(
    val id: String,
    val runTimeMillis: Long?,
    /** 上次看到的位置；没开始看时为 null。 */
    val resumePositionMillis: Long?,
    /** 上次开始播放这一段的时刻，按服务器的时钟。 */
    val lastPlayed: Instant?,
)

/**
 * 分成几个文件（CD1、CD2……）的一部片。服务器只列出一个条目 [film]，它就是第一段，其余几段是 [others]。
 *
 * 服务器按条目记进度，第一段放完就会把整部片标成看过、移出“继续观看”。所以后面还有别的段时，
 * 报告的位置最多到 [HOLD_PERCENT]；最后一段看完了，再报告整部片看完。
 */
class FilmParts(private val film: ItemDetail, private val others: List<FilmPart>) {

    /** 每一段都用整部片的片名和图片。不带进度：从一段接到另一段时从头放。 */
    private val items: List<MediaItem> = buildList {
        val count = others.size + 1
        val plain = film.item.copy(resumePositionMillis = null, progress = null)
        add(plain.copy(part = PartNumber(plain.id, 1, count)))
        others.forEachIndexed { index, part ->
            add(
                plain.copy(
                    id = part.id,
                    runTimeMillis = part.runTimeMillis,
                    part = PartNumber(plain.id, index + 2, count),
                ),
            )
        }
    }

    operator fun contains(itemId: String): Boolean = items.any { it.id == itemId }

    fun next(itemId: String): MediaItem? =
        items.getOrNull(items.indexOfFirst { it.id == itemId }.takeIf { it >= 0 }?.plus(1) ?: -1)

    fun previous(itemId: String): MediaItem? = items.getOrNull(items.indexOfFirst { it.id == itemId } - 1)

    /**
     * 让别的设备从 [itemId] 这一段放起时，后面还要放哪几段。从第一段放起时是空的：各家的应用自己会接着放后面的，
     * 再告诉它就放两遍了；从中间的段放起时，它不知道后面还有。
     */
    fun restAfter(itemId: String): List<String> {
        val index = items.indexOfFirst { it.id == itemId }
        return if (index > 0) items.drop(index + 1).map { it.id } else emptyList()
    }

    /** 某一段的详情 [detail] 换上整部片的片名、图片和第几段。 */
    fun present(detail: ItemDetail): ItemDetail {
        val item = items.firstOrNull { it.id == detail.item.id } ?: return detail
        return detail.copy(
            item = item.copy(runTimeMillis = detail.item.runTimeMillis ?: item.runTimeMillis),
            overview = film.overview,
        )
    }

    /** 接着上次看时，上次可能看到了后面的某一段：最近播放过的是哪段就从哪段接着放。从头放时不变。 */
    fun resume(request: PlaybackRequest): PlaybackRequest {
        if (request.startPositionMillis <= 0 || request.exactPosition) return request
        val latest =
            others.filter { it.lastPlayed != null }.maxByOrNull { it.lastPlayed ?: Instant.MIN } ?: return request
        if (film.lastPlayed != null && latest.lastPlayed?.isAfter(film.lastPlayed) != true) return request
        // 音轨和字幕的序号是第一段这个文件的，别的段不一定对得上，照记住的偏好选
        return PlaybackRequest(
            itemId = latest.id,
            startPositionMillis = latest.resumePositionMillis ?: 0,
            recorded = request.recorded,
        )
    }

    /** 放到第 [positionMillis] 时该向服务器报告哪个位置。 */
    fun reportedPosition(itemId: String, positionMillis: Long, durationMillis: Long?): Long {
        if (next(itemId) == null) return positionMillis
        val duration = durationOf(itemId, durationMillis) ?: return positionMillis
        return positionMillis.coerceAtMost(duration * HOLD_PERCENT / 100)
    }

    /** 最后一段看完时（[report] 是它的结束报告），整部片看完的报告；还没看完时为 null。 */
    fun completion(report: PlaybackReport, durationMillis: Long?): PlaybackReport? {
        if (report.itemId != items.last().id) return null
        val duration = durationOf(report.itemId, durationMillis) ?: return null
        if (!isWatchedThrough(report.positionMillis, duration)) return null
        return report.copy(
            itemId = film.item.id,
            mediaSourceId = film.versions.firstOrNull()?.id ?: return null,
            positionMillis = film.item.runTimeMillis ?: return null,
            audioStreamIndex = null,
            subtitleStreamIndex = null,
        )
    }

    private fun durationOf(itemId: String, durationMillis: Long?): Long? =
        (items.firstOrNull { it.id == itemId }?.runTimeMillis ?: durationMillis)?.takeIf { it > 0 }

    private companion object {
        const val HOLD_PERCENT = 89
    }
}
