package io.github.gladtbam.koi

import android.app.Activity
import org.junit.Assert.assertEquals
import org.junit.Test

class AppForegroundTest {
    private open class Page : Activity()

    private class Player : Activity()

    private val changes = mutableListOf<Boolean>()
    private val page = Page()
    private val player = Player()

    private fun AppForeground.openPlayerOverPage() {
        onActivityStarted(page)
        onActivityStarted(player)
        onActivityStopped(page)
        onActivityStopped(player)
    }

    @Test
    fun `换页面不算离开，最后一个页面没了才算`() {
        AppForeground(countDream = false) { visible: Boolean -> changes += visible }.openPlayerOverPage()
        assertEquals(listOf(true, false), changes)
    }

    @Test
    fun `只看一种页面时，别的页面盖住它就算离开`() {
        val foreground =
            AppForeground(countDream = false, only = Page::class.java) { visible: Boolean -> changes += visible }
        foreground.onActivityStarted(page)
        foreground.onActivityStarted(player)
        foreground.onActivityStopped(page)
        assertEquals(listOf(true, false), changes)
        foreground.onActivityStopped(player)
        assertEquals(listOf(true, false), changes)
    }
}
