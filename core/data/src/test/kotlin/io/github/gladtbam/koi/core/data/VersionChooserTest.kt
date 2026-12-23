package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.DynamicRange
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.VersionSupport
import io.github.gladtbam.koi.core.model.VideoStream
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
}
