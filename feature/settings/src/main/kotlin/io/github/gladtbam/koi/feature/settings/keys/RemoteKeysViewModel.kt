package io.github.gladtbam.koi.feature.settings.keys

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.RemoteAction
import io.github.gladtbam.koi.core.data.RemoteKeyBindings
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 遥控器按键页：读出和保存和默认不同的按键对应，播放页马上用上。 */
@HiltViewModel
class RemoteKeysViewModel @Inject constructor(
    private val playbackSettings: PlaybackSettingsRepository,
) : ViewModel() {

    /** 和默认不同的部分，见 [io.github.gladtbam.koi.core.data.PlaybackSettings.remoteKeyBindings]。 */
    val overrides: StateFlow<Map<Int, String>> = playbackSettings.settings
        .map { it.remoteKeyBindings }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    fun setAction(keys: Collection<Int>, action: RemoteAction) {
        viewModelScope.launch { playbackSettings.setRemoteKeyAction(keys, action) }
    }

    fun reset() {
        viewModelScope.launch { playbackSettings.resetRemoteKeys() }
    }
}

/** 列表里的一行：一个键，或者对应同一个操作的 0–9 十个数字键。 */
internal data class KeyRow(val keys: List<Int>, val action: RemoteAction)

/**
 * 列出默认有对应的键和自己加的键：方向键和确认键在前，然后是数字键、其他默认的键，最后是自己加的。
 * 十个数字键对应同一个操作时合成一行，改这一行就是一起改。
 */
internal fun keyRows(overrides: Map<Int, String>): List<KeyRow> {
    val resolved = RemoteKeyBindings.resolve(overrides)
    fun actionOf(key: Int) = resolved[key] ?: RemoteAction.NONE
    val rows = mutableListOf<KeyRow>()
    RemoteKeyBindings.NAVIGATION_KEYS.forEach { rows += KeyRow(listOf(it), actionOf(it)) }
    val digits = RemoteKeyBindings.DIGIT_KEYS
    if (digits.map(::actionOf).distinct().size == 1) {
        rows += KeyRow(digits, actionOf(digits.first()))
    } else {
        digits.forEach { rows += KeyRow(listOf(it), actionOf(it)) }
    }
    val listed = RemoteKeyBindings.NAVIGATION_KEYS + digits
    val others = RemoteKeyBindings.DEFAULTS.keys.filter { it !in listed }
    others.forEach { rows += KeyRow(listOf(it), actionOf(it)) }
    overrides.keys
        .map(RemoteKeyBindings::canonical)
        .filter { it !in listed && it !in others && !RemoteKeyBindings.isReserved(it) }
        .distinct()
        .sorted()
        .forEach { rows += KeyRow(listOf(it), actionOf(it)) }
    return rows
}
