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
        audioLanguages = listOf("chi", "jpn"),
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
        audioLanguages = setOf("jpn"),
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
            audioLanguages = listOf("eng"),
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

    @Test
    fun `一段年份里还有一年就留着，一年都没有了才去掉`() {
        val decade = BrowseFilter(year = 2010, lastYear = 2019)
        assertEquals(decade, FilterOptions(years = listOf(2024, 2015)).withoutMissing(decade, BrowseKind.MOVIES))
        assertEquals(
            BrowseFilter(),
            FilterOptions(years = listOf(2024, 2009)).withoutMissing(decade, BrowseKind.MOVIES),
        )
        val onwards = BrowseFilter(year = 2020, lastYear = BrowseFilter.ONWARDS)
        assertEquals(onwards, FilterOptions(years = listOf(2026)).withoutMissing(onwards, BrowseKind.TV_SHOWS))
        assertEquals(onwards, FilterOptions().withoutMissing(onwards, BrowseKind.TV_SHOWS))
    }

    @Test
    fun `一段年份一年年列出来，以后都算时列到很远，换了年份重新只看一年`() {
        assertEquals(emptyList<Int>(), BrowseFilter().years)
        assertEquals(listOf(2023), BrowseFilter(year = 2023).years)
        assertEquals(listOf(2018, 2019, 2020), BrowseFilter(year = 2018, lastYear = 2020).years)
        val onwards = BrowseFilter(year = 2020).withLastYear(BrowseFilter.ONWARDS)
        assertEquals(2020, onwards.years.first())
        assertEquals(80, onwards.years.size)
        assertEquals(BrowseFilter(year = 2021), onwards.withYear(2021))
        // 同步来的数据写反了也不能变成不限年份
        assertEquals(listOf(2023), BrowseFilter(year = 2023, lastYear = 2001).years)
    }

    @Test
    fun `一段年份里不分季度`() {
        val quarter = BrowseFilter(year = 2025, quarter = PremiereQuarter.WINTER)
        assertEquals(emptyList<Int>(), quarter.years)
        assertEquals(BrowseFilter(year = 2025, lastYear = 2026), quarter.withLastYear(2026))
        assertEquals(quarter, quarter.withLastYear(null))
        assertEquals(null, quarter.copy(lastYear = 2026).premiereDates)
    }

    @Test
    fun `资料写错的年份算起的一段不会列出几千年`() {
        val onwards = BrowseFilter(year = 1, lastYear = BrowseFilter.ONWARDS).years
        assertEquals("写错的那部还在里面", listOf(1, 1870, 1871), onwards.take(3))
        assertEquals(2099, onwards.last())
        assertEquals(231, BrowseFilter(year = Int.MIN_VALUE, lastYear = BrowseFilter.ONWARDS).years.size)
        assertEquals("只看一年时照原样", listOf(1), BrowseFilter(year = 1).years)
        assertEquals(listOf(1), BrowseFilter(year = 1, lastYear = 9).years)
        assertEquals(listOf(2024), BrowseFilter(year = 2024, lastYear = 2020).years)
    }

    @Test
    fun `没读到音轨语言时，选了的也列上`() {
        val filter = BrowseFilter(audioLanguages = setOf("jpn"))
        assertEquals(listOf("jpn"), FilterOptions().withChosen(filter).audioLanguages)
        assertEquals(listOf("chi"), FilterOptions(audioLanguages = listOf("chi")).withChosen(filter).audioLanguages)
        assertEquals(emptyList<String>(), FilterOptions().withChosen(BrowseFilter()).audioLanguages)
    }
}
