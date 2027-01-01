package io.github.gladtbam.koi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.DrawerValue
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.ModalNavigationDrawer
import androidx.tv.material3.NavigationDrawerItem
import androidx.tv.material3.NavigationDrawerScope
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import androidx.tv.material3.rememberDrawerState
import io.github.gladtbam.koi.R
import io.github.gladtbam.koi.core.data.SidebarKeys
import io.github.gladtbam.koi.core.designsystem.blocksPointer
import io.github.gladtbam.koi.core.designsystem.pointerTap
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.icons.KoiIcon
import io.github.gladtbam.koi.core.icons.KoiIcons
import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.ui.AccountAvatar
import io.github.gladtbam.koi.core.ui.HoldReconnections
import io.github.gladtbam.koi.core.ui.LocalInterfaceEffects
import io.github.gladtbam.koi.core.ui.notSpoken
import io.github.gladtbam.koi.core.ui.spokenAs
import io.github.gladtbam.koi.core.ui.spokenList

/** 左侧导航能去的地方。 */
sealed interface TopLevel {
    data object Search : TopLevel

    data object Home : TopLevel

    /** 观看历史。 */
    data object History : TopLevel

    /** 媒体库 [id]。 */
    data class Library(val id: String) : TopLevel

    data object Settings : TopLevel
}

/**
 * 带左侧导航的页面：最上面是账号，最下面是设置，中间的搜索、首页、观看历史、媒体库和一起看由用户排，也可以不显示。
 *
 * 收起时只有一列图标，焦点移进来时展开并盖在页面上（页面不重新排版，低端设备上不卡）。
 * 简洁界面只有搜索、首页和设置。
 * 焦点移进来时先落在当前页面那一项上；在当前页面那一项上按确认键，焦点回到页面上原来的控件。
 */
@Composable
fun KoiDrawerScaffold(
    selected: TopLevel,
    /** 设置上面的各项，不显示的也在里面。 */
    items: List<SideItem>,
    onSelect: (TopLevel) -> Unit,
    onOpen: () -> Unit,
    content: @Composable () -> Unit,
    /** 正在用的账号，按下可以换一个；没有别的账号可换时为 null，不显示。 */
    account: SwitchableAccount? = null,
    onSwitchAccount: () -> Unit = {},
    /** 一起看那一项的文字；账号不能用一起看时为 null，不显示这一项。 */
    syncPlayLabel: String? = null,
    /** 在一起看的组里时为 true，图标用填充的。 */
    inSyncPlayGroup: Boolean = false,
    /** 一起看的面板开着，盖在导航上。 */
    syncPlayPanelOpen: Boolean = false,
    onOpenSyncPlay: () -> Unit = {},
) {
    // 简洁界面留着设置：要在那里才能关掉它
    val simple = LocalInterfaceEffects.current.simple
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val selectedItem = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val select: (TopLevel) -> Unit = { target ->
        if (target == selected) focusManager.moveFocus(FocusDirection.Right) else onSelect(target)
    }
    val syncPlay = remember { SyncPlayItem() }
    syncPlay.update(
        syncPlayLabel,
        inSyncPlayGroup,
        inUse = drawerState.currentValue == DrawerValue.Open || syncPlayPanelOpen,
    )
    val shown = items.listed(simple, canSyncPlay = syncPlay.label != null, keepsSyncPlay = syncPlay.stays)
    val entrance = shown.entrance(selected)
    // 收起时导航那一列露出的是这里的背景，和页面一样
    Surface(modifier = Modifier.fillMaxSize()) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = { value ->
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .background(
                            if (value == DrawerValue.Open) MaterialTheme.colorScheme.surface else Color.Transparent,
                        )
                        .then(if (value == DrawerValue.Open) Modifier.blocksPointer() else Modifier)
                        .padding(start = DrawerPaddingStart, end = 8.dp)
                        .padding(vertical = KoiDimens.SafeAreaVertical)
                        .onFocusChanged { if (it.hasFocus) onOpen() }
                        .focusRestorer(selectedItem)
                        .focusGroup()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (account != null && !simple) AccountItem(account = account, onClick = onSwitchAccount)
                    shown.forEach { item ->
                        // 在后台刷新后多了、少了一个媒体库时，焦点还在原来那个上
                        key(item.key) {
                            val target = item.target
                            DrawerItem(
                                icon = item.icon,
                                label = if (target == null) syncPlay.label.orEmpty() else item.label(),
                                selected = if (target == null) inSyncPlayGroup else target == selected,
                                onClick = { if (target == null) onOpenSyncPlay() else select(target) },
                                modifier = if (item == entrance) Modifier.focusRequester(selectedItem) else Modifier,
                            )
                        }
                    }
                    DrawerItem(
                        icon = KoiIcons.Settings,
                        label = stringResource(R.string.nav_settings),
                        selected = selected == TopLevel.Settings,
                        onClick = { select(TopLevel.Settings) },
                        modifier = if (entrance == null) Modifier.focusRequester(selectedItem) else Modifier,
                    )
                }
            },
        ) {
            // 抽屉是盖在页面上的，页面要自己让出收起时那一列。
            // 从导航回到页面时焦点回到原来的控件，而不是展开的抽屉右边最近的那个
            Box(
                modifier = Modifier
                    .padding(start = ContentInset)
                    .fadeStartEdge(MaterialTheme.colorScheme.surface)
                    .focusRestorer()
                    .focusGroup(),
            ) {
                HoldReconnections(hold = drawerState.currentValue == DrawerValue.Open, content)
                // 导航展开时点页面，只收起导航
                if (drawerState.currentValue == DrawerValue.Open) {
                    Box(modifier = Modifier.fillMaxSize().pointerTap { focusManager.moveFocus(FocusDirection.Right) })
                }
            }
        }
    }
}

/**
 * 导航里的“一起看”。离开组、账号暂时不能用一起看（电视刚从后台回来，还没重新问服务器）时，焦点可能还在它上面，
 * 等导航收起、面板关掉再去掉它。
 */
internal class SyncPlayItem {
    /** 显示的文字，为 null 时不列。 */
    var label: String? = null
        private set

    /** 设成了不显示也列出来。 */
    var stays = false
        private set

    /** 组合时调用，同样的参数调用几次都一样。[inUse] 是导航或者它的面板开着。 */
    fun update(label: String?, inGroup: Boolean, inUse: Boolean) {
        this.label = label ?: this.label.takeIf { inUse }
        stays = inGroup || (stays && inUse)
    }
}

/** 导航里列出哪几项。[keepsSyncPlay]：在一起看的组里时要能离开，设成不显示的也显示出来。简洁界面只有搜索和首页。 */
internal fun List<SideItem>.listed(simple: Boolean, canSyncPlay: Boolean, keepsSyncPlay: Boolean): List<SideItem> =
    filter { item ->
        when (item.key) {
            SidebarKeys.SYNC_PLAY -> canSyncPlay && (keepsSyncPlay || (item.shown && !simple))
            SidebarKeys.SEARCH, SidebarKeys.HOME -> item.shown
            else -> item.shown && !simple
        }
    }

/** 焦点移进来时先到哪一项：现在这一页（[selected]）的；它设成了不显示时是第一项，为 null 时是设置。 */
internal fun List<SideItem>.entrance(selected: TopLevel): SideItem? =
    firstOrNull { it.target == selected } ?: firstOrNull().takeIf { selected != TopLevel.Settings }

/** 按下这一项去哪里；一起看打开的是面板，为 null。 */
private val SideItem.target: TopLevel?
    get() = when (key) {
        SidebarKeys.SEARCH -> TopLevel.Search
        SidebarKeys.HOME -> TopLevel.Home
        SidebarKeys.HISTORY -> TopLevel.History
        else -> library?.let { TopLevel.Library(it.id) }
    }

private val SideItem.icon: KoiIcons
    get() = when (key) {
        SidebarKeys.SEARCH -> KoiIcons.Search
        SidebarKeys.HOME -> KoiIcons.Home
        SidebarKeys.HISTORY -> KoiIcons.History
        SidebarKeys.SYNC_PLAY -> KoiIcons.Group
        else -> library?.type?.icon() ?: KoiIcons.Folder
    }

@Composable
private fun SideItem.label(): String = when (key) {
    SidebarKeys.SEARCH -> stringResource(R.string.nav_search)
    SidebarKeys.HOME -> stringResource(R.string.nav_home)
    SidebarKeys.HISTORY -> stringResource(R.string.nav_history)
    else -> library?.name.orEmpty()
}

/** 最上面的账号：收起时只有头像，展开后是名字。读屏时说明按下是换账号。 */
@Composable
private fun NavigationDrawerScope.AccountItem(account: SwitchableAccount, onClick: () -> Unit) {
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
private fun NavigationDrawerScope.DrawerItem(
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

/**
 * 收起时图标的左边缘对齐电视安全区：导航项收起时宽 56dp，图标居中，左右各留 16dp。
 */
private val DrawerPaddingStart = KoiDimens.SafeAreaHorizontal - 16.dp

/**
 * 页面整体右移的距离。页面自己还有安全区的边距，加起来内容从 112dp 开始，
 * 和收起时导航项的右边缘（88dp）隔开 24dp。
 */
private val ContentInset = 64.dp

/** 页面左边缘渐隐的宽度，到收起时导航项的右边缘为止。 */
private val EdgeFadeWidth = 24.dp

/** 一排卡片往左滚时会伸到导航图标下面，和图标叠在一起看不清：靠近图标的地方渐隐成背景 [color]。 */
private fun Modifier.fadeStartEdge(color: Color): Modifier = drawWithCache {
    val width = EdgeFadeWidth.toPx()
    // 图标的右边缘以内（前三分之一）完全盖住
    val brush = Brush.horizontalGradient(0f to color, 1f / 3 to color, 1f to color.copy(alpha = 0f), endX = width)
    onDrawWithContent {
        drawContent()
        drawRect(brush, size = Size(width, size.height))
    }
}

private fun LibraryType.icon(): KoiIcons = when (this) {
    LibraryType.MOVIES -> KoiIcons.Movie
    LibraryType.TV_SHOWS -> KoiIcons.Tv
    LibraryType.COLLECTIONS -> KoiIcons.VideoLibrary
    else -> KoiIcons.Folder
}
