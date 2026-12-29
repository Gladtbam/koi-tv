package io.github.gladtbam.koi.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteControlTest {

    @Test
    fun `一次发来好几个时带上整个队列，只有一个时不带`() {
        val several =
            RemoteCommand.Play(listOf("a", "b", "c"), startIndex = 1, startPositionMillis = 5_000).toPlaybackRequest()
        assertEquals("b", several.itemId)
        assertEquals(5_000L, several.startPositionMillis)
        assertEquals(listOf("a", "b", "c"), several.queue)
        assertEquals(1, several.queueIndex)

        assertEquals(PlaybackRequest(itemId = "a"), RemoteCommand.Play(listOf("a")).toPlaybackRequest())
    }

    @Test
    fun `太长时留下后面的，开始的那个还对得上`() {
        val ids = List(MAX_QUEUE_SIZE + 500) { "$it" }
        listOf(0, 200, 900, ids.lastIndex).forEach { start ->
            val request = RemoteCommand.Play(ids, startIndex = start).toPlaybackRequest()
            assertTrue(request.queue.size <= MAX_QUEUE_SIZE)
            assertEquals("$start", request.itemId)
            assertEquals(request.itemId, request.queue[request.queueIndex])
        }
    }
}
