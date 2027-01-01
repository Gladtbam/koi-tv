package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyHelpPauseTest {
    private class FakeGroup : GroupControl {
        override var following = false
        override val waiting = MutableStateFlow(false)
        override fun play() = following
        override fun pause() = following
        override fun seekTo(positionMillis: Long) = following
    }

    private val log = mutableListOf<String>()
    private val playback = object : PlaybackActions by unused() {
        override fun play() {
            log += "播放"
        }
        override fun pause() {
            log += "暂停"
        }
    }
    private val group = FakeGroup()
    private val childLock = ChildLock()
    private var seen = false
    private val help = KeyHelpPause(::seen, group, childLock, playback)

    @Test
    fun `第一次播放时停下来看，看过后接着播，以后不再停`() {
        assertTrue(help.open())
        assertFalse("还没看完", seen)
        help.close()
        assertEquals(listOf("暂停", "播放"), log)

        assertTrue(seen)
        assertFalse(help.open())
        assertEquals(2, log.size)
    }

    @Test
    fun `一起看、开着童锁时不停，留到下次`() {
        group.following = true
        assertFalse(help.open())

        group.following = false
        childLock.lock()
        assertFalse(help.open())
        assertEquals(emptyList<String>(), log)

        childLock.unlock()
        assertTrue(help.open())
    }
}
