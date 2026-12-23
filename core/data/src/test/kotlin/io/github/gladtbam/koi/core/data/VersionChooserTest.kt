package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.DynamicRange
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.VersionSupport
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.core.model.VideoStream
import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VersionChooserTest {

    private fun version(name: String, height: Int, range: DynamicRange = DynamicRange.SDR, bitrate: Int? = null) = MediaVersion(
        id = "id-$name", name = name, container = "mkv", sizeBytes = null, bitrate = bitrate,
        video = VideoStream("hevc", null, height * 16 / 9, height, 10, 24f, range),
        audioTracks = emptyList(), subtitleTracks = emptyList(), defaultAudioIndex = null, defaultSubtitleIndex = null,
    )

    private val uhd = version("4K", 2160)
    private val uhdHdr = version("4K HDR", 2160, DynamicRange.HDR10)
    private val fullHd = version("1080p", 1080)
    private val hd = version("720p", 720)

    private val direct = VersionSupport(direct = true, reencodes = false, losesHdr = false)
    private val remux = VersionSupport(direct = false, reencodes = false, losesHdr = false)
    private val transcode = VersionSupport(direct = false, reencodes = true, losesHdr = false)

    @Test
    fun `选能直接播放的里面分辨率最高的`() {
        assertEquals(uhd, bestVersion(listOf(hd to direct, uhd to direct, fullHd to direct)))
        assertEquals(fullHd, bestVersion(listOf(uhd to transcode, hd to direct, fullHd to direct)))
        assertEquals(hd, bestVersion(listOf(uhd to transcode, fullHd to remux, hd to direct)))
    }

    @Test
    fun `分辨率一样时 HDR 优先，再看码率，都一样时用排在前面的`() {
        assertEquals(uhdHdr, bestVersion(listOf(uhd to direct, uhdHdr to direct)))
        val large = version("1080p remux", 1080, bitrate = 30_000_000)
        val small = version("1080p web", 1080, bitrate = 8_000_000)
        assertEquals(large, bestVersion(listOf(small to direct, large to direct)))
        val copy = version("另一个 1080p", 1080)
        assertEquals(fullHd, bestVersion(listOf(fullHd to direct, copy to direct)))
    }

    @Test
    fun `分辨率一样时先用硬解的，软解的码率再高也不用`() {
        val hi10p = version("1080p 动画", 1080, bitrate = 30_000_000)
        assertEquals(fullHd, bestVersion(listOf(hi10p to direct.copy(software = true), fullHd to direct)))
        // 分辨率更高的软解也跟得上
        assertEquals(hi10p, bestVersion(listOf(hd to direct, hi10p to direct.copy(software = true))))
    }

    @Test
    fun `网速不够直接播放 4K 时用 1080p 的原文件，用户选了原画时照样用 4K`() = runTest {
        val large = version("4K", 2160, bitrate = 60_000_000)
        val small = version("1080p", 1080, bitrate = 10_000_000)
        val detail = ItemDetail(
            item = MediaItem(id = "movie", type = MediaType.MOVIE, name = "某部电影"), originalTitle = null, overview = null,
            genres = emptyList(), officialRating = null, communityRating = null, endYear = null, continuing = false,
            backdrop = null, versions = listOf(large, small),
        )
        val session = Session(ServerInfo("server-1", "NAS", "12.0.0", ServerType.JELLYFIN, "http://192.168.1.10:8096"), "user-1", "小明", "token")
        var bandwidth: Long? = null
        val settings = MutableStateFlow(PlaybackSettings())
        val chooser = VersionChooser(
            playbackMemory = object : PlaybackMemoryRepository by unused() {
                override suspend fun version(session: Session, group: String): VersionTraits? = null
                override suspend fun trackPreference(session: Session, group: String): TrackPreference? = null
                override suspend fun videoDecoding(session: Session, group: String) = VideoDecoding.AUTO
            },
            playbackSettings = object : PlaybackSettingsRepository by unused() {
                override val settings = settings
            },
            support = { version, _, conditions -> if (conditions.quality.fits(version)) direct else transcode },
            bandwidth = { bandwidth },
        )
        // 没量过
        assertEquals(large, chooser.choose(session, detail))
        bandwidth = 30_000_000
        assertEquals(small, chooser.choose(session, detail))
        assertEquals(large, chooser.choose(session, detail, StreamQuality.AUTO, qualityPicked = true))
        bandwidth = 200_000_000
        assertEquals(large, chooser.choose(session, detail))
        // 不按网速降画质
        bandwidth = 30_000_000
        settings.value = PlaybackSettings(lowerQualityOnSlowNetwork = false)
        assertEquals(large, chooser.choose(session, detail))
    }

    @Test
    fun `电视显示不了 HDR 时用 1080p 以上的 SDR 版本，没有才用 HDR 的`() {
        val dull = direct.copy(losesHdr = true)
        assertEquals(fullHd, bestVersion(listOf(uhdHdr to dull, fullHd to direct)))
        assertEquals(uhdHdr, bestVersion(listOf(uhdHdr to dull, hd to direct)))
        assertEquals(uhdHdr, bestVersion(listOf(uhdHdr to dull)))
    }

    @Test
    fun `都不能直接播放时先用不用重新编码的，再用刚够 1080p 的 SDR 版本`() {
        assertEquals(uhd, bestVersion(listOf(fullHd to transcode, uhd to remux)))
        assertEquals(fullHd, bestVersion(listOf(uhd to transcode, hd to transcode, fullHd to transcode)))
        assertEquals(uhd, bestVersion(listOf(uhdHdr to transcode, uhd to transcode)))
        assertEquals(hd, bestVersion(listOf(version("480p", 480) to transcode, hd to transcode)))
    }

    @Test
    fun `别的集按名称找选过的版本，名称不同时按分辨率和 HDR`() {
        val chosen = uhdHdr.versionTraits()
        assertEquals(uhdHdr, chosen.findIn(listOf(fullHd, uhd, uhdHdr)))
        val renamed = version("第 2 集 2160p HDR", 2160, DynamicRange.HDR10)
        assertEquals(renamed, chosen.findIn(listOf(fullHd, uhd, renamed)))
        assertNull(chosen.findIn(listOf(fullHd, uhd)))
    }

    @Test
    fun `几个版本同名时按分辨率和 HDR 找`() {
        val versions = listOf(version("第 2 集", 1080), version("第 2 集", 2160), version("第 2 集", 2160, DynamicRange.HDR10))
        for (version in versions) assertEquals(version, version.versionTraits().findIn(versions))
    }

    private companion object {
        /** 其余方法在这些测试里都用不到，调到了就报错。 */
        inline fun <reified T : Any> unused(): T = Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            error("测试里用不到：${method.name}")
        } as T
    }
}
