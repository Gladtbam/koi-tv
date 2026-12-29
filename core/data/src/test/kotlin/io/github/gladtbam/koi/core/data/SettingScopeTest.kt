package io.github.gladtbam.koi.core.data

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 加了新的播放设置时这里会失败，要做两件事：在 [SettingScope] 里定好它跟着谁，在 [changed] 里给它一个和默认不同的值。
 */
@OptIn(ExperimentalSerializationApi::class)
class SettingScopeTest {

    private val changed = CHANGED_PLAYBACK_SETTINGS

    private val names = PlaybackSettings.serializer().descriptor.elementNames.toSet()

    private val json = Json { encodeDefaults = true }

    private fun fields(settings: PlaybackSettings): JsonObject =
        json.encodeToJsonElement(PlaybackSettings.serializer(), settings).jsonObject

    @Test
    fun `每一项播放设置都定了跟着谁`() {
        assertEquals(names, SettingScope.OF_PLAYBACK_SETTINGS.keys)
        // 存在服务器上的名字
        assertEquals(setOf("playback", "subtitles", "remote"), SettingScope.SYNCED_PLAYBACK_SETTINGS.keys)
        assertEquals(
            names.filter { SettingScope.OF_PLAYBACK_SETTINGS[it]?.section != null }.toSet(),
            SettingScope.SYNCED_PLAYBACK_SETTINGS.values.flatten().toSet(),
        )
    }

    @Test
    fun `样例里每一项都改过`() {
        val defaults = fields(PlaybackSettings())
        for ((name, value) in fields(changed)) assertNotEquals(name, defaults[name], value)
    }

    @Test
    fun `导入别的型号的设置时，看设备的都留着自己的`() {
        val defaults = fields(PlaybackSettings())
        for ((name, value) in fields(PlaybackSettings().importing(changed, sameModel = false))) {
            val followsPerson = SettingScope.OF_PLAYBACK_SETTINGS.getValue(name).section != null
            assertEquals(name, if (followsPerson) fields(changed)[name] else defaults[name], value)
        }
    }

    @Test
    fun `导入同型号的设置时，只有接收投屏留着自己的`() {
        assertEquals(changed.copy(castReceiver = false), PlaybackSettings().importing(changed, sameModel = true))
        assertEquals(PlaybackSettings(castReceiver = true), changed.importing(PlaybackSettings(), sameModel = true))
    }
}
