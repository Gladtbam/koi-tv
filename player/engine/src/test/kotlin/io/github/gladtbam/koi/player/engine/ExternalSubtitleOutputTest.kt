package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Media3 处理语言代码时要用 Android 的接口，JVM 测试里用不了，所以这里的格式都不带语言。 */
class ExternalSubtitleOutputTest {

    private class RecordingTrackOutput : TrackOutput {
        val formats = mutableListOf<Format>()

        override fun format(format: Format) {
            formats += format
        }

        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int =
            throw UnsupportedOperationException()

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) =
            throw UnsupportedOperationException()

        override fun sampleMetadata(
            timeUs: Long,
            flags: Int,
            size: Int,
            offset: Int,
            cryptoData: TrackOutput.CryptoData?,
        ) = Unit
    }

    private class RecordingExtractorOutput : ExtractorOutput {
        val tracks = mutableMapOf<Int, RecordingTrackOutput>()
        val requested = mutableListOf<Pair<Int, Int>>()
        var tracksEnded = false

        override fun track(id: Int, type: Int): TrackOutput {
            requested += id to type
            return tracks.getOrPut(id) { RecordingTrackOutput() }
        }

        override fun endTracks() {
            tracksEnded = true
        }

        override fun seekMap(seekMap: SeekMap) = Unit
    }

    private val declared = Format.Builder()
        .setId("koi-external-subtitle-0")
        .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
        .setCodecs(MimeTypes.TEXT_SSA)
        .setLabel("繁體中文")
        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
        .build()

    /** MKS 里 ASS 字幕轨的格式，和 MatroskaExtractor 给的一样带着容器类型和文件头。 */
    private fun mksAssFormat(label: String? = null) = Format.Builder()
        .setId("1")
        .setSampleMimeType(MimeTypes.TEXT_SSA)
        .setContainerMimeType(MimeTypes.VIDEO_MATROSKA)
        .setLabel(label)
        .setInitializationData(listOf("Format: Start, End".toByteArray(), "[Script Info]".toByteArray()))
        .build()

    @Test
    fun firstTextTrackGoesToTheDeclaredTrackWithServerInfo() {
        val delegate = RecordingExtractorOutput()
        val output = ExternalSubtitleOutput(delegate, trackId = 0, format = declared)

        output.track(1, C.TRACK_TYPE_TEXT).format(mksAssFormat())

        assertEquals(listOf(0 to C.TRACK_TYPE_TEXT), delegate.requested)
        val format = delegate.tracks.getValue(0).formats.single()
        assertEquals("koi-external-subtitle-0", format.id)
        assertEquals("繁體中文", format.label)
        assertEquals(C.SELECTION_FLAG_DEFAULT, format.selectionFlags)
        // libass 靠这些认出 MKV 里的 ASS 字幕、读文件头
        assertEquals(MimeTypes.TEXT_SSA, format.sampleMimeType)
        assertEquals(MimeTypes.VIDEO_MATROSKA, format.containerMimeType)
        assertEquals(2, format.initializationData.size)
    }

    @Test
    fun replacesTheMksTrackName() {
        val delegate = RecordingExtractorOutput()
        val output = ExternalSubtitleOutput(delegate, trackId = 0, format = declared)

        output.track(1, C.TRACK_TYPE_TEXT).format(mksAssFormat(label = "Chinese"))

        val format = delegate.tracks.getValue(0).formats.single()
        assertEquals("繁體中文", format.label)
        assertEquals(listOf("繁體中文"), format.labels.map { it.value })
    }

    @Test
    fun keepsMksInfoTheServerDidNotGive() {
        val delegate = RecordingExtractorOutput()
        val bare = Format.Builder().setId("koi-external-subtitle-1").build()
        val output = ExternalSubtitleOutput(delegate, trackId = 0, format = bare)

        output.track(1, C.TRACK_TYPE_TEXT).format(mksAssFormat(label = "Chinese"))

        val format = delegate.tracks.getValue(0).formats.single()
        assertEquals("koi-external-subtitle-1", format.id)
        assertEquals("Chinese", format.label)
    }

    @Test
    fun dropsOtherTracks() {
        val delegate = RecordingExtractorOutput()
        val output = ExternalSubtitleOutput(delegate, trackId = 0, format = declared)

        assertTrue(output.track(1, C.TRACK_TYPE_VIDEO) is DiscardingTrackOutput)
        assertTrue(output.track(2, C.TRACK_TYPE_AUDIO) is DiscardingTrackOutput)
        output.track(3, C.TRACK_TYPE_TEXT).format(mksAssFormat())
        // 只用第一条字幕轨
        assertTrue(output.track(4, C.TRACK_TYPE_TEXT) is DiscardingTrackOutput)
        // 从头重读时同一条轨道还交给原来那条
        output.track(3, C.TRACK_TYPE_TEXT)

        assertEquals(listOf(0 to C.TRACK_TYPE_TEXT, 0 to C.TRACK_TYPE_TEXT), delegate.requested)
        assertNull(delegate.tracks[3])
    }

    @Test
    fun passesTheRestThrough() {
        val delegate = RecordingExtractorOutput()
        val output = ExternalSubtitleOutput(delegate, trackId = 0, format = declared)

        output.endTracks()

        assertTrue(delegate.tracksEnded)
    }
}
