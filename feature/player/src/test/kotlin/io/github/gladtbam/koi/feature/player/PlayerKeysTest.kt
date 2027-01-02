package io.github.gladtbam.koi.feature.player

import android.view.KeyEvent
import androidx.media3.common.Player
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import io.github.gladtbam.koi.core.model.Chapter
import io.github.gladtbam.koi.core.model.ControlButton
import io.github.gladtbam.koi.core.model.MediaSegment
import io.github.gladtbam.koi.core.model.RemoteAction
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.model.SegmentType
import io.github.gladtbam.koi.core.model.SubtitleTiming
import io.github.gladtbam.koi.core.testing.unused
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerKeysTest {
    private class Actions : PlayerActions by unused() {
        val log = mutableListOf<String>()
        override val subtitleOffers = object : SubtitleOfferActions {
            override fun accept() {
                log += "align"
            }

            override fun dismiss() {
                log += "dismiss"
            }

            override fun expire() = Unit
        }
        var inGroup = false

        override val speed = object : SpeedActions by unused() {
            override fun holdFast(held: Boolean) {
                log += if (held) "fast" else "normal"
            }
        }

        override fun play() {
            log += "play"
        }
        override fun pause() {
            log += "pause"
        }
        override fun togglePlay() {
            log += "toggle"
        }
        override fun seekNear(positionMillis: Long) {
            log += "near $positionMillis"
        }

        override fun seekTo(positionMillis: Long) {
            log += "seek $positionMillis"
        }
        override val skipping = object : SkipActions by unused() {
            override fun skip(segment: MediaSegment) {
                log += "skip"
            }
            override fun undo() {
                log += "undo"
            }
        }
        override val jumps = object : JumpActions by unused() {
            override fun goBack() {
                log += "goBack"
            }
        }
        override val sleep = object : SleepActions by unused() {
            override fun dismissPrompt() {
                log += "awake"
            }
        }
        override val keyHelp = object : KeyHelpActions by unused() {
            override fun close() {
                log += "helpRead"
            }
        }
        override fun selectSubtitle(index: Int?) {
            log += "subtitle $index"
        }
        var restored: Int? = null

        override fun toggleSubtitles(): Int? {
            log += "toggleSubtitles"
            return restored
        }

        override val favorites = object : FavoriteActions by unused() {
            override fun toggle() {
                log += "favorite"
            }
        }
        override fun lockForChild() {
            log += "lock"
        }
        override val frames = object : FrameStepActions by unused() {
            override fun open(): Boolean {
                log += "openFrames"
                return !inGroup
            }
            override fun step(forward: Boolean, held: Boolean) {
                log += (if (forward) "frame+" else "frame-") + if (held) " held" else ""
            }
        }
        override val subtitles = object : SubtitleActions by unused() {
            override fun selectSecondary(index: Int?) {
                log += "second $index"
            }
            override fun updateDelay(transform: (Long) -> Long) {
                log += "delay ${transform(0)}"
            }
        }
    }

    private class FixedPlayer : Player by unused() {
        var position = 600_000L

        override fun getCurrentPosition() = position

        override fun getDuration() = 1_800_000L
    }

    private var state = PlayerUiState.Ready(item = episode("e1"))
    private var bindings = RemoteKeyBindings.resolveAll(emptyMap(), emptyMap())
    private val actions = Actions()
    private val player = FixedPlayer()
    private val overlays = PlayerOverlays()
    private val scrubber = Scrubber(player, actions)
    private var simple = false
    private var exits = 0
    private val screenshots = mutableListOf<String>()
    private val feedback = mutableListOf<KeyFeedback>()
    private var timeTyped = 0
    private val keys = PlayerKeys(
        state = { state },
        bindings = { bindings },
        simple = { simple },
        seekSeconds = { SeekSeconds() },
        player = player,
        actions = actions,
        overlays = overlays,
        scrubber = scrubber,
        onExit = { exits++ },
        onScreenshot = { subtitles -> screenshots += if (subtitles) "照设置" else "不带字幕" },
        onFeedback = { feedback += it(1) },
        onTimeTyped = { timeTyped++ },
    )

    /** 和播放页上一样：先经过预处理，没处理的再当作画面上的按键；返回有没有处理。 */
    private fun send(key: KeyInput): Boolean = keys.onPreviewKey(key) || keys.onKey(key)

    private fun down(keyCode: Int, repeat: Int = 0) = send(KeyInput(keyCode, down = true, repeatCount = repeat))

    private fun up(keyCode: Int) = send(KeyInput(keyCode, down = false))

    private fun press(keyCode: Int): Boolean = down(keyCode).also { up(keyCode) }

    /** 按住约半秒，松开；返回松开的那一下有没有处理。 */
    private fun hold(keyCode: Int): Boolean {
        down(keyCode)
        down(keyCode, repeat = 1)
        down(keyCode, repeat = 2)
        return up(keyCode)
    }

    private fun back() = press(KeyEvent.KEYCODE_BACK)

    @Test
    fun `按住加速，松开恢复，按一下和长按都能绑`() {
        state = state.copy(wantsToPlay = true)
        bind(KeyEvent.KEYCODE_PROG_RED, RemoteAction.FAST_WHILE_HELD)
        assertTrue(down(KeyEvent.KEYCODE_PROG_RED))
        assertTrue(down(KeyEvent.KEYCODE_PROG_RED, repeat = 1))
        assertEquals(listOf("fast"), actions.log)
        up(KeyEvent.KEYCODE_PROG_RED)
        assertEquals(listOf("fast", "normal"), actions.log)

        actions.log.clear()
        bindings = bindings.copy(longPress = bindings.longPress + (OK to RemoteAction.FAST_WHILE_HELD))
        press(OK)
        assertEquals("按一下还是播放/暂停", listOf("toggle"), actions.log)
        actions.log.clear()
        overlays.controls = false
        assertTrue(hold(OK))
        assertEquals(listOf("fast", "normal"), actions.log)
    }

    @Test
    fun `加速时又按别的键就恢复，暂停着、逐帧看时不加速`() {
        state = state.copy(wantsToPlay = true)
        bind(KeyEvent.KEYCODE_PROG_RED, RemoteAction.FAST_WHILE_HELD)
        down(KeyEvent.KEYCODE_PROG_RED)
        press(KeyEvent.KEYCODE_MEDIA_PAUSE)
        up(KeyEvent.KEYCODE_PROG_RED)
        assertEquals(listOf("fast", "normal", "pause"), actions.log)

        actions.log.clear()
        state = state.copy(wantsToPlay = false)
        assertFalse(press(KeyEvent.KEYCODE_PROG_RED))
        state = state.copy(wantsToPlay = true)
        overlays.frameStep = true
        press(KeyEvent.KEYCODE_PROG_RED)
        assertEquals(emptyList<String>(), actions.log)
    }

    @Test
    fun `简洁界面里没有章节那一排，绑了键也不打开`() {
        state = state.copy(chapters = listOf(Chapter(0, "OP"), Chapter(90_000, "A")))
        bind(KeyEvent.KEYCODE_PROG_RED, RemoteAction.CHAPTER_PANEL)
        simple = true
        assertFalse(press(KeyEvent.KEYCODE_PROG_RED))
        assertFalse(overlays.controls)
        simple = false
        assertTrue(press(KeyEvent.KEYCODE_PROG_RED))
        assertEquals(OsdRow.CHAPTERS, overlays.row)
    }

    private fun bind(keyCode: Int, action: RemoteAction) {
        bindings = bindings.copy(press = bindings.press + (keyCode to action), longPress = bindings.longPress - keyCode)
    }

    // ---- 鼠标和触摸 ----

    @Test
    fun `点画面打开控制栏，再点收起；开着面板时点外面收起面板`() {
        keys.onTap()
        assertTrue(overlays.controls)
        keys.onTap()
        assertFalse(overlays.controls)
        overlays.openPanel(SidePanel.SubtitleLanguages)
        keys.onTap()
        assertNull(overlays.panel)
        assertFalse(overlays.controls)
        overlays.openInfo()
        keys.onTap()
        assertFalse(overlays.info)
        assertEquals(emptyList<String>(), actions.log)
    }

    @Test
    fun `显示着提示时点画面只收起它；出错时没有反应`() {
        overlays.keyHelp = true
        keys.onTap()
        assertFalse(overlays.keyHelp)
        overlays.pauseInfo = true
        keys.onTap()
        assertFalse(overlays.pauseInfo)
        assertTrue(overlays.controls)
        state = state.copy(sleepPromptSeconds = 20)
        keys.onTap()
        assertTrue(overlays.controls)
        assertEquals(listOf("helpRead", "awake"), actions.log)
        state = state.copy(sleepPromptSeconds = null, error = PlayerError.NoMedia)
        keys.onTap()
        assertTrue(overlays.controls)
    }

    @Test
    fun `点跳过提示就跳过，点自动跳过的提示退回去`() {
        val opening = MediaSegment(SegmentType.INTRO, 0, 90_000)
        overlays.segment = opening
        overlays.skipPrompt = opening
        keys.onPromptTap(CornerPrompt.SKIP)
        assertNull(overlays.skipPrompt)
        state = state.copy(autoSkipped = AutoSkipped(SegmentType.INTRO, "e1", 0))
        keys.onPromptTap(CornerPrompt.AUTO_SKIPPED)
        assertEquals(listOf("skip", "undo"), actions.log)
    }

    @Test
    fun `跳远了按返回键回去，确认键照常`() {
        state = state.copy(
            jumpedFrom = JumpOrigin(600_000, offered = true),
            subtitleOffer = SubtitleOffer(SubtitleTiming(delayMillis = 1_000), laterMillis = 1_000),
        )
        overlays.jumpBack = true
        assertEquals(listOf(CornerPrompt.JUMP_BACK), cornerPrompts(state, overlays))
        // 对齐字幕的提示排在后面，这时看不见，确认键不归它
        press(OK)
        assertEquals(listOf("toggle"), actions.log)
        // 按了确认键控制栏打开着：先收起，再回去
        back()
        assertFalse(overlays.controls)
        back()
        keys.onPromptTap(CornerPrompt.JUMP_BACK)
        assertEquals(listOf("toggle", "goBack", "goBack"), actions.log)

        // 收起以后，返回键照旧
        state = state.copy(jumpedFrom = JumpOrigin(600_000, offered = false), subtitleOffer = null)
        assertEquals(emptyList<CornerPrompt>(), cornerPrompts(state, overlays))
        back()
        assertTrue(overlays.exitArmed)
    }

    @Test
    fun `跳远了马上连按返回键是要退出，不会按到回去`() {
        state = state.copy(jumpedFrom = JumpOrigin(600_000, offered = true))
        overlays.openControls()
        back()
        back()
        assertTrue(overlays.exitArmed)
        assertEquals(emptyList<String>(), actions.log)
        back()
        assertEquals(1, exits)
    }

    @Test
    fun `跳到了片头，两个提示一起显示：确认键跳过，返回键回去`() {
        state = state.copy(jumpedFrom = JumpOrigin(600_000, offered = true))
        overlays.jumpBack = true
        val opening = MediaSegment(SegmentType.INTRO, 0, 90_000)
        overlays.segment = opening
        overlays.skipPrompt = opening
        assertEquals(listOf(CornerPrompt.JUMP_BACK, CornerPrompt.SKIP), cornerPrompts(state, overlays))
        back()
        press(OK)
        assertEquals(listOf("goBack", "skip"), actions.log)

        // 自动跳过的先说：它也是按返回键
        state = state.copy(autoSkipped = AutoSkipped(SegmentType.INTRO, "e1", 0))
        assertEquals(listOf(CornerPrompt.AUTO_SKIPPED), cornerPrompts(state, overlays))
        back()
        assertEquals("undo", actions.log.last())
        overlays.openControls()
        assertEquals(emptyList<CornerPrompt>(), cornerPrompts(state, overlays))
    }

    @Test
    fun `设了回到跳转前位置的键，跳远过才有用，提示收起了也行`() {
        val key = KeyEvent.KEYCODE_PROG_RED
        bind(key, RemoteAction.JUMP_BACK)
        assertFalse(press(key))
        state = state.copy(jumpedFrom = JumpOrigin(600_000, offered = false))
        scrubber.step(forward = true, repeatCount = 0, stepMillis = 10_000)
        assertTrue(press(key))
        assertNull(scrubber.target)
        assertTrue(overlays.controls)
        assertEquals(listOf("goBack"), actions.log)
    }

    @Test
    fun `上下换排到头了就不动`() {
        val rows = listOf(OsdRow.CHAPTERS, OsdRow.EPISODES)
        assertEquals(OsdRow.CHAPTERS, nextOsdRow(rows, null, down = true))
        assertEquals(OsdRow.EPISODES, nextOsdRow(rows, OsdRow.CHAPTERS, down = true))
        assertEquals(OsdRow.EPISODES, nextOsdRow(rows, OsdRow.EPISODES, down = true))
        assertEquals(OsdRow.CHAPTERS, nextOsdRow(rows, OsdRow.EPISODES, down = false))
        assertNull(nextOsdRow(rows, OsdRow.CHAPTERS, down = false))
        assertNull(nextOsdRow(rows, null, down = false))
        assertNull(nextOsdRow(emptyList(), null, down = true))
    }

    @Test
    fun `拖进度条时松开才跳`() {
        scrubber.moveTo(SeekSteps.positionAt(x = 500f, width = 1_000, durationMillis = 1_800_000))
        assertEquals(900_000L, scrubber.target)
        assertEquals(emptyList<String>(), actions.log)
        // 按着不动时不自己跳
        assertNull(scrubber.settling)
        // 拖到最右边也留一点，不然一松手就算看完了
        scrubber.moveTo(SeekSteps.positionAt(x = 1_200f, width = 1_000, durationMillis = 1_800_000))
        scrubber.commit()
        assertEquals(listOf("near 1799000"), actions.log)
        assertEquals(0L, SeekSteps.positionAt(x = -5f, width = 1_000, durationMillis = 1_800_000))
        assertEquals(0L, SeekSteps.positionAt(x = 5f, width = 0, durationMillis = 1_800_000))
    }

    @Test
    fun `按键移动进度停下来后要跳，拖动过也一样`() {
        scrubber.moveTo(900_000)
        scrubber.cancel()
        scrubber.step(forward = true, repeatCount = 0, stepMillis = 10_000)
        assertEquals(scrubber.target, scrubber.settling)
        assertNotNull(scrubber.settling)
    }

    // ---- 逐帧、截图 ----

    @Test
    fun `逐帧看时左右键走一帧，按住连续走，确认键接着播放`() {
        overlays.openFrameStep()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        down(KeyEvent.KEYCODE_DPAD_LEFT)
        down(KeyEvent.KEYCODE_DPAD_LEFT, repeat = 1)
        up(KeyEvent.KEYCODE_DPAD_LEFT)
        // 上下键绑定的是跳章节，这时按到不能跳走
        assertTrue(press(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(listOf("frame+", "frame-", "frame- held"), actions.log)
        assertNull(scrubber.target)

        assertTrue(press(OK))
        assertFalse(overlays.frameStep)
        assertFalse(overlays.controls)
        assertEquals("play", actions.log.last())
    }

    @Test
    fun `逐帧看时按返回键只结束逐帧`() {
        overlays.openFrameStep()
        back()
        assertFalse(overlays.frameStep)
        assertFalse(overlays.exitArmed)
        assertTrue(actions.log.isEmpty())
    }

    @Test
    fun `绑定了逐帧的键先暂停，再按着连续走`() {
        bind(KeyEvent.KEYCODE_CHANNEL_UP, RemoteAction.FRAME_FORWARD)
        overlays.controls = true
        down(KeyEvent.KEYCODE_CHANNEL_UP)
        down(KeyEvent.KEYCODE_CHANNEL_UP, repeat = 1)
        assertTrue(overlays.frameStep)
        assertFalse(overlays.controls)
        assertEquals(listOf("openFrames", "frame+", "frame+ held"), actions.log)
    }

    @Test
    fun `一起看时不能逐帧，按住也只提示一次`() {
        bind(KeyEvent.KEYCODE_CHANNEL_UP, RemoteAction.FRAME_FORWARD)
        actions.inGroup = true
        down(KeyEvent.KEYCODE_CHANNEL_UP)
        down(KeyEvent.KEYCODE_CHANNEL_UP, repeat = 1)
        assertFalse(overlays.frameStep)
        assertEquals(listOf("openFrames"), actions.log)
    }

    @Test
    fun `截图不动画面上的东西`() {
        bind(KeyEvent.KEYCODE_PROG_RED, RemoteAction.SCREENSHOT)
        bind(KeyEvent.KEYCODE_PROG_GREEN, RemoteAction.SCREENSHOT_WITHOUT_SUBTITLES)
        overlays.openFrameStep()
        press(KeyEvent.KEYCODE_PROG_RED)
        press(KeyEvent.KEYCODE_PROG_GREEN)
        assertEquals(listOf("照设置", "不带字幕"), screenshots)
        assertTrue(overlays.frameStep)
    }

    @Test
    fun `绑定了童锁的键上锁，锁着时面板和提示都收起`() {
        bind(KeyEvent.KEYCODE_PROG_RED, RemoteAction.CHILD_LOCK)
        press(KeyEvent.KEYCODE_PROG_RED)
        assertEquals(listOf("lock"), actions.log)

        overlays.openPanel(SidePanel.More)
        overlays.showLock(true)
        assertNull(overlays.panel)
        assertTrue(overlays.covered)
        assertFalse(overlays.takesFocus)
        overlays.showLock(false)
        assertFalse(overlays.covered)
    }

    // ---- 确认键和方向键 ----

    @Test
    fun `短按确认播放或暂停，长按打开控制栏`() {
        press(OK)
        assertEquals(listOf("toggle"), actions.log)
        assertTrue(overlays.controls)

        overlays.controls = false
        // 长按后松开的那一下收掉，不算按了控制栏上的按钮；再按就正常
        assertTrue(hold(OK))
        assertEquals(listOf("toggle"), actions.log)
        assertTrue(overlays.controls)
        assertFalse(down(OK) || up(OK))
    }

    @Test
    fun `控制栏、面板打开时方向键和确认键用来移动焦点`() {
        overlays.controls = true
        assertFalse(press(OK))
        assertFalse(press(KeyEvent.KEYCODE_DPAD_LEFT))
        overlays.openPanel(SidePanel.Audio)
        assertFalse(press(KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue(actions.log.isEmpty())
        // 其他键照样按绑定执行
        assertTrue(press(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertEquals(listOf("toggle"), actions.log)
    }

    @Test
    fun `连按快进先移动位置，停下来再跳`() {
        bind(KeyEvent.KEYCODE_DPAD_RIGHT, RemoteAction.SCRUB_FORWARD)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        overlays.controls = false
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(overlays.controls)
        assertEquals(620_000L, scrubber.target)
        assertTrue(actions.log.isEmpty())
        scrubber.commit()
        assertEquals(listOf("near 620000"), actions.log)
        assertNull(scrubber.target)
    }

    @Test
    fun `直接跳转时还没跳过去的拖动作废`() {
        bind(KeyEvent.KEYCODE_DPAD_RIGHT, RemoteAction.SEEK_FORWARD)
        scrubber.step(forward = false, repeatCount = 0, stepMillis = 10_000)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertNull(scrubber.target)
        assertEquals(listOf("near 630000"), actions.log)
    }

    @Test
    fun `上下键有章节时跳章节，没有时走一大步`() {
        bind(KeyEvent.KEYCODE_DPAD_UP, RemoteAction.CHAPTER_OR_BIG_STEP_FORWARD)
        press(KeyEvent.KEYCODE_DPAD_UP)
        overlays.controls = false
        state = state.copy(chapters = listOf(Chapter(0, "一"), Chapter(900_000, "二")))
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(listOf("near 780000", "seek 900000"), actions.log)
    }

    @Test
    fun `现在做不了的操作交给系统，没用上的媒体键不交`() {
        bind(KeyEvent.KEYCODE_PROG_RED, RemoteAction.NEXT_CHAPTER)
        assertFalse(press(KeyEvent.KEYCODE_PROG_RED))
        bindings = bindings.copy(press = emptyMap(), longPress = emptyMap())
        assertTrue(press(KeyEvent.KEYCODE_MEDIA_NEXT))
        assertTrue(actions.log.isEmpty())
    }

    // ---- 跳过提示 ----

    @Test
    fun `显示跳过提示时确认键跳过，不当作播放或暂停`() {
        val opening = MediaSegment(SegmentType.INTRO, 0, 90_000)
        overlays.segment = opening
        overlays.skipPrompt = opening
        press(OK)
        assertEquals(listOf("skip"), actions.log)
        assertNull(overlays.skipPrompt)
        assertNull(overlays.segment)
        press(OK)
        assertEquals(listOf("skip", "toggle"), actions.log)
    }

    @Test
    fun `提示外挂字幕对不上时确认键对齐，返回键收起；和跳过提示一起时先跳过`() {
        state = state.copy(subtitleOffer = SubtitleOffer(SubtitleTiming(delayMillis = 1_000), laterMillis = 1_000))
        val opening = MediaSegment(SegmentType.INTRO, 0, 90_000)
        overlays.segment = opening
        overlays.skipPrompt = opening
        press(OK)
        press(OK)
        assertEquals(listOf("skip", "align"), actions.log)
        back()
        assertEquals(listOf("skip", "align", "dismiss"), actions.log)
        keys.onPromptTap(CornerPrompt.ALIGN_SUBTITLES)
        assertEquals("align", actions.log.last())
        state = state.copy(subtitleOffer = null)
        press(OK)
        assertEquals("toggle", actions.log.last())
    }

    // ---- 任意键都收起的提示 ----

    @Test
    fun `睡眠定时快到时任意键取消，这个键不再做别的`() {
        state = state.copy(sleepPromptSeconds = 20)
        overlays.controls = true
        assertTrue(down(OK))
        state = state.copy(sleepPromptSeconds = null)
        // 一直按着、松开都收掉
        assertTrue(down(OK, repeat = 1))
        assertTrue(up(OK))
        assertEquals(listOf("awake"), actions.log)
        assertFalse(down(OK) || down(OK, repeat = 1) || up(OK))
    }

    @Test
    fun `按键说明任意键收起，音量键照样交给系统`() {
        overlays.keyHelp = true
        assertFalse(press(KeyEvent.KEYCODE_VOLUME_UP))
        assertTrue(overlays.keyHelp)
        assertTrue(press(KeyEvent.KEYCODE_DPAD_DOWN))
        assertFalse(overlays.keyHelp)
        assertEquals(listOf("helpRead"), actions.log)
    }

    @Test
    fun `暂停时的片名和简介：播放键接着播，返回键只收起，其他打开控制栏`() {
        overlays.pauseInfo = true
        press(OK)
        assertEquals(listOf("play"), actions.log)
        assertTrue(overlays.controls)

        overlays.controls = false
        overlays.pauseInfo = true
        back()
        assertFalse(overlays.pauseInfo || overlays.controls || overlays.exitArmed)

        overlays.pauseInfo = true
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue(overlays.controls)
        assertEquals(listOf("play"), actions.log)
    }

    // ---- 返回键 ----

    @Test
    fun `返回键从最上面的开始一层层收起，最后按两次退出`() {
        state = state.copy(autoSkipped = AutoSkipped(SegmentType.INTRO, "e1", 0))
        overlays.openPanel(SidePanel.SubtitleLanguages)
        back()
        assertEquals(SidePanel.SubtitleSearch, overlays.panel)
        back()
        assertEquals(SidePanel.Subtitles, overlays.panel)
        back()
        assertNull(overlays.panel)

        overlays.openRow(OsdRow.CHAPTERS)
        scrubber.step(forward = true, repeatCount = 0, stepMillis = 10_000)
        back()
        assertNull(scrubber.target)
        back()
        assertNull(overlays.row)
        assertTrue(overlays.controls)
        back()
        assertFalse(overlays.controls)

        back()
        assertEquals(listOf("undo"), actions.log)
        state = state.copy(autoSkipped = null)
        overlays.skipPrompt = MediaSegment(SegmentType.OUTRO, 0, 1)
        back()
        assertNull(overlays.skipPrompt)
        back()
        assertEquals(0, exits)
        back()
        assertEquals(1, exits)
    }

    @Test
    fun `从更多里打开的面板，按返回键先回到更多`() {
        overlays.openPanel(SidePanel.More)
        overlays.openFromMore(ControlButton.SUBTITLES)
        overlays.panel = SidePanel.SubtitleSearch
        back()
        assertEquals(SidePanel.Subtitles, overlays.panel)
        back()
        assertEquals(SidePanel.More, overlays.panel)
        assertEquals(ControlButton.SUBTITLES, overlays.fromMore)
        back()
        assertNull(overlays.panel)

        overlays.openPanel(SidePanel.More)
        overlays.openFromMore(ControlButton.INFO)
        assertTrue(overlays.info)
        back()
        assertFalse(overlays.info)
        assertEquals(SidePanel.More, overlays.panel)

        // 章节在控制栏下面，不是面板
        overlays.openFromMore(ControlButton.CHAPTERS)
        back()
        assertTrue(overlays.controls)
        assertNull(overlays.panel)

        // 直接打开的收起就好
        overlays.openPanel(SidePanel.More)
        overlays.openFromMore(ControlButton.AUDIO)
        overlays.openPanel(SidePanel.Speed)
        back()
        assertNull(overlays.panel)
    }

    @Test
    fun `控制栏停留多久，读屏开着时至少 20 秒`() {
        assertEquals(3_000L, controlsTimeoutMillis(3, spoken = false))
        assertEquals(20_000L, controlsTimeoutMillis(10, spoken = true))
        assertNull(controlsTimeoutMillis(0, spoken = false))
        assertNull(controlsTimeoutMillis(0, spoken = true))
    }

    @Test
    fun `系统取消的返回键不算，出错时按一下就退出`() {
        keys.onPreviewKey(KeyInput(KeyEvent.KEYCODE_BACK, down = true))
        assertTrue(keys.onPreviewKey(KeyInput(KeyEvent.KEYCODE_BACK, down = false, canceled = true)))
        assertFalse(overlays.exitArmed)

        state = state.copy(error = PlayerError.NoMedia)
        back()
        assertEquals(1, exits)
        // 出错的画面上确认键给“重试”按钮用
        assertFalse(press(OK))
    }

    // ---- 其他按键 ----

    @Test
    fun `跳到指定时间的面板里，数字键用来输入`() {
        bind(KeyEvent.KEYCODE_5, RemoteAction.JUMP_TO_TIME)
        press(KeyEvent.KEYCODE_5)
        assertEquals(SidePanel.JumpToTime, overlays.panel)
        assertEquals("5", overlays.typedTime)
        press(KeyEvent.KEYCODE_NUMPAD_7)
        assertEquals("57", overlays.typedTime)
        press(KeyEvent.KEYCODE_DEL)
        assertEquals("5", overlays.typedTime)
        assertEquals(2, timeTyped)
        // 重新打开时从头输入
        overlays.openPanel(SidePanel.JumpToTime)
        assertEquals("", overlays.typedTime)
    }

    @Test
    fun `按住时字幕时间连续调，其他操作只算一次`() {
        state = state.copy(selectedSubtitle = 3)
        bind(KeyEvent.KEYCODE_PROG_RED, RemoteAction.SUBTITLE_LATER)
        bind(KeyEvent.KEYCODE_PROG_GREEN, RemoteAction.PLAY_PAUSE)
        for (repeat in 0..2) {
            down(KeyEvent.KEYCODE_PROG_RED, repeat)
            down(KeyEvent.KEYCODE_PROG_GREEN, repeat)
        }
        assertEquals(3, actions.log.count { it.startsWith("delay") })
        assertEquals(3, feedback.size)
        assertEquals(1, actions.log.count { it == "toggle" })
    }

    @Test
    fun `按键换字幕时提示换成了哪条`() {
        state = state.copy(
            subtitleOptions = listOf(SubtitleOption(subtitleTrack(3, "chi"), available = true)),
            selectedSubtitle = null,
        )
        bind(KeyEvent.KEYCODE_CAPTIONS, RemoteAction.NEXT_SUBTITLE)
        press(KeyEvent.KEYCODE_CAPTIONS)
        assertEquals(listOf("subtitle 3"), actions.log)
        assertEquals(listOf<KeyFeedback>(KeyFeedback.Subtitle(3, 1)), feedback)
    }

    @Test
    fun `一个键开关字幕，提示之后显示的是哪条`() {
        state = state.copy(subtitleOptions = listOf(SubtitleOption(subtitleTrack(4, "chi"), available = true)))
        bind(KeyEvent.KEYCODE_CAPTIONS, RemoteAction.TOGGLE_SUBTITLES)
        press(KeyEvent.KEYCODE_CAPTIONS)
        actions.restored = 4
        press(KeyEvent.KEYCODE_CAPTIONS)
        assertEquals(listOf("toggleSubtitles", "toggleSubtitles"), actions.log)
        assertEquals(listOf<KeyFeedback>(KeyFeedback.Subtitle(null, 1), KeyFeedback.Subtitle(4, 1)), feedback)
        // 没有字幕时按键交给系统
        state = state.copy(subtitleOptions = emptyList())
        assertFalse(press(KeyEvent.KEYCODE_CAPTIONS))
    }

    @Test
    fun `按键收藏`() {
        bind(KeyEvent.KEYCODE_BOOKMARK, RemoteAction.TOGGLE_FAVORITE)
        press(KeyEvent.KEYCODE_BOOKMARK)
        assertEquals(listOf("favorite"), actions.log)
    }

    private companion object {
        const val OK = KeyEvent.KEYCODE_DPAD_CENTER
    }
}
