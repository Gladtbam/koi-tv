package io.github.gladtbam.koi.core.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * 一项播放设置跟着谁：决定几台电视同步设置（sync 包）和导入设置文件（transfer 包）时换不换。
 * [section] 是同步时存在哪一组，存在服务器上，不能改名；不同步的为 null。
 */
internal enum class SettingScope(val section: String?) {
    /** 跟着人的习惯：同步，导入时也换上。 */
    PLAYBACK("playback"),
    SUBTITLES("subtitles"),
    REMOTE("remote"),

    /** 看这台电视的性能、网速、接的音响和在哪个房间：不同步，只有导入同型号电视的设置时才换。 */
    DEVICE(null),

    /** 每台电视自己决定：不同步，导入时也不换。 */
    THIS_TV(null),
    ;

    companion object {
        /**
         * [PlaybackSettings] 的每一项都要在这里，漏了测试会失败。归哪个范围拿不准时用 [DEVICE]；
         * 恢复默认时属于哪一组，照它在设置里的哪一页，为 null 的不恢复。
         */
        internal val OF_PLAYBACK_SETTINGS: Map<String, SettingPlace> = mapOf(
            "autoPlayNext" to SettingPlace(PLAYBACK, SettingsGroup.PLAYBACK),
            "skipSpecials" to SettingPlace(PLAYBACK, SettingsGroup.PLAYBACK),
            "autoPlayCollection" to SettingPlace(PLAYBACK, SettingsGroup.PLAYBACK),
            "suggestAfterPlay" to SettingPlace(PLAYBACK, SettingsGroup.PLAYBACK),
            "pauseInfo" to SettingPlace(PLAYBACK, SettingsGroup.PLAYBACK),
            "newEpisodeTitle" to SettingPlace(PLAYBACK, SettingsGroup.PLAYBACK),
            "playingClock" to SettingPlace(PLAYBACK, SettingsGroup.PLAYBACK),
            "loadingDisplay" to SettingPlace(PLAYBACK, SettingsGroup.PLAYBACK),
            "controlBar" to SettingPlace(PLAYBACK, SettingsGroup.PLAYBACK),
            "controlBarSeconds" to SettingPlace(PLAYBACK, SettingsGroup.PLAYBACK),
            "screenshotSubtitles" to SettingPlace(PLAYBACK, SettingsGroup.PLAYBACK),
            "headerClock" to SettingPlace(PLAYBACK, SettingsGroup.INTERFACE),
            "posterRatings" to SettingPlace(PLAYBACK, SettingsGroup.INTERFACE),
            // 音轨和字幕的语言各在一页，见 [reset]
            "languages" to SettingPlace(PLAYBACK, null),
            "skipPreferences" to SettingPlace(PLAYBACK, SettingsGroup.PLAYBACK),
            "recognizeOpenings" to SettingPlace(PLAYBACK, SettingsGroup.PLAYBACK),
            "seekSeconds" to SettingPlace(PLAYBACK, SettingsGroup.REMOTE),
            "fasterSeeking" to SettingPlace(PLAYBACK, SettingsGroup.REMOTE),
            "resumeRewindSeconds" to SettingPlace(PLAYBACK, SettingsGroup.PLAYBACK),
            "showMissingEpisodes" to SettingPlace(PLAYBACK, SettingsGroup.INTERFACE),
            "screensaver" to SettingPlace(PLAYBACK, SettingsGroup.INTERFACE),
            "secondarySubtitlePosition" to SettingPlace(SUBTITLES, SettingsGroup.SUBTITLES),
            "textSubtitleStyle" to SettingPlace(SUBTITLES, SettingsGroup.SUBTITLES),
            "subtitleLook" to SettingPlace(SUBTITLES, SettingsGroup.SUBTITLES),
            "subtitlesInBlackBar" to SettingPlace(SUBTITLES, SettingsGroup.SUBTITLES),
            "alignSubtitles" to SettingPlace(SUBTITLES, SettingsGroup.SUBTITLES),
            "subtitleKeywords" to SettingPlace(SUBTITLES, SettingsGroup.SUBTITLES),
            "remoteKeyBindings" to SettingPlace(REMOTE, SettingsGroup.REMOTE),
            "remoteLongPressBindings" to SettingPlace(REMOTE, SettingsGroup.REMOTE),
            // 网速
            "defaultQuality" to SettingPlace(DEVICE, SettingsGroup.PLAYBACK),
            "awayQuality" to SettingPlace(DEVICE, SettingsGroup.PLAYBACK),
            "lowerQualityOnSlowNetwork" to SettingPlace(DEVICE, SettingsGroup.PLAYBACK),
            // 屏幕
            "autoFrameRate" to SettingPlace(DEVICE, SettingsGroup.PLAYBACK),
            "matchResolution" to SettingPlace(DEVICE, SettingsGroup.PLAYBACK),
            "hdrVideo" to SettingPlace(DEVICE, SettingsGroup.PLAYBACK),
            "pictureBrightnessPercent" to SettingPlace(DEVICE, SettingsGroup.PLAYBACK),
            "nightSchedule" to SettingPlace(DEVICE, SettingsGroup.PLAYBACK),
            // 性能
            "bufferSize" to SettingPlace(DEVICE, SettingsGroup.PLAYBACK),
            "bufferToStorage" to SettingPlace(DEVICE, SettingsGroup.PLAYBACK),
            "subtitleResolution" to SettingPlace(DEVICE, SettingsGroup.SUBTITLES),
            // 试出来的结果，不是设置；要清除在“播放”里清除
            "slowSoftwareDecoding" to SettingPlace(DEVICE, null),
            // 音响和房间
            "audioPassthrough" to SettingPlace(DEVICE, SettingsGroup.AUDIO),
            "dolbyDigitalOutput" to SettingPlace(DEVICE, SettingsGroup.AUDIO),
            "pcmChannels" to SettingPlace(DEVICE, SettingsGroup.AUDIO),
            "fullDepthAudio" to SettingPlace(DEVICE, SettingsGroup.AUDIO),
            "leadingSilence" to SettingPlace(DEVICE, SettingsGroup.AUDIO),
            "audioDelayMillis" to SettingPlace(DEVICE, SettingsGroup.AUDIO),
            "audioDelayByOutput" to SettingPlace(DEVICE, SettingsGroup.AUDIO),
            "volumeLeveling" to SettingPlace(DEVICE, SettingsGroup.AUDIO),
            "nightMode" to SettingPlace(DEVICE, SettingsGroup.AUDIO),
            "dialogueBoost" to SettingPlace(DEVICE, SettingsGroup.AUDIO),
            "keySounds" to SettingPlace(DEVICE, SettingsGroup.INTERFACE),
            // 多半用在专门看片的盒子上，别的电视不一定想这样
            "resumeOnOpen" to SettingPlace(DEVICE, SettingsGroup.INTERFACE),
            // 关不关看设备快慢
            "animations" to SettingPlace(DEVICE, SettingsGroup.INTERFACE),
            "simpleInterface" to SettingPlace(DEVICE, SettingsGroup.INTERFACE),
            // 看坐得多远
            "strongFocus" to SettingPlace(DEVICE, SettingsGroup.INTERFACE),
            "backdropFollowsFocus" to SettingPlace(DEVICE, SettingsGroup.INTERFACE),
            "posterColors" to SettingPlace(DEVICE, SettingsGroup.INTERFACE),
            // 打开后局域网里的设备都能投，不能因为另一台电视打开了就跟着打开
            "castReceiver" to SettingPlace(THIS_TV, SettingsGroup.PLAYBACK),
            // 盘插在哪台电视上就是哪台的
            "bufferVolume" to SettingPlace(THIS_TV, SettingsGroup.PLAYBACK),
            // 各台电视裁掉的不一样多，同型号的盒子也可能接着不同的电视
            "screenMarginPercent" to SettingPlace(THIS_TV, SettingsGroup.INTERFACE),
        )

        /** 同步的几组和里面的字段。 */
        val SYNCED_PLAYBACK_SETTINGS: Map<String, Set<String>> = OF_PLAYBACK_SETTINGS.entries
            .mapNotNull { (field, place) -> place.scope.section?.let { it to field } }
            .groupBy({ it.first }, { it.second })
            .mapValues { it.value.toSet() }
    }
}

/** 一项设置归哪个范围，恢复默认时属于哪一组。 */
internal class SettingPlace(val scope: SettingScope, val resetGroup: SettingsGroup?)

/**
 * 从别的电视导入的设置 [imported] 换到这台上：不该换的几项留着这台自己的，[sameModel] 是型号相同。
 * [known] 是导出的那个版本有的设置，写法见 [fieldPaths]，以后加的它没有，也留着这台自己的。
 */
internal fun PlaybackSettings.importing(
    imported: PlaybackSettings,
    sameModel: Boolean,
    known: Set<String> = emptySet(),
): PlaybackSettings {
    val serializer = PlaybackSettings.serializer()
    val kept = SettingScope.OF_PLAYBACK_SETTINGS
        .filterValues { it.scope == SettingScope.THIS_TV || (it.scope == SettingScope.DEVICE && !sameModel) }.keys
    val all = serializer.descriptor.fieldPaths()
    val newParts = all.filter { '.' in it }.toSet() - PARTS_IN_OLD_FILES
    val missing = when {
        known.any { '.' in it } -> all - known
        // 更旧的版本什么都没记，里面没有的大项不知道是没改过还是那时还没有，都换
        known.isEmpty() -> newParts
        else -> all.filter { '.' !in it && it !in known }.toSet() + newParts
    }
    val fields = AllFields.encodeToJsonElement(serializer, keepMissing(serializer, this, imported, missing)).jsonObject
    val own = AllFields.encodeToJsonElement(serializer, this).jsonObject.filterKeys { it in kept }
    return AllFields.decodeFromJsonElement(serializer, JsonObject(fields + own))
}

/**
 * v0.34 以前导出的文件只记着有哪些大项，分不出是哪一版的：大项里只有这些小项肯定都有，不在这里的当作那时还没有。
 * 不要往里加：v0.35 起导出的文件自己写明有哪些小项。
 */
private val PARTS_IN_OLD_FILES = setOf(
    "textSubtitleStyle.size",
    "textSubtitleStyle.margin",
    "textSubtitleStyle.edge",
    "textSubtitleStyle.color",
    "textSubtitleStyle.font",
    "textSubtitleStyle.bold",
    "subtitleLook.assSizePercent",
    "subtitleLook.brightnessPercent",
    "screensaver.slideSeconds",
    "screensaver.showTitle",
    "screensaver.showClock",
    "nightSchedule.enabled",
    "nightSchedule.startHour",
    "nightSchedule.endHour",
    "nightSchedule.brightnessPercent",
    "nightSchedule.nightMode",
    "audioPassthrough.mode",
    "audioPassthrough.ac3",
    "audioPassthrough.eAc3",
    "audioPassthrough.dts",
    "audioPassthrough.dtsHd",
    "audioPassthrough.trueHd",
    "languages.audio",
    "languages.subtitle",
    "languages.hideOtherSubtitles",
    "languages.understood",
    "skipPreferences.intro",
    "skipPreferences.outro",
    "skipPreferences.preview",
    "seekSeconds.back",
    "seekSeconds.forward",
    "seekSeconds.step",
)
