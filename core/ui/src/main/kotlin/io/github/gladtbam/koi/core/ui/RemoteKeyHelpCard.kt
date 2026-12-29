package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.model.RemoteKeyHelp
import io.github.gladtbam.koi.core.model.SeekSeconds

/**
 * 播放时遥控器各个键做什么：第一次播放时和设置里都显示它。没有按钮，按任意键由外面关掉，[hint] 写怎么关。
 * 内容不能获得焦点，读屏要念的由外面用 [remoteKeyHelpSpeech] 给。
 */
@Composable
fun RemoteKeyHelpCard(
    rows: List<RemoteKeyHelp>,
    seekSeconds: SeekSeconds,
    hint: String,
    modifier: Modifier = Modifier,
) {
    StopSpeakingWhenGone()
    // 不在 Surface 里，文字颜色要自己给
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        val secondary = MaterialTheme.colorScheme.onSurfaceVariant
        Column(
            modifier = modifier
                .widthIn(max = 760.dp)
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
                .padding(horizontal = 32.dp, vertical = 16.dp),
        ) {
            Text(stringResource(R.string.ui_remote_help_title), style = MaterialTheme.typography.titleLarge)
            Text(
                text = stringResource(R.string.ui_remote_help_note),
                style = MaterialTheme.typography.bodyMedium,
                color = secondary,
                modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
            )
            HelpRow(
                key = "",
                press = stringResource(R.string.ui_remote_help_press),
                longPress = stringResource(R.string.ui_remote_help_long_press),
                style = MaterialTheme.typography.bodyMedium,
                color = secondary,
            )
            for (row in rows) {
                HelpRow(
                    key = remoteKeyName(row.keys),
                    press = row.press?.let { remoteActionText(it, seekSeconds) }.orEmpty(),
                    longPress = row.longPress?.let { remoteActionText(it, seekSeconds) }.orEmpty(),
                )
            }
            HelpRow(
                key = stringResource(R.string.ui_remote_help_back),
                press = stringResource(R.string.ui_remote_help_back_action),
                longPress = null,
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.bodyMedium,
                color = secondary,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

/** [longPress] 为 null 时，[press] 占到长按那一列。 */
@Composable
private fun HelpRow(
    key: String,
    press: String,
    longPress: String?,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = Color.Unspecified,
) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(key, Modifier.weight(KEY_WEIGHT).alignByBaseline(), style = MaterialTheme.typography.titleMedium)
        Text(
            text = press,
            modifier = Modifier
                .weight(if (longPress == null) PRESS_WEIGHT + LONG_PRESS_WEIGHT else PRESS_WEIGHT)
                .padding(end = 12.dp)
                .alignByBaseline(),
            color = color,
            style = style,
        )
        if (longPress != null) {
            Text(
                longPress,
                Modifier.weight(LONG_PRESS_WEIGHT).alignByBaseline(),
                color = color,
                style = style,
            )
        }
    }
}

/** [RemoteKeyHelpCard] 的内容连成一段给读屏念。 */
@Composable
fun remoteKeyHelpSpeech(rows: List<RemoteKeyHelp>, seekSeconds: SeekSeconds, hint: String): String {
    val longPress = stringResource(R.string.ui_remote_help_long_press)
    val keys = rows.map { row ->
        spokenList(
            remoteKeyName(row.keys),
            row.press?.let { remoteActionText(it, seekSeconds) },
            row.longPress?.let { "$longPress ${remoteActionText(it, seekSeconds)}" },
        )
    }
    val back =
        spokenList(stringResource(R.string.ui_remote_help_back), stringResource(R.string.ui_remote_help_back_action))
    return (listOf(stringResource(R.string.ui_remote_help_title)) + keys + back + hint).joinToString("\n")
}

private const val KEY_WEIGHT = 1.1f
private const val PRESS_WEIGHT = 2f
private const val LONG_PRESS_WEIGHT = 1.3f
