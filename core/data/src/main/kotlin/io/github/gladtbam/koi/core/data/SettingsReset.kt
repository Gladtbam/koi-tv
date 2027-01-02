package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.data.boot.StartOnBoot
import io.github.gladtbam.koi.core.data.transfer.ThemeStore
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.TitleDisplay
import io.github.gladtbam.koi.core.model.UiScale
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** 能一起恢复默认的一组设置，和设置页的分类对应。 */
enum class SettingsGroup { INTERFACE, PLAYBACK, AUDIO, SUBTITLES, REMOTE }

/**
 * 把设置恢复默认。账号、服务器地址、PIN、界面语言、导入的字体、自己加到首页的行、按剧记住的选择和观看记录都不动，
 * 这些要么不是设置，要么恢复了反而麻烦。
 */
class SettingsReset @Inject constructor(
    private val sessions: SessionRepository,
    private val playbackSettings: PlaybackSettingsRepository,
    private val homeLayouts: HomeLayoutRepository,
    private val fontRules: FontRulesRepository,
    private val theme: ThemeStore,
    private val posterSize: PosterSizeSetting,
    private val uiScale: UiScaleSetting,
    private val titleDisplay: TitleDisplaySetting,
    private val startOnBoot: StartOnBoot,
) {
    suspend fun reset(groups: Set<SettingsGroup>) {
        playbackSettings.update { it.reset(groups) }
        if (SettingsGroup.SUBTITLES in groups) fontRules.replace(SubstituteRules())
        if (SettingsGroup.INTERFACE in groups) {
            // 首页布局每个账号各有各的，只改正在用的这个
            sessions.activeSession.first()?.let { session ->
                homeLayouts.update(session.key) { it.reset().copy(screensaverExcluded = emptySet()) }
            }
            startOnBoot.set(false)
            posterSize.set(PosterSize.MEDIUM)
            titleDisplay.set(TitleDisplay.TRANSLATED)
            theme.reset()
            uiScale.set(UiScale.STANDARD)
        }
    }
}

internal fun PlaybackSettings.reset(groups: Set<SettingsGroup>): PlaybackSettings {
    val defaults = PlaybackSettings()
    val reset = AllFields.encodeToJsonElement(PlaybackSettings.serializer(), defaults).jsonObject
        .filterKeys { field -> SettingScope.OF_PLAYBACK_SETTINGS[field]?.resetGroup.let { it != null && it in groups } }
    val own = AllFields.encodeToJsonElement(PlaybackSettings.serializer(), this).jsonObject
    val audioLanguages = if (SettingsGroup.AUDIO in groups) defaults.languages else languages
    val subtitleLanguages = if (SettingsGroup.SUBTITLES in groups) defaults.languages else languages
    return AllFields.decodeFromJsonElement(PlaybackSettings.serializer(), JsonObject(own + reset))
        .copy(languages = subtitleLanguages.copy(audio = audioLanguages.audio))
}
