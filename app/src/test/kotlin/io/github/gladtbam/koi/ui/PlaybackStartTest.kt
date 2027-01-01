package io.github.gladtbam.koi.ui

import io.github.gladtbam.koi.core.model.PlaybackRequest
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackStartTest {

    private var inGroup = false
    private val done = mutableListOf<String>()
    private val start = PlaybackStart(
        isInGroup = { inGroup },
        playInGroup = { request -> inGroup.also { if (it) done += "组播 ${request.itemId}" } },
        openPlayer = { done += "打开播放页 ${it.itemId}" },
        onAlwaysRecorded = { done += "提示总会记录" },
    )

    @Test
    fun `不在组里时打开播放页，不记录的也一样`() {
        start.play(PlaybackRequest("a"))
        start.play(PlaybackRequest("b", recorded = false))
        assertEquals(listOf("打开播放页 a", "打开播放页 b"), done)
    }

    @Test
    fun `在组里时让整个组播，不记录的只提示`() {
        inGroup = true
        start.play(PlaybackRequest("a"))
        start.play(PlaybackRequest("b", recorded = false))
        assertEquals(listOf("组播 a", "提示总会记录"), done)
    }
}
