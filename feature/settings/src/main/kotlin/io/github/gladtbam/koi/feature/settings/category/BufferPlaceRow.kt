package io.github.gladtbam.koi.feature.settings.category

import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.core.model.BufferVolume
import io.github.gladtbam.koi.core.ui.ChoiceSettingRow
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.player.engine.ConnectedVolume

/**
 * “缓冲位置”：自带的存储空间，或者插着的 U 盘、存储卡。选着的 [selected] 没插着时也列出来，写明现在用不了。
 * 一个都没有时不用显示，见 [offersBufferPlaces]。
 */
@Composable
internal fun BufferPlaceRow(
    places: BufferPlaces,
    connected: List<ConnectedVolume>,
    selected: BufferVolume?,
    /** 放在自带的存储空间里时最多占多少，算出来之前为 null。 */
    internalBytes: Long?,
    onSave: (BufferVolume?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val test by places.test.collectAsStateWithLifecycle()
    val current = connected.firstOrNull { it.volume.id == selected?.id }
    val missing = selected != null && current == null
    val internal = stringResource(R.string.settings_buffer_place_internal)
    ChoiceSettingRow(
        title = stringResource(R.string.settings_buffer_place),
        value = selected?.name ?: internal,
        detail = when {
            test != null && test !is PlaceTest.Passed -> testText(test)
            // 测过以后又拔掉了、写满了
            missing -> stringResource(R.string.settings_buffer_place_missing)
            current?.bufferBytes == 0L -> stringResource(R.string.settings_buffer_place_no_space)
            else -> testText(test)
        },
        options = listOf(null) + connected.map { it.volume } + listOfNotNull(selected.takeIf { missing }),
        isSelected = { it?.id == selected?.id },
        label = { it?.name ?: internal },
        optionDetail = { volume ->
            val bytes = if (volume == null) {
                internalBytes
            } else {
                connected.firstOrNull { it.volume.id == volume.id }?.bufferBytes
            }
            when {
                volume != null && bytes == null -> stringResource(R.string.settings_buffer_place_missing)
                bytes == null -> null
                bytes == 0L -> stringResource(R.string.settings_buffer_place_no_space)
                else -> stringResource(R.string.settings_buffer_place_up_to, fileSize(bytes))
            }
        },
        onSelect = { volume -> if (volume?.id != selected?.id) places.choose(volume, onSave) },
        panelDescription = stringResource(R.string.settings_buffer_place_detail),
        modifier = modifier,
    )
}

/** 有得选才显示“缓冲位置”：插着能用的盘，或者以前选过。 */
internal fun offersBufferPlaces(connected: List<ConnectedVolume>?, selected: BufferVolume?): Boolean =
    selected != null || !connected.isNullOrEmpty()

@Composable
private fun testText(test: PlaceTest?): String? = when (test) {
    null -> null
    PlaceTest.Running -> stringResource(R.string.settings_buffer_place_testing)
    PlaceTest.Failed -> stringResource(R.string.settings_buffer_place_failed)
    is PlaceTest.Passed -> stringResource(R.string.settings_buffer_place_speed, fileSize(test.bytesPerSecond))
    is PlaceTest.TooSlow -> stringResource(R.string.settings_buffer_place_too_slow, fileSize(test.bytesPerSecond))
}

@Composable
private fun fileSize(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)
