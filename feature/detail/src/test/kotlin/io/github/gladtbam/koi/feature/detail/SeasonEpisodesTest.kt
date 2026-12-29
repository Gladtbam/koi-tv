package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.MissingEpisode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SeasonEpisodesTest {

    private fun episode(
        number: Int?,
        season: Int? = 1,
        seasonId: String? = "s$season",
        id: String = "e$season-$number",
    ) = MediaItem(
        id = id,
        type = MediaType.EPISODE,
        name = "",
        seriesId = "series",
        seasonId = seasonId,
        seasonNumber = season,
        episodeNumber = number,
    )

    private fun missing(
        number: Int?,
        season: Int? = 1,
        seasonId: String? = null,
        seasonName: String? = null,
        id: String = "m$season-$number",
    ) = MissingEpisode(episode(number, season, seasonId, id), seasonName, airDate = null)

    private fun ids(entries: List<EpisodeEntry>) = entries.map { it.item.id }

    @Test
    fun `缺失的集按集号插进去，没有集号的放在最后`() {
        val entries = episodeEntries(
            listOf(episode(2), episode(5)),
            listOf(missing(null), missing(6), missing(1), missing(3), missing(4)),
        )
        assertEquals(listOf("m1-1", "e1-2", "m1-3", "m1-4", "e1-5", "m1-6", "m1-null"), ids(entries))
        assertEquals(listOf("e1-2", "e1-5"), ids(entries.filter { it.missing == null }))
    }

    @Test
    fun `有文件的集和缺失的集号一样时只留有文件的`() {
        assertEquals(
            listOf("e1-1", "e1-2"),
            ids(episodeEntries(listOf(episode(1), episode(2)), listOf(missing(2), missing(5, id = "e1-1")))),
        )
    }

    @Test
    fun `两集合成一个文件时，后一集不算缺失`() {
        val entries =
            episodeEntries(listOf(episode(1).copy(lastEpisodeNumber = 2), episode(4)), listOf(missing(2), missing(3)))
        assertEquals(listOf("e1-1", "m1-3", "e1-4"), ids(entries))
    }

    @Test
    fun `夹在正片里的特别篇不影响位置`() {
        val entries = episodeEntries(listOf(episode(1), episode(9, season = 0), episode(3)), listOf(missing(2)))
        assertEquals(listOf("e1-1", "e0-9", "m1-2", "e1-3"), ids(entries))
    }

    @Test
    fun `缺失的集按季 ID 或季号分到有文件的季里`() {
        val seasons = listOf(season("s1", 1), season("s2", 2))
        val missing = MissingEpisodes.of(
            listOf(
                missing(3, season = 1, seasonId = "s1"),
                missing(8, season = 2, seasonId = "virtual"),
                missing(9, season = 2),
            ),
            seasons,
        )
        assertEquals(listOf("m1-3"), missing.inSeason("s1").map { it.item.id })
        assertEquals(listOf("m2-8", "m2-9"), missing.inSeason("s2").map { it.item.id })
        assertTrue(missing.seasons.isEmpty())
        assertEquals(seasons, missing.seasonsWith(seasons))
    }

    @Test
    fun `一集文件都没有的季按季号插进去，特别篇在最后`() {
        val seasons = listOf(season("s1", 1), season("s3", 3), season("s0", 0))
        val missing = MissingEpisodes.of(
            listOf(
                missing(1, season = 4),
                missing(1, season = 2, seasonName = "第二季"),
                missing(2, season = 2),
                missing(1, season = null),
            ),
            seasons,
        )

        val shown = missing.seasonsWith(seasons)

        assertEquals(listOf(1, 2, 3, 4, 0), shown.map { it.seasonNumber })
        assertEquals(listOf("第二季", ""), missing.seasons.map { it.name })
        assertEquals(listOf("m2-1", "m2-2"), missing.inSeason(shown[1].id).map { it.item.id })
    }

    @Test
    fun `只有缺失的特别篇时特别篇排在最后`() {
        val seasons = listOf(season("s1", 1), season("s2", 2))
        val missing = MissingEpisodes.of(listOf(missing(1, season = 0)), seasons)
        assertEquals(listOf(1, 2, 0), missing.seasonsWith(seasons).map { it.seasonNumber })
    }
}
