package io.github.gladtbam.koi.feature.player

import android.os.Looper
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.ui.InterfaceEffects
import io.github.gladtbam.koi.core.ui.LocalInterfaceEffects
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** 控制栏：简洁界面只留播放、快进快退、上一集和下一集。 */
class SimpleControlsTest {

    @get:Rule
    val screen = KoiScreen()

    private val pressed = mutableListOf<String>()

    private fun show(simple: Boolean) = screen.show {
        val player = remember { StoppedPlayer() }
        val scrubber = remember { Scrubber(player) { pressed += "跳到 $it" } }
        val seekBar = remember { FocusRequester() }
        CompositionLocalProvider(LocalInterfaceEffects provides InterfaceEffects(simple = simple)) {
            PlayerControls(
                state = PlayerUiState.Ready(
                    item = MediaItem(id = "e2", type = MediaType.EPISODE, name = "第二集"),
                    chapters = listOf(Chapter(0, "开头"), Chapter(500_000, "中间")),
                    seasonEpisodes = listOf("e1", "e2", "e3").map { MediaItem(it, MediaType.EPISODE, name = it) },
                    queuedPrevious = true,
                    queuedNext = true,
                ),
                logo = null,
                player = player,
                scrubber = scrubber,
                seekBarFocus = seekBar,
                onScrub = { _, _ -> },
                onSeekBarCenter = {},
                onTogglePlay = { pressed += "播放" },
                onStop = { pressed += "停止" },
                seekSeconds = SeekSeconds(),
                onSeekBy = { forward, _ -> pressed += if (forward) "快进" else "快退" },
                onPreviousEpisode = { pressed += "上一集" },
                onNextEpisode = { pressed += "下一集" },
                onOpenPanel = { pressed += "面板 $it" },
                onOpenInfo = { pressed += "信息" },
                row = null,
                onRowChange = { pressed += "下面的一排 $it" },
                onSelectChapter = {},
                onSelectEpisode = {},
                loadThumbnail = { null },
                onBottomBarTop = {},
                storedMillis = { 0L },
            )
        }
        FocusOnOpen(seekBar)
    }

    /** 从进度条到按钮那一行，先从“播放”到最左边（再按就绕到最右边了），再往右把每个按钮按一遍。 */
    private fun pressEveryButton() {
        screen.press(KeyEvent.KEYCODE_DPAD_DOWN)
        repeat(2) { screen.press(KeyEvent.KEYCODE_DPAD_LEFT) }
        repeat(20) { screen.press(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_RIGHT) }
    }

    @Test
    fun 简洁界面只有播放_快进快退和换集() {
        show(simple = true)
        pressEveryButton()
        assertEquals(listOf("上一集", "快退", "播放", "快进", "下一集"), pressed.distinct())
        pressed.clear()
        screen.press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("下面没有章节和剧集可以选", emptyList<String>(), pressed)
    }

    @Test
    fun 平时有停止_面板和章节() {
        show(simple = false)
        pressEveryButton()
        assertEquals(
            listOf("上一集", "快退", "播放", "停止", "快进", "下一集") +
                listOf("Subtitles", "Audio", "Picture", "Speed", "SleepTimer", "JumpToTime").map { "面板 $it" } +
                listOf("下面的一排 CHAPTERS", "信息", "面板 More"),
            pressed.distinct(),
        )
    }
}

/** 停在开头的播放器。 */
@OptIn(UnstableApi::class)
private class StoppedPlayer : SimpleBasePlayer(Looper.getMainLooper()) {
    override fun getState(): State = State.Builder()
        .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
        .setPlaylist(listOf(MediaItemData.Builder("视频").setDurationUs(1_000_000_000).build()))
        .setPlaybackState(Player.STATE_READY)
        .build()
}
