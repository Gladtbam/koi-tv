package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.text.Cue
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.text.CueEncoder
import org.junit.Assert.assertArrayEquals
import org.junit.Test

/** 样本里的字幕用 Parcel 编码，只能在设备上解开。 */
class CueRecordingDeviceTest {

    /** 和 Media3 解析完字幕交样本时调用的方法一样：只有两个参数的那个。 */
    private fun RecordingTrackOutput.sample(timeUs: Long, vararg cues: Cue) {
        val bytes = CueEncoder().encode(cues.toList(), C.TIME_UNSET)
        sampleData(ParsableByteArray(bytes), bytes.size)
        sampleMetadata(timeUs, C.BUFFER_FLAG_KEY_FRAME, bytes.size, 0, null)
    }

    @Test
    fun 清空画面的那组不算一句() {
        val timeline = CueTimeline()
        val output = RecordingTrackOutput(DiscardingTrackOutput(), timeline)
        output.format(
            Format.Builder().setId("1:3").setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES).build(),
        )
        output.sample(1_000_000, Cue.Builder().setText("第一句").build())
        output.sample(3_000_000)
        output.sample(8_000_000, Cue.Builder().setText("第二句").build())
        output.sample(9_500_000)
        assertArrayEquals(longArrayOf(1_000, 8_000), timeline.lines("3")?.starts)
    }
}
