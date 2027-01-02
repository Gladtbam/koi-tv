package io.github.gladtbam.koi.core.data.sync

import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.SettingScope
import io.github.gladtbam.koi.core.data.StoredJson
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.fonts.SubtitleFontStyle
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.core.model.ThemeSwitching
import io.github.gladtbam.koi.core.model.TitleDisplay
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/** 一个账号现在用着的设置。[playback] 里哪几项会同步见 [SettingScope]。 */
internal data class SyncedSettings(
    val playback: PlaybackSettings = PlaybackSettings(),
    val home: HomeLayout = HomeLayout(),
    val fonts: SubstituteRules = SubstituteRules(),
    val theme: String = "",
    val themeSwitching: ThemeSwitching = ThemeSwitching(),
    val posterSize: PosterSize = PosterSize.MEDIUM,
    val titleDisplay: TitleDisplay = TitleDisplay.TRANSLATED,
)

/**
 * 会同步的设置和 JSON 之间的换算。JSON 分成几组，存到服务器上时一组一个键；每一项都写，和默认值一样的也写，
 * 别的电视才知道要改回默认。
 *
 * 以后只能加字段，不能改已有字段的意思：旧版本照样会读写这几组。真要改时换一个新的名字。
 */
internal class SyncedSettingsCodec(
    private val isKnownTheme: (String) -> Boolean,
    private val isKnownThemeMode: (String) -> Boolean,
) {

    /** 全是默认值的一份，合并时用来补上旧版本没写的字段。 */
    val defaults: JsonObject = encode(SyncedSettings())

    fun encode(settings: SyncedSettings): JsonObject {
        val languages = settings.playback.languages
        val controlBar = settings.playback.controlBar
        // 集合按固定的顺序写，内容一样时比出来就一样
        val sorted = settings.playback.copy(
            languages = languages.copy(understood = languages.understood.toSortedSet()),
            controlBar = controlBar.copy(tucked = controlBar.tucked.toSortedSet()),
        )
        val playback = SyncJson.encodeToJsonElement(PlaybackSettings.serializer(), sorted).jsonObject
        val sections = PLAYBACK_SECTIONS.mapValues { (_, fields) -> JsonObject(playback.filterKeys { it in fields }) }
        return JsonObject(
            sections + mapOf(
                HOME to encodeHome(settings.home),
                FONTS to encodeFonts(settings.fonts),
                APPEARANCE to encodeAppearance(settings),
            ),
        )
    }

    /**
     * 把 [content] 里有的几项换到 [onto] 上。一项一项地换：没有的、读不懂的（别的版本写的，或者坏了）留着 [onto] 的，
     * 不影响其他项。
     */
    fun decode(content: JsonObject, onto: SyncedSettings): SyncedSettings {
        val appearance = content[APPEARANCE] as? JsonObject
        return SyncedSettings(
            playback = decodePlayback(content, onto.playback),
            home = (content[HOME] as? JsonObject)?.let { decodeHome(it, onto.home) } ?: onto.home,
            fonts = (content[FONTS] as? JsonObject)?.let { decodeFonts(it, onto.fonts) } ?: onto.fonts,
            theme = appearance?.get(THEME).text()?.takeIf(isKnownTheme) ?: onto.theme,
            themeSwitching = appearance?.let { decodeThemeSwitching(it, onto.themeSwitching) } ?: onto.themeSwitching,
            posterSize = appearance?.get(POSTER_SIZE).text()?.let { name ->
                PosterSize.entries.firstOrNull { it.name == name }
            } ?: onto.posterSize,
            titleDisplay = appearance?.get(TITLE_DISPLAY).text()?.let { name ->
                TitleDisplay.entries.firstOrNull { it.name == name }
            } ?: onto.titleDisplay,
        )
    }

    private fun decodePlayback(content: JsonObject, onto: PlaybackSettings): PlaybackSettings {
        val changes = PLAYBACK_SECTIONS.entries.fold(emptyMap<String, JsonElement>()) { all, (section, fields) ->
            all + (content[section] as? JsonObject).orEmpty().filterKeys { it in fields }
        }
        return decodeFields(PlaybackSettings.serializer(), onto, changes).coerced()
    }

    /** 自己加的行按键存成一张表：两台电视各加一行时两行都在，这个版本读不懂的行也留得下来。 */
    private fun encodeHome(layout: HomeLayout): JsonObject {
        val sorted = layout.copy(
            hiddenRows = layout.hiddenRows.toSortedSet(),
            hiddenLibraries = layout.hiddenLibraries.toSortedSet(),
            hiddenSidebar = layout.hiddenSidebar.toSortedSet(),
            landscapeRows = layout.landscapeRows.toSortedSet(),
            screensaverExcluded = layout.screensaverExcluded.toSortedSet(),
        )
        val rows = layout.customRows.associate { it.key to encodeRow(it) }
        return JsonObject(
            SyncJson.encodeToJsonElement(HomeLayout.serializer(), sorted).jsonObject +
                (CUSTOM_ROWS to JsonObject(rows)),
        )
    }

    private fun encodeRow(row: CustomHomeRow): JsonElement {
        val written = SyncJson.encodeToJsonElement(CustomHomeRow.serializer(), row)
        // 旧版本读不懂的多包一层，它就不会当成别的一行
        return if (row.isPlain) written else JsonObject(mapOf(NEWER_ROW to written))
    }

    /** 键对不上的不要：是别的版本写的、有这个版本不认识的内容，显示出来也不对，还删不掉。 */
    private fun decodeRow(key: String, row: JsonElement): CustomHomeRow? =
        decodeOrNull(CustomHomeRow.serializer(), (row as? JsonObject)?.get(NEWER_ROW) ?: row)?.takeIf { it.key == key }

    /**
     * 把 [content] 里自己加的行换成这个版本的写法，读不懂的不动。行是一整项一起比的，旧版本记下的少几个字段，
     * 不换的话每一行都像是这台电视刚改过，会盖掉别的电视上改的名字，删掉的行也会回来。
     */
    fun rewriteRows(content: JsonObject): JsonObject {
        val home = content[HOME] as? JsonObject ?: return content
        val rows = home[CUSTOM_ROWS] as? JsonObject ?: return content
        val rewritten = rows.mapValues { (key, row) -> decodeRow(key, row)?.let(::encodeRow) ?: row }
        return JsonObject(content + (HOME to JsonObject(home + (CUSTOM_ROWS to JsonObject(rewritten)))))
    }

    /**
     * 补上默认值跟着别的字段走的：HDR 画面的字幕亮度，没有另外调过时和平时的一样。旧版本写的里面没有它，
     * 要在用 [defaults] 补缺的字段之前做，不然补成 100%，看上去就像有人改过。
     */
    fun fillDerived(content: JsonObject): JsonObject {
        val section = SettingScope.SUBTITLES.section ?: return content
        val subtitles = content[section] as? JsonObject ?: return content
        val look = subtitles[SUBTITLE_LOOK] as? JsonObject ?: return content
        val brightness = look[SubtitleLook::brightnessPercent.name]
        val hdr = SubtitleLook::hdrBrightnessPercent.name
        if (brightness == null || hdr in look) return content
        val filled = JsonObject(look + (hdr to brightness))
        return JsonObject(content + (section to JsonObject(subtitles + (SUBTITLE_LOOK to filled))))
    }

    private fun decodeHome(content: JsonObject, onto: HomeLayout): HomeLayout {
        val rows = (content[CUSTOM_ROWS] as? JsonObject)?.mapNotNull { (key, row) -> decodeRow(key, row) }
        return decodeFields(HomeLayout.serializer(), onto, content - CUSTOM_ROWS).copy(
            customRows = rows ?: onto.customRows,
        ).coerced()
    }

    private fun encodeFonts(rules: SubstituteRules) = JsonObject(
        mapOf(
            FONT_STYLES to rules.styles.mapKeys { (style, _) -> style.name }.toJson(),
            FONT_NAMES to rules.fonts.toJson(),
        ),
    )

    private fun decodeFonts(content: JsonObject, onto: SubstituteRules) = SubstituteRules(
        styles = content[FONT_STYLES].texts()?.mapNotNull { (name, family) ->
            SubtitleFontStyle.entries.firstOrNull { it.name == name }?.let { it to family }
        }?.toMap() ?: onto.styles,
        fonts = content[FONT_NAMES].texts() ?: onto.fonts,
    )

    private fun encodeAppearance(settings: SyncedSettings) = JsonObject(
        mapOf(
            THEME to JsonPrimitive(settings.theme),
            THEME_MODE to JsonPrimitive(settings.themeSwitching.mode),
            LIGHT_THEME to JsonPrimitive(settings.themeSwitching.light),
            DARK_THEME to JsonPrimitive(settings.themeSwitching.dark),
            DAY_START to JsonPrimitive(settings.themeSwitching.dayStartHour),
            DAY_END to JsonPrimitive(settings.themeSwitching.dayEndHour),
            POSTER_SIZE to JsonPrimitive(settings.posterSize.name),
            TITLE_DISPLAY to JsonPrimitive(settings.titleDisplay.name),
        ),
    )

    private fun decodeThemeSwitching(appearance: JsonObject, onto: ThemeSwitching) = ThemeSwitching(
        mode = appearance[THEME_MODE].text()?.takeIf(isKnownThemeMode) ?: onto.mode,
        // 空的是没单独选过
        light = appearance[LIGHT_THEME].text()?.takeIf { it.isEmpty() || isKnownTheme(it) } ?: onto.light,
        dark = appearance[DARK_THEME].text()?.takeIf { it.isEmpty() || isKnownTheme(it) } ?: onto.dark,
        dayStartHour = appearance[DAY_START].hour() ?: onto.dayStartHour,
        dayEndHour = appearance[DAY_END].hour() ?: onto.dayEndHour,
    )

    /** 把 [onto] 的几个字段换成 [changes]，读不懂的字段不换。一个字段里有几个小项的，只是读不懂的那几个小项不换。 */
    private fun <T> decodeFields(serializer: KSerializer<T>, onto: T, changes: Map<String, JsonElement>): T {
        var fields = SyncJson.encodeToJsonElement(serializer, onto).jsonObject
        decodeOrNull(serializer, JsonObject(fields + changes))?.let { return it }
        var result = onto
        fun tryPut(key: String, value: JsonElement): Boolean {
            val next = JsonObject(fields + (key to value))
            result = decodeOrNull(serializer, next) ?: return false
            fields = next
            return true
        }
        val defaults = SyncJson.encodeToJsonElement(serializer, SyncJson.decodeFromString(serializer, "{}")).jsonObject
        for ((key, value) in changes) {
            // 默认是空的，是映射表，整张换，见 [SettingsMerge]
            if (tryPut(key, value) || value !is JsonObject || (defaults[key] as? JsonObject).isNullOrEmpty()) continue
            for (part in value) tryPut(key, JsonObject(fields.getValue(key).jsonObject + part.toPair()))
        }
        return result
    }

    private fun <T> decodeOrNull(serializer: DeserializationStrategy<T>, element: JsonElement): T? = try {
        SyncJson.decodeFromJsonElement(serializer, element)
    } catch (_: IllegalArgumentException) {
        // SerializationException 也是它的子类
        null
    }

    private fun Map<String, String>.toJson() = JsonObject(mapValues { JsonPrimitive(it.value) })

    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonElement?.hour(): Int? = (this as? JsonPrimitive)?.intOrNull?.takeIf { it in 1..23 }

    /** 一张键和值都是文字的表，不是文字的项跳过。 */
    private fun JsonElement?.texts(): Map<String, String>? =
        (this as? JsonObject)?.mapNotNull { (key, value) -> value.text()?.let { key to it } }?.toMap()

    companion object {
        private val PLAYBACK_SECTIONS = SettingScope.SYNCED_PLAYBACK_SETTINGS

        /** 首页布局。只有它本来就按账号分，其他几组是整台电视共用的。 */
        const val HOME = "home"
        private const val FONTS = "fonts"
        private const val APPEARANCE = "appearance"

        val SECTIONS: Set<String> = PLAYBACK_SECTIONS.keys + setOf(HOME, FONTS, APPEARANCE)

        /** 名字是最早只有带筛选的行时起的。 */
        private const val NEWER_ROW = "filtered"
        private const val CUSTOM_ROWS = "customRows"
        private val SUBTITLE_LOOK = PlaybackSettings::subtitleLook.name
        private const val FONT_STYLES = "styles"
        private const val FONT_NAMES = "fonts"
        private const val THEME = "theme"
        private const val THEME_MODE = "themeMode"
        private const val LIGHT_THEME = "lightTheme"
        private const val DARK_THEME = "darkTheme"
        private const val DAY_START = "dayStartHour"
        private const val DAY_END = "dayEndHour"
        private const val POSTER_SIZE = "posterSize"
        private const val TITLE_DISPLAY = "titleDisplay"

        /** 不认识的选项不能当成默认值：要留着电视上的，见 [decode]。 */
        private val SyncJson = Json(StoredJson) {
            encodeDefaults = true
            coerceInputValues = false
        }
    }
}
