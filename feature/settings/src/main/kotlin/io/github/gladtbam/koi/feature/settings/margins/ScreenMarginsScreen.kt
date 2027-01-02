package io.github.gladtbam.koi.feature.settings.margins

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.ScreenMargin
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.loopsAround
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.feature.settings.R
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class ScreenMarginsViewModel @Inject constructor(private val settings: PlaybackSettingsRepository) : ViewModel() {
    val percent: StateFlow<Int> = settings.settings.map { it.screenMarginPercent.coerceIn(ScreenMargin.RANGE) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScreenMargin.DEFAULT)

    fun change(by: Int) = update { it + by }

    fun reset() = update { ScreenMargin.DEFAULT }

    private fun update(transform: (Int) -> Int) {
        viewModelScope.launch {
            settings.update {
                it.copy(screenMarginPercent = transform(it.screenMarginPercent).coerceIn(ScreenMargin.RANGE))
            }
        }
    }
}

/** 调整页面离屏幕四周多远：按钮每按一下动一点，页面的边界画成边框，调到四周刚好都看得到。 */
@Composable
fun ScreenMarginsScreen(modifier: Modifier = Modifier, viewModel: ScreenMarginsViewModel = hiltViewModel()) {
    val percent by viewModel.percent.collectAsStateWithLifecycle()
    ScreenMarginsContent(percent, viewModel::change, viewModel::reset, modifier)
}

@Composable
private fun ScreenMarginsContent(
    percent: Int,
    onChange: (Int) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = remember { FocusRequester() }
    // 到点切换的主题可能在这时换上，页面重新挂上去，焦点会丢
    LaunchedEffect(KoiTheme.style) {
        withFrameNanos { }
        firstFocus.tryRequestFocus()
    }
    val title = stringResource(R.string.settings_screen_margins)
    Surface(modifier = modifier.fillMaxSize().announced(title)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = KoiDimens.SafeAreaVertical)
                .border(FrameWidth, MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.padding(24.dp).widthIn(max = 640.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(title, style = MaterialTheme.typography.headlineMedium)
                Text(
                    stringResource(R.string.screen_margins_intro),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(
                        if (percent == ScreenMargin.DEFAULT) {
                            R.string.screen_margins_value_default
                        } else {
                            R.string.screen_margins_value
                        },
                        percent,
                    ),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleLarge,
                )
                Row(modifier = Modifier.loopsAround(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { onChange(-1) }) { Text(stringResource(R.string.screen_margins_smaller)) }
                    // 打开这一页的多半是四周被裁掉了
                    Button(onClick = { onChange(1) }, modifier = Modifier.focusRequester(firstFocus)) {
                        Text(stringResource(R.string.screen_margins_larger))
                    }
                    Button(onClick = onReset) { Text(stringResource(R.string.screen_margins_reset)) }
                }
            }
        }
    }
}

private val FrameWidth = 3.dp

@Preview(device = "id:tv_1080p")
@Composable
private fun ScreenMarginsPreview() {
    KoiTheme { ScreenMarginsContent(ScreenMargin.DEFAULT, {}, {}) }
}
