package io.github.gladtbam.koi.core.data

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteKeyBindingsTest {

    @Test
    fun 没有自定义时就是原来写死的行为() {
        val bindings = RemoteKeyBindings.resolve(emptyMap())
        assertEquals(RemoteAction.PLAY_PAUSE, bindings[KeyEvent.KEYCODE_DPAD_CENTER])
        assertEquals(RemoteAction.SCRUB_BACK, bindings[KeyEvent.KEYCODE_DPAD_LEFT])
        assertEquals(RemoteAction.SUBTITLE_PANEL, bindings[KeyEvent.KEYCODE_DPAD_DOWN])
        assertEquals(RemoteAction.JUMP_BY_DIGIT, bindings[KeyEvent.KEYCODE_5])
        assertEquals(RemoteAction.NEXT_EPISODE, bindings[KeyEvent.KEYCODE_CHANNEL_UP])
        assertEquals(RemoteAction.NEXT_CHAPTER, bindings[KeyEvent.KEYCODE_MEDIA_NEXT])
        assertNull(bindings[KeyEvent.KEYCODE_MENU])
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
        var overrides = RemoteKeyBindings.withAction(emptyMap(), listOf(KeyEvent.KEYCODE_MENU), RemoteAction.AUDIO_PANEL)
        assertEquals(mapOf(KeyEvent.KEYCODE_MENU to "AUDIO_PANEL"), overrides)
        overrides = RemoteKeyBindings.withAction(overrides, listOf(KeyEvent.KEYCODE_CHANNEL_UP), RemoteAction.NONE)
        overrides = RemoteKeyBindings.withAction(overrides, listOf(KeyEvent.KEYCODE_MENU), RemoteAction.NONE)
        assertEquals(mapOf(KeyEvent.KEYCODE_CHANNEL_UP to "NONE"), overrides)
        assertNull(RemoteKeyBindings.resolve(overrides)[KeyEvent.KEYCODE_CHANNEL_UP])
        overrides = RemoteKeyBindings.withAction(overrides, listOf(KeyEvent.KEYCODE_CHANNEL_UP), RemoteAction.NEXT_EPISODE)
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
        assertEquals(overrides, RemoteKeyBindings.withAction(overrides, listOf(KeyEvent.KEYCODE_DPAD_LEFT), RemoteAction.NONE))
        assertFalse(RemoteAction.NONE in RemoteKeyBindings.actionsFor(KeyEvent.KEYCODE_DPAD_UP))
        // 文件里被改成无操作也不认
        val edited = mapOf(KeyEvent.KEYCODE_DPAD_UP to "NONE")
        assertEquals(RemoteAction.SHOW_CONTROLS, RemoteKeyBindings.resolve(edited)[KeyEvent.KEYCODE_DPAD_UP])
    }

    @Test
    fun 跳到几成只有数字键能选() {
        assertTrue(RemoteAction.JUMP_BY_DIGIT in RemoteKeyBindings.actionsFor(KeyEvent.KEYCODE_0))
        assertFalse(RemoteAction.JUMP_BY_DIGIT in RemoteKeyBindings.actionsFor(KeyEvent.KEYCODE_PROG_RED))
        val overrides = RemoteKeyBindings.withAction(emptyMap(), listOf(KeyEvent.KEYCODE_PROG_RED), RemoteAction.JUMP_BY_DIGIT)
        assertEquals(emptyMap<Int, String>(), overrides)
    }

    @Test
    fun 系统的键不能设置() {
        for (key in listOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_POWER)) {
            assertTrue(RemoteKeyBindings.isReserved(key))
            assertEquals(emptyMap<Int, String>(), RemoteKeyBindings.withAction(emptyMap(), listOf(key), RemoteAction.PLAY_PAUSE))
        }
        assertFalse(RemoteKeyBindings.isReserved(KeyEvent.KEYCODE_MENU))
    }

    @Test
    fun 认不出的操作名按默认() {
        val bindings = RemoteKeyBindings.resolve(
            mapOf(KeyEvent.KEYCODE_CHANNEL_UP to "REMOVED_ACTION", KeyEvent.KEYCODE_PROG_RED to "NEXT_AUDIO"),
        )
        assertEquals(RemoteAction.NEXT_EPISODE, bindings[KeyEvent.KEYCODE_CHANNEL_UP])
        assertEquals(RemoteAction.NEXT_AUDIO, bindings[KeyEvent.KEYCODE_PROG_RED])
    }
}
