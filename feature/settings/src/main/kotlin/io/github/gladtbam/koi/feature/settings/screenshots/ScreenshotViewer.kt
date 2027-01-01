package io.github.gladtbam.koi.feature.settings.screenshots

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import io.github.gladtbam.koi.core.data.screenshots.Screenshot
import io.github.gladtbam.koi.core.designsystem.RefuseRemoteInput
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.ui.PromptDialog
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.notSpoken
import io.github.gladtbam.koi.core.ui.spokenAs
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.spokenWhenChanged
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.feature.settings.R
import kotlinx.coroutines.delay

/**
 * 铺满屏幕看一张截图。左右键换一张，确认键问要不要删除；触摸时点左右两边换，点中间同确认键。
 * 下方的说明过几秒收起，按了键再显示，免得挡住画面。
 */
@Composable
internal fun ScreenshotViewer(
    screenshot: Screenshot,
    position: Int,
    count: Int,
    onMove: (forward: Boolean) -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    var asking by remember { mutableStateOf(false) }
    var keysPressed by remember { mutableIntStateOf(0) }
    var showInfo by remember { mutableStateOf(true) }
    val move by rememberUpdatedState(onMove)
    LaunchedEffect(Unit) { focus.tryRequestFocus() }
    LaunchedEffect(screenshot, keysPressed, asking) {
        showInfo = true
        delay(INFO_SHOWN_MS)
        showInfo = false
    }
    val place = stringResource(R.string.screenshots_position, position, count)
    val time = screenshotTime(screenshot.takenAtMillis)
    val keys = stringResource(if (count > 1) R.string.screenshots_keys else R.string.screenshots_keys_single)
    val spoken = spokenList(time, place)
    Box(
        modifier = modifier
            .fillMaxSize()
            .announced(remember { keys })
            .background(KoiTheme.colors.videoBackground)
            .focusRequester(focus)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                keysPressed++
                when (event.key) {
                    Key.DirectionLeft -> move(false)
                    Key.DirectionRight -> move(true)
                    else -> return@onPreviewKeyEvent false
                }
                true
            }
            .clickable(interactionSource = null, indication = null) { asking = true }
            .spokenAs(spoken)
            .spokenWhenChanged(spoken),
    ) {
        AsyncImage(
            model = screenshot.file,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit,
        )
        if (count > 1) {
            SideTapArea(Modifier.align(Alignment.CenterStart)) { move(false) }
            SideTapArea(Modifier.align(Alignment.CenterEnd)) { move(true) }
        }
        if (showInfo) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = KoiDimens.SafeAreaVertical)
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp))
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .notSpoken(),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Text("$place · $time", color = MaterialTheme.colorScheme.onSurface)
                Text(keys, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (asking) {
        DeletePrompt(
            detail = time,
            onDelete = {
                asking = false
                onDelete()
            },
            onDismiss = { asking = false },
        )
    }
}

/** 用鼠标和触摸时点这里换一张；遥控器走不到，读屏也不念。 */
@Composable
private fun SideTapArea(modifier: Modifier, onTap: () -> Unit) {
    val tap by rememberUpdatedState(onTap)
    Box(
        modifier
            .fillMaxHeight()
            .fillMaxWidth(SIDE_SHARE)
            .pointerInput(Unit) { detectTapGestures { tap() } },
    )
}

@Composable
private fun DeletePrompt(detail: String, onDelete: () -> Unit, onDismiss: () -> Unit) {
    RefuseRemoteInput()
    val title = stringResource(R.string.screenshots_delete_title)
    PromptDialog(spoken = spokenList(title, detail), onDismiss = onDismiss) { initialFocus ->
        Text(text = title, style = MaterialTheme.typography.titleLarge)
        Text(
            text = detail,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // 删了找不回来，焦点先放在取消上
            Button(onClick = onDismiss, modifier = Modifier.focusRequester(initialFocus)) {
                Text(stringResource(R.string.screenshots_delete_cancel))
            }
            OutlinedButton(onClick = onDelete) { Text(stringResource(R.string.screenshots_delete)) }
        }
    }
}

private const val INFO_SHOWN_MS = 4_000L

/** 左右两边各占多宽算换一张。 */
private const val SIDE_SHARE = 0.25f
