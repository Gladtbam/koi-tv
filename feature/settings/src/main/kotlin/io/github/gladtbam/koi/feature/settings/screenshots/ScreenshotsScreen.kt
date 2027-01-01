package io.github.gladtbam.koi.feature.settings.screenshots

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import io.github.gladtbam.koi.core.data.screenshots.Screenshot
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.belowCardBorder
import io.github.gladtbam.koi.core.ui.cardFocusBorder
import io.github.gladtbam.koi.core.ui.clockFormat
import io.github.gladtbam.koi.core.ui.loopsAround
import io.github.gladtbam.koi.core.ui.notSpoken
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.spokenAs
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.feature.settings.Paragraph
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.category.SettingsPage
import io.github.gladtbam.koi.feature.settings.category.settingRow
import java.text.SimpleDateFormat
import java.util.Date

/** 设置里的“截图”：列出播放时截的图，按确认键放大，左右翻看，不要的删掉。 */
@Composable
fun ScreenshotsScreen(modifier: Modifier = Modifier, viewModel: ScreenshotsViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    val shots = uiState.shots
    val viewing = uiState.viewing
    if (shots != null && viewing != null) {
        BackHandler(onBack = viewModel::close)
        ScreenshotViewer(
            screenshot = viewing,
            position = shots.indexOf(viewing) + 1,
            count = shots.size,
            onMove = viewModel::move,
            onDelete = viewModel::delete,
            modifier = modifier,
        )
    } else {
        // 每次回到列表都是新的一份，焦点放在最后看过的那张上
        ScreenshotList(shots, uiState.lastViewed, viewModel::view, modifier)
    }
}

@Composable
private fun ScreenshotList(
    shots: List<Screenshot>?,
    lastViewed: Screenshot?,
    onView: (Screenshot) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusMemory = rememberFocusMemory(startKey = lastViewed?.key)
    val summary = when {
        shots == null -> null
        shots.isEmpty() -> stringResource(R.string.screenshots_none)
        else -> spokenList(
            pluralStringResource(R.plurals.screenshots_count, shots.size, shots.size),
            stringResource(R.string.screenshots_note),
        )
    }
    SettingsPage(
        title = stringResource(R.string.storage_screenshots),
        focusMemory = focusMemory,
        modifier = modifier,
        focusKey = shots == null,
        // 标题下面是说明，第一行图在它后面
        defaultRow = 1,
        info = summary,
        infoPending = shots == null,
    ) {
        item { Box(Modifier.padding(bottom = 8.dp)) { Paragraph(summary.orEmpty()) } }
        itemsIndexed(shots.orEmpty().chunked(COLUMNS), key = { _, row -> row.first().key }) { index, row ->
            ScreenshotRow(row, focusMemory, hasDefault = index == 0, onView)
        }
    }
}

@Composable
private fun ScreenshotRow(
    row: List<Screenshot>,
    focusMemory: FocusMemory,
    hasDefault: Boolean,
    onView: (Screenshot) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).loopsAround(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        row.forEachIndexed { index, shot ->
            ScreenshotCard(
                screenshot = shot,
                onClick = { onView(shot) },
                modifier = Modifier.weight(1f),
                cardModifier = Modifier.settingRow(focusMemory, shot.key, isDefault = hasDefault && index == 0),
            )
        }
        // 没排满的一行，图还是一样大
        repeat(COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun ScreenshotCard(
    screenshot: Screenshot,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cardModifier: Modifier = Modifier,
) {
    val time = screenshotTime(screenshot.takenAtMillis)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Card(
            onClick = onClick,
            modifier = cardModifier.fillMaxWidth().aspectRatio(16f / 9).spokenAs(time),
            shape = CardDefaults.shape(RoundedCornerShape(CORNER)),
            colors = CardDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            scale = CardDefaults.scale(focusedScale = 1.05f),
            border = CardDefaults.border(focusedBorder = cardFocusBorder(CORNER)),
        ) {
            AsyncImage(
                model = screenshot.file,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
        Text(
            text = time,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.belowCardBorder().notSpoken(),
        )
    }
}

/** “1月1日 21:05”，按界面语言和系统的 12/24 小时制写。只留 7 天，不用写年份。 */
@Composable
internal fun screenshotTime(millis: Long): String {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    return remember(millis, context, locale) {
        val date = SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "MMMd"), locale)
        "${date.format(Date(millis))} ${clockFormat(context).format(Date(millis))}"
    }
}

private val Screenshot.key get() = file.name

private const val COLUMNS = 4
private val CORNER = 8.dp
