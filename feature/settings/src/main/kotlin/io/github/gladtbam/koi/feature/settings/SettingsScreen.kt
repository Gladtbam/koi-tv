package io.github.gladtbam.koi.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.update.UpdateStatus
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.returnFocusOnEnter
import io.github.gladtbam.koi.feature.settings.category.AboutSettingsPage
import io.github.gladtbam.koi.feature.settings.category.AccountSettingsPage
import io.github.gladtbam.koi.feature.settings.category.AudioSettingsPage
import io.github.gladtbam.koi.feature.settings.category.InterfaceSettingsPage
import io.github.gladtbam.koi.feature.settings.category.PlaybackSettingsPage
import io.github.gladtbam.koi.feature.settings.category.RemoteSettingsPage
import io.github.gladtbam.koi.feature.settings.category.SubtitleSettingsPage
import kotlinx.coroutines.flow.first

/** 设置页：列出各个分类，按下打开。 */
@Composable
fun SettingsScreen(
    onOpenCategory: (SettingsCategory) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val update by viewModel.updateState.collectAsStateWithLifecycle()
    val newVersion = (update.status as? UpdateStatus.Available)?.update?.versionName
    SettingsCategories(onOpenCategory, onSearch, modifier, newVersion)
}

/** [newVersion] 是找到的新版本，写在“关于”那一行。 */
@Composable
private fun SettingsCategories(
    onOpen: (SettingsCategory) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    newVersion: String? = null,
) {
    val focusMemory = rememberFocusMemory()
    RestoreFocusEffect(focusMemory, Unit)
    Surface(modifier = modifier.fillMaxSize().announced(stringResource(R.string.settings_title))) {
        // 两列正好一屏放下全部分类，界面放大后才要往下滚
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            // 从左侧导航回来时回到原来的分类
            modifier = Modifier
                .focusMemoryContainer(focusMemory)
                .returnFocusOnEnter(focusMemory),
            contentPadding = PaddingValues(
                horizontal = KoiDimens.SafeAreaHorizontal,
                vertical = KoiDimens.SafeAreaVertical,
            ),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineMedium,
                )
            }
            item(key = "search") {
                CategoryCard(
                    title = stringResource(R.string.settings_search),
                    detail = stringResource(R.string.settings_search_detail),
                    onClick = onSearch,
                    modifier = Modifier.restorableFocus(focusMemory, "search"),
                )
            }
            items(SettingsCategory.entries, key = { it.name }) { category ->
                val (title, detail) = categoryText(category)
                CategoryCard(
                    title = stringResource(title),
                    detail = if (category == SettingsCategory.ABOUT && newVersion != null) {
                        stringResource(R.string.settings_about_new_version, newVersion)
                    } else {
                        stringResource(detail)
                    },
                    onClick = { onOpen(category) },
                    modifier = Modifier.restorableFocus(
                        focusMemory,
                        key = category.name,
                        isDefault = category == SettingsCategory.entries.first(),
                    ),
                )
            }
        }
    }
}

/** 一个分类。说明最多两行，最小的高度放得下两行，所以同一排的两张一样高。 */
@Composable
private fun CategoryCard(title: String, detail: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(MaterialTheme.shapes.medium),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
    ) {
        Column(
            modifier = Modifier.heightIn(min = 100.dp).padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(
                text = detail,
                modifier = Modifier.alpha(0.8f),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

internal val SettingsCategory.titleRes: Int get() = categoryText(this).first

private fun categoryText(category: SettingsCategory): Pair<Int, Int> = when (category) {
    SettingsCategory.ACCOUNTS -> R.string.settings_accounts to R.string.settings_accounts_detail
    SettingsCategory.INTERFACE -> R.string.settings_interface to R.string.settings_interface_detail
    SettingsCategory.PLAYBACK -> R.string.settings_playback to R.string.settings_playback_detail
    SettingsCategory.AUDIO -> R.string.settings_audio to R.string.settings_audio_detail
    SettingsCategory.SUBTITLES -> R.string.settings_subtitles to R.string.settings_subtitles_detail
    SettingsCategory.REMOTE -> R.string.settings_remote to R.string.settings_remote_detail
    SettingsCategory.ABOUT -> R.string.settings_about to R.string.settings_about_detail
}

/** 一个分类里的设置，从 [SettingsScreen] 打开。 */
@Composable
fun SettingsCategoryScreen(
    category: SettingsCategory,
    onOpen: (SettingsDestination) -> Unit,
    modifier: Modifier = Modifier,
    /** 打开时焦点放在哪一行，从搜索设置打开时用；为 null 时放在第一行。 */
    row: String? = null,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val focusMemory = rememberFocusMemory(row)
    when (category) {
        SettingsCategory.ACCOUNTS -> AccountSettingsPage(viewModel, focusMemory, onOpen, modifier)
        SettingsCategory.INTERFACE -> InterfaceSettingsPage(viewModel, focusMemory, onOpen, modifier)
        SettingsCategory.PLAYBACK -> PlaybackSettingsPage(viewModel, focusMemory, onOpen, modifier)
        SettingsCategory.AUDIO -> AudioSettingsPage(viewModel, focusMemory, onOpen, modifier)
        SettingsCategory.SUBTITLES -> SubtitleSettingsPage(viewModel, focusMemory, onOpen, modifier)
        SettingsCategory.REMOTE -> RemoteSettingsPage(viewModel, focusMemory, onOpen, modifier)
        SettingsCategory.ABOUT -> AboutSettingsPage(viewModel, focusMemory, onOpen, modifier)
    }
}

/** 一节的标题，下面是一组设置。 */
@Composable
internal fun SectionTitle(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(top = 24.dp, bottom = 4.dp),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Preview(device = "id:tv_1080p")
@Composable
private fun SettingsPreview() {
    KoiTheme { SettingsCategories(onOpen = {}, onSearch = {}, newVersion = "0.18.0") }
}
