package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.data.SettingScope.THIS_TV
import io.github.gladtbam.koi.core.model.SubtitleLook
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 加了新的播放设置时这里会失败，要做两件事：在 [SettingScope] 里定好它跟着谁，在 [changed] 里给它一个和默认不同的值。
 * 在一项里加小项（比如字幕样式里的）时，只用做后一件。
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
            names.filter { SettingScope.OF_PLAYBACK_SETTINGS[it]?.scope?.section != null }.toSet(),
            SettingScope.SYNCED_PLAYBACK_SETTINGS.values.flatten().toSet(),
        )
    }

    @Test
    fun `样例里每一项都改过`() {
        val defaults = fields(PlaybackSettings())
        for (path in paths) assertNotEquals(path, defaults.at(path), fields(changed).at(path))
    }

    private val paths = PlaybackSettings.serializer().descriptor.fieldPaths()

    /** [path] 说的那一项，写法见 [fieldPaths]。 */
    private fun JsonObject.at(path: String): JsonElement? =
        path.split('.').fold<String, JsonElement?>(this) { at, name -> (at as? JsonObject)?.get(name) }

    @Test
    fun `导出的版本还没有的，留着这台电视自己的，其余的照样换`() {
        assertTrue("subtitleLook.hdrBrightnessPercent" in paths)
        val defaults = fields(PlaybackSettings())
        for (path in paths) {
            val known = paths.filterNot { it == path || it.startsWith("$path.") }.toSet()
            val imported = fields(changed.importing(PlaybackSettings(), sameModel = true, known = known))
            assertEquals(path, fields(changed).at(path), imported.at(path))
            for (other in known.filterNot { path.startsWith("$it.") }) {
                if (SettingScope.OF_PLAYBACK_SETTINGS.getValue(other.substringBefore('.')).scope == THIS_TV) continue
                assertEquals("没有 $path 时的 $other", defaults.at(other), imported.at(other))
            }
        }
    }

    @Test
    fun `HDR 画面的字幕亮度：这台电视没有另外调过时，跟着导入的平时的亮度`() {
        fun look(brightness: Int, hdr: Int = brightness) =
            PlaybackSettings(subtitleLook = SubtitleLook(brightnessPercent = brightness, hdrBrightnessPercent = hdr))
        // v0.31 到 v0.34 导出的只记着大项，更旧的什么都没记
        for (known in listOf(SettingScope.OF_PLAYBACK_SETTINGS.keys, emptySet())) {
            assertEquals(look(60), look(100).importing(look(60), sameModel = true, known = known))
            assertEquals(look(60), look(80).importing(look(60), sameModel = true, known = known))
            assertEquals(look(60, hdr = 30), look(80, hdr = 30).importing(look(60), sameModel = true, known = known))
        }
        assertEquals(look(60), look(80, hdr = 30).importing(look(60), sameModel = true, known = paths))
    }

    @Test
    fun `导入别的型号的设置时，看设备的都留着自己的`() {
        val defaults = fields(PlaybackSettings())
        for ((name, value) in fields(PlaybackSettings().importing(changed, sameModel = false))) {
            val followsPerson = SettingScope.OF_PLAYBACK_SETTINGS.getValue(name).scope.section != null
            assertEquals(name, if (followsPerson) fields(changed)[name] else defaults[name], value)
        }
    }

    @Test
    fun `导入同型号的设置时，只有接收投屏、选的 U 盘和界面边距留着自己的`() {
        assertEquals(
            changed.copy(
                castReceiver = false,
                bufferVolume = null,
                screenMarginPercent = PlaybackSettings().screenMarginPercent,
            ),
            PlaybackSettings().importing(changed, sameModel = true, known = paths),
        )
        assertEquals(
            PlaybackSettings(
                castReceiver = true,
                bufferVolume = changed.bufferVolume,
                screenMarginPercent = changed.screenMarginPercent,
            ),
            changed.importing(PlaybackSettings(), sameModel = true, known = paths),
        )
    }
}
