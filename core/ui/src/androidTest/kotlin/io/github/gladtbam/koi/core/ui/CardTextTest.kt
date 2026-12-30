package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertIsDisplayed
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
}
