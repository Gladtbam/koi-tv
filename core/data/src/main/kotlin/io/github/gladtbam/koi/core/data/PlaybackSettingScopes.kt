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
        /** [PlaybackSettings] 的每一项都要在这里，漏了测试会失败。拿不准时归到 [DEVICE]。 */
        val OF_PLAYBACK_SETTINGS: Map<String, SettingScope> = mapOf(
            "autoPlayNext" to PLAYBACK,
            "skipSpecials" to PLAYBACK,
            "autoPlayCollection" to PLAYBACK,
            "suggestAfterPlay" to PLAYBACK,
            "pauseInfo" to PLAYBACK,
            "newEpisodeTitle" to PLAYBACK,
            "playingClock" to PLAYBACK,
            "loadingDisplay" to PLAYBACK,
            "controlBar" to PLAYBACK,
            "controlBarSeconds" to PLAYBACK,
            "screenshotSubtitles" to PLAYBACK,
            "headerClock" to PLAYBACK,
            "posterRatings" to PLAYBACK,
            "languages" to PLAYBACK,
            "skipPreferences" to PLAYBACK,
            "recognizeOpenings" to PLAYBACK,
            "seekSeconds" to PLAYBACK,
            "fasterSeeking" to PLAYBACK,
            "resumeRewindSeconds" to PLAYBACK,
            "showMissingEpisodes" to PLAYBACK,
            "screensaver" to PLAYBACK,
            "secondarySubtitlePosition" to SUBTITLES,
            "textSubtitleStyle" to SUBTITLES,
            "subtitleLook" to SUBTITLES,
            "subtitlesInBlackBar" to SUBTITLES,
            "alignSubtitles" to SUBTITLES,
            "subtitleKeywords" to SUBTITLES,
            "remoteKeyBindings" to REMOTE,
            "remoteLongPressBindings" to REMOTE,
            // 网速
            "defaultQuality" to DEVICE,
            "awayQuality" to DEVICE,
            "lowerQualityOnSlowNetwork" to DEVICE,
            // 屏幕
            "autoFrameRate" to DEVICE,
            "matchResolution" to DEVICE,
            "hdrVideo" to DEVICE,
            "pictureBrightnessPercent" to DEVICE,
            "nightSchedule" to DEVICE,
            // 性能
            "bufferSize" to DEVICE,
            "bufferToStorage" to DEVICE,
            "subtitleResolution" to DEVICE,
            "slowSoftwareDecoding" to DEVICE,
            // 音响和房间
            "audioPassthrough" to DEVICE,
            "dolbyDigitalOutput" to DEVICE,
            "pcmChannels" to DEVICE,
            "fullDepthAudio" to DEVICE,
            "leadingSilence" to DEVICE,
            "audioDelayMillis" to DEVICE,
            "audioDelayByOutput" to DEVICE,
            "volumeLeveling" to DEVICE,
            "nightMode" to DEVICE,
            "dialogueBoost" to DEVICE,
            "keySounds" to DEVICE,
            // 多半用在专门看片的盒子上，别的电视不一定想这样
            "resumeOnOpen" to DEVICE,
            // 关不关看设备快慢
            "animations" to DEVICE,
            "simpleInterface" to DEVICE,
            // 看坐得多远
            "strongFocus" to DEVICE,
            "backdropFollowsFocus" to DEVICE,
            "posterColors" to DEVICE,
            // 打开后局域网里的设备都能投，不能因为另一台电视打开了就跟着打开
            "castReceiver" to THIS_TV,
            // 盘插在哪台电视上就是哪台的
            "bufferVolume" to THIS_TV,
            // 各台电视裁掉的不一样多，同型号的盒子也可能接着不同的电视
            "screenMarginPercent" to THIS_TV,
        )

        /** 同步的几组和里面的字段。 */
        val SYNCED_PLAYBACK_SETTINGS: Map<String, Set<String>> = OF_PLAYBACK_SETTINGS.entries
            .mapNotNull { (field, scope) -> scope.section?.let { it to field } }
            .groupBy({ it.first }, { it.second })
            .mapValues { it.value.toSet() }
    }
}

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
        .filterValues { it == SettingScope.THIS_TV || (it == SettingScope.DEVICE && !sameModel) }.keys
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
