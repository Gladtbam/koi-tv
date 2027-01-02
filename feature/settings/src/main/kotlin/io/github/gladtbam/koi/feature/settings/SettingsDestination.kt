package io.github.gladtbam.koi.feature.settings

import kotlinx.serialization.Serializable

/** 设置的分类，设置页按这个顺序列出。 */
@Serializable
enum class SettingsCategory { ACCOUNTS, INTERFACE, PLAYBACK, AUDIO, SUBTITLES, REMOTE, ABOUT }

/** 从各个分类里打开的页面。 */
@Serializable
enum class SettingsDestination {
    ADD_ACCOUNT,
    ACCOUNT_NAMES,
    SERVER_ADDRESSES,
    SERVER_WAKE,
    CUSTOM_HEADERS,
    SERVER_PROXY,
    ENCRYPTED_DNS,
    CONNECTION,
    SCREEN_MARGINS,
    HOME_LAYOUT,
    SCREENSAVER,
    CONTROL_BAR,
    SOUND_TEST,
    TEXT_SUBTITLE_STYLE,
    FONTS,
    REMOTE_KEYS,
    DEVICE,
    DOWNLOAD_MIRROR,
    SCREENSHOTS,
    STORAGE,
    TRANSFER,
    PRIVACY_POLICY,
    TERMS,
    LICENSES,
}
