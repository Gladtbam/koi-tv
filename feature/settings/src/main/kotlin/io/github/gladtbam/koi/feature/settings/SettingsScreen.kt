package io.github.gladtbam.koi.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.update.UpdateStatus
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.ui.ActionListItem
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

/** 一栏内容的最大宽度：电视上整行拉满太宽，眼睛要从左扫到右。 */
internal val ContentMaxWidth = 720.dp

/** 设置页：列出各个分类，按下打开。 */
@Composable
fun SettingsScreen(
    onOpenCategory: (SettingsCategory) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val update by viewModel.updateState.collectAsStateWithLifecycle()
    val newVersion = (update.status as? UpdateStatus.Available)?.update?.versionName
    SettingsCategories(onOpenCategory, modifier, newVersion)
}

/** [newVersion] 是找到的新版本，写在“关于”那一行。 */
@Composable
private fun SettingsCategories(onOpen: (SettingsCategory) -> Unit, modifier: Modifier = Modifier, newVersion: String? = null) {
    val focusMemory = rememberFocusMemory()
    RestoreFocusEffect(focusMemory, Unit)
    Surface(modifier = modifier.fillMaxSize().announced(stringResource(R.string.settings_title))) {
        LazyColumn(
            // 从左侧导航回来时回到原来的分类
            modifier = Modifier
                .focusMemoryContainer(focusMemory)
                .returnFocusOnEnter(focusMemory),
            contentPadding = PaddingValues(horizontal = KoiDimens.SafeAreaHorizontal, vertical = KoiDimens.SafeAreaVertical),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.padding(bottom = 16.dp),
                )
            }
            items(SettingsCategory.entries, key = { it.name }) { category ->
                val (title, detail) = categoryText(category)
                ActionListItem(
                    onClick = { onOpen(category) },
                    modifier = Modifier
                        .widthIn(max = ContentMaxWidth)
                        .restorableFocus(focusMemory, key = category.name, isDefault = category == SettingsCategory.entries.first()),
                    headlineContent = { Text(stringResource(title)) },
                    supportingContent = {
                        Text(
                            if (category == SettingsCategory.ABOUT && newVersion != null) {
                                stringResource(R.string.settings_about_new_version, newVersion)
                            } else {
                                stringResource(detail)
                            },
                        )
                    },
                )
            }
        }
    }
}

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
    viewModel: SettingsViewModel = hiltViewModel(),
) = when (category) {
    SettingsCategory.ACCOUNTS -> AccountSettingsPage(viewModel, onOpen, modifier)
    SettingsCategory.INTERFACE -> InterfaceSettingsPage(viewModel, onOpen, modifier)
    SettingsCategory.PLAYBACK -> PlaybackSettingsPage(viewModel, modifier)
    SettingsCategory.AUDIO -> AudioSettingsPage(viewModel, onOpen, modifier)
    SettingsCategory.SUBTITLES -> SubtitleSettingsPage(viewModel, onOpen, modifier)
    SettingsCategory.REMOTE -> RemoteSettingsPage(viewModel, onOpen, modifier)
    SettingsCategory.ABOUT -> AboutSettingsPage(viewModel, onOpen, modifier)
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
    KoiTheme { SettingsCategories(onOpen = {}, newVersion = "0.18.0") }
}
