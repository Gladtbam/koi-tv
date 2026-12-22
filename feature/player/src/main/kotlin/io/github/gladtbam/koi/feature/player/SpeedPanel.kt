package io.github.gladtbam.koi.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import kotlin.math.abs

/** 右侧的播放速度面板。 */
@Composable
internal fun SpeedPanel(speed: Float, onSelect: (Float) -> Unit, modifier: Modifier = Modifier) = SingleChoicePanel(
    title = stringResource(R.string.player_speed),
    options = PlaybackSpeeds.OPTIONS,
    // 音轨只能直通时实际速度会回到 1，这时选中“正常”
    selected = PlaybackSpeeds.OPTIONS.minBy { abs(it - speed) },
    optionKey = { it },
    onSelect = onSelect,
    headline = { speedText(it) },
    modifier = modifier,
    note = stringResource(R.string.player_speed_note),
)

/** 1 写成“正常”，其余写成“1.5×”。 */
@Composable
internal fun speedText(speed: Float): String =
    if (speed == 1f) {
        stringResource(R.string.player_speed_normal)
    } else {
        stringResource(R.string.player_speed_value, PlaybackSpeeds.number(speed))
    }
