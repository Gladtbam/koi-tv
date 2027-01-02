package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.server.common.toLibraryType
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyfinMappersTest {

    private val baseUrl = "http://192.168.1.10:8096/"
    private val episodeId = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val seriesId = UUID.fromString("00000000-0000-0000-0000-000000000002")

    private fun userData(
        percentage: Double? = null,
        position: Long = 0,
        played: Boolean = false,
        unplayed: Int? = null,
    ) = UserItemDataDto(
        playedPercentage = percentage,
        playbackPositionTicks = position,
        playCount = 0,
        isFavorite = false,
        played = played,
        unplayedItemCount = unplayed,
        key = "key",
        itemId = episodeId,
    )

    private fun episode(
        imageTags: Map<ImageType, String>? = mapOf(ImageType.PRIMARY to "ep"),
        userData: UserItemDataDto? = null,
    ) = BaseItemDto(
        id = episodeId,
        type = BaseItemKind.EPISODE,
        name = "第一话",
        seriesName = "某部动画",
        seriesId = seriesId,
        parentIndexNumber = 1,
        indexNumber = 3,
        runTimeTicks = 24 * 60 * 1000 * 10_000L,
        imageTags = imageTags,
        seriesPrimaryImageTag = "series-poster",
        parentThumbItemId = seriesId,
        parentThumbImageTag = "series-thumb",
        imageBlurHashes = mapOf(
            ImageType.PRIMARY to mapOf(
                "ep" to "LEHV6nWB2yk8pyo0adR*.7kCMdnj",
                "series-poster" to "L6PZfSi_.AyE_3t7t7R**0o#DgR4",
            ),
        ),
        userData = userData,
    )

    @Test
    fun `单集用自己的截图作横版图，用剧集海报作竖版图`() {
        val item = episode().toCard().toMediaItem(baseUrl)

        assertEquals(MediaType.EPISODE, item.type)
        assertEquals(1, item.seasonNumber)
        assertEquals(3, item.episodeNumber)
        assertEquals(24 * 60 * 1000L, item.runTimeMillis)
        assertEquals(
            ItemImage(
                url = "http://192.168.1.10:8096/Items/$episodeId/Images/Primary?tag=ep&quality=90",
                blurHash = "LEHV6nWB2yk8pyo0adR*.7kCMdnj",
            ),
            item.thumb,
        )
        assertEquals(
            "http://192.168.1.10:8096/Items/$seriesId/Images/Primary?tag=series-poster&quality=90",
            item.poster?.url,
        )
        assertEquals("L6PZfSi_.AyE_3t7t7R**0o#DgR4", item.poster?.blurHash)
    }

    @Test
    fun `单集没有截图时用剧集的缩略图`() {
        val item = episode(imageTags = null).toCard().toMediaItem(baseUrl)
        assertEquals(
            "http://192.168.1.10:8096/Items/$seriesId/Images/Thumb?tag=series-thumb&quality=90",
            item.thumb?.url,
        )
        assertNull(item.thumb?.blurHash)
    }

    @Test
    fun `电影没有缩略图时用第一张背景图，没有海报时为空`() {
        val movie = BaseItemDto(
            id = episodeId,
            type = BaseItemKind.MOVIE,
            name = "某部电影",
            productionYear = 2024,
            backdropImageTags = listOf("bd0", "bd1"),
        ).toCard().toMediaItem(baseUrl)

        assertEquals("http://192.168.1.10:8096/Items/$episodeId/Images/Backdrop/0?tag=bd0&quality=90", movie.thumb?.url)
        assertNull(movie.poster)
        assertNull(movie.seasonNumber)
    }

    @Test
    fun `电影和剧集带自己的标志图，单集带剧集的`() {
        fun item(type: BaseItemKind) =
            BaseItemDto(id = episodeId, type = type, name = "某部作品", imageTags = mapOf(ImageType.LOGO to "l")).toCard()
                .toMediaItem(baseUrl)

        assertEquals(
            "http://192.168.1.10:8096/Items/$episodeId/Images/Logo?tag=l&quality=90",
            item(BaseItemKind.MOVIE).logo?.url,
        )
        assertEquals(
            "http://192.168.1.10:8096/Items/$episodeId/Images/Logo?tag=l&quality=90",
            item(BaseItemKind.SERIES).logo?.url,
        )
        assertNull(item(BaseItemKind.EPISODE).logo)
        val episode = BaseItemDto(
            id = episodeId,
            type = BaseItemKind.EPISODE,
            parentLogoItemId = seriesId,
            parentLogoImageTag = "s",
        ).toCard().toMediaItem(baseUrl)
        assertEquals("http://192.168.1.10:8096/Items/$seriesId/Images/Logo?tag=s&quality=90", episode.logo?.url)
    }

    @Test
    fun `搜索到的人带头像，没有名字的不要`() {
        fun person(name: String?) = CardItemDto(
            id = episodeId,
            type = BaseItemKind.PERSON,
            name = name,
            imageTags = mapOf(ImageType.PRIMARY to "p"),
        ).toPerson(baseUrl)

        assertEquals("某演员", person("某演员")?.name)
        assertEquals(
            "http://192.168.1.10:8096/Items/$episodeId/Images/Primary?tag=p&quality=90",
            person("某演员")?.image?.url,
        )
        assertNull(person(" "))
        assertNull(person(null))
    }

    @Test
    fun `看了一半时给出进度，没开始看时进度为空`() {
        val watching = episode(userData = userData(percentage = 42.5, position = 1_000)).toCard().toMediaItem(baseUrl)
        assertEquals(0.425f, watching.progress!!, 0.0001f)

        val notStarted = episode(userData = userData(percentage = 0.0, position = 0)).toCard().toMediaItem(baseUrl)
        assertNull(notStarted.progress)
        assertFalse(notStarted.played)
    }

    @Test
    fun `只有剧集和季才有未看集数`() {
        val series = BaseItemDto(
            id = seriesId,
            type = BaseItemKind.SERIES,
            userData = userData(unplayed = 5),
        ).toCard().toMediaItem(baseUrl)
        assertEquals(5, series.unplayedCount)

        val ep = episode(userData = userData(unplayed = 5, played = true)).toCard().toMediaItem(baseUrl)
        assertNull(ep.unplayedCount)
        assertTrue(ep.played)
    }

    @Test
    fun `缺失的单集带季名和首播日期，没有日期时为空`() {
        val premiere = LocalDateTime.ofInstant(Instant.parse("2027-01-09T16:00:00Z"), ZoneId.systemDefault())
        val missing = episode().copy(seasonName = "第 2 季", premiereDate = premiere).toCard().toMissingEpisode(baseUrl)
        assertEquals("第 2 季", missing.seasonName)
        assertEquals(LocalDate.of(2027, 1, 10), missing.airDate)
        assertNull(episode().toCard().toMissingEpisode(baseUrl).airDate)
    }

    @Test
    fun `媒体库类型映射，没有指定类型的算混合库`() {
        assertEquals(LibraryType.TV_SHOWS, CollectionType.TVSHOWS.serialName.toLibraryType())
        assertEquals(LibraryType.MIXED, null.toLibraryType())
        assertEquals(LibraryType.MIXED, CollectionType.FOLDERS.serialName.toLibraryType())
        assertTrue(LibraryType.MIXED.isVideo)
        assertFalse(LibraryType.MUSIC.isVideo)

        val library = BaseItemDto(
            id = seriesId,
            type = BaseItemKind.COLLECTION_FOLDER,
            name = "动画",
            collectionType = CollectionType.TVSHOWS,
            imageTags = mapOf(ImageType.PRIMARY to "lib"),
        ).toMediaLibrary(baseUrl)
        assertEquals("动画", library.name)
        assertEquals(LibraryType.TV_SHOWS, library.type)
        assertEquals("http://192.168.1.10:8096/Items/$seriesId/Images/Primary?tag=lib&quality=90", library.image?.url)
    }

    @Test
    fun `前一个条目，第一个和找不到的没有`() {
        val ids = listOf("a", "b", "c")

        assertEquals("b", itemBefore(ids, "c"))
        assertNull(itemBefore(ids, "a"))
        assertNull(itemBefore(ids, "z"))
    }
}
