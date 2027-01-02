package io.github.gladtbam.koi.feature.player

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NoticeBoardTest {
    private val stage = stage()

    private val TestScope.notices get() = NoticeBoard(backgroundScope, stage)

    private val ready get() = stage.ready!!

    @Test
    fun `片名等真正播起来才显示，过几秒收起，只显示一次`() = runTest {
        val notices = notices
        notices.titleWhenStarted = true
        advanceTimeBy(10_000)
        assertFalse(ready.showsNewTitle)
        notices.onStarted()
        assertTrue(ready.showsNewTitle)
        advanceTimeBy(NoticeBoard.TITLE_MS)
        runCurrent()
        assertFalse(ready.showsNewTitle)
        // 换画质时换了播放器，也会再说一次开始了
        notices.onStarted()
        assertFalse(ready.showsNewTitle)
    }

    @Test
    fun `片名和提示各显示各的`() = runTest {
        val notices = notices
        notices.titleWhenStarted = true
        notices.whenStarted = PlayerNotice.BANDWIDTH_LOWERED
        notices.onStarted()
        assertTrue(ready.showsNewTitle)
        assertEquals(PlayerNotice.BANDWIDTH_LOWERED, ready.notice)
        notices.show(PlayerNotice.NO_NEXT)
        assertTrue(ready.showsNewTitle)
    }
}
