package io.github.gladtbam.koi.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.ui.R as UiR

/** 右侧的播放速度面板：左右键每次调 0.1 倍，确认键恢复正常速度。 */
@Composable
internal fun SpeedPanel(speed: Float, actions: SpeedActions, modifier: Modifier = Modifier) {
    val focus = remember { FocusRequester() }
    FocusOnOpen(focus)
    val title = stringResource(UiR.string.ui_control_speed)
    PanelColumn(title, modifier) {
        item(key = "title") { SectionTitle(title) }
        item(key = "speed") {
            AdjustItem(
                title = title,
                hint = stringResource(
                    if (speed == 1f) R.string.player_speed_hint else R.string.player_speed_hint_reset,
                ),
                value = speedText(speed),
                onAdjust = { direction, _ -> actions.step(direction) },
                onReset = { actions.set(1f) },
                modifier = Modifier.focusRequester(focus),
            )
        }
        noteItem(R.string.player_speed_note)
    }
}

/** 1 写成“正常”，其余写成“1.5×”。 */
@Composable
internal fun speedText(speed: Float): String = if (speed == 1f) {
    stringResource(R.string.player_speed_normal)
} else {
    stringResource(R.string.player_speed_value, PlaybackSpeeds.number(speed))
}
