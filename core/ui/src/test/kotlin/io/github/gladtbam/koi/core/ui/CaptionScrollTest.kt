package io.github.gladtbam.koi.core.ui

import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 卡片下面的片名什么时候滚动。 */
class CaptionScrollTest {

    @Test
    fun `焦点停了一会儿才滚动，移走就停下`() = runTest {
        val scroll = CaptionScroll(backgroundScope)
        scroll.onFocus(true)
        advanceTimeBy(900)
        assertFalse(scroll.running)
        advanceTimeBy(200)
        assertTrue(scroll.running)
        scroll.onFocus(false)
        assertFalse(scroll.running)
    }

    @Test
    fun `焦点只是路过时不滚动`() = runTest {
        val scroll = CaptionScroll(backgroundScope)
        scroll.onFocus(true)
        advanceTimeBy(300)
        scroll.onFocus(false)
        advanceTimeBy(5_000)
        assertFalse(scroll.running)
    }
}
