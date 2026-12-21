package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.ui.TrackListItem
import io.github.gladtbam.koi.core.ui.tryRequestFocus

private val SpeedPanelWidth = 360.dp

/** 右侧的播放速度面板。选了马上生效，面板不收起，返回键收起。 */
@Composable
internal fun SpeedPanel(
    speed: Float,
    onSelect: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        selectedFocus.tryRequestFocus()
    }
    // 音轨只能直通时实际速度会回到 1，这时选中“正常”
    val selected = PlaybackSpeeds.OPTIONS.minBy { kotlin.math.abs(it - speed) }
    LazyColumn(
        modifier = modifier
            .fillMaxHeight()
            .width(SpeedPanelWidth)
            .background(KoiTheme.colors.playerSidePanel),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = KoiDimens.SafeAreaVertical),
    ) {
        item(key = "title") { SectionTitle(stringResource(R.string.player_speed)) }
        items(PlaybackSpeeds.OPTIONS, key = { it }) { option ->
            TrackListItem(
                headline = speedText(option),
                supporting = null,
                selected = option == selected,
                onClick = { onSelect(option) },
                modifier = if (option == selected) Modifier.focusRequester(selectedFocus) else Modifier,
            )
        }
        item(key = "note") {
            Text(
                text = stringResource(R.string.player_speed_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}

/** 1 写成“正常”，其余写成“1.5×”。 */
@Composable
internal fun speedText(speed: Float): String =
    if (speed == 1f) {
        stringResource(R.string.player_speed_normal)
    } else {
        stringResource(R.string.player_speed_value, PlaybackSpeeds.number(speed))
    }
