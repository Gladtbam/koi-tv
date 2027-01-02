package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.withoutShadowOnDarkContent

/** 数字盘右下角的确认键，焦点可以用 [focus] 移过来。 */
class NumberPadConfirm(val label: String, val focus: FocusRequester, val onClick: () -> Unit)

/**
 * 用方向键选的数字盘，输入 PIN 和时间用。[firstFocus] 给正中间的 5：从它开始，到每个数字都只要一两下。
 * 没有 [confirm] 时右下角是删除，有的时候删除在左下角。
 */
@Composable
fun NumberPad(
    onDigit: (Int) -> Unit,
    onDelete: () -> Unit,
    firstFocus: FocusRequester,
    modifier: Modifier = Modifier,
    confirm: NumberPadConfirm? = null,
) {
    Column(modifier = modifier.focusGroup(), verticalArrangement = Arrangement.spacedBy(KeyGap)) {
        for (row in 0..2) {
            Row(horizontalArrangement = Arrangement.spacedBy(KeyGap)) {
                for (digit in row * 3 + 1..row * 3 + 3) {
                    NumberKey(
                        label = "$digit",
                        onClick = { onDigit(digit) },
                        modifier = if (digit == 5) Modifier.focusRequester(firstFocus) else Modifier,
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(KeyGap)) {
            val delete = @Composable {
                NumberKey(label = stringResource(R.string.ui_pin_delete), onClick = onDelete, small = true)
            }
            if (confirm == null) Spacer(Modifier.width(KeyWidth)) else delete()
            NumberKey(label = "0", onClick = { onDigit(0) })
            if (confirm == null) {
                delete()
            } else {
                NumberKey(
                    label = confirm.label,
                    onClick = confirm.onClick,
                    small = true,
                    modifier = Modifier.focusRequester(confirm.focus),
                )
            }
        }
    }
}

@Composable
private fun NumberKey(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, small: Boolean = false) =
    PadKey(
        label = label,
        onClick = onClick,
        modifier = modifier.size(KeyWidth, KeyHeight),
        style = if (small) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleLarge,
    )

/** 数字盘和字母键盘上的一个键，大小由 [modifier] 定。 */
@Composable
internal fun PadKey(label: String, onClick: () -> Unit, style: TextStyle, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
    ) {
        Text(
            text = label,
            modifier = Modifier.align(Alignment.Center),
            style = style.withoutShadowOnDarkContent(),
            maxLines = 1,
        )
    }
}

private val KeyWidth = 80.dp
private val KeyHeight = 48.dp
private val KeyGap = 8.dp
