package io.github.gladtbam.koi.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.model.PictureSize

/** 右侧的画面比例面板。 */
@Composable
internal fun PictureSizePanel(size: PictureSize, onSelect: (PictureSize) -> Unit, modifier: Modifier = Modifier) = SingleChoicePanel(
    title = stringResource(R.string.player_picture_size),
    options = PictureSize.entries,
    selected = size,
    onSelect = onSelect,
    headline = { stringResource(it.label()) },
    modifier = modifier,
    supporting = { stringResource(it.detail()) },
    note = stringResource(R.string.player_picture_size_note),
)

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
