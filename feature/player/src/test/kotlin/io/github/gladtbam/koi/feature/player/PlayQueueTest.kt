package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.PlaybackRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayQueueTest {

    private fun queue(vararg itemIds: String, index: Int = 0) =
        PlayQueue.of(PlaybackRequest(itemId = itemIds[index], queue = itemIds.toList(), queueIndex = index))

    private val PlayQueue.ids: List<String> get() = items.map { it.itemId }

    @Test
    fun `按发来的顺序前后走，从中间开始也行`() {
        val start = queue("a", "b", "c", index = 1)
        assertEquals("b", start.current.itemId)
        assertEquals(PlaybackRequest(itemId = "c", resume = true), start.next()?.request)
        assertEquals("a", start.previous()?.current?.itemId)
        assertNull(start.next()?.next())
        assertNull(start.previous()?.previous())
    }

    @Test
    fun `没带队列、对不上时只有这一个`() {
        assertEquals(listOf("a"), PlayQueue.of(PlaybackRequest("a")).ids)
        assertEquals(listOf("a"), PlayQueue.of(PlaybackRequest("a", queue = listOf("b", "c"), queueIndex = 5)).ids)
        assertFalse(PlayQueue.single("a").hasNext)
        assertFalse(PlayQueue.single("a").hasPrevious)
    }

    @Test
    fun `接下来播放插在正在播的后面，加到队列放在最后，编号不重复`() {
        val added = queue("a", "b", index = 0).addNext(listOf("x", "y")).addLast(listOf("a"))
        assertEquals(listOf("a", "x", "y", "b", "a"), added.ids)
        assertEquals("a", added.current.itemId)
        assertEquals("x", added.next()?.current?.itemId)
        assertEquals(added.items.size, added.items.map { it.number }.toSet().size)
        // 本来没有队列：放完正在播的接着放
        assertEquals("x", PlayQueue.single("a").addLast(listOf("x")).next()?.current?.itemId)
    }

    @Test
    fun `另外选了一集，队列里有就挪过去，没有就插进去，放完队列接着放`() {
        val start = queue("a", "b", "c", index = 0)
        assertEquals("c", start.visit("b").next()?.current?.itemId)

        val inserted = start.visit("x")
        assertEquals(listOf("a", "x", "b", "c"), inserted.ids)
        assertEquals("x", inserted.current.itemId)

        val before = start.visit("x", before = true)
        assertEquals(listOf("x", "a", "b", "c"), before.ids)
        assertEquals("a", before.next()?.current?.itemId)
    }

    @Test
    fun `同一个加了好几次时挪到最近的`() {
        val start = queue("a", "b", "c", "d", "a", index = 3)
        assertNull(start.visit("a").next())
    }

    @Test
    fun `没有队列时另外选了一集还是没有队列`() {
        assertEquals(listOf("b"), PlayQueue.single("a").visit("b").ids)
        assertEquals(listOf("b"), PlayQueue.single("a").visit("b", before = true).ids)
    }

    @Test
    fun `放不了的跳过，到头了、连着太多个都放不了时停下`() {
        val start = queue("a", "b", "c", index = 0)
        val second = start.skip()
        assertEquals("b", second?.current?.itemId)
        assertTrue(second?.hasSkipped == true)
        assertFalse(second?.started()?.hasSkipped == true)
        assertNull(second?.skip()?.skip())

        val long = queue(*Array(100) { "song$it" })
        var tried: PlayQueue? = long
        var count = 0
        while (tried != null) {
            tried = tried.skip()
            count++
        }
        assertEquals(PlayQueue.MAX_SKIPPED + 1, count)
        // 中间放成了一个就重新数
        val started = generateSequence(long) { it.skip() }.last().started()
        assertNotNull(started.skip())
    }

    @Test
    fun `按“上一个”换到放不了的，接着往前，前面没有了再往后`() {
        val start = queue("a", "b", "c", "d", index = 3)
        val back = start.previous()?.skip()
        assertEquals("b", back?.current?.itemId)
        assertEquals("a", back?.skip()?.current?.itemId)
        assertEquals("b", back?.skip()?.skip()?.current?.itemId)
        // 放成了以后再遇到放不了的，照常往后
        assertEquals("c", back?.started()?.skip()?.current?.itemId)
    }

    @Test
    fun `后面还有哪些`() {
        assertEquals(listOf("b", "c"), queue("a", "b", "c").upcoming)
        assertEquals(emptyList<String>(), queue("a", "b", "c", index = 2).upcoming)
    }
}
