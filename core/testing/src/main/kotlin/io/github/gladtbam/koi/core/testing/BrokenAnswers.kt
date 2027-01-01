package io.github.gladtbam.koi.core.testing

import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseQuery
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.PlaybackService
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TitleFacet
import java.time.LocalDate
import kotlinx.coroutines.runBlocking

/** 服务器（或者中间的代理）返回的 JSON 坏了时，每个读取的接口都要返回结果，不能抛出异常：页面不接异常，应用会退出。 */
class BrokenAnswers(
    private val session: Session,
    private val library: MediaLibraryService,
    private val playback: PlaybackService,
) {

    private val version = MediaVersion(
        id = ID, name = "4K", container = "mkv", sizeBytes = null, bitrate = null, video = null,
        audioTracks = emptyList(), subtitleTracks = emptyList(), defaultAudioIndex = null, defaultSubtitleIndex = null,
    )

    private val calls: List<Pair<String, suspend () -> Any?>> = listOf(
        "libraries" to { library.libraries(session) },
        "resumeItems" to { library.resumeItems(session, 12) },
        "nextUp" to { library.nextUp(session, 12) },
        "suggestions" to { library.suggestions(session, 12) },
        "browse" to {
            library.browse(session, BrowseQuery(ID, BrowseKind.TV_SHOWS), 0, 60, details = true)
        },
        "browseNames" to { library.browseNames(session, BrowseQuery(ID, BrowseKind.MOVIES)) },
        "filterOptions" to { library.filterOptions(session, ID, BrowseKind.TV_SHOWS) },
        "facetCounts" to { library.facetCounts(session, ID, BrowseKind.TV_SHOWS) },
        "upcomingEpisodes" to { library.upcomingEpisodes(session, ID, 100) },
        "airedEpisodes" to {
            library.airedEpisodes(session, ID, LocalDate.of(2026, 11, 12), LocalDate.of(2027, 1, 1), 1000)
        },
        "latestItems" to { library.latestItems(session, MediaLibrary(ID, "电影", LibraryType.MOVIES, image = null), 16) },
        "recentlyAdded" to { library.recentlyAdded(session, 200) },
        "watchHistory" to { library.watchHistory(session, 0, 50) },
        "itemDetail" to { library.itemDetail(session, ID) },
        "seasons" to { library.seasons(session, ID) },
        "episodes" to { library.episodes(session, ID, ID) },
        "missingEpisodes" to { library.missingEpisodes(session, ID) },
        "seriesNextUp" to { library.seriesNextUp(session, ID) },
        "nextEpisode" to { library.nextEpisode(session, ID, ID) },
        "previousEpisode" to { library.previousEpisode(session, ID, ID) },
        "search" to { library.search(session, "某", SearchCategory.entries.first(), 20) },
        "searchPeople" to { library.searchPeople(session, "某", 20) },
        "searchNames" to { library.searchNames(session) },
        "searchFacets" to { library.searchFacets(session, TitleFacet.Kind.GENRE) },
        "searchFacets 标签" to { library.searchFacets(session, TitleFacet.Kind.TAG) },
        "person" to { library.person(session, ID) },
        "personItems" to { library.personItems(session, ID, 100) },
        "collections" to { library.collections(session) },
        "collectionItemIds" to { library.collectionItemIds(session, ID) },
        "similarItems" to { library.similarItems(session, ID, 16) },
        "extras" to { library.extras(session, ID) },
        "additionalParts" to { library.additionalParts(session, ID) },
        "deletePaths" to { library.deletePaths(session, ID) },
        "account" to { playback.account(session) },
        "fallbackFonts" to { playback.fallbackFonts(session) },
        "mediaSegments" to { playback.mediaSegments(session, ID) },
        "trickplay" to { playback.trickplay(session, ID) },
        "searchRemoteSubtitles" to { playback.searchRemoteSubtitles(session, ID, version, "chi") },
        "lastPlayed" to { playback.lastPlayed(session, ID) },
    )

    /** [answerWith] 设好服务器接下来返回什么。 */
    fun check(answerWith: (ByteArray) -> Unit) = checkMangled(SAMPLES.map { it.toByteArray() }, rounds = 250) { json ->
        answerWith(json)
        for ((name, call) in calls) {
            try {
                runBlocking { call() }
            } catch (e: Throwable) {
                throw AssertionError(name, e)
            }
        }
    }

    private companion object {
        const val ID = "00000000-0000-0000-0000-000000000001"
        const val OTHER = "00000000-0000-0000-0000-000000000002"

        /** 两种服务器的字段名几乎一样，用不到的字段会跳过。 */
        const val ITEM =
            """{"Id":"$ID","Name":"某部剧","OriginalTitle":"原名","SortName":"mou","Type":"Episode","SeriesId":"$OTHER",""" +
                """"SeriesName":"剧",""" +
                """"SeasonId":"$OTHER","SeasonName":"第 1 季","IndexNumber":3,"IndexNumberEnd":4,""" +
                """"ParentIndexNumber":1,"ProductionYear":2023,"RunTimeTicks":14400000000,""" +
                """"Overview":"简介","CommunityRating":8.1,"CriticRating":90,"RecursiveItemCount":24,"ChildCount":2,""" +
                """"PremiereDate":"2026-12-22T15:08:56.0000000Z",""" +
                """"EndDate":"2026-12-22T15:08:56.0000000Z","DateCreated":"2026-12-22T21:33:55.0000000Z",""" +
                """"Status":"Ended","OfficialRating":"TV-14","LocationType":"FileSystem",""" +
                """"UserData":{"PlaybackPositionTicks":6000000000,"PlayedPercentage":41.6,"Played":false,""" +
                """"IsFavorite":true,"UnplayedItemCount":7,"PlayCount":1,""" +
                """"LastPlayedDate":"2026-12-22T15:08:56.0000000Z","Key":"k",""" +
                """"ItemId":"$ID"},"ImageTags":{"Primary":"p1","Thumb":"t1",""" +
                """"Logo":"l1"},"BackdropImageTags":["b1"],""" +
                """"ImageBlurHashes":{"Primary":{"p1":"LEHV6nWB2yk8pyo0adR*.7kCMdnj"}},"CollectionType":"tvshows",""" +
                """"MediaType":"Video","Path":"/a/b.mkv","PartCount":2,""" +
                """"Genres":["喜剧"],"GenreItems":[{"Name":"喜剧","Id":"$ID"}],"Tags":["日常"],""" +
                """"TagItems":[{"Name":"日常","Id":5}],"Studios":[{"Name":"公司","Id":"$ID"}],""" +
                """"People":[{"Id":"$ID","Name":"演员","Role":"角色","Type":"Actor","PrimaryImageTag":"x"}],""" +
                """"ProductionLocations":["日本"],""" +
                """"Chapters":[{"StartPositionTicks":0,"Name":"OP","ImageTag":"c",""" +
                """"ImageDateModified":"2026-12-22T15:08:56.0000000Z"},{"StartPositionTicks":900000000,""" +
                """"Name":"A"}],""" +
                """"Trickplay":{"abc":{"320":{"Width":320,"Height":180,"TileWidth":10,"TileHeight":10,""" +
                """"ThumbnailCount":142,"Interval":10000,"Bandwidth":3000}}},""" +
                """"MediaSources":[{"Id":"abc","Name":"1080p","Path":"/a/b.mkv","Container":"mkv",""" +
                """"Size":1234567890,"Bitrate":8000000,"RunTimeTicks":14400000000,"Protocol":"File",""" +
                """"Type":"Default",""" +
                """"DefaultAudioStreamIndex":1,"DefaultSubtitleStreamIndex":2,"IsRemote":false,""" +
                """"ReadAtNativeFramerate":false,"IgnoreDts":false,"IgnoreIndex":false,"GenPtsInput":false,""" +
                """"SupportsTranscoding":true,"SupportsDirectStream":true,"SupportsDirectPlay":true,""" +
                """"IsInfiniteStream":false,"RequiresOpening":false,"RequiresClosing":false,""" +
                """"RequiresLooping":false,""" +
                """"SupportsProbing":true,"HasSegments":true,"TranscodingSubProtocol":"http",""" +
                """"MediaStreams":[{"Index":0,"Type":"Video","Codec":"hevc","Width":1920,"Height":1080,""" +
                """"BitDepth":10,"RealFrameRate":23.976,"AverageFrameRate":23.976,"VideoRange":"SDR",""" +
                """"VideoRangeType":"SDR","IsInterlaced":false,"IsDefault":true,"IsForced":false,""" +
                """"IsExternal":false,""" +
                """"IsHearingImpaired":false,"IsTextSubtitleStream":false,"SupportsExternalStream":false,""" +
                """"AudioSpatialFormat":"None"},{"Index":1,"Type":"Audio","Codec":"flac","Language":"jpn",""" +
                """"Channels":2,""" +
                """"SampleRate":48000,"IsDefault":true,"IsForced":false,"IsExternal":false},{"Index":2,""" +
                """"Type":"Subtitle","Codec":"ass","Language":"chi","Title":"简体","IsExternal":true,""" +
                """"IsForced":false,""" +
                """"DeliveryUrl":"/Videos/1/2"}],"MediaAttachments":[{"Index":3,"FileName":"a.ttf",""" +
                """"MimeType":"font/ttf","Codec":"ttf"}]}]}"""

        const val PAGE = """{"Items":[$ITEM,{"Id":"$OTHER","Type":"Movie","Name":"电影"},{"Type":"Series"}],""" +
            """"TotalRecordCount":3,"StartIndex":0,"SearchHints":[]}"""
        const val SEGMENTS =
            """{"Items":[{"Id":"$ID","ItemId":"$ID","Type":"Intro","StartTicks":0,"EndTicks":900000000}],""" +
                """"TotalRecordCount":1,"StartIndex":0,""" +
                """"Chapters":[{"StartPositionTicks":0,"MarkerType":"IntroStart"},{"StartPositionTicks":900000000,""" +
                """"MarkerType":"IntroEnd"}]}"""
        const val USER =
            """{"Id":"$ID","Name":"koi","ServerId":"s","HasPassword":true,"PrimaryImageTag":"x",""" +
                """"Policy":{"IsAdministrator":false,"EnableVideoPlaybackTranscoding":true,""" +
                """"EnablePlaybackRemuxing":true,"EnableContentDeletion":true,"EnableSubtitleManagement":false,""" +
                """"RemoteClientBitrateLimit":8000000,"SyncPlayAccess":"CreateAndJoinGroups"}}"""
        const val LIST =
            """[{"Name":"字体.ttf","Size":12345,"DateCreated":"2026-12-22T15:08:56.0000000Z","Id":"1","Type":"Movie",""" +
                """"ProviderName":"p","Format":"srt","CommunityRating":4.5,""" +
                """"DownloadCount":10,"ThreeLetterISOLanguageName":"chi"},$ITEM]"""
        val SAMPLES = listOf(PAGE, ITEM, SEGMENTS, USER, LIST)
    }
}
