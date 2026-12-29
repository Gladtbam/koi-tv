package io.github.gladtbam.koi.core.data

import android.view.KeyEvent
import io.github.gladtbam.koi.core.model.RemoteAction
import io.github.gladtbam.koi.core.model.RemoteKeyHelp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteKeyBindingsTest {

    @Test
    fun 默认照Kodi_只有方向键确认键菜单键和媒体键() {
        val bindings = RemoteKeyBindings.resolve(emptyMap())
        assertEquals(RemoteAction.PLAY_PAUSE, bindings[KeyEvent.KEYCODE_DPAD_CENTER])
        assertEquals(RemoteAction.SCRUB_BACK, bindings[KeyEvent.KEYCODE_DPAD_LEFT])
        assertEquals(RemoteAction.SCRUB_FORWARD, bindings[KeyEvent.KEYCODE_DPAD_RIGHT])
        assertEquals(RemoteAction.CHAPTER_OR_BIG_STEP_FORWARD, bindings[KeyEvent.KEYCODE_DPAD_UP])
        assertEquals(RemoteAction.CHAPTER_OR_BIG_STEP_BACK, bindings[KeyEvent.KEYCODE_DPAD_DOWN])
        assertEquals(RemoteAction.SHOW_CONTROLS, bindings[KeyEvent.KEYCODE_MENU])
        assertEquals(RemoteAction.PLAY_PAUSE, bindings[KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE])
        assertEquals(RemoteAction.NEXT_CHAPTER, bindings[KeyEvent.KEYCODE_MEDIA_NEXT])
        assertEquals(RemoteAction.EXIT, bindings[KeyEvent.KEYCODE_MEDIA_STOP])
        assertNull(bindings[KeyEvent.KEYCODE_5])
        assertNull(bindings[KeyEvent.KEYCODE_CHANNEL_UP])
        assertNull(bindings[KeyEvent.KEYCODE_INFO])
    }

    @Test
    fun 默认长按_确认键打开控制栏_上换音轨_下换字幕() {
        val longPress = RemoteKeyBindings.resolveLongPress(emptyMap(), emptyMap())
        assertEquals(
            mapOf(
                KeyEvent.KEYCODE_DPAD_CENTER to RemoteAction.SHOW_CONTROLS,
                KeyEvent.KEYCODE_DPAD_UP to RemoteAction.NEXT_AUDIO,
                KeyEvent.KEYCODE_DPAD_DOWN to RemoteAction.NEXT_SUBTITLE,
            ),
            longPress,
        )
    }

    @Test
    fun 按一下是按住连续执行的键没有长按() {
        assertFalse(RemoteKeyBindings.hasLongPress(RemoteAction.SCRUB_FORWARD))
        assertTrue(RemoteKeyBindings.hasLongPress(null))
        // 给右键设了长按也不生效，因为右键按住是快进
        val long =
            RemoteKeyBindings.withLongPressAction(
                emptyMap(),
                listOf(KeyEvent.KEYCODE_DPAD_RIGHT),
                RemoteAction.NEXT_EPISODE,
            )
        assertEquals(mapOf(KeyEvent.KEYCODE_DPAD_RIGHT to "NEXT_EPISODE"), long)
        assertNull(RemoteKeyBindings.resolveLongPress(emptyMap(), long)[KeyEvent.KEYCODE_DPAD_RIGHT])
        // 右键按一下改成后退 10 秒后，长按就生效了
        val press =
            RemoteKeyBindings.withAction(emptyMap(), listOf(KeyEvent.KEYCODE_DPAD_RIGHT), RemoteAction.SEEK_FORWARD)
        assertEquals(
            RemoteAction.NEXT_EPISODE,
            RemoteKeyBindings.resolveLongPress(press, long)[KeyEvent.KEYCODE_DPAD_RIGHT],
        )
        // 上键按一下改成调字幕时间后，默认的长按换音轨也没了
        val delay =
            RemoteKeyBindings.withAction(emptyMap(), listOf(KeyEvent.KEYCODE_DPAD_UP), RemoteAction.SUBTITLE_LATER)
        assertNull(RemoteKeyBindings.resolveLongPress(delay, emptyMap())[KeyEvent.KEYCODE_DPAD_UP])
    }

    @Test
    fun 长按可以设成无操作_不能选按住连续执行的操作() {
        val long =
            RemoteKeyBindings.withLongPressAction(emptyMap(), listOf(KeyEvent.KEYCODE_DPAD_UP), RemoteAction.NONE)
        assertEquals(mapOf(KeyEvent.KEYCODE_DPAD_UP to "NONE"), long)
        assertNull(RemoteKeyBindings.resolveLongPress(emptyMap(), long)[KeyEvent.KEYCODE_DPAD_UP])
        assertEquals(
            emptyMap<Int, String>(),
            RemoteKeyBindings.withLongPressAction(long, listOf(KeyEvent.KEYCODE_DPAD_UP), RemoteAction.NEXT_AUDIO),
        )
        assertTrue(RemoteAction.NONE in RemoteKeyBindings.longPressActionsFor(KeyEvent.KEYCODE_DPAD_CENTER))
        // 按住加速可以：长按之后不松开就一直加速
        assertTrue(RemoteAction.FAST_WHILE_HELD in RemoteKeyBindings.longPressActionsFor(KeyEvent.KEYCODE_DPAD_CENTER))
        for (hold in RemoteKeyBindings.HOLD_ACTIONS - RemoteAction.FAST_WHILE_HELD) {
            assertFalse(hold in RemoteKeyBindings.longPressActionsFor(KeyEvent.KEYCODE_MENU))
        }
        val bindings = RemoteKeyBindings.resolveAll(emptyMap(), long)
        assertEquals(RemoteAction.CHAPTER_OR_BIG_STEP_FORWARD, bindings.press[KeyEvent.KEYCODE_DPAD_UP])
        assertNull(bindings.longPress[KeyEvent.KEYCODE_DPAD_UP])
    }

    @Test
    fun 小键盘数字和回车当作数字键和确认键() {
        assertEquals(KeyEvent.KEYCODE_7, RemoteKeyBindings.canonical(KeyEvent.KEYCODE_NUMPAD_7))
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, RemoteKeyBindings.canonical(KeyEvent.KEYCODE_NUMPAD_ENTER))
        assertEquals(7, RemoteKeyBindings.digit(KeyEvent.KEYCODE_NUMPAD_7))
        assertNull(RemoteKeyBindings.digit(KeyEvent.KEYCODE_MENU))
        assertTrue(RemoteKeyBindings.isNavigation(KeyEvent.KEYCODE_ENTER))
    }

    @Test
    fun 改成默认的操作时不存_无操作只存默认键的() {
        var overrides =
            RemoteKeyBindings.withAction(emptyMap(), listOf(KeyEvent.KEYCODE_CHANNEL_UP), RemoteAction.NEXT_EPISODE)
        assertEquals(mapOf(KeyEvent.KEYCODE_CHANNEL_UP to "NEXT_EPISODE"), overrides)
        overrides = RemoteKeyBindings.withAction(overrides, listOf(KeyEvent.KEYCODE_MENU), RemoteAction.NONE)
        overrides = RemoteKeyBindings.withAction(overrides, listOf(KeyEvent.KEYCODE_CHANNEL_UP), RemoteAction.NONE)
        assertEquals(mapOf(KeyEvent.KEYCODE_MENU to "NONE"), overrides)
        assertNull(RemoteKeyBindings.resolve(overrides)[KeyEvent.KEYCODE_MENU])
        overrides = RemoteKeyBindings.withAction(overrides, listOf(KeyEvent.KEYCODE_MENU), RemoteAction.SHOW_CONTROLS)
        assertEquals(emptyMap<Int, String>(), overrides)
    }

    @Test
    fun 方向键改了以后生效_但不能设成无操作() {
        val overrides = RemoteKeyBindings.withAction(
            emptyMap(),
            listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT),
            RemoteAction.SEEK_FORWARD,
        )
        assertEquals(RemoteAction.SEEK_FORWARD, RemoteKeyBindings.resolve(overrides)[KeyEvent.KEYCODE_DPAD_LEFT])
        assertEquals(
            overrides,
            RemoteKeyBindings.withAction(overrides, listOf(KeyEvent.KEYCODE_DPAD_LEFT), RemoteAction.NONE),
        )
        assertFalse(RemoteAction.NONE in RemoteKeyBindings.actionsFor(KeyEvent.KEYCODE_DPAD_UP))
        // 文件里被改成无操作也不认
        val edited = mapOf(KeyEvent.KEYCODE_DPAD_UP to "NONE")
        assertEquals(
            RemoteAction.CHAPTER_OR_BIG_STEP_FORWARD,
            RemoteKeyBindings.resolve(edited)[KeyEvent.KEYCODE_DPAD_UP],
        )
    }

    @Test
    fun 跳到几成只有数字键能选() {
        assertTrue(RemoteAction.JUMP_BY_DIGIT in RemoteKeyBindings.actionsFor(KeyEvent.KEYCODE_0))
        assertFalse(RemoteAction.JUMP_BY_DIGIT in RemoteKeyBindings.actionsFor(KeyEvent.KEYCODE_PROG_RED))
        val overrides =
            RemoteKeyBindings.withAction(emptyMap(), listOf(KeyEvent.KEYCODE_PROG_RED), RemoteAction.JUMP_BY_DIGIT)
        assertEquals(emptyMap<Int, String>(), overrides)
    }

    @Test
    fun 系统的键不能设置() {
        for (key in listOf(
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_HOME,
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_POWER,
        )) {
            assertTrue(RemoteKeyBindings.isReserved(key))
            assertEquals(
                emptyMap<Int, String>(),
                RemoteKeyBindings.withAction(emptyMap(), listOf(key), RemoteAction.PLAY_PAUSE),
            )
        }
        assertFalse(RemoteKeyBindings.isReserved(KeyEvent.KEYCODE_MENU))
    }

    @Test
    fun 认不出的操作名按默认() {
        val bindings = RemoteKeyBindings.resolve(
            mapOf(KeyEvent.KEYCODE_MENU to "REMOVED_ACTION", KeyEvent.KEYCODE_PROG_RED to "NEXT_AUDIO"),
        )
        assertEquals(RemoteAction.SHOW_CONTROLS, bindings[KeyEvent.KEYCODE_MENU])
        assertEquals(RemoteAction.NEXT_AUDIO, bindings[KeyEvent.KEYCODE_PROG_RED])
    }

    @Test
    fun `按键说明列方向键、确认键和菜单键，默认的媒体键不列`() {
        val help = RemoteKeyBindings.help(RemoteKeyBindings.resolveAll(emptyMap(), emptyMap()))

        assertEquals(RemoteKeyBindings.NAVIGATION_KEYS + KeyEvent.KEYCODE_MENU, help.map { it.keys.single() })
        assertEquals(
            RemoteKeyHelp(listOf(KeyEvent.KEYCODE_DPAD_CENTER), RemoteAction.PLAY_PAUSE, RemoteAction.SHOW_CONTROLS),
            help.first(),
        )
        // 左右键按住就是连续快退快进，没有长按
        assertEquals(RemoteKeyHelp(listOf(KeyEvent.KEYCODE_DPAD_LEFT), RemoteAction.SCRUB_BACK, null), help[3])
    }

    @Test
    fun `按键说明跟着改过的按键变，数字键相同时合成一行，最多再列两个`() {
        val digits = RemoteKeyBindings.DIGIT_KEYS.associateWith { RemoteAction.JUMP_BY_DIGIT.name }
        val changed = mapOf(
            KeyEvent.KEYCODE_DPAD_UP to RemoteAction.SUBTITLE_PANEL.name,
            KeyEvent.KEYCODE_MENU to RemoteAction.NONE.name,
            KeyEvent.KEYCODE_MEDIA_NEXT to RemoteAction.NEXT_EPISODE.name,
        )
        fun others(overrides: Map<Int, String>) =
            RemoteKeyBindings.help(RemoteKeyBindings.resolveAll(overrides, emptyMap()))
                .drop(RemoteKeyBindings.NAVIGATION_KEYS.size)

        val help = RemoteKeyBindings.help(RemoteKeyBindings.resolveAll(changed + digits, emptyMap()))
        assertEquals(RemoteAction.SUBTITLE_PANEL, help[1].press)
        assertEquals(
            listOf(
                RemoteKeyHelp(listOf(KeyEvent.KEYCODE_MEDIA_NEXT), RemoteAction.NEXT_EPISODE, null),
                RemoteKeyHelp(RemoteKeyBindings.DIGIT_KEYS, RemoteAction.JUMP_BY_DIGIT, null),
            ),
            others(changed + digits),
        )
        // 只有一个数字键有操作时单独列它
        assertEquals(
            listOf(listOf(KeyEvent.KEYCODE_MEDIA_NEXT), listOf(KeyEvent.KEYCODE_5)),
            others(changed + (KeyEvent.KEYCODE_5 to RemoteAction.NEXT_AUDIO.name)).map { it.keys },
        )
        val many =
            listOf(
                KeyEvent.KEYCODE_PROG_RED,
                KeyEvent.KEYCODE_PROG_GREEN,
                KeyEvent.KEYCODE_PROG_BLUE,
                KeyEvent.KEYCODE_INFO,
            )
        assertEquals(2, others(many.associateWith { RemoteAction.PLAYBACK_INFO.name }).size)
    }

    @Test
    fun `导入的文件里给系统的键设的操作不算`() {
        val bindings =
            RemoteKeyBindings.resolve(
                mapOf(
                    KeyEvent.KEYCODE_VOLUME_UP to RemoteAction.PLAY_PAUSE.name,
                    KeyEvent.KEYCODE_BACK to RemoteAction.PLAY_PAUSE.name,
                ),
            )
        assertEquals(null, bindings[KeyEvent.KEYCODE_VOLUME_UP])
        assertEquals(null, bindings[KeyEvent.KEYCODE_BACK])
    }

    @Test
    fun `简洁界面不用默认的长按换音轨、换字幕，自己绑的照常`() {
        val default = RemoteKeyBindings.resolveAll(emptyMap(), emptyMap())
        val simple = default.simple()
        assertEquals(default.press, simple.press)
        assertEquals(mapOf(KeyEvent.KEYCODE_DPAD_CENTER to RemoteAction.SHOW_CONTROLS), simple.longPress)
        val red = mapOf(KeyEvent.KEYCODE_PROG_RED to RemoteAction.NEXT_SUBTITLE.name)
        val own = RemoteKeyBindings.resolveAll(red, red).simple()
        assertEquals(RemoteAction.NEXT_SUBTITLE, own.press[KeyEvent.KEYCODE_PROG_RED])
        assertEquals(RemoteAction.NEXT_SUBTITLE, own.longPress[KeyEvent.KEYCODE_PROG_RED])
    }
}
