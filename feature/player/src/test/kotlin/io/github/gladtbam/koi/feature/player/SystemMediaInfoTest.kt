package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SystemMediaInfoTest {

    private val episode = MediaItem(
        id = "e",
        type = MediaType.EPISODE,
        name = "海岸边的少年",
        seriesId = "s",
        seriesName = "某部剧",
        seasonNumber = 1,
        episodeNumber = 3,
    )

    @Test
    fun `剧集显示剧名，第二行是集号和集名`() {
        assertEquals("某部剧", SystemMediaInfo.title(episode))
        assertEquals("S1E3 · 海岸边的少年", SystemMediaInfo.subtitle(episode))
        assertEquals("SP3 · 海岸边的少年", SystemMediaInfo.subtitle(episode.copy(seasonNumber = 0)))
        assertEquals("E3 · 海岸边的少年", SystemMediaInfo.subtitle(episode.copy(seasonNumber = null)))
        assertEquals("海岸边的少年", SystemMediaInfo.subtitle(episode.copy(episodeNumber = null)))
        assertEquals("S1E3–4 · 海岸边的少年", SystemMediaInfo.subtitle(episode.copy(lastEpisodeNumber = 4)))
    }

    @Test
    fun `电影只有片名`() {
        val movie = MediaItem(id = "m", type = MediaType.MOVIE, name = "某部电影")
        assertEquals("某部电影", SystemMediaInfo.title(movie))
        assertNull(SystemMediaInfo.subtitle(movie))
    }

    @Test
    fun `不知道剧名的单集显示集名`() {
        val unknown = episode.copy(seriesName = null)
        assertEquals("海岸边的少年", SystemMediaInfo.title(unknown))
        assertNull(SystemMediaInfo.subtitle(unknown))
    }
}
