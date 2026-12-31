package io.github.gladtbam.koi.feature.player

import androidx.media3.common.Player
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.model.FilmPart
import io.github.gladtbam.koi.core.model.FilmParts
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.core.testing.testSession
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 播完、跳过片尾、换集时，一起看的组、睡眠定时和播放队列听谁的。换到哪一个见 [ItemSwitcherTest]。 */
@OptIn(ExperimentalCoroutinesApi::class)
class ItemEndingTest {
    private val log = mutableListOf<String>()
    private val stage = stage()
    private val library = FakeLibrary().apply { nextEpisode = { ServerResult.Success(episode("e2")) } }

    private val player = object : Player by unused() {
        var position = 0L

        override fun getCurrentPosition() = position
        override fun getDuration() = 100_000L
    }

    private val group = object : GroupItems {
        override var following = false

        /** 组的播放列表后面还有。 */
        var hasMore = true

        override fun next() = moved("组的下一项")
        override fun previous() = moved("组的上一项")
        override fun ended() = moved("组里播完了")

        override fun playItem(request: PlaybackRequest): Boolean {
            if (following) log += "整个组播 ${request.itemId}"
            return following
        }

        override fun leave() {
            log += "离开组"
        }

        private fun moved(what: String): Boolean? {
            if (!following) return null
            log += what
            return hasMore
        }
    }

    private lateinit var sleep: SleepCountdown

    private fun TestScope.ending(): ItemEnding {
        val settings = FakePlaybackSettingsRepository(PlaybackSettings(autoPlayNext = true))
        val upNext = UpNext(backgroundScope, library, settings) { _, _ -> ServerResult.Success(null) }
        lateinit var ending: ItemEnding
        lateinit var switcher: ItemSwitcher
        val host = object : ItemSwitcher.Host {
            override val filmParts get() = stage.filmParts
            override fun groupNext() = ending.groupNext()
            override fun groupPrevious() = ending.groupPrevious()
            override fun release(watched: Boolean) = Unit
            override fun load(request: PlaybackRequest) {
                switcher.onLoading()
                log += "换成 ${request.itemId}"
            }
            override fun showNotice(notice: PlayerNotice) {
                log += notice.name
            }
            override suspend fun expireSession() = Unit
        }
        sleep = SleepCountdown(backgroundScope, onChange = { _, _ -> }, setVolume = {}, onTimeUp = {})
        switcher = ItemSwitcher(PlaybackRequest("e1"), backgroundScope, upNext, sleep, host)
        ending = ItemEnding(
            stage,
            { player },
            sleep,
            group,
            switcher,
            NoticeBoard(backgroundScope) { notice -> notice?.let { log += it.name } },
            countAsWatched = { log += "算看完了" },
            onPlayedToEnd = { log += "放完了" },
            finish = { log += "退出" },
        )
        switcher.onStarted(testSession, episode("e1"))
        runCurrent()
        return ending
    }

    private fun TestScope.expect(vararg events: String) {
        runCurrent()
        assertEquals(events.toList(), log)
        log.clear()
    }

    private val finished get() = stage.ui.value == PlayerUiState.Finished

    @Test
    fun `播完了接着放下一集，没有下一集就退出`() = runTest {
        val ending = ending()
        ending.onEnded()
        expect("换成 e2")

        library.nextEpisode = { ServerResult.Success(null) }
        val last = ending()
        last.onEnded()
        expect("放完了")
        assertTrue(finished)
    }

    @Test
    fun `睡眠定时选了本集结束时，播完、跳过片尾都停下，并离开组`() = runTest {
        val ending = ending()
        sleep.set(SleepTimerOption.END_OF_EPISODE)
        ending.onEnded()
        expect("离开组", "退出")
        // 停下以后定时就没了
        assertFalse(sleep.endsWithEpisode)

        sleep.set(SleepTimerOption.END_OF_EPISODE)
        group.following = true
        ending.onSkippedToEnd({ log += "跳到片尾" }, {})
        expect("算看完了", "离开组", "退出")
    }

    @Test
    fun `睡眠定时选了再播一集时，放完下一集才停`() = runTest {
        val ending = ending()
        sleep.set(SleepTimerOption.ONE_MORE)
        ending.onEnded()
        expect("换成 e2")
        assertTrue(ending.endsHere)

        // 一起看的组换到别的才算，从头放同一集不算
        sleep.set(SleepTimerOption.ONE_MORE)
        stage.playing = playing(episode("e2"))
        ending.onGroupMoved(PlaybackRequest("e2"), toNext = true)
        assertFalse(sleep.endsWithEpisode)
        ending.onGroupMoved(PlaybackRequest("e3"), toNext = true)
        assertTrue(sleep.endsWithEpisode)
    }

    @Test
    fun `一起看时往回换、另外选一集，不算又放了一集`() = runTest {
        val ending = ending()
        sleep.set(SleepTimerOption.ONE_MORE)
        ending.onGroupMoved(PlaybackRequest("e0"), toNext = false)
        assertFalse(sleep.endsWithEpisode)
        ending.onGroupMoved(PlaybackRequest("e2"), toNext = true)
        assertTrue(sleep.endsWithEpisode)
    }

    @Test
    fun `分段影片放完最后一段才算本集结束，一起看时照组的列表算`() = runTest {
        val ending = ending()
        stage.filmParts = FilmParts(itemDetail(movie("cd1")), listOf(FilmPart("cd2", null, null, null)))
        stage.playing = playing(movie("cd1"))
        sleep.set(SleepTimerOption.END_OF_EPISODE)
        assertFalse(ending.endsHere)
        group.following = true
        assertTrue(ending.endsHere)
        group.following = false
        stage.playing = playing(movie("cd2"))
        assertTrue(ending.endsHere)
    }

    @Test
    fun `跟着组时播完由组换，组里没有下一项就退出`() = runTest {
        val ending = ending()
        group.following = true
        ending.onEnded()
        expect("组里播完了")
        assertFalse(finished)

        group.hasMore = false
        ending.onEnded()
        expect("组里播完了")
        assertTrue(finished)
    }

    @Test
    fun `跟着组时跳过片尾由组换，组里没有下一项就跳到片尾`() = runTest {
        val ending = ending()
        ending.onSkippedToEnd({ log += "跳到片尾" }, { log += "换过去了" })
        expect("换成 e2", "换过去了")

        group.following = true
        ending.onSkippedToEnd({ log += "跳到片尾" }, {})
        expect("组的下一项")
        group.hasMore = false
        ending.onSkippedToEnd({ log += "跳到片尾" }, {})
        expect("组的下一项", "跳到片尾")
    }

    @Test
    fun `组里没有上一项、下一项时提示，没跟着组时不管`() = runTest {
        val ending = ending()
        assertFalse(ending.groupNext())
        assertFalse(ending.groupPrevious())
        expect()

        group.following = true
        assertTrue(ending.groupNext())
        assertTrue(ending.groupPrevious())
        expect("组的下一项", "组的上一项")
        group.hasMore = false
        ending.groupNext()
        ending.groupPrevious()
        expect("组的下一项", "NO_NEXT", "组的上一项", "NO_PREVIOUS")
    }

    @Test
    fun `组换了一项就跟过去；本集结束就停的，这一集快放完时不跟过去`() = runTest {
        val ending = ending()
        ending.onGroupMoved(PlaybackRequest("g2"), toNext = true)
        expect("换成 g2")

        sleep.set(SleepTimerOption.END_OF_EPISODE)
        // 才放到一半，是别人换了集
        player.position = 50_000
        ending.onGroupMoved(PlaybackRequest("g3"), toNext = true)
        expect("换成 g3")
        // 组从头放同一集
        player.position = 95_000
        ending.onGroupMoved(PlaybackRequest("e1"), toNext = true)
        expect("换成 e1")
        ending.onGroupMoved(PlaybackRequest("g3"), toNext = true)
        expect("离开组", "退出")
    }

    @Test
    fun `本季剧集里选一集，跟着组时整个组换过去，选正在播的不动`() = runTest {
        val ending = ending()
        ending.playEpisode(episode("e1"))
        expect()
        ending.playEpisode(episode("e5"))
        expect("换成 e5")
        group.following = true
        ending.playEpisode(episode("e6"))
        expect("整个组播 e6")
    }

    @Test
    fun `已经停在出错的提示上又收到播完时，直接退出`() = runTest {
        val ending = ending()
        stage.ui.value = PlayerUiState.Failed(PlayerError.NoMedia)
        ending.onEnded()
        expect()
        assertTrue(finished)
    }
}
