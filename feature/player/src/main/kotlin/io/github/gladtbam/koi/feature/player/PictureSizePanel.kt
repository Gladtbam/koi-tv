package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.layout.padding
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
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.ui.TrackListItem
import io.github.gladtbam.koi.core.ui.tryRequestFocus

/** 右侧的画面比例面板。选了马上生效，面板不收起，返回键收起。 */
@Composable
internal fun PictureSizePanel(
    size: PictureSize,
    onSelect: (PictureSize) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        selectedFocus.tryRequestFocus()
    }
    PanelColumn(modifier) {
        item(key = "title") { SectionTitle(stringResource(R.string.player_picture_size)) }
        items(PictureSize.entries, key = { it }) { option ->
            TrackListItem(
                headline = stringResource(option.label()),
                supporting = stringResource(option.detail()),
                selected = option == size,
                onClick = { onSelect(option) },
                modifier = if (option == size) Modifier.focusRequester(selectedFocus) else Modifier,
            )
        }
        item(key = "note") {
            Text(
                text = stringResource(R.string.player_picture_size_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}

internal fun PictureSize.label(): Int = when (this) {
    PictureSize.ORIGINAL -> R.string.player_picture_size_original
    PictureSize.FILL -> R.string.player_picture_size_fill
    PictureSize.ZOOM -> R.string.player_picture_size_zoom
    PictureSize.STRETCH -> R.string.player_picture_size_stretch
}

private fun PictureSize.detail(): Int = when (this) {
    PictureSize.ORIGINAL -> R.string.player_picture_size_original_detail
    PictureSize.FILL -> R.string.player_picture_size_fill_detail
    PictureSize.ZOOM -> R.string.player_picture_size_zoom_detail
    PictureSize.STRETCH -> R.string.player_picture_size_stretch_detail
}
