package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.testing.unused
import org.junit.Assert.assertEquals
import org.junit.Test

class AttendedCommandsTest {
    private val done = mutableListOf<String>()
    private val actions = object : PlayerActions by unused() {
        override val sleep = object : SleepActions by unused() {
            override fun dismissPrompt() {
                done += "醒着"
            }
        }

        override fun play() {
            done += "播放"
        }

        override fun playNextEpisode() {
            done += "下一集"
        }
    }
    private val childLock = ChildLock()
    private val commands = AttendedCommands(childLock, actions) { done += "停止" }

    @Test
    fun `耳机上的键说明还有人在看，先取消睡眠提示再照做`() {
        commands.play()
        commands.nextEpisode()
        commands.stop()
        assertEquals(listOf("醒着", "播放", "醒着", "下一集", "醒着", "停止"), done)
    }

    @Test
    fun `童锁开着时不照做，提示怎么解锁`() {
        childLock.lock()
        val hints = childLock.hints.value
        commands.play()
        commands.stop()
        assertEquals(emptyList<String>(), done)
        assertEquals(hints + 2, childLock.hints.value)
    }
}
