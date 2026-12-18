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
import io.github.gladtbam.koi.core.ui.TrackText
import io.github.gladtbam.koi.core.ui.audioTrackText
import io.github.gladtbam.koi.core.ui.subtitleTrackText
import io.github.gladtbam.koi.core.ui.tryRequestFocus

private val PanelWidth = 420.dp

/** 右侧的字幕和音轨面板。选了马上生效，面板不收起，返回键收起。 */
@Composable
internal fun TrackPanel(
    state: PlayerUiState.Ready,
    onSelectAudio: (Int) -> Unit,
    onSelectSubtitle: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 打开时焦点放在当前字幕上；它不在屏幕上时放在第一行
    val selectedFocus = remember { FocusRequester() }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        if (!selectedFocus.tryRequestFocus()) firstFocus.tryRequestFocus()
    }
    val unavailable = stringResource(R.string.player_track_unavailable)
    val viaServer = stringResource(R.string.player_track_via_server)

    LazyColumn(
        modifier = modifier
            .fillMaxHeight()
            .width(PanelWidth)
            .background(KoiTheme.colors.playerPanel),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = KoiDimens.SafeAreaVertical),
    ) {
        item(key = "subtitles-title") { SectionTitle(stringResource(R.string.player_subtitles)) }
        item(key = "subtitle-off") {
            val selected = state.selectedSubtitle == null
            TrackListItem(
                headline = stringResource(R.string.player_subtitles_off),
                supporting = null,
                selected = selected,
                onClick = { onSelectSubtitle(null) },
                modifier = Modifier
                    .focusRequester(firstFocus)
                    .then(if (selected) Modifier.focusRequester(selectedFocus) else Modifier),
            )
        }
        items(state.subtitleOptions, key = { "subtitle/${it.track.index}" }) { option ->
            val selected = state.selectedSubtitle == option.track.index
            OptionItem(
                text = subtitleTrackText(option.track),
                available = option.available,
                unavailableLabel = unavailable,
                selected = selected,
                onClick = { onSelectSubtitle(option.track.index) },
                modifier = if (selected) Modifier.focusRequester(selectedFocus) else Modifier,
            )
        }
        item(key = "audio-title") { SectionTitle(stringResource(R.string.player_audio)) }
        items(state.audioOptions, key = { "audio/${it.track.index}" }) { option ->
            OptionItem(
                text = audioTrackText(option.track),
                available = option.available,
                unavailableLabel = unavailable,
                noteLabel = viaServer.takeIf { option.viaServer },
                selected = state.selectedAudio == option.track.index,
                onClick = { onSelectAudio(option.track.index) },
            )
        }
    }
}

@Composable
private fun OptionItem(
    text: TrackText,
    available: Boolean,
    unavailableLabel: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** 能选，但有额外说明，比如要请服务器转码。 */
    noteLabel: String? = null,
) {
    TrackListItem(
        headline = text.headline,
        supporting = if (available) {
            listOfNotNull(text.supporting, noteLabel).joinToString("·").ifEmpty { null }
        } else {
            listOfNotNull(text.supporting, unavailableLabel).joinToString("·")
        },
        selected = selected,
        onClick = onClick,
        enabled = available,
        modifier = modifier,
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
    )
}
