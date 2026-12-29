package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.CastMember
import io.github.gladtbam.koi.core.model.DynamicRange
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.PersonKind as CorePersonKind
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.BaseItemPerson
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.MediaProtocol
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaSourceType
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamProtocol
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.NameGuidPair
import org.jellyfin.sdk.model.api.PersonKind
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.jellyfin.sdk.model.api.VideoRangeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyfinDetailMappersTest {

    private val baseUrl = "http://192.168.1.10:8096"
    private val movieId = UUID.fromString("00000000-0000-0000-0000-000000000010")
    private val seriesId = UUID.fromString("00000000-0000-0000-0000-000000000020")
    private val seasonId = UUID.fromString("00000000-0000-0000-0000-000000000030")

    private fun stream(
        type: MediaStreamType,
        index: Int,
        codec: String? = null,
        language: String? = null,
        title: String? = null,
        isDefault: Boolean = false,
        isExternal: Boolean = false,
        videoRangeType: VideoRangeType? = null,
        isInterlaced: Boolean = false,
        path: String? = null,
    ) = MediaStream(
        path = path,
        type = type,
        index = index,
        codec = codec,
        language = language,
        title = title,
        isDefault = isDefault,
        isForced = false,
        isHearingImpaired = false,
        isOriginal = false,
        isExternal = isExternal,
        isInterlaced = isInterlaced,
        isTextSubtitleStream = type == MediaStreamType.SUBTITLE,
        supportsExternalStream = false,
        width = 3840.takeIf { type == MediaStreamType.VIDEO },
        height = 2160.takeIf { type == MediaStreamType.VIDEO },
        bitDepth = 10.takeIf { type == MediaStreamType.VIDEO },
        channels = 6.takeIf { type == MediaStreamType.AUDIO },
        videoRangeType = videoRangeType ?: VideoRangeType.UNKNOWN,
    )

    private fun source(defaultSubtitle: Int?) = MediaSourceInfo(
        protocol = MediaProtocol.FILE,
        type = MediaSourceType.DEFAULT,
        id = "source-1",
        name = "4K",
        container = "mkv",
        isRemote = false,
        readAtNativeFramerate = false,
        ignoreDts = false,
        ignoreIndex = false,
        genPtsInput = false,
        supportsTranscoding = true,
        supportsDirectStream = true,
        supportsDirectPlay = true,
        isInfiniteStream = false,
        useMostCompatibleTranscodingProfile = false,
        requiresOpening = false,
        requiresClosing = false,
        requiresLooping = false,
        supportsProbing = true,
        hasSegments = false,
        transcodingSubProtocol = MediaStreamProtocol.HTTP,
        mediaStreams = listOf(
            stream(
                MediaStreamType.VIDEO,
                0,
                codec = "hevc",
                videoRangeType = VideoRangeType.DOVI_WITH_HDR10,
                isInterlaced = true,
            ),
            stream(MediaStreamType.AUDIO, 1, codec = "truehd", language = "jpn", isDefault = true),
            stream(MediaStreamType.AUDIO, 2, codec = "aac", language = "und"),
            stream(MediaStreamType.SUBTITLE, 3, codec = "ass", language = "chi", title = "简体中文"),
            stream(
                MediaStreamType.SUBTITLE,
                4,
                codec = "subrip",
                language = "eng",
                isExternal = true,
                path = "/media/剧/第1集.eng.srt",
            ),
        ),
        defaultAudioStreamIndex = 1,
        defaultSubtitleStreamIndex = defaultSubtitle,
    )

    @Test
    fun `版本里按类型拆出视频、音轨和字幕`() {
        val version = source(defaultSubtitle = 3).toMediaVersion()

        assertEquals("source-1", version.id)
        assertEquals(DynamicRange.DOLBY_VISION_HDR10, version.video?.dynamicRange)
        assertEquals(10, version.video?.bitDepth)
        assertEquals(true, version.video?.interlaced)
        assertEquals(listOf(1, 2), version.audioTracks.map { it.index })
        assertEquals(listOf(3, 4), version.subtitleTracks.map { it.index })
        assertEquals(1, version.defaultAudioIndex)
        assertEquals(3, version.defaultSubtitleIndex)
        // und 表示语言未定，当作没有
        assertNull(version.audioTracks[1].language)
        assertEquals("简体中文", version.subtitleTracks[0].title)
        assertTrue(version.subtitleTracks[1].isExternal)
        assertEquals(listOf(null, "第1集.eng.srt"), version.subtitleTracks.map { it.fileName })
    }

    @Test
    fun `服务器默认不开字幕时默认字幕为空`() {
        assertNull(source(defaultSubtitle = -1).toMediaVersion().defaultSubtitleIndex)
    }

    @Test
    fun `没有文件的单集，服务器给的空壳不算版本`() {
        val missing = BaseItemDto(
            id = movieId,
            type = BaseItemKind.EPISODE,
            name = "ROUND 18",
            mediaSources = listOf(
                source(defaultSubtitle = null).copy(type = MediaSourceType.PLACEHOLDER, mediaStreams = emptyList()),
            ),
        )
        assertTrue(missing.toItemDetail(baseUrl).versions.isEmpty())
    }

    @Test
    fun `详情带上简介、类型和版本，背景图找不到自己的就用上级的`() {
        val detail = BaseItemDto(
            id = movieId,
            type = BaseItemKind.EPISODE,
            name = "出发",
            originalTitle = "出发",
            overview = "  ",
            premiereDate = LocalDateTime.ofInstant(Instant.parse("2023-04-06T16:00:00Z"), ZoneId.systemDefault()),
            criticRating = 92f,
            genres = listOf("动画"),
            seriesId = seriesId,
            seasonId = seasonId,
            parentIndexNumber = 1,
            indexNumber = 2,
            parentBackdropItemId = seriesId,
            parentBackdropImageTags = listOf("series-backdrop"),
            mediaSources = listOf(source(defaultSubtitle = 3)),
            userData = UserItemDataDto(
                playedPercentage = 50.0,
                playbackPositionTicks = 12 * 60 * 1000 * 10_000L,
                playCount = 0,
                isFavorite = false,
                played = false,
                key = "key",
                itemId = movieId,
            ),
        ).toItemDetail(baseUrl)

        // 原名和名称相同、简介只有空白时都不显示
        assertNull(detail.originalTitle)
        assertNull(detail.overview)
        assertEquals(LocalDate.of(2023, 4, 7), detail.premiereDate)
        assertEquals(92f, detail.criticRating)
        assertEquals(listOf("动画"), detail.genres)
        assertEquals(seriesId.toString(), detail.item.seriesId)
        assertEquals(seasonId.toString(), detail.item.seasonId)
        assertEquals(12 * 60 * 1000L, detail.item.resumePositionMillis)
        assertEquals(
            "$baseUrl/Items/$seriesId/Images/${ImageType.BACKDROP.serialName}/0?tag=series-backdrop&quality=90",
            detail.backdrop?.url,
        )
        assertEquals(1, detail.versions.size)
    }

    @Test
    fun `季的季号来自它自己的序号`() {
        val season = BaseItemDto(id = seasonId, type = BaseItemKind.SEASON, name = "第 2 季", indexNumber = 2)
            .toCard().toMediaItem(baseUrl)
        assertEquals(2, season.seasonNumber)
        assertNull(season.episodeNumber)
    }

    @Test
    fun `连载中的剧集标记为连载`() {
        val series = BaseItemDto(id = seriesId, type = BaseItemKind.SERIES, name = "某部剧", status = "Continuing")
            .toItemDetail(baseUrl)
        assertTrue(series.continuing)
        assertTrue(series.versions.isEmpty())
    }

    @Test
    fun `类型、公司和标签可以用来看同类`() {
        val genre = UUID.fromString("00000000-0000-0000-0000-000000000201")
        val studio = UUID.fromString("00000000-0000-0000-0000-000000000202")
        val series = BaseItemDto(
            id = seriesId,
            type = BaseItemKind.SERIES,
            genreItems = listOf(NameGuidPair(name = "动画", id = genre)),
            studios = listOf(NameGuidPair(name = "Tokyo MX", id = studio), NameGuidPair(name = " ", id = genre)),
            tags = listOf("治愈"),
        ).toItemDetail(baseUrl)

        val filters = series.facets.map { it.narrow(BrowseFilter(favoritesOnly = true)) }
        assertEquals(
            listOf(
                BrowseFilter(favoritesOnly = true, genreIds = setOf(genre.toString())),
                BrowseFilter(favoritesOnly = true, studioIds = setOf(studio.toString())),
                BrowseFilter(favoritesOnly = true, tags = setOf("治愈")),
            ),
            filters,
        )
    }

    @Test
    fun `杜比视界按兼容层归类`() {
        assertEquals(DynamicRange.DOLBY_VISION, VideoRangeType.DOVI.toDynamicRange())
        assertEquals(DynamicRange.DOLBY_VISION_HDR10, VideoRangeType.DOVI_WITH_EL.toDynamicRange())
        assertEquals(DynamicRange.DOLBY_VISION_HLG, VideoRangeType.DOVI_WITH_HLG.toDynamicRange())
        assertEquals(DynamicRange.UNKNOWN, VideoRangeType.DOVI_INVALID.toDynamicRange())
        assertEquals(DynamicRange.UNKNOWN, null.toDynamicRange())
    }

    @Test
    fun `演职人员每人一项，角色只给演员，兼任的分工都留着`() {
        val director = UUID.fromString("00000000-0000-0000-0000-000000000101")
        val actor = UUID.fromString("00000000-0000-0000-0000-000000000102")
        val movie = BaseItemDto(
            id = movieId,
            type = BaseItemKind.MOVIE,
            name = "某部电影",
            people = listOf(
                BaseItemPerson(id = actor, name = "演员甲", role = "主角", type = PersonKind.ACTOR, primaryImageTag = "a"),
                BaseItemPerson(id = director, name = "导演乙", role = "Director", type = PersonKind.DIRECTOR),
                BaseItemPerson(id = director, name = "导演乙", role = "Screenplay", type = PersonKind.WRITER),
                BaseItemPerson(id = actor, name = "演员甲", role = " ", type = PersonKind.PRODUCER),
            ),
        ).toItemDetail(baseUrl)

        assertEquals(
            listOf(
                CastMember(
                    personId = actor.toString(),
                    name = "演员甲",
                    kinds = listOf(CorePersonKind.ACTOR, CorePersonKind.PRODUCER),
                    character = "主角",
                    image = ItemImage("$baseUrl/Items/$actor/Images/Primary?tag=a&quality=90", blurHash = null),
                ),
                CastMember(
                    personId = director.toString(),
                    name = "导演乙",
                    kinds = listOf(CorePersonKind.DIRECTOR, CorePersonKind.WRITER),
                    character = null,
                    image = null,
                ),
            ),
            movie.people,
        )
    }

    @Test
    fun `人物资料带上生卒日期、出生地和头像`() {
        val personId = UUID.fromString("00000000-0000-0000-0000-000000000103")
        val person = BaseItemDto(
            id = personId,
            type = BaseItemKind.PERSON,
            name = "某人",
            overview = "  简介  ",
            // SDK 给的是设备时区的本地时间；服务器在东八区，记的是当天零点
            premiereDate = LocalDateTime.ofInstant(Instant.parse("1962-06-21T16:00:00Z"), ZoneId.systemDefault()),
            endDate = LocalDateTime.ofInstant(Instant.parse("2021-02-26T16:00:00Z"), ZoneId.systemDefault()),
            productionLocations = listOf(" ", "香港"),
            imageTags = mapOf(ImageType.PRIMARY to "p"),
        ).toPersonDetail(baseUrl)

        assertEquals("某人", person.name)
        assertEquals("简介", person.overview)
        assertEquals(LocalDate.of(1962, 6, 22), person.birthDate)
        assertEquals(LocalDate.of(2021, 2, 27), person.deathDate)
        assertEquals("香港", person.birthPlace)
        assertEquals("$baseUrl/Items/$personId/Images/Primary?tag=p&quality=90", person.image?.url)
    }
}
