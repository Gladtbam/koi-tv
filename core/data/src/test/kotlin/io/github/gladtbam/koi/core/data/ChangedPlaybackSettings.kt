package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.AudioPassthrough
import io.github.gladtbam.koi.core.model.BufferSize
import io.github.gladtbam.koi.core.model.BufferVolume
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.HdrVideoMode
import io.github.gladtbam.koi.core.model.LeadingSilence
import io.github.gladtbam.koi.core.model.NightSchedule
import io.github.gladtbam.koi.core.model.PcmChannels
import io.github.gladtbam.koi.core.model.PlayingClock
import io.github.gladtbam.koi.core.model.SecondarySubtitlePosition
import io.github.gladtbam.koi.core.model.SeekSeconds
import io.github.gladtbam.koi.core.model.SkipMode
import io.github.gladtbam.koi.core.model.SkipPreferences
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.core.model.SubtitleResolution
import io.github.gladtbam.koi.core.model.TextSubtitleSize
import io.github.gladtbam.koi.core.model.TextSubtitleStyle

/** 每一项都和默认值不同的播放设置。 */
internal val CHANGED_PLAYBACK_SETTINGS = PlaybackSettings(
    autoFrameRate = false,
    matchResolution = true,
    defaultQuality = StreamQuality.entries.last(),
    awayQuality = StreamQuality.entries.last(),
    lowerQualityOnSlowNetwork = false,
    bufferSize = BufferSize.MAX,
    bufferToStorage = true,
    bufferVolume = BufferVolume("3B36-190C", "U 盘"),
    secondarySubtitlePosition = SecondarySubtitlePosition.entries.last { it != SecondarySubtitlePosition.AVOID },
    textSubtitleStyle = TextSubtitleStyle(size = TextSubtitleSize.LARGE),
    subtitleLook = SubtitleLook(assSizePercent = 120),
    subtitleResolution = SubtitleResolution.P2160,
    slowSoftwareDecoding = setOf("vc1-1080"),
    hdrVideo = HdrVideoMode.entries.last { it != HdrVideoMode.AUTO },
    pictureBrightnessPercent = 60,
    nightSchedule = NightSchedule(enabled = true, startHour = 23),
    remoteKeyBindings = mapOf(183 to "STOP"),
    remoteLongPressBindings = mapOf(23 to "NIGHT_MODE"),
    autoPlayNext = false,
    skipSpecials = true,
    autoPlayCollection = true,
    suggestAfterPlay = false,
    showMissingEpisodes = true,
    pauseInfo = false,
    playingClock = PlayingClock.ALWAYS,
    castReceiver = true,
    resumeOnOpen = true,
    screensaver = ScreensaverSettings(slideSeconds = 60, showTitle = false, showClock = false),
    animations = false,
    simpleInterface = true,
    strongFocus = true,
    headerClock = false,
    backdropFollowsFocus = false,
    posterColors = false,
    subtitlesInBlackBar = true,
    alignSubtitles = false,
    volumeLeveling = true,
    nightMode = true,
    dialogueBoost = DialogueBoost.entries.last { it != DialogueBoost.OFF },
    audioPassthrough = AudioPassthrough(ac3 = false),
    dolbyDigitalOutput = true,
    pcmChannels = PcmChannels.STEREO,
    fullDepthAudio = false,
    leadingSilence = LeadingSilence.ONE_SECOND,
    audioDelayMillis = 150,
    audioDelayByOutput = mapOf("ARC" to -50L),
    languages = LanguagePreference(audio = "ja"),
    skipPreferences = SkipPreferences(intro = SkipMode.AUTO),
    recognizeOpenings = false,
    subtitleKeywords = listOf("简日", "特效"),
    seekSeconds = SeekSeconds(back = 5),
    resumeRewindSeconds = 10,
)
