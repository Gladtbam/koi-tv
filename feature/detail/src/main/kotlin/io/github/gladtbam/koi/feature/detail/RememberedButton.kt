package io.github.gladtbam.koi.feature.detail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.AudioTrackTraits
import io.github.gladtbam.koi.core.data.RememberedChoice
import io.github.gladtbam.koi.core.data.SubtitleTrackTraits
import io.github.gladtbam.koi.core.data.VersionTraits
import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.SubtitleTrack
import io.github.gladtbam.koi.core.ui.ChoicePanel
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.audioTrackText
import io.github.gladtbam.koi.core.ui.pictureSizeText
import io.github.gladtbam.koi.core.ui.stereoSideText
import io.github.gladtbam.koi.core.ui.subtitleTrackText
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.core.ui.videoDecodingText
import java.util.Locale
import kotlin.math.abs

/**
 * 详情页的“记住的选择”：列出为这部剧记住的音轨、字幕、画面比例等，按一项就清除它，最下面可以全部清除。
 * 没有记住什么时不显示；都清除了，收起面板后焦点交给 [playFocus]。[onForgotten] 让页面重新自动选音轨和字幕。
 */
@Composable
internal fun RememberedButton(
    item: MediaItem,
    playFocus: FocusRequester,
    onForgotten: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: RememberedViewModel = hiltViewModel<RememberedViewModel, RememberedViewModel.Factory>(
        creationCallback = { it.create(item) },
    ),
) {
    val choices by viewModel.choices.collectAsStateWithLifecycle()
    RememberedButton(
        choices = choices,
        playFocus = playFocus,
        onForget = { viewModel.forget(it, onForgotten) },
        modifier = modifier,
    )
}

@Composable
internal fun RememberedButton(
    choices: List<RememberedChoice>,
    playFocus: FocusRequester,
    /** 为 null 时全部清除。 */
    onForget: (RememberedChoice?) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 打开面板时记住的那几样。清除以后那一行还在，只是写成“已清除”，焦点不会跑
    var listed by remember { mutableStateOf<List<RememberedChoice>?>(null) }
    val shown = listed
    if (choices.isEmpty() && shown == null) return
    DetailOutlinedButton(onClick = { listed = choices }, modifier = modifier) {
        Text(stringResource(R.string.detail_remembered))
    }
    if (shown == null) return
    var last by remember { mutableStateOf<RememberedChoice?>(null) }
    val cleared = stringResource(R.string.detail_remembered_cleared)
    ChoicePanel(
        title = stringResource(R.string.detail_remembered),
        options = shown + listOf<RememberedChoice?>(null),
        isSelected = { false },
        label = { it?.title() ?: stringResource(R.string.detail_remembered_clear_all) },
        optionDetail = { choice ->
            when (choice) {
                null -> cleared.takeIf { choices.isEmpty() }
                in choices -> choice.value()
                else -> cleared
            }
        },
        // 换成刚清除的那一样，读屏会念出来
        description =
        last?.takeIf { it !in choices }?.let { stringResource(R.string.detail_remembered_done, it.title()) }
            ?: stringResource(R.string.detail_remembered_hint),
        onSelect = { choice ->
            if (choice == null || choice in choices) {
                last = choice
                onForget(choice)
            }
        },
        onDismiss = {
            // 按钮马上就没了，先把焦点交出去
            if (choices.isEmpty()) playFocus.tryRequestFocus()
            listed = null
        },
        closeOnSelect = false,
        showSelection = false,
    )
}

@Composable
private fun RememberedChoice.title(): String = stringResource(
    when (this) {
        is RememberedChoice.Version -> R.string.detail_versions
        is RememberedChoice.Audio -> R.string.detail_audio
        is RememberedChoice.Subtitle -> R.string.detail_subtitles
        is RememberedChoice.SecondarySubtitle -> R.string.detail_remembered_second_subtitle
        is RememberedChoice.SubtitleTime -> R.string.detail_remembered_subtitle_time
        RememberedChoice.NoAlignment -> R.string.detail_remembered_alignment
        RememberedChoice.SubtitleDrift -> R.string.detail_remembered_drift
        is RememberedChoice.Picture -> UiR.string.ui_picture_size
        is RememberedChoice.Decoding -> UiR.string.ui_video_decoding
        is RememberedChoice.Boost -> UiR.string.ui_volume_boost
        is RememberedChoice.Side -> UiR.string.ui_stereo_side
    },
)

@Composable
private fun RememberedChoice.value(): String = when (this) {
    is RememberedChoice.Version -> traits.text()
    is RememberedChoice.Audio -> audioTrackText(traits.asTrack()).oneLine
    is RememberedChoice.Subtitle ->
        traits?.let { subtitleTrackText(it.asTrack()).oneLine } ?: stringResource(R.string.detail_subtitles_off)
    is RememberedChoice.SecondarySubtitle -> subtitleTrackText(traits.asTrack()).oneLine
    is RememberedChoice.SubtitleTime -> when {
        delayMillis == 0L -> stringResource(R.string.detail_remembered_aligned)
        delayMillis < 0 -> stringResource(R.string.detail_remembered_earlier, seconds(delayMillis))
        else -> stringResource(R.string.detail_remembered_later, seconds(delayMillis))
    }
    RememberedChoice.NoAlignment -> stringResource(R.string.detail_remembered_no_alignment)
    RememberedChoice.SubtitleDrift -> stringResource(R.string.detail_remembered_corrected)
    is RememberedChoice.Picture -> stringResource(pictureSizeText(size))
    is RememberedChoice.Decoding -> stringResource(videoDecodingText(decoding))
    is RememberedChoice.Boost -> stringResource(UiR.string.ui_volume_boost_value, db)
    is RememberedChoice.Side -> stringResource(stereoSideText(side))
}

/** 版本没有名字时写分辨率。 */
private fun VersionTraits.text(): String =
    name.ifBlank { listOfNotNull(resolution?.let { "${it}p" }, "HDR".takeIf { hdr }).joinToString(" ") }

private fun seconds(millis: Long): String = String.format(Locale.ROOT, "%.1f", abs(millis) / 1000f)

private fun AudioTrackTraits.asTrack() =
    AudioTrack(index = 0, codec, profile = null, language, title, channels, isDefault = false)

private fun SubtitleTrackTraits.asTrack() = SubtitleTrack(
    index = 0,
    codec,
    language,
    title,
    isDefault = false,
    isForced = isForced,
    isExternal = isExternal,
    isHearingImpaired = isHearingImpaired,
)
