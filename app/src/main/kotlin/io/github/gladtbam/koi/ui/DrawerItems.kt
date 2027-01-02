package io.github.gladtbam.koi.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.NavigationDrawerItem
import androidx.tv.material3.NavigationDrawerScope
import androidx.tv.material3.Text
import io.github.gladtbam.koi.R
import io.github.gladtbam.koi.core.data.SidebarKeys
import io.github.gladtbam.koi.core.icons.KoiIcon
import io.github.gladtbam.koi.core.icons.KoiIcons
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.ui.AccountAvatar
import io.github.gladtbam.koi.core.ui.notSpoken
import io.github.gladtbam.koi.core.ui.spokenAs
import io.github.gladtbam.koi.core.ui.spokenList

internal val SideItem.icon: KoiIcons
    get() = when (key) {
        SidebarKeys.SEARCH -> KoiIcons.Search
        SidebarKeys.HOME -> KoiIcons.Home
        SidebarKeys.HISTORY -> KoiIcons.History
        SidebarKeys.SYNC_PLAY -> KoiIcons.Group
        else -> library?.type?.icon() ?: KoiIcons.Folder
    }

@Composable
internal fun SideItem.label(): String = when (key) {
    SidebarKeys.SEARCH -> stringResource(R.string.nav_search)
    SidebarKeys.HOME -> stringResource(R.string.nav_home)
    SidebarKeys.HISTORY -> stringResource(R.string.nav_history)
    else -> library?.name.orEmpty()
}

/** 最上面的账号：收起时只有头像，展开后是名字。读屏时说明按下是换账号。 */
@Composable
internal fun NavigationDrawerScope.AccountItem(account: SwitchableAccount, onClick: () -> Unit) {
    NavigationDrawerItem(
        selected = false,
        onClick = onClick,
        modifier = Modifier.spokenAs(spokenList(account.name, stringResource(R.string.nav_switch_account))),
        leadingContent = { AccountAvatar(userName = account.name, image = account.avatar, size = 24.dp) },
    ) {
        Text(text = account.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.notSpoken())
    }
}

@Composable
internal fun NavigationDrawerScope.DrawerItem(
    icon: KoiIcons,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    NavigationDrawerItem(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        leadingContent = {
            // 收起时看不到文字，读屏要靠图标的说明
            KoiIcon(icon = icon, contentDescription = if (hasFocus) null else label, filled = selected)
        },
    ) {
        Text(text = label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun LibraryType.icon(): KoiIcons = when (this) {
    LibraryType.MOVIES -> KoiIcons.Movie
    LibraryType.TV_SHOWS -> KoiIcons.Tv
    LibraryType.COLLECTIONS -> KoiIcons.VideoLibrary
    else -> KoiIcons.Folder
}
