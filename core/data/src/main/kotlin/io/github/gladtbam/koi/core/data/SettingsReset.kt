package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.data.boot.StartOnBoot
import io.github.gladtbam.koi.core.data.transfer.ThemeStore
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.TitleDisplay
import io.github.gladtbam.koi.core.model.UiScale
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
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

/** [PlaybackSettings] 的每一项属于哪一组，照它在设置里的哪一页；为 null 的不恢复。每一项都要在这里，漏了测试会失败。 */
internal val GROUP_OF_PLAYBACK_SETTINGS: Map<String, SettingsGroup?> = mapOf(
    "showMissingEpisodes" to SettingsGroup.INTERFACE,
    "resumeOnOpen" to SettingsGroup.INTERFACE,
    "screensaver" to SettingsGroup.INTERFACE,
    "animations" to SettingsGroup.INTERFACE,
    "simpleInterface" to SettingsGroup.INTERFACE,
    "strongFocus" to SettingsGroup.INTERFACE,
    "headerClock" to SettingsGroup.INTERFACE,
    "backdropFollowsFocus" to SettingsGroup.INTERFACE,
    "posterColors" to SettingsGroup.INTERFACE,
    "posterRatings" to SettingsGroup.INTERFACE,
    "screenMarginPercent" to SettingsGroup.INTERFACE,
    "keySounds" to SettingsGroup.INTERFACE,
    "autoFrameRate" to SettingsGroup.PLAYBACK,
    "matchResolution" to SettingsGroup.PLAYBACK,
    "autoPlayNext" to SettingsGroup.PLAYBACK,
    "skipSpecials" to SettingsGroup.PLAYBACK,
    "autoPlayCollection" to SettingsGroup.PLAYBACK,
    "suggestAfterPlay" to SettingsGroup.PLAYBACK,
    "skipPreferences" to SettingsGroup.PLAYBACK,
    "recognizeOpenings" to SettingsGroup.PLAYBACK,
    "resumeRewindSeconds" to SettingsGroup.PLAYBACK,
    "pauseInfo" to SettingsGroup.PLAYBACK,
    "newEpisodeTitle" to SettingsGroup.PLAYBACK,
    "playingClock" to SettingsGroup.PLAYBACK,
    "loadingDisplay" to SettingsGroup.PLAYBACK,
    "controlBar" to SettingsGroup.PLAYBACK,
    "controlBarSeconds" to SettingsGroup.PLAYBACK,
    "screenshotSubtitles" to SettingsGroup.PLAYBACK,
    "defaultQuality" to SettingsGroup.PLAYBACK,
    "awayQuality" to SettingsGroup.PLAYBACK,
    "lowerQualityOnSlowNetwork" to SettingsGroup.PLAYBACK,
    "bufferSize" to SettingsGroup.PLAYBACK,
    "bufferToStorage" to SettingsGroup.PLAYBACK,
    "bufferVolume" to SettingsGroup.PLAYBACK,
    "hdrVideo" to SettingsGroup.PLAYBACK,
    "castReceiver" to SettingsGroup.PLAYBACK,
    "pictureBrightnessPercent" to SettingsGroup.PLAYBACK,
    "nightSchedule" to SettingsGroup.PLAYBACK,
    "audioPassthrough" to SettingsGroup.AUDIO,
    "dolbyDigitalOutput" to SettingsGroup.AUDIO,
    "pcmChannels" to SettingsGroup.AUDIO,
    "fullDepthAudio" to SettingsGroup.AUDIO,
    "leadingSilence" to SettingsGroup.AUDIO,
    "dialogueBoost" to SettingsGroup.AUDIO,
    "volumeLeveling" to SettingsGroup.AUDIO,
    "nightMode" to SettingsGroup.AUDIO,
    "audioDelayMillis" to SettingsGroup.AUDIO,
    "audioDelayByOutput" to SettingsGroup.AUDIO,
    "subtitlesInBlackBar" to SettingsGroup.SUBTITLES,
    "alignSubtitles" to SettingsGroup.SUBTITLES,
    "subtitleKeywords" to SettingsGroup.SUBTITLES,
    "secondarySubtitlePosition" to SettingsGroup.SUBTITLES,
    "subtitleResolution" to SettingsGroup.SUBTITLES,
    "textSubtitleStyle" to SettingsGroup.SUBTITLES,
    "subtitleLook" to SettingsGroup.SUBTITLES,
    "remoteKeyBindings" to SettingsGroup.REMOTE,
    "remoteLongPressBindings" to SettingsGroup.REMOTE,
    "seekSeconds" to SettingsGroup.REMOTE,
    "fasterSeeking" to SettingsGroup.REMOTE,
    // 音轨和字幕的语言各在一页，见 [reset]
    "languages" to null,
    // 试出来的结果，不是设置；要清除在“播放”里清除
    "slowSoftwareDecoding" to null,
)

internal fun PlaybackSettings.reset(groups: Set<SettingsGroup>): PlaybackSettings {
    val defaults = PlaybackSettings()
    val reset = ResetJson.encodeToJsonElement(PlaybackSettings.serializer(), defaults).jsonObject
        .filterKeys { field -> GROUP_OF_PLAYBACK_SETTINGS[field].let { it != null && it in groups } }
    val own = ResetJson.encodeToJsonElement(PlaybackSettings.serializer(), this).jsonObject
    val audioLanguages = if (SettingsGroup.AUDIO in groups) defaults.languages else languages
    val subtitleLanguages = if (SettingsGroup.SUBTITLES in groups) defaults.languages else languages
    return ResetJson.decodeFromJsonElement(PlaybackSettings.serializer(), JsonObject(own + reset))
        .copy(languages = subtitleLanguages.copy(audio = audioLanguages.audio))
}

private val ResetJson = Json(StoredJson) { encodeDefaults = true }
