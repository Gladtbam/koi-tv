package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ServerItemsTest {

    private fun item(
        type: MediaType,
        images: Set<CardImage> = emptySet(),
        positionTicks: Long? = null,
        playedPercentage: Double? = null,
        screenshotPrimary: Boolean = type == MediaType.EPISODE,
        originalTitle: String? = null,
        lastNumber: Int? = null,
        rating: Float? = null,
        partCount: Int? = null,
        status: String? = null,
        played: Boolean? = null,
        episodes: Int? = 24,
        unplayed: Int? = 5,
    ): MediaItem = mediaItem(
        id = "id", type = type, name = "译名", originalTitle = originalTitle, seriesId = "series", seriesName = null,
        seasonId = "season",
        indexNumber = 3, indexNumberEnd = lastNumber, parentIndexNumber = 2, productionYear = null, runTimeTicks = null,
        partCount = partCount,
        communityRating = rating,
        recursiveItemCount = episodes, status = status, overview = " ",
        playbackPositionTicks = positionTicks, playedPercentage = playedPercentage, played = played, favorite = null,
        unplayedItemCount = unplayed, screenshotPrimary = screenshotPrimary,
    ) { image -> ItemImage(image.name, blurHash = null).takeIf { image in images } }

    @Test
    fun `还有没看的、里面什么都没有的不算看过`() {
        fun played(type: MediaType, episodes: Int?, unplayed: Int?) =
            item(type, played = true, episodes = episodes, unplayed = unplayed).played
        assertEquals(true, played(MediaType.SERIES, 24, 0))
        assertEquals(true, played(MediaType.SEASON, null, null))
        assertEquals(false, played(MediaType.SERIES, 24, 1))
        assertEquals(false, played(MediaType.SEASON, 0, 0))
        assertEquals(false, played(MediaType.FOLDER, 0, null))
        assertEquals(true, played(MediaType.MOVIE, 0, null))
    }

    @Test
    fun `分成几个文件的影片`() {
        assertEquals(
            listOf(false, false, true),
            listOf(null, 1, 2).map { item(MediaType.MOVIE, partCount = it).inParts },
        )
    }

    @Test
    fun `季号和集号按类型取`() {
        val episode = item(MediaType.EPISODE)
        assertEquals(
            listOf(2, 3, "season", null),
            listOf(episode.seasonNumber, episode.episodeNumber, episode.seasonId, episode.unplayedCount),
        )
        val season = item(MediaType.SEASON)
        assertEquals(
            listOf(3, null, null, 5),
            listOf(season.seasonNumber, season.episodeNumber, season.seasonId, season.unplayedCount),
        )
        val movie = item(MediaType.MOVIE)
        assertEquals(
            listOf(null, null, null, null),
            listOf(movie.seasonNumber, movie.episodeNumber, movie.seasonId, movie.unplayedCount),
        )
        assertNull(movie.overview)
    }

    @Test
    fun `连载中的剧集才标连载中`() {
        assertEquals(
            listOf(true, false, false),
            listOf("Continuing", "Ended", null).map { item(MediaType.SERIES, status = it).continuing },
        )
        assertFalse(item(MediaType.SEASON, status = "Continuing").continuing)
    }

    @Test
    fun `只有剧集带集数，没人评过分的不算`() {
        assertEquals(24, item(MediaType.SERIES).episodeCount)
        assertNull(item(MediaType.SEASON).episodeCount)
        assertNull(item(MediaType.FOLDER).episodeCount)
        assertEquals(8.1f, item(MediaType.MOVIE, rating = 8.1f).communityRating)
        assertNull(item(MediaType.MOVIE, rating = 0f).communityRating)
    }

    @Test
    fun `一个文件里有几集时记下最后一集`() {
        assertEquals(3..5, item(MediaType.EPISODE, lastNumber = 5).episodeNumbers)
        assertEquals(3..3, item(MediaType.EPISODE, lastNumber = 3).episodeNumbers)
        assertNull(item(MediaType.EPISODE, lastNumber = 3).lastEpisodeNumber)
        assertNull(item(MediaType.SEASON, lastNumber = 5).lastEpisodeNumber)
    }

    @Test
    fun `只有电影和剧集带原名，和名称一样的不算`() {
        assertEquals("原名", item(MediaType.MOVIE, originalTitle = "原名").originalTitle)
        assertEquals("原名", item(MediaType.SERIES, originalTitle = "原名").originalTitle)
        assertNull(item(MediaType.EPISODE, originalTitle = "原名").originalTitle)
        assertNull(item(MediaType.SERIES, originalTitle = "译名").originalTitle)
        assertNull(item(MediaType.SERIES, originalTitle = " ").originalTitle)
    }

    @Test
    fun `有播放位置才有进度，不满一毫秒的不算`() {
        assertNull(item(MediaType.MOVIE, positionTicks = 0, playedPercentage = 100.0).progress)
        val half = item(MediaType.MOVIE, positionTicks = 50_000_000, playedPercentage = 50.0)
        assertEquals(0.5f, half.progress)
        assertEquals(5_000L, half.resumePositionMillis)
        assertNull(item(MediaType.MOVIE, positionTicks = 1).resumePositionMillis)
    }

    @Test
    fun `海报不用单集的截图，季没有海报时用剧集的`() {
        val all = CardImage.entries.toSet()
        assertEquals("SERIES_PRIMARY", item(MediaType.EPISODE, all).poster?.url)
        assertNull(item(MediaType.EPISODE, setOf(CardImage.PRIMARY)).poster)
        assertEquals("PRIMARY", item(MediaType.SEASON, all).poster?.url)
        assertEquals("SERIES_PRIMARY", item(MediaType.SEASON, all - CardImage.PRIMARY).poster?.url)
    }

    @Test
    fun `横版缩略图和背景图按顺序找第一张有的`() {
        val left = CardImage.entries.toMutableSet()
        val order =
            listOf(
                CardImage.THUMB,
                CardImage.PRIMARY,
                CardImage.BACKDROP,
                CardImage.PARENT_THUMB,
                CardImage.PARENT_BACKDROP,
            )
        for (image in order) {
            assertEquals(image.name, item(MediaType.EPISODE, left).thumb?.url)
            left -= image
        }
        assertNull(item(MediaType.EPISODE, left).thumb)
        // 海报是竖的，不能当横版缩略图
        assertNull(item(MediaType.MOVIE, setOf(CardImage.PRIMARY)).thumb)
        assertEquals("PARENT_BACKDROP", item(MediaType.EPISODE, setOf(CardImage.PARENT_BACKDROP)).backdrop?.url)
    }

    @Test
    fun `电影和剧集用自己的标志图，单集用剧集的`() {
        val both = setOf(CardImage.LOGO, CardImage.PARENT_LOGO)
        assertEquals("LOGO", item(MediaType.SERIES, both).logo?.url)
        assertEquals("PARENT_LOGO", item(MediaType.EPISODE, both).logo?.url)
        assertNull(item(MediaType.EPISODE, setOf(CardImage.LOGO)).logo)
        assertNull(item(MediaType.SEASON, both).logo)
    }

    @Test
    fun `图片地址里的编号和标签要转义`() {
        assertEquals(
            "http://nas/emby/Items/1%2F2/Images/Backdrop/0?tag=a%26b&quality=90",
            imageUrl("http://nas/emby/", "1/2", "Backdrop", "a&b", index = 0),
        )
    }
}
