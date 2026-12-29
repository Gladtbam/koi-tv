package io.github.gladtbam.koi.player.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleFrameTest {

    @Test
    fun `拼帧时上半、下半的字各自挪动，整屏的遮罩不挪`() {
        val frame = SubtitleFrame.ofTextures(
            frameWidth = 1920,
            frameHeight = 1080,
            boxes = listOf(
                intArrayOf(100, 50, 400, 60), // 上半的一行字
                intArrayOf(100, 950, 400, 60), // 下半的一行字
                intArrayOf(0, 0, 1920, 1080), // 整屏的遮罩，中心在下半
            ),
        )
        val composed =
            SubtitleFrame.compose(listOf(SubtitleFrame.Part(frame, topDy = 20, bottomDy = -100)), layouts = null)
        assertEquals(listOf(70, 850, 0), composed.y.toList())
    }

    @Test
    fun `排版只算一行行的字，不算很高的图`() {
        val frame = SubtitleFrame.ofTextures(
            frameWidth = 1000,
            frameHeight = 1000,
            boxes = listOf(intArrayOf(100, 900, 800, 50), intArrayOf(0, 0, 1000, 1000)),
        )
        assertEquals(0.9f, frame.layout.bottom!!.top, 0.001f)
    }
}
