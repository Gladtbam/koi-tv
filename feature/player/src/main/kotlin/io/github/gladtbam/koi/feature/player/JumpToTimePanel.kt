package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.ui.NumberPad
import io.github.gladtbam.koi.core.ui.NumberPadConfirm
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.positionText
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.spokenTime

/**
 * 右侧的“跳到指定时间”面板：在数字盘上输入时间，遥控器有数字键时也可以直接按（按键在播放页里处理，
 * 按过以后焦点移到 [confirmFocus]，接着按确认键就跳）。[typed] 见 [TimeEntry]，超过片长时不跳，显示提示。
 */
@Composable
internal fun JumpToTimePanel(
    typed: String,
    onTypedChange: (String) -> Unit,
    durationMillis: Long?,
    confirmFocus: FocusRequester,
    onJump: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val target = TimeEntry.millis(typed)
    val pastEnd = durationMillis != null && target >= durationMillis
    val firstFocus = remember { FocusRequester() }
    FocusOnOpen(if (typed.isEmpty()) firstFocus else confirmFocus)
    PanelColumn(stringResource(UiR.string.ui_control_jump_to_time), modifier) {
        item(key = "title") { SectionTitle(stringResource(UiR.string.ui_control_jump_to_time)) }
        item(key = "pad") {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // 不知道片长时留空，数字盘的位置不变
                val note = durationMillis?.let {
                    stringResource(
                        if (pastEnd) R.string.player_jump_past_end else R.string.player_jump_duration,
                        positionText(it),
                    )
                }.orEmpty()
                // 每按一个数字，读屏念一次现在的时间
                val spoken = if (typed.isEmpty()) null else spokenList(spokenTime(target), note.takeIf { pastEnd })
                Text(
                    text = TimeEntry.text(typed),
                    modifier = Modifier.spokenNow(spoken),
                    style = MaterialTheme.typography.displaySmall,
                )
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (pastEnd) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
                )
                NumberPad(
                    onDigit = { onTypedChange(TimeEntry.add(typed, it)) },
                    onDelete = { onTypedChange(TimeEntry.delete(typed)) },
                    firstFocus = firstFocus,
                    confirm = NumberPadConfirm(stringResource(R.string.player_jump), confirmFocus) {
                        if (!pastEnd) onJump(target)
                    },
                )
            }
        }
    }
}
