package io.github.gladtbam.koi.feature.settings.keys

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import io.github.gladtbam.koi.core.model.RemoteAction
import io.github.gladtbam.koi.core.model.SeekSeconds
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 遥控器按键页：读出和保存和默认不同的按键对应，播放页马上用上。 */
@HiltViewModel
class RemoteKeysViewModel @Inject constructor(private val playbackSettings: PlaybackSettingsRepository) : ViewModel() {

    /** 和默认不同的部分，见 [io.github.gladtbam.koi.core.data.PlaybackSettings.remoteKeyBindings]。 */
    val overrides: StateFlow<Map<Int, String>> = playbackSettings.settings
        .map { it.remoteKeyBindings }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** 长按和默认不同的部分，见 [io.github.gladtbam.koi.core.data.PlaybackSettings.remoteLongPressBindings]。 */
    val longPressOverrides: StateFlow<Map<Int, String>> = playbackSettings.settings
        .map { it.remoteLongPressBindings }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** “后退 N 秒”“前进 N 秒”的名字里要写。 */
    val seekSeconds: StateFlow<SeekSeconds> = playbackSettings.settings
        .map { it.seekSeconds }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SeekSeconds())

    fun setAction(keys: Collection<Int>, action: RemoteAction) {
        viewModelScope.launch { playbackSettings.update { it.withRemoteKeyAction(keys, action) } }
    }

    fun setLongPressAction(keys: Collection<Int>, action: RemoteAction) {
        viewModelScope.launch { playbackSettings.update { it.withRemoteLongPressAction(keys, action) } }
    }

    fun reset() {
        viewModelScope.launch { playbackSettings.update { it.withDefaultRemoteKeys() } }
    }
}

/**
 * 列表里的一行：一个键，或者按一下和长按都相同的 0–9 十个数字键。
 * [longPress] 为 null 表示这个键没有长按（按一下是按住连续执行的操作），没设长按时是 [RemoteAction.NONE]。
 */
internal data class KeyRow(
    val keys: List<Int>,
    val action: RemoteAction,
    val longPress: RemoteAction? = RemoteAction.NONE,
)

/**
 * 列出默认有对应的键和自己加的键：方向键和确认键在前，然后是数字键、其他默认的键，最后是自己加的。
 * 十个数字键对应相同时合成一行，改这一行就是一起改。
 */
internal fun keyRows(overrides: Map<Int, String>, longPressOverrides: Map<Int, String> = emptyMap()): List<KeyRow> {
    val bindings = RemoteKeyBindings.resolveAll(overrides, longPressOverrides)
    fun rowOf(keys: List<Int>): KeyRow {
        val key = keys.first()
        val press = bindings.press[key]
        val longPress = if (RemoteKeyBindings.hasLongPress(press)) {
            bindings.longPress[key] ?: RemoteAction.NONE
        } else {
            null
        }
        return KeyRow(keys, press ?: RemoteAction.NONE, longPress)
    }
    val rows = mutableListOf<KeyRow>()
    RemoteKeyBindings.NAVIGATION_KEYS.forEach { rows += rowOf(listOf(it)) }
    val digits = RemoteKeyBindings.DIGIT_KEYS
    val digitRows = digits.map { rowOf(listOf(it)) }
    if (digitRows.map { it.action to it.longPress }.distinct().size == 1) {
        rows += rowOf(digits)
    } else {
        rows += digitRows
    }
    val listed = RemoteKeyBindings.NAVIGATION_KEYS + digits
    val others =
        (RemoteKeyBindings.DEFAULTS.keys + RemoteKeyBindings.LONG_PRESS_DEFAULTS.keys).filter { it !in listed }
            .distinct()
    others.forEach { rows += rowOf(listOf(it)) }
    (overrides.keys + longPressOverrides.keys)
        .map(RemoteKeyBindings::canonical)
        .filter { it !in listed && it !in others && !RemoteKeyBindings.isReserved(it) }
        .distinct()
        .sorted()
        .forEach { rows += rowOf(listOf(it)) }
    return rows
}
