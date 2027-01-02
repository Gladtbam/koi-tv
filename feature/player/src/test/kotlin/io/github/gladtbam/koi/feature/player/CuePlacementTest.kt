package io.github.gladtbam.koi.feature.player

import androidx.media3.common.text.Cue
import io.github.gladtbam.koi.core.model.TextSubtitleMargin
import io.github.gladtbam.koi.core.model.TextSubtitleSize
import io.github.gladtbam.koi.core.model.TextSubtitleStyle
import io.github.gladtbam.koi.player.engine.SubtitleBox
import io.github.gladtbam.koi.player.engine.SubtitlePlacement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CuePlacementTest {

    private fun text(value: String) = Cue.Builder().setText(value)

    private fun assertNear(expected: Float, actual: Float) = assertEquals(expected, actual, 1e-4f)

    @Test
    fun `没指定位置的文字放在离底边 8% 处，按行数算高度`() {
        val one = checkNotNull(CuePlacement.box(text("你好").build()))
        assertNear(0.92f, one.bottom)
        assertNear(0.92f - 0.0533f * 1.45f, one.top)
        val two = checkNotNull(CuePlacement.box(text("第一行\n第二行").build()))
        assertNear(0.92f - 2 * 0.0533f * 1.45f, two.top)
    }

    @Test
    fun `设置里换了字号和位置，估算跟着换，字幕自己指定的字号不变`() {
        val metrics =
            TextCueMetrics.of(TextSubtitleStyle(size = TextSubtitleSize.EXTRA_LARGE, margin = TextSubtitleMargin.HIGH))
        val box = checkNotNull(CuePlacement.box(text("你好").build(), metrics))
        assertNear(0.85f, box.bottom)
        assertNear(0.85f - 0.075f * 1.45f, box.top)
        val sized = text("你好").setTextSize(0.04f, Cue.TEXT_SIZE_TYPE_FRACTIONAL).build()
        assertNear(0.85f - 0.04f * 1.45f, checkNotNull(CuePlacement.box(sized, metrics)).top)
        // 挪动时也按这个高度：固定的底边在 0.85 处
        assertNear(0.75f, CuePlacement.shift(text("对白").build(), -0.1f, metrics).line)
    }

    @Test
    fun `指定了位置的按锚点算`() {
        val top =
            checkNotNull(
                CuePlacement.box(
                    text("注释").setLine(0.1f, Cue.LINE_TYPE_FRACTION).setLineAnchor(Cue.ANCHOR_TYPE_START).build(),
                ),
            )
        assertNear(0.1f, top.top)
        val byLine = checkNotNull(CuePlacement.box(text("第一行").setLine(0f, Cue.LINE_TYPE_NUMBER).build()))
        assertNear(0f, byLine.top)
        assertNull(CuePlacement.box(text(" ").build()))
    }

    @Test
    fun `下半的字幕挪动时固定底边，上半的固定顶边`() {
        val bottom = CuePlacement.shift(text("对白").build(), -0.1f)
        assertEquals(Cue.LINE_TYPE_FRACTION, bottom.lineType)
        assertEquals(Cue.ANCHOR_TYPE_END, bottom.lineAnchor)
        assertNear(0.82f, bottom.line)

        val sign = text("注释").setLine(0.1f, Cue.LINE_TYPE_FRACTION).setLineAnchor(Cue.ANCHOR_TYPE_START).build()
        val moved = CuePlacement.shift(sign, 0.05f)
        assertEquals(Cue.ANCHOR_TYPE_START, moved.lineAnchor)
        assertNear(0.15f, moved.line)

        val same = text("对白").build()
        assertSame(same, CuePlacement.shift(same, 0f))
    }

    @Test
    fun `一组字幕按上下两半分别挪`() {
        val cues = listOf(text("对白").build(), text("注释").setLine(0.1f, Cue.LINE_TYPE_FRACTION).build())
        val moved = cues.shifted(CueLayer.SAME, topDy = 0.2f, bottomDy = -0.1f)
        assertNear(0.82f, moved[0].line)
        assertNear(0.3f, moved[1].line)
        val layout = cueLayout(listOf(cues to CueLayer.SAME))
        assertTrue(checkNotNull(layout.bottom).top > 0.5f)
        assertNear(0.1f, checkNotNull(layout.top).top)
    }

    @Test
    fun `整个屏幕上的位置换算到居中的视频画面上`() {
        // 2.4:1 的视频放在 16:9 的屏幕上，视频高是屏幕的 0.74
        val layer = CueLayer.of(libassTop = 140f, libassHeight = 800f, layerTop = 0f, layerHeight = 1080f)
        val onScreen = SubtitleBox(0.3f, 0.9f, 0.7f, 0.95f)
        val inVideo = layer.toLibass(onScreen)
        val offset = (1080f - 800f) / 2 / 1080f
        assertNear((0.9f - offset) * 1080f / 800f, inVideo.top)
        // 视频画面上挪 0.1，屏幕上只挪 0.1 × 800 / 1080
        assertNear(0.1f * 800f / 1080f, layer.fromLibass(0.1f))
    }

    @Test
    fun `controls at the bottom of a full-screen video limit the subtitles to their top edge`() {
        // 1080 高的 16:9 视频铺满屏幕，控制栏上边缘在 864
        assertEquals(0.8f, subtitleBottomLimit(864f, 1080, 1080), 1e-4f)
    }

    @Test
    fun `letterboxed video measures from its own top edge`() {
        // 2.39:1 的电影上下有黑边：画面高 803，从 138.5 开始
        assertEquals((864f - 138.5f) / 803f, subtitleBottomLimit(864f, 1080, 803), 1e-4f)
    }

    @Test
    fun `hidden controls or unknown sizes do not limit the subtitles`() {
        assertEquals(SubtitlePlacement.NO_LIMIT, subtitleBottomLimit(null, 1080, 1080))
        assertEquals(SubtitlePlacement.NO_LIMIT, subtitleBottomLimit(864f, 0, 0))
        // 控制栏在画面下面的黑边里，不挡字幕
        assertEquals(SubtitlePlacement.NO_LIMIT, subtitleBottomLimit(1000f, 1080, 600))
    }

    @Test
    fun `the limit never goes above the middle of the video`() {
        assertEquals(0.5f, subtitleBottomLimit(100f, 1080, 1080))
    }

    @Test
    fun `字幕层往下加高后，指定了位置的留在原处，没指定的落到底部`() {
        // 803 高的画面下面接 139 高的黑边
        val scale = 803f / 942
        val sign = text("注释").setLine(0.5f, Cue.LINE_TYPE_FRACTION).setLineAnchor(Cue.ANCHOR_TYPE_START)
            .setTextSize(0.05f, Cue.TEXT_SIZE_TYPE_FRACTIONAL).build()
        val taller = CuePlacement.onTallerLayer(sign, scale)
        assertNear(0.5f * 803, taller.line * 942)
        assertNear(0.05f * 803, taller.textSize * 942)

        val metrics = TextCueMetrics.DEFAULT.onTallerLayer(scale)
        val dialogue = text("对白").build()
        assertEquals(Cue.DIMEN_UNSET, CuePlacement.onTallerLayer(dialogue, scale).line, 0f)
        val box = checkNotNull(CuePlacement.box(dialogue, metrics))
        // 离屏幕底边只留一点，字的高度和原来一样，单位换成像素
        assertEquals(942 - 0.01f * 803, box.bottom * 942, 0.1f)
        assertEquals(0.0533f * 1.45f * 803, (box.bottom - box.top) * 942, 0.1f)
        // 没有加高时都不变
        assertSame(dialogue, CuePlacement.onTallerLayer(dialogue, 1f))
        assertSame(TextCueMetrics.DEFAULT, TextCueMetrics.DEFAULT.onTallerLayer(1f))
    }

    @Test
    fun `两层上边对齐、高度不同时换算范围`() {
        // libass 的层从 138 开始高 942，另一层铺满 1080 的屏幕
        val layer = CueLayer.of(138f, 942f, 0f, 1080f)
        val box = layer.toLibass(SubtitleBox(0f, 138f / 1080, 1f, 1f))
        assertNear(0f, box.top)
        assertNear(1f, box.bottom)
        assertNear(94.2f / 1080, layer.fromLibass(0.1f))
    }
}
