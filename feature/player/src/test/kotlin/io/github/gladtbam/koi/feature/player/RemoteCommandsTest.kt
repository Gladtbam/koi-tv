package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.MAX_QUEUE_SIZE
import io.github.gladtbam.koi.core.model.PlayMode
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.PlaystateAction
import io.github.gladtbam.koi.core.model.RemoteCommand
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class RemoteCommandsTest {
    private val stage = stage(
        PlayerUiState.Ready(
            item = episode("e1"),
            audioOptions = listOf(AudioOption(audioTrack(1, "jpn"), available = true)),
            subtitleOptions = listOf(SubtitleOption(subtitleTrack(3, "chi"), available = true)),
        ),
    )
    private val done = mutableListOf<String>()
    private var position: Long? = 100_000
    private var inGroup = false

    private val actions = object : PlayerActions by unused() {
        override val sleep = object : SleepActions by unused() {
            override fun dismissPrompt() = log("还在看")
        }

        override fun play() = log("播放")
        override fun pause() = log("暂停")
        override fun togglePlay() = log("播放或暂停")
        override fun seekNear(positionMillis: Long) = log("跳到 $positionMillis 附近")

        override fun seekTo(positionMillis: Long) = log("跳到 $positionMillis")
        override fun selectAudio(index: Int) = log("音轨 $index")
        override fun selectSubtitle(index: Int?) = log("字幕 $index")
        override fun playNextEpisode() = log("下一集")
        override fun playPreviousEpisode() = log("上一集")
    }

    private val host = object : RemoteCommands.Host {
        override val seekSeconds = SeekSeconds(back = 10, forward = 30)
        override val positionMillis get() = position
        override val following get() = inGroup

        override fun play(request: PlaybackRequest) = log("换成 ${request.itemId}")
        override fun addToQueue(itemIds: List<String>, next: Boolean) = log("排队 ${itemIds.size} $next")
        override fun stop() = log("停止")
    }

    private fun log(what: String) {
        done += what
    }

    /** 执行 [commands]，返回做了什么（不算“还在看”）。 */
    private fun TestScope.after(vararg commands: RemoteCommand): List<String> {
        done.clear()
        val remote =
            RemoteCommands(
                stage,
                actions,
                NoticeBoard(backgroundScope) { it?.let { notice -> log("提示 $notice") } },
                host,
            )
        commands.forEach(remote::on)
        return done.filter { it != "还在看" }
    }

    private fun playstate(action: PlaystateAction, position: Long? = null) = RemoteCommand.Playstate(action, position)

    @Test
    fun `暂停、跳转、快进快退、换集`() = runTest {
        assertEquals(
            listOf("暂停", "播放", "播放或暂停", "跳到 5000", "跳到 97000 附近", "跳到 90000 附近", "跳到 130000 附近", "下一集", "上一集"),
            after(
                playstate(PlaystateAction.PAUSE),
                playstate(PlaystateAction.UNPAUSE),
                playstate(PlaystateAction.PLAY_PAUSE),
                playstate(PlaystateAction.SEEK, 5_000),
                playstate(PlaystateAction.SEEK_RELATIVE, -3_000),
                playstate(PlaystateAction.REWIND),
                playstate(PlaystateAction.FAST_FORWARD),
                playstate(PlaystateAction.NEXT_TRACK),
                playstate(PlaystateAction.PREVIOUS_TRACK),
            ),
        )
    }

    @Test
    fun `正在加载时只有停止和播放别的起作用`() = runTest {
        stage.ui.value = PlayerUiState.Loading
        assertEquals(
            listOf("停止", "换成 e9"),
            after(
                playstate(PlaystateAction.PAUSE),
                RemoteCommand.SetSubtitleStream(PlaybackRequest.SUBTITLES_OFF),
                RemoteCommand.SetAudioStream(1),
                playstate(PlaystateAction.STOP),
                RemoteCommand.Play(listOf("e9")),
            ),
        )
    }

    @Test
    fun `只能换成这一集有的音轨和字幕`() = runTest {
        assertEquals(
            listOf("音轨 1", "字幕 3", "字幕 null"),
            after(
                RemoteCommand.SetAudioStream(1),
                RemoteCommand.SetAudioStream(7),
                RemoteCommand.SetSubtitleStream(3),
                RemoteCommand.SetSubtitleStream(7),
                RemoteCommand.SetSubtitleStream(PlaybackRequest.SUBTITLES_OFF),
            ),
        )
    }

    @Test
    fun `加到队列后提示，太多时只留前面的，一起看时不能加`() = runTest {
        val many = List(MAX_QUEUE_SIZE + 5) { "i$it" }
        assertEquals(
            listOf("排队 2 true", "提示 QUEUED_NEXT"),
            after(RemoteCommand.Play(listOf("a", "b"), mode = PlayMode.NEXT)),
        )
        assertEquals(
            listOf("排队 $MAX_QUEUE_SIZE false", "提示 QUEUED_LAST"),
            after(RemoteCommand.Play(many, mode = PlayMode.LAST)),
        )
        inGroup = true
        assertEquals(listOf("提示 QUEUE_LOCKED_IN_GROUP"), after(RemoteCommand.Play(listOf("a"), mode = PlayMode.NEXT)))
    }

    @Test
    fun `发消息不算还有人在看，别的操作算`() = runTest {
        after(RemoteCommand.DisplayMessage(header = null, text = "吃饭了", timeoutMillis = null))
        assertEquals(emptyList<String>(), done)
        after(playstate(PlaystateAction.PAUSE))
        assertEquals("还在看", done.first())
    }
}
