package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.designsystem.theme.withoutShadowOnDarkContent
import io.github.gladtbam.koi.core.model.OtherDevice
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.spokenWhenChanged
import io.github.gladtbam.koi.core.ui.tryRequestFocus

/** “在其他设备上继续看”：列出同一个账号开着的设备，选一台就从现在的位置在那里接着播。显示时一直找，新打开的也会出现。 */
@Composable
internal fun HandoverPanel(handover: HandoverActions, recorded: Boolean, modifier: Modifier = Modifier) {
    LifecycleStartEffect(handover) {
        handover.find()
        onStopOrDispose { handover.stopFinding() }
    }
    val state by handover.state.collectAsStateWithLifecycle()
    val devices = state.devices.orEmpty()
    val focus = remember { FocusRequester() }
    FocusOnOpen(focus)
    val title = stringResource(R.string.player_handover)
    val status = if (devices.isEmpty()) statusText(state) else null
    PanelColumn(title, modifier, onFocusedRowGone = { focus.tryRequestFocus() }) {
        item(key = "title") { SectionTitle(title) }
        // 设备随时会出现、消失，焦点先放在这一行上
        item(key = "about") {
            ActionListItem(
                onClick = {},
                // 焦点在这里等着，找到了哪些由它念
                modifier = Modifier.focusRequester(focus).spokenWhenChanged(
                    status ?: spokenList(*devices.map { it.name }.toTypedArray()),
                ),
                headlineContent = { HandoverText(stringResource(R.string.player_handover_from_here)) },
                supportingContent = {
                    HandoverText(
                        stringResource(
                            if (recorded) {
                                R.string.player_handover_from_here_detail
                            } else {
                                R.string.player_handover_unrecorded
                            },
                        ),
                    )
                },
            )
        }
        items(devices, key = { it.sessionId }) { device ->
            DeviceItem(
                device,
                moving = device.sessionId == state.target?.sessionId,
                onClick = { handover.moveTo(device) },
            )
        }
        if (status != null) {
            item(key = "status") {
                Text(
                    text = status,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = KoiTheme.colors.playerTextSecondary,
                )
            }
        }
    }
}

@Composable
private fun DeviceItem(device: OtherDevice, moving: Boolean, onClick: () -> Unit) {
    val now = when {
        moving -> stringResource(R.string.player_handover_moving)
        device.isPlaying -> stringResource(R.string.player_handover_busy)
        else -> null
    }
    ActionListItem(
        onClick = onClick,
        modifier = Modifier.spokenWhenChanged(now.takeIf { moving }),
        headlineContent = { HandoverText(device.name) },
        supportingContent = joinWithDot(listOfNotNull(device.app, now)).ifEmpty { null }?.let { { HandoverText(it) } },
    )
}

@Composable
private fun statusText(state: HandoverState): String = stringResource(
    when {
        state.failed -> R.string.player_handover_offline
        state.devices == null -> R.string.player_handover_finding
        else -> R.string.player_handover_empty
    },
)

/** 有焦点时底色变浅，文字不要阴影。 */
@Composable
private fun HandoverText(text: String) = Text(text, style = LocalTextStyle.current.withoutShadowOnDarkContent())
