package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStoreFactory
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaLibrary
import io.github.gladtbam.koi.core.model.TitleFacet
import java.io.File
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HomeLayoutTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val defaults = listOf("resume", "next-up", "favorites", "suggestions", "latest-a", "latest-b")

    @Test
    fun `合成一行时没有接下来这一行，移动其他行后再分开，它还跟在继续观看后面`() {
        val merged = HomeLayout().withRowShown(HomeRowKeys.CONTINUE_WATCHING, false).withNextUpMerged(true)
        assertTrue(merged.isRowShown(HomeRowKeys.CONTINUE_WATCHING))
        val keys = merged.defaultKeys(emptyList())
        assertFalse(HomeRowKeys.NEXT_UP in keys)
        val moved = merged.withRowMoved(HomeRowKeys.CONTINUE_WATCHING, keys, Int.MAX_VALUE)
        assertEquals(HomeRowKeys.CONTINUE_WATCHING, moved.order(keys).last())
        val split = moved.withNextUpMerged(false)
        assertEquals(
            listOf(HomeRowKeys.CONTINUE_WATCHING, HomeRowKeys.NEXT_UP),
            split.order(split.defaultKeys(emptyList())).takeLast(2),
        )
    }

    @Test
    fun `默认行按服务器顺序列出视频库，音乐库没有最近添加`() {
        val libraries = listOf(
            MediaLibrary("a", "动画", LibraryType.TV_SHOWS, image = null),
            MediaLibrary("m", "音乐", LibraryType.MUSIC, image = null),
            MediaLibrary("b", "电影", LibraryType.MOVIES, image = null),
        )
        assertEquals(defaults, HomeRowKeys.defaults(libraries, emptyList()))
    }

    @Test
    fun `没改过时用默认顺序`() {
        assertEquals(defaults, HomeLayout().order(defaults))
    }

    @Test
    fun `调整过的行排在前面，新加的媒体库排在最后，已经没有的行不出现`() {
        val layout = HomeLayout(rowOrder = listOf("latest-b", "gone", "resume", "next-up", "favorites", "suggestions"))
        assertEquals(
            listOf("latest-b", "resume", "next-up", "favorites", "suggestions", "latest-a"),
            layout.order(defaults),
        )
    }

    @Test
    fun `上下移动和移到两头`() {
        val up = HomeLayout().withRowMoved("favorites", defaults, 1)
        assertEquals(
            listOf("resume", "favorites", "next-up", "suggestions", "latest-a", "latest-b"),
            up.order(defaults),
        )

        val down = up.withRowMoved("resume", defaults, 1)
        assertEquals(
            listOf("favorites", "resume", "next-up", "suggestions", "latest-a", "latest-b"),
            down.order(defaults),
        )

        val bottom = down.withRowMoved("favorites", defaults, Int.MAX_VALUE)
        assertEquals(
            listOf("resume", "next-up", "suggestions", "latest-a", "latest-b", "favorites"),
            bottom.order(defaults),
        )

        val top = bottom.withRowMoved("latest-b", defaults, -1)
        assertEquals(
            listOf("latest-b", "resume", "next-up", "suggestions", "latest-a", "favorites"),
            top.order(defaults),
        )
    }

    @Test
    fun `移动一行时，这台电视上现在没有的行还在原来的地方`() {
        val layout =
            HomeLayout(
                rowOrder = listOf("custom-newer", "latest-b", "latest-hidden", "custom-newest", "resume", "next-up"),
            )
        val moved = layout.withRowMoved("resume", defaults, 0)
        assertEquals(
            listOf(
                "custom-newer", "resume", "latest-b", "latest-hidden", "custom-newest", "next-up", "favorites",
                "suggestions", "latest-a",
            ),
            moved.rowOrder,
        )
        assertEquals(
            listOf("resume", "latest-b", "next-up", "favorites", "suggestions", "latest-a"),
            moved.order(defaults),
        )
        // 自己去掉的不留
        assertFalse("resume" in moved.withoutCustomRow("resume").rowOrder)
    }

    @Test
    fun `自己加的行排在最后，可以调顺序，去掉后不留设置`() {
        val mystery =
            CustomHomeRow("", "悬疑", BrowseKind.ALL_TITLES, facet = TitleFacet(TitleFacet.Kind.GENRE, "7", "悬疑"))
        val series = CustomHomeRow("box", "变形金刚（系列）", BrowseKind.FOLDER)
        val added = HomeLayout().withCustomRow(mystery).withCustomRow(series)
        val keys = HomeRowKeys.defaults(emptyList(), added.customRows)
        assertEquals(listOf("resume", "next-up", "favorites", "suggestions", "custom-genre-7", "custom-box"), keys)
        // 类型和标签的 ID 可能一样，不算同一行
        assertEquals("custom-tag-7", HomeRowKeys.custom("", TitleFacet(TitleFacet.Kind.TAG, "7", "7")))
        // 同一类，一行列整个服务器的，一行只列一个媒体库里的
        assertEquals("custom-tag-7@lib", HomeRowKeys.custom("lib", TitleFacet(TitleFacet.Kind.TAG, "7", "7")))

        val moved = added.withRowMoved("custom-box", keys, 0).withRowShown("custom-genre-7", false)
        assertEquals("custom-box", moved.order(keys).first())
        assertFalse(moved.hasCustomRow("custom-genre-7"))
        // 设成不显示的再加一次就重新显示，不会变成两行
        assertTrue(moved.withCustomRow(mystery).hasCustomRow("custom-genre-7"))
        assertEquals(2, moved.withCustomRow(mystery).customRows.size)
        // 自己起的名字也还在
        val renamed = moved.withCustomRowNamed("custom-genre-7", "周末看").withCustomRow(mystery)
        assertEquals(listOf("周末看", "变形金刚（系列）"), renamed.customRows.map { it.name })

        val removed =
            moved.withRowLandscape("custom-box", true).withoutCustomRow("custom-box").withoutCustomRow("custom-genre-7")
        assertEquals(emptyList<CustomHomeRow>(), removed.customRows)
        assertEquals(emptySet<String>(), removed.landscapeRows)
        assertEquals(emptySet<String>(), removed.hiddenRows)
        assertFalse("custom-box" in removed.rowOrder)

        // 恢复默认只管顺序、显示和图片，自己加的行还在
        assertEquals(added, moved.withRowLandscape("favorites", true).reset().copy(customRows = added.customRows))
        assertEquals(2, moved.reset().customRows.size)
    }

    @Test
    fun `同一个媒体库用不同的筛选能加好几行，照各自的筛选列，可以改名`() {
        fun row(name: String, vararg genres: String, sort: BrowseSort = BrowseSort.NAME) = CustomHomeRow(
            "lib",
            name,
            BrowseKind.TV_SHOWS,
            view = HomeRowView(sort, BrowseFilter(genreIds = genres.toSet())),
        )
        val mystery = row("悬疑", "1", "2")
        val layout =
            HomeLayout()
                .withCustomRow(mystery)
                .withCustomRow(row("评分", "1", "2", sort = BrowseSort.RATING))
                .withCustomRow(row("治愈", "3"))
        assertEquals(3, layout.customRows.map { it.key }.distinct().size)
        // 选的先后不同还是同一行
        assertTrue(layout.hasCustomRow(row("", "2", "1").key))
        assertFalse(layout.hasCustomRow(HomeRowKeys.custom("lib", null)))
        assertEquals(BrowseSort.RATING to setOf("1", "2"), layout.customRows[1].let { it.sort to it.filter.genreIds })
        // 列某一类时，另外选的加在这一类上
        val studio =
            CustomHomeRow(
                "lib",
                "",
                BrowseKind.TV_SHOWS,
                facet = TitleFacet(TitleFacet.Kind.STUDIO, "9", "9"),
                view = HomeRowView(filter = BrowseFilter(genreIds = setOf("1"))),
            )
        assertEquals(BrowseFilter(genreIds = setOf("1"), studioIds = setOf("9")), studio.filter)
        assertEquals(BrowseSort.NAME, studio.sort)

        val renamed = layout.withCustomRowNamed(mystery.key, "推理和悬疑")
        assertEquals(listOf("推理和悬疑", "评分", "治愈"), renamed.customRows.map { it.name })
        assertTrue(renamed.hasCustomRow(mystery.key))
    }

    @Test
    fun `键不能变，不然加过的行就认不出了`() {
        val view = HomeRowView(BrowseSort.RATING, BrowseFilter(genreIds = setOf("2", "1"), year = 2026))
        assertEquals("custom-lib~52ece621", HomeRowKeys.custom("lib", null, view))
        assertNotEquals(
            HomeRowKeys.custom("lib", null, view),
            HomeRowKeys.custom("lib", null, view.copy(reversed = true)),
        )
    }

    @Test
    fun `接下来最多列多久没看的剧，导入的月数不会大得离谱`() {
        val now = Instant.parse("2027-01-01T00:00:00Z")
        assertEquals(null, HomeLayout().nextUpSince(now))
        assertEquals(Instant.parse("2026-10-03T00:00:00Z"), HomeLayout(nextUpMonths = 3).nextUpSince(now))
        assertEquals(0, HomeLayout(nextUpMonths = -5).coerced().nextUpMonths)
        assertEquals(120, HomeLayout(nextUpMonths = Int.MAX_VALUE).coerced().nextUpMonths)
        assertEquals(HomeLayout(), HomeLayout(nextUpMonths = 3).reset())
    }

    @Test
    fun `隐藏和重新显示行、媒体库`() {
        val hidden = HomeLayout().withRowShown("next-up", false).withLibraryShown("a", false)
        assertFalse(hidden.isRowShown("next-up"))
        assertFalse(hidden.isLibraryShown("a"))
        assertTrue(hidden.isRowShown("resume"))

        val shown = hidden.withRowShown("next-up", true).withLibraryShown("a", true)
        assertEquals(HomeLayout(), shown)
    }

    @Test
    fun `各账号分开保存，改回默认的账号不留记录`() = runTest {
        val file = File(tmp.root, "home_layout.json")
        fun repository(scope: CoroutineScope) = DataStoreHomeLayoutRepository(
            DataStoreFactory.create(serializer = StoredHomeLayoutsSerializer, scope = scope, produceFile = { file }),
        )
        val first = Job()
        val repository = repository(CoroutineScope(coroutineContext + first))
        repository.update("s/xiaoming") { it.withRowShown("resume", false) }
        repository.update("s/xiaohong") { it.withLibraryShown("a", false) }
        first.cancelAndJoin()

        val second = Job()
        val reopened = repository(CoroutineScope(coroutineContext + second))
        assertFalse(reopened.layout("s/xiaoming").first().isRowShown("resume"))
        assertTrue(reopened.layout("s/xiaoming").first().isLibraryShown("a"))
        assertFalse(reopened.layout("s/xiaohong").first().isLibraryShown("a"))
        assertEquals(HomeLayout(), reopened.layout("s/other").first())

        reopened.update("s/xiaoming") { HomeLayout() }
        assertFalse(file.readText().contains("s/xiaoming"))
        assertTrue(file.readText().contains("s/xiaohong"))
        second.cancelAndJoin()
    }

    @Test
    fun `导入的布局里重复的行去掉，多得离谱时有上限，自己加几十行都留着`() {
        fun rows(count: Int) = (1..count).map { CustomHomeRow("box-$it", "$it", BrowseKind.FOLDER) }
        assertEquals(rows(80), HomeLayout(customRows = rows(80) + rows(1)).coerced().customRows)
        assertEquals(500, HomeLayout(customRows = rows(9_000)).coerced().customRows.size)
        assertEquals(listOf("b", "a"), HomeLayout(rowOrder = listOf("b", "b")).order(listOf("a", "a", "b")))
    }
}
