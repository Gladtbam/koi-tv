package io.github.gladtbam.koi.ui

import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaLibrary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KoiDrawerTest {
    private val shows = MediaLibrary("shows", "剧集", LibraryType.TV_SHOWS, image = null)

    private fun items(vararg hidden: String) = listOf("search", "home", "history", "library/shows", "syncplay").map {
        SideItem(it, shown = it !in hidden, library = shows.takeIf { _ -> it == "library/shows" })
    }

    private fun List<SideItem>.keys(simple: Boolean = false, canSyncPlay: Boolean = true, inGroup: Boolean = false) =
        listed(simple, canSyncPlay, inGroup).map { it.key }

    @Test
    fun `设成不显示的不列，在组里时一起看总在`() {
        assertEquals(listOf("home", "library/shows", "syncplay"), items("search", "history").keys())
        assertEquals(listOf("search", "home", "history", "library/shows"), items().keys(canSyncPlay = false))
        val hidden = items("syncplay")
        assertEquals(4, hidden.keys().size)
        assertEquals("syncplay", hidden.keys(inGroup = true).last())
        assertEquals(4, hidden.keys(canSyncPlay = false, inGroup = true).size)
    }

    @Test
    fun `导航开着时离开了组、暂时不能用一起看，收起以后才去掉`() {
        val item = SyncPlayItem()
        fun update(label: String?, inGroup: Boolean, inUse: Boolean): Pair<String?, Boolean> {
            // 组合可能重来几次
            repeat(2) { item.update(label, inGroup, inUse) }
            return item.label to item.stays
        }
        assertEquals("一起看" to false, update("一起看", inGroup = false, inUse = false))
        assertEquals("组" to true, update("组", inGroup = true, inUse = true))
        assertEquals("一起看" to true, update("一起看", inGroup = false, inUse = true))
        assertEquals("一起看" to true, update(null, inGroup = false, inUse = true))
        assertEquals(null to false, update(null, inGroup = false, inUse = false))
        assertEquals("本来就没有的不列", null to false, update(null, inGroup = false, inUse = true))
    }

    @Test
    fun `简洁界面只有搜索和首页，在组里时还有一起看`() {
        assertEquals(listOf("search", "home"), items().keys(simple = true))
        assertEquals(listOf("search"), items("home").keys(simple = true))
        assertEquals(listOf("search", "home", "syncplay"), items().keys(simple = true, inGroup = true))
    }

    @Test
    fun `焦点先到现在这一页的那一项，它不显示时到第一项`() {
        fun entrance(selected: TopLevel, vararg hidden: String) =
            items(*hidden).listed(simple = false, canSyncPlay = true, keepsSyncPlay = false).entrance(selected)?.key
        assertEquals("library/shows", entrance(TopLevel.Library("shows")))
        assertEquals("search", entrance(TopLevel.Home, "home"))
        assertEquals("search", entrance(TopLevel.Library("别的")))
        assertNull("设置在最下面，不在这几项里", entrance(TopLevel.Settings))
        assertNull(entrance(TopLevel.Home, "search", "home", "history", "library/shows", "syncplay"))
    }
}
