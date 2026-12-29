package io.github.gladtbam.koi.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class FilterOptionsTest {

    private val options = FilterOptions(
        genres = listOf(Genre("g1", "喜剧")),
        years = listOf(2023),
        tags = listOf("治愈"),
        studios = listOf(Studio("s1", "某公司")),
        officialRatings = listOf("PG-13"),
        supports4k = true,
        supportsSubtitles = true,
    )

    private val filter = BrowseFilter(
        played = PlayedFilter.UNPLAYED,
        genreIds = setOf("g1"),
        favoritesOnly = true,
        year = 2023,
        tags = setOf("治愈"),
        studioIds = setOf("s1"),
        only4k = true,
        status = SeriesStatus.CONTINUING,
        officialRating = "PG-13",
        hasSubtitles = false,
        quarter = PremiereQuarter.AUTUMN,
    )

    @Test
    fun `媒体库里还有的条件都留着`() {
        assertEquals(filter, options.withoutMissing(filter, BrowseKind.TV_SHOWS))
        // 只有大小写不同的算同一个
        val sameButCase = filter.copy(officialRating = "pg-13")
        assertEquals(sameButCase, options.withoutMissing(sameButCase, BrowseKind.TV_SHOWS))
    }

    @Test
    fun `已经没有的、这类媒体库不能用的去掉`() {
        val others = FilterOptions(
            genres = listOf(Genre("g2", "悬疑")),
            years = listOf(2024),
            tags = listOf("冒险"),
            studios = listOf(Studio("s2", "另一家")),
            officialRatings = listOf("R"),
        )
        assertEquals(
            BrowseFilter(PlayedFilter.UNPLAYED, favoritesOnly = true),
            others.withoutMissing(filter, BrowseKind.MOVIES),
        )
    }

    @Test
    fun `没读到的条件先留着，类型一定读到了，没有就去掉`() {
        val unread = FilterOptions(supports4k = true, supportsSubtitles = true)
        assertEquals(filter.copy(genreIds = emptySet()), unread.withoutMissing(filter, BrowseKind.TV_SHOWS))
    }

    @Test
    fun `年份没有了季度也去掉，季度只用在剧集库`() {
        val quarter = BrowseFilter(year = 2023, quarter = PremiereQuarter.SPRING)
        assertEquals(BrowseFilter(), FilterOptions(years = listOf(2024)).withoutMissing(quarter, BrowseKind.TV_SHOWS))
        assertEquals(
            BrowseFilter(year = 2023),
            FilterOptions(years = listOf(2023)).withoutMissing(quarter, BrowseKind.MOVIES),
        )
        assertEquals(quarter.copy(year = 2022), quarter.withYear(2022))
        assertEquals(BrowseFilter(), quarter.withYear(null))
    }
}
