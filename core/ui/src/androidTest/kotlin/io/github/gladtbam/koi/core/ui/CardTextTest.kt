package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** 卡片上写什么。图片下面的字和角标不单独念，都在卡片念的那一句里。 */
class CardTextTest {

    @get:Rule
    val screen = KoiScreen()

    @Test
    fun 一季的卡片写剧名和第几季() {
        screen.show {
            PosterCard(
                item = MediaItem(id = "s", type = MediaType.SEASON, name = "第 2 季", seriesName = "某部剧"),
                onClick = {},
            )
        }
        screen.node("某部剧").assertIsDisplayed()
        screen.node("第 2 季").assertIsDisplayed()
    }

    @Test
    fun 连载中的剧写有几集_完结的和不知道几集的写年份() {
        val running = MediaItem(
            id = "r",
            type = MediaType.SERIES,
            name = "连载的",
            productionYear = 2024,
            episodeCount = 12,
            continuing = true,
        )
        var soFar = ""
        screen.show {
            soFar = pluralStringResource(R.plurals.ui_episodes_so_far, 12, 12)
            Row {
                PosterCard(running, onClick = {})
                PosterCard(running.copy(id = "y"), onClick = {}, episodesSoFar = false)
                PosterCard(running.copy(id = "e", productionYear = 2019, continuing = false), onClick = {})
                PosterCard(running.copy(id = "u", productionYear = 2021, episodeCount = null), onClick = {})
            }
        }
        screen.node(soFar).assertIsDisplayed()
        // 按年份排序的页面上，连载中的也写年份
        screen.node("2024").assertIsDisplayed()
        screen.node("2019").assertIsDisplayed()
        screen.node("2021").assertIsDisplayed()
        assertEquals(true, "12" in soFar)
    }

    @Test
    fun 看了一部分的写还剩多久_只在要写的地方写() {
        val item = MediaItem(
            id = "e",
            type = MediaType.EPISODE,
            name = "第一集",
            runTimeMillis = 40 * 60_000,
            resumePositionMillis = 15 * 60_000,
            progress = 0.375f,
        )
        var left = ""
        screen.show {
            left = stringResource(R.string.ui_time_left, durationText(25 * 60_000))
            Column {
                ThumbCard(item, onClick = {}, showTimeLeft = true)
                ThumbCard(item, onClick = {})
                ThumbCard(item.copy(runTimeMillis = null), onClick = {}, showTimeLeft = true)
            }
        }
        // 三张里只有第一张写，多于一张时 node 会失败
        screen.node(left).assertIsDisplayed()
        assertEquals(true, "25" in left)
    }

    @Test
    fun 看完的海报标已看_没看完的剧只写还剩几集() {
        val film = MediaItem(id = "f", type = MediaType.MOVIE, name = "看过的电影", played = true)
        var played = ""
        var left = ""
        screen.show {
            played = stringResource(R.string.ui_played)
            left = pluralStringResource(R.plurals.ui_spoken_unplayed, 3, 3)
            Row {
                PosterCard(film, onClick = {})
                PosterCard(film.copy(id = "n", name = "没看的电影", played = false), onClick = {})
                PosterCard(
                    film.copy(id = "s", type = MediaType.SERIES, name = "没看完的剧", unplayedCount = 3),
                    onClick = {},
                )
            }
        }
        // 角标只有一个，多于一个时 node 会失败
        screen.node(played).assertIsDisplayed()
        screen.node("3").assertIsDisplayed()
        // 读屏念的和看到的一样
        fun spoken(text: String) = screen.compose.onNode(hasContentDescription(text, substring = true))
        spoken(played).assertContentDescriptionContains("看过的电影", substring = true)
        spoken(left).assertContentDescriptionContains("没看完的剧", substring = true)
    }

    @Test
    fun 设置里选了才写评分_连载中的写在集数前面() {
        val film = MediaItem(
            id = "f",
            type = MediaType.MOVIE,
            name = "电影",
            productionYear = 2024,
            communityRating = 8.1f,
        )
        val running = film.copy(id = "r", type = MediaType.SERIES, episodeCount = 12, continuing = true)
        var rating = ""
        var soFar = ""
        screen.show {
            rating = stringResource(R.string.ui_rating, 8.1f)
            soFar = pluralStringResource(R.plurals.ui_episodes_so_far, 12, 12)
            Row {
                PosterCard(film.copy(id = "off", productionYear = 2001), onClick = {})
                CompositionLocalProvider(LocalInterfaceEffects provides InterfaceEffects(posterRatings = true)) {
                    PosterCard(film, onClick = {})
                    PosterCard(running, onClick = {})
                    PosterCard(film.copy(id = "none", productionYear = 2003, communityRating = null), onClick = {})
                }
            }
        }
        screen.node("2001").assertIsDisplayed()
        screen.node("2024 · $rating").assertIsDisplayed()
        screen.node("$rating · $soFar").assertIsDisplayed()
        screen.node("2003").assertIsDisplayed()
    }
}
