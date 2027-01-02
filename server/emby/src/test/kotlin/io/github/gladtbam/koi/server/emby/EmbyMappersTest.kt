package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.DynamicRange
import io.github.gladtbam.koi.core.model.FilmPart
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaAttachment
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PersonKind
import io.github.gladtbam.koi.core.model.SegmentType
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.model.TrickplayInfo
import io.github.gladtbam.koi.server.common.toLibraryType
import io.github.gladtbam.koi.server.common.toMediaType
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbyMappersTest {

    private val base = "https://nas/emby"

    /** 从测试服务器上取下来的一集，删掉了用不到的字段。 */
    private val episodeJson = """
        {"Name":"第1話","Id":"417","Type":"Episode","IndexNumber":1,"ParentIndexNumber":1,
         "SeriesName":"我们不可能成为恋人！","SeriesId":"400","SeasonId":"416","RunTimeTicks":14220000000,
         "PremiereDate":"2025-10-05T16:00:00.0000000Z","CriticRating":92,
         "SeriesPrimaryImageTag":"s-tag","ImageTags":{"Primary":"e-tag"},"ParentBackdropItemId":"400",
         "ParentBackdropImageTags":["b-tag"],"LocationType":"FileSystem",
         "UserData":{"PlaybackPositionTicks":3000000000,"PlayedPercentage":21.1,"Played":false},
         "MediaSources":[{"Id":"mediasource_417","Name":"S01E01","Container":"mkv","Size":1460000000,"Bitrate":8212345,
           "DefaultAudioStreamIndex":1,"DefaultSubtitleStreamIndex":-1,
           "MediaStreams":[
             {"Index":0,"Type":"Video","Codec":"hevc","Profile":"Main 10","Width":1920,"Height":1080,"BitDepth":10,
              "RealFrameRate":23.976,"VideoRange":"SDR","ExtendedVideoType":"None","IsInterlaced":true},
             {"Index":1,"Type":"Audio","Codec":"aac","Language":"jpn","Channels":2,"IsDefault":true},
             {"Index":2,"Type":"Subtitle","Codec":"ass","Language":"chi","Title":"[桜都字幕组] Simplified Chinese"},
             {"Index":4,"Type":"Attachment","Codec":"ttf","Path":"0R1PFAIO.RQUC3IMT.ttf","MimeType":"font/ttf"}]}],
         "Chapters":[{"StartPositionTicks":0,"Name":"Avant","MarkerType":"Chapter","ChapterIndex":0},
                     {"StartPositionTicks":13300370000,"Name":"OP","MarkerType":"Chapter","ChapterIndex":1,"ImageTag":"c1"},
                     {"StartPositionTicks":13300370000,"Name":"Intro","MarkerType":"IntroStart","ChapterIndex":2}]}
    """.trimIndent()

    @Test
    fun `单集：海报用剧集的，缩略图用自己的截图，进度和季集号`() {
        val item = EmbyJson.decodeFromString<BaseItemDto>(episodeJson).toMediaItem(base)
        assertEquals(MediaType.EPISODE, item.type)
        assertEquals("416", item.seasonId)
        assertEquals(1, item.seasonNumber)
        assertEquals(1, item.episodeNumber)
        assertEquals(1_422_000L, item.runTimeMillis)
        assertEquals(300_000L, item.resumePositionMillis)
        assertEquals(0.211f, item.progress!!, 0.0001f)
        assertEquals("https://nas/emby/Items/400/Images/Primary?tag=s-tag&quality=90", item.poster?.url)
        assertEquals("https://nas/emby/Items/417/Images/Primary?tag=e-tag&quality=90", item.thumb?.url)
        assertNull(item.poster?.blurHash)
    }

    @Test
    fun `剧集：未看集数，没有进度`() {
        val item = BaseItemDto(id = "400", name = "剧", type = "Series", userData = UserDataDto(unplayedItemCount = 3))
            .toMediaItem(base)
        assertEquals(MediaType.SERIES, item.type)
        assertEquals(3, item.unplayedCount)
        assertNull(item.progress)
        assertNull(item.resumePositionMillis)
    }

    @Test
    fun `电影和剧集带标志图，单集不带`() {
        fun logo(type: String) = BaseItemDto(id = "400", name = "作品", type = type, imageTags = mapOf("Logo" to "l"))
            .toMediaItem(base).logo?.url
        assertEquals("https://nas/emby/Items/400/Images/Logo?tag=l&quality=90", logo("Movie"))
        assertEquals("https://nas/emby/Items/400/Images/Logo?tag=l&quality=90", logo("Series"))
        assertNull(logo("Episode"))
    }

    @Test
    fun `详情：版本、音轨、字幕、附件，默认不开字幕`() {
        val detail = EmbyJson.decodeFromString<BaseItemDto>(episodeJson).toItemDetail(base)
        // 服务器记的是当地零点的时刻，还原成当地的日期
        assertEquals(LocalDate.of(2025, 10, 6), detail.premiereDate)
        assertEquals(92f, detail.criticRating)
        val version = detail.versions.single()
        // 条目里不带拖动预览缩略图的信息，播放时要另外问
        assertNull(version.trickplay)
        assertEquals("mediasource_417", version.id)
        assertEquals("mkv", version.container)
        assertEquals(10, version.video?.bitDepth)
        assertEquals(23.976f, version.video!!.frameRate!!, 0.001f)
        assertEquals(DynamicRange.SDR, version.video?.dynamicRange)
        assertEquals(true, version.video?.interlaced)
        assertEquals(1, version.defaultAudioIndex)
        assertNull(version.defaultSubtitleIndex)
        assertEquals(listOf(2), version.subtitleTracks.map { it.index })
        assertEquals(listOf(MediaAttachment(4, "0R1PFAIO.RQUC3IMT.ttf", "font/ttf")), version.attachments)
        assertTrue(version.attachments.single().isFont)
        assertEquals("https://nas/emby/Items/400/Images/Backdrop/0?tag=b-tag&quality=90", detail.backdrop?.url)
    }

    @Test
    fun `没有文件的单集，服务器给的空壳不算版本`() {
        val missing = """{"Id":"9","Name":"第 9 集","Type":"Episode","LocationType":"Virtual",""" +
            """"MediaSources":[{"Id":"m9","Type":"Placeholder"}]}"""
        assertTrue(EmbyJson.decodeFromString<BaseItemDto>(missing).toItemDetail(base).versions.isEmpty())
    }

    @Test
    fun `只有服务器说能删的才能删`() {
        fun detail(extra: String) =
            EmbyJson.decodeFromString<BaseItemDto>("{\"Id\":\"1\",\"Name\":\"片\",\"Type\":\"Movie\"$extra}")
                .toItemDetail(base)
        assertTrue(detail(",\"CanDelete\":true").canDelete)
        assertFalse(detail(",\"CanDelete\":false").canDelete)
        assertFalse(detail("").canDelete)
    }

    @Test
    fun `分段影片有几段，每段的进度和上次播放的时刻`() {
        val json = """{"Id":"cd2","Name":"大决战-cd2","Type":"Video","RunTimeTicks":36000000000,
            "UserData":{"PlaybackPositionTicks":6000000000,"LastPlayedDate":"2026-12-25T01:45:28.0000000Z"}}"""
        val part = EmbyJson.decodeFromString<BaseItemDto>(json).toFilmPart(base)
        assertEquals(FilmPart("cd2", 3_600_000, 600_000, Instant.parse("2026-12-25T01:45:28Z")), part)
        val film =
            EmbyJson.decodeFromString<BaseItemDto>(json.replace("\"Id\"", "\"PartCount\":3,\"Id\"")).toItemDetail(base)
        assertEquals(3, film.partCount)
        assertTrue(film.item.inParts)
        assertEquals(part.lastPlayed, film.lastPlayed)
        assertEquals(1, EmbyJson.decodeFromString<BaseItemDto>(json).toItemDetail(base).partCount)
    }

    @Test
    fun `服务器没给默认字幕时用文件标的默认字幕，其次强制字幕`() {
        fun sub(index: Int, default: Boolean = false, forced: Boolean = false) =
            MediaStreamDto(index = index, type = "Subtitle", codec = "ass", isDefault = default, isForced = forced)
        val source =
            MediaSourceDto(id = "s", mediaStreams = listOf(sub(2), sub(3, forced = true), sub(4, default = true)))
        assertEquals(4, source.toMediaVersion().defaultSubtitleIndex)
        assertEquals(
            3,
            source.copy(mediaStreams = listOf(sub(2), sub(3, forced = true))).toMediaVersion().defaultSubtitleIndex,
        )
        assertNull(source.copy(mediaStreams = listOf(sub(2))).toMediaVersion().defaultSubtitleIndex)
        // 服务器给了就照服务器的
        assertEquals(2, source.copy(defaultSubtitleStreamIndex = 2).toMediaVersion().defaultSubtitleIndex)
        assertNull(source.copy(defaultSubtitleStreamIndex = -1).toMediaVersion().defaultSubtitleIndex)
    }

    @Test
    fun `章节去掉片头片尾标记，图片按章节序号取`() {
        val detail = EmbyJson.decodeFromString<BaseItemDto>(episodeJson).toItemDetail(base)
        assertEquals(
            listOf(
                Chapter(0, "Avant", null),
                Chapter(1_330_037, "OP", detail.chapters[1].image),
            ),
            detail.chapters,
        )
        assertEquals("https://nas/emby/Items/417/Images/Chapter/1?tag=c1&quality=90", detail.chapters[1].image?.url)
    }

    @Test
    fun `视频的详情带着片头片尾，播放时不用再读一次；剧集没有`() {
        val item = EmbyJson.decodeFromString<BaseItemDto>(episodeJson)
        val withCredits =
            item.copy(
                chapters = item.chapters.orEmpty() + ChapterDto(13900000000, "Credits", markerType = "CreditsStart"),
            )
        val segments = withCredits.toItemDetail(base).segments
        assertEquals(markerSegments(withCredits.markerChapters, withCredits.runTimeTicks), segments)
        assertTrue(segments!!.isNotEmpty())
        assertNull(BaseItemDto(id = "400", name = "剧", type = "Series").toItemDetail(base).segments)
    }

    @Test
    fun `只有一个从头开始的章节等于没有章节`() {
        assertEquals(emptyList<Chapter>(), listOf(ChapterDto(0, "章节 1", markerType = "Chapter")).toChapters())
    }

    private fun marker(seconds: Long, type: String) = ChapterDto(seconds * 10_000_000, type, markerType = type)

    @Test
    fun `片头是 IntroStart 到 IntroEnd，片尾从 CreditsStart 到片子结束`() {
        val chapters = listOf(
            ChapterDto(0, "Chapter 1", markerType = "Chapter"),
            marker(90, "IntroStart"),
            marker(180, "IntroEnd"),
            marker(1300, "CreditsStart"),
        )
        assertEquals(
            listOf(
                MediaSegment(SegmentType.INTRO, 90_000, 180_000),
                MediaSegment(SegmentType.OUTRO, 1_300_000, 1_420_000),
            ),
            markerSegments(chapters, runTimeTicks = 1420L * 10_000_000),
        )
    }

    @Test
    fun `只有 IntroEnd 时片头从头开始，有 CreditsEnd 时片尾到它为止，广告成对`() {
        val chapters = listOf(
            marker(85, "IntroEnd"),
            marker(600, "CommercialsStart"),
            marker(660, "CommercialsEnd"),
            marker(1300, "CreditsStart"),
            marker(1390, "CreditsEnd"),
        )
        assertEquals(
            listOf(
                MediaSegment(SegmentType.INTRO, 0, 85_000),
                MediaSegment(SegmentType.COMMERCIAL, 600_000, 660_000),
                MediaSegment(SegmentType.OUTRO, 1_300_000, 1_390_000),
            ),
            markerSegments(chapters, runTimeTicks = null),
        )
    }

    @Test
    fun `广告的开始和结束标记在同一时刻时跳过这一对，接着找下一对`() {
        val chapters = listOf(
            marker(600, "CommercialsStart"),
            marker(600, "CommercialsEnd"),
            marker(900, "CommercialsStart"),
            marker(960, "CommercialsEnd"),
        )
        assertEquals(
            listOf(MediaSegment(SegmentType.COMMERCIAL, 900_000, 960_000)),
            markerSegments(chapters, runTimeTicks = null),
        )
    }

    @Test
    fun `没有标记、片尾不知道到哪结束时没有片段`() {
        assertEquals(emptyList<MediaSegment>(), markerSegments(listOf(ChapterDto(0, "OP")), runTimeTicks = 100))
        assertEquals(
            emptyList<MediaSegment>(),
            markerSegments(listOf(marker(1300, "CreditsStart")), runTimeTicks = null),
        )
    }

    @Test
    fun `缩略图：每张一个时间点，按前两张算间隔`() {
        val set = ThumbnailSetDto(
            aspectRatio = 16.0 / 9,
            thumbnails = listOf(ThumbnailDto(0), ThumbnailDto(100_000_000), ThumbnailDto(200_000_000)),
        )
        assertEquals(TrickplayInfo(320, 180, 1, 1, 3, 10_000), set.toTrickplayInfo(320))
        assertNull(ThumbnailSetDto(thumbnails = emptyList()).toTrickplayInfo(320))
        assertNull(ThumbnailSetDto(thumbnails = listOf(ThumbnailDto(0))).toTrickplayInfo(320))
        // 没写宽高比时按 16:9
        assertEquals(180, ThumbnailSetDto(thumbnails = set.thumbnails).toTrickplayInfo(320)?.height)
    }

    @Test
    fun `动态范围按扩展类型和杜比视界配置判断`() {
        assertEquals(DynamicRange.SDR, dynamicRange("SDR", "None", null))
        assertEquals(DynamicRange.HDR10, dynamicRange("HDR", "Hdr10", null))
        assertEquals(DynamicRange.HDR10_PLUS, dynamicRange("HDR", "Hdr10Plus", null))
        assertEquals(DynamicRange.HLG, dynamicRange("HDR", "HyperLogGamma", null))
        assertEquals(DynamicRange.DOLBY_VISION_HDR10, dynamicRange("HDR", "DolbyVision", "DoviProfile81"))
        assertEquals(DynamicRange.DOLBY_VISION_SDR, dynamicRange("HDR", "DolbyVision", "DoviProfile92"))
        assertEquals(DynamicRange.DOLBY_VISION_HLG, dynamicRange("HDR", "DolbyVision", "DoviProfile84"))
        assertEquals(DynamicRange.DOLBY_VISION, dynamicRange("HDR", "DolbyVision", "DoviProfile50"))
        assertEquals(DynamicRange.UNKNOWN, dynamicRange(null, null, null))
    }

    @Test
    fun `媒体库类型和条目类型`() {
        assertEquals(LibraryType.TV_SHOWS, "tvshows".toLibraryType())
        assertEquals(LibraryType.MOVIES, "movies".toLibraryType())
        assertEquals(LibraryType.MIXED, null.toLibraryType())
        assertEquals(LibraryType.COLLECTIONS, "boxsets".toLibraryType())
        assertEquals(MediaType.FOLDER, "CollectionFolder".toMediaType())
        assertEquals(MediaType.VIDEO, "Video".toMediaType())
        assertEquals(MediaType.OTHER, "Audio".toMediaType())
    }

    @Test
    fun `没有文件的集和季`() {
        assertTrue(BaseItemDto(id = "1", locationType = "Virtual").isVirtual)
        assertTrue(!BaseItemDto(id = "1", locationType = "FileSystem").isVirtual)
        // 单集直接放在剧集文件夹里时，补出来的季是 Virtual，但里面有单集
        assertTrue(BaseItemDto(id = "1", locationType = "Virtual", childCount = 0).isEmptyVirtualSeason)
        assertTrue(!BaseItemDto(id = "1", locationType = "Virtual", childCount = 12).isEmptyVirtualSeason)
        assertTrue(!BaseItemDto(id = "1", locationType = "FileSystem").isEmptyVirtualSeason)
    }

    @Test
    fun `上一集跳过没有文件的集，第一集和找不到的集没有上一集`() {
        val episodes = listOf(
            BaseItemDto(id = "1"),
            BaseItemDto(id = "2", locationType = "Virtual"),
            BaseItemDto(id = "3"),
        )

        assertEquals("1", playableBefore(episodes, "3")?.id)
        assertNull(playableBefore(episodes, "1"))
        assertNull(playableBefore(episodes, "9"))
        assertNull(playableBefore(listOf(BaseItemDto(id = "2", locationType = "Virtual"), BaseItemDto(id = "3")), "3"))
    }

    @Test
    fun `演职人员：每人一项，没有 ID 的跳过，角色只给演员`() {
        val json = """
            {"Id":"m1","Name":"某部电影","Type":"Movie","People":[
              {"Name":"演员甲","Id":"p1","Role":"主角","Type":"Actor","PrimaryImageTag":"t1"},
              {"Name":"没有 ID 的人","Role":"路人","Type":"Actor"},
              {"Name":"导演乙","Id":"p2","Role":"Director","Type":"Director"},
              {"Name":"演员甲","Id":"p1","Type":"Writer"},
              {"Name":"作词丙","Id":"p3","Type":"Lyricist"}
            ]}
        """.trimIndent()
        val people = EmbyJson.decodeFromString<BaseItemDto>(json).toItemDetail(base).people

        assertEquals(listOf("p1", "p2", "p3"), people.map { it.personId })
        assertEquals(listOf(PersonKind.ACTOR, PersonKind.WRITER), people[0].kinds)
        assertEquals("主角", people[0].character)
        assertEquals("$base/Items/p1/Images/Primary?tag=t1&quality=90", people[0].image?.url)
        assertNull(people[1].character)
        assertNull(people[1].image)
        assertEquals(listOf(PersonKind.OTHER), people[2].kinds)
    }

    @Test
    fun `类型、公司和标签：数字 ID 转成文字，和前面重名的标签去掉`() {
        val json = """
            {"Id":"s1","Name":"某部剧","Type":"Series",
             "GenreItems":[{"Name":"动画","Id":4186},{"Name":"喜剧"}],
             "Studios":[{"Name":"TBS","Id":4528}],
             "TagItems":[{"Name":"动画","Id":1},{"Name":"治愈","Id":2}]}
        """.trimIndent()
        assertEquals(
            listOf(
                TitleFacet(TitleFacet.Kind.GENRE, "4186", "动画"),
                TitleFacet(TitleFacet.Kind.STUDIO, "4528", "TBS"),
                TitleFacet(TitleFacet.Kind.TAG, "治愈", "治愈"),
            ),
            EmbyJson.decodeFromString<BaseItemDto>(json).toItemDetail(base).facets,
        )
    }

    @Test
    fun `人物资料：还原服务器记的日期，格式不对时为空`() {
        val json = """
            {"Id":"p1","Name":"某人","Type":"Person","Overview":"简介",
             "PremiereDate":"1962-06-21T16:00:00.0000000Z","EndDate":"不是日期",
             "ProductionLocations":["香港"],"ImageTags":{"Primary":"t"}}
        """.trimIndent()
        val person = EmbyJson.decodeFromString<BaseItemDto>(json).toPersonDetail(base)

        assertEquals("某人", person.name)
        assertEquals("简介", person.overview)
        assertEquals(LocalDate.of(1962, 6, 22), person.birthDate)
        assertNull(person.deathDate)
        assertEquals("香港", person.birthPlace)
        assertEquals("$base/Items/p1/Images/Primary?tag=t&quality=90", person.image?.url)
    }

    @Test
    fun `生卒日期不管服务器在哪个时区都还原成原来的日期`() {
        // 东八区、UTC、西五区的服务器记的 1 月 1 日
        assertEquals(LocalDate.of(1980, 1, 1), calendarDate("1979-12-31T16:00:00.0000000Z"))
        assertEquals(LocalDate.of(1980, 1, 1), calendarDate("1980-01-01T00:00:00.0000000Z"))
        assertEquals(LocalDate.of(1980, 1, 1), calendarDate("1980-01-01T05:00:00Z"))
        assertNull(calendarDate(""))
    }
}
