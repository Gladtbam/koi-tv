package io.github.gladtbam.koi.feature.settings.controlbar

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.ControlBarLayout
import io.github.gladtbam.koi.core.model.ControlButton
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.controlButtonText
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.SectionTitle
import io.github.gladtbam.koi.feature.settings.SettingsListPage
import io.github.gladtbam.koi.feature.settings.arrange.ArrangedRow
import io.github.gladtbam.koi.feature.settings.arrange.RowAction
import io.github.gladtbam.koi.feature.settings.arrange.RowActionPanel
import io.github.gladtbam.koi.feature.settings.arrange.RowTexts
import io.github.gladtbam.koi.feature.settings.arrange.reveal
import io.github.gladtbam.koi.feature.settings.category.LinkSettingRow
import io.github.gladtbam.koi.feature.settings.category.SecondsSettingRow

/** 设置里的“控制栏”：停留多久；按下一个按钮，从右侧选放在控制栏上还是收进“更多”、上下移动。 */
@Composable
fun ControlBarScreen(modifier: Modifier = Modifier, viewModel: ControlBarViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ControlBarContent(state, viewModel::setSeconds, viewModel::onAction, viewModel::reset, modifier)
}

@Composable
internal fun ControlBarContent(
    state: ControlBarUiState,
    onSecondsChange: (Int) -> Unit,
    onAction: (ControlButton, RowAction) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusMemory = rememberFocusMemory()
    RestoreFocusEffect(focusMemory, Unit)
    val listState = rememberLazyListState()
    var editing by remember { mutableStateOf<ControlButton?>(null) }
    val buttons = state.layout.buttons
    LaunchedEffect(buttons) {
        val index = editing?.let(buttons::indexOf) ?: return@LaunchedEffect
        listState.reveal("button/$editing", above = ROWS_ABOVE_BUTTONS + index - 1, isFirst = index == 0)
    }
    SettingsListPage(
        title = stringResource(R.string.control_bar_title),
        intro = stringResource(R.string.control_bar_intro),
        focusMemory = focusMemory,
        modifier = modifier,
        listState = listState,
    ) {
        item(key = "seconds") {
            SecondsSettingRow(
                title = stringResource(R.string.control_bar_seconds),
                seconds = state.seconds,
                onSelect = onSecondsChange,
                description = stringResource(R.string.control_bar_seconds_detail),
                modifier = Modifier.restorableFocus(focusMemory, key = "seconds", isDefault = true),
                options = CONTROL_BAR_SECONDS,
                zeroText = stringResource(R.string.control_bar_stays),
            )
        }
        item(key = "buttons") { SectionTitle(stringResource(R.string.control_bar_buttons)) }
        items(buttons, key = { "button/$it" }) { button ->
            ActionListItem(
                onClick = { editing = button },
                modifier = Modifier.restorableFocus(focusMemory, key = "button/$button"),
                headlineContent = { Text(stringResource(controlButtonText(button))) },
                trailingContent = {
                    val onBar = state.layout.isOnBar(button)
                    Text(stringResource(if (onBar) BUTTON_TEXTS.shown else BUTTON_TEXTS.hidden))
                },
            )
        }
        item(key = "reset") {
            LinkSettingRow(
                title = stringResource(R.string.home_layout_reset),
                detail = stringResource(R.string.control_bar_reset_detail),
                onClick = onReset,
                modifier = Modifier.padding(top = 16.dp).restorableFocus(focusMemory, key = "reset"),
            )
        }
    }
    editing?.let { button ->
        RowActionPanel(
            row = ArrangedRow(
                name = stringResource(controlButtonText(button)),
                shown = state.layout.isOnBar(button),
                index = buttons.indexOf(button),
                count = buttons.size,
            ),
            actions = RowAction.ARRANGING,
            texts = BUTTON_TEXTS,
            onAction = { onAction(button, it) },
            onClose = { editing = null },
        )
    }
}

/** 列表里按钮上面有几项：停留时间和“右侧的按钮”这个标题。 */
private const val ROWS_ABOVE_BUTTONS = 2

/** 控制栏停留几秒可以选的，0 是一直显示。 */
private val CONTROL_BAR_SECONDS = listOf(3, 5, 10, 0)

private val BUTTON_TEXTS = RowTexts(
    shown = R.string.control_bar_on_bar,
    hidden = R.string.control_bar_tucked,
    show = R.string.control_bar_action_show,
    hide = R.string.control_bar_action_hide,
)

@Preview(device = "id:tv_1080p")
@Composable
private fun ControlBarPreview() {
    KoiTheme {
        ControlBarContent(
            state = ControlBarUiState(ControlBarLayout().withOnBar(ControlButton.JUMP_TO_TIME, false)),
            onSecondsChange = {},
            onAction = { _, _ -> },
            onReset = {},
        )
    }
}
