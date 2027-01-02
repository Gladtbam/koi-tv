package io.github.gladtbam.koi.core.ui

import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.KoiDialog
import io.github.gladtbam.koi.core.designsystem.blocksPointer
import io.github.gladtbam.koi.core.designsystem.pointerTap
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme

/** 从右侧弹出的面板的宽度，还要加上 [KoiDimens.PanelInset]。 */
val SidePanelWidth = 420.dp

/** 面板打开时后面页面变暗的程度。 */
private const val PANEL_DIM_AMOUNT = 0.6f

/** 选项多于这么多时，左右键一次跳过 [PAGE_ROWS] 项。 */
private const val PAGING_THRESHOLD = 30
private const val PAGE_ROWS = 10

/**
 * 设置里的一项：一行写着名字和当前值，按下从右侧弹出 [ChoicePanel] 选。
 *
 * [detail] 是行里名字下面的一行说明；[panelDescription] 是面板里选项上方的说明，长的说明放这里。
 * 文字字幕样式这类要边选边看预览的，[closeOnSelect] 设为 false、[dimBehind] 设为 false，
 * 选了面板不收起，后面的页面也不变暗。可以选几项时 [multiple] 设为 true。
 */
@Composable
fun <T> ChoiceSettingRow(
    title: String,
    value: String,
    options: List<T>,
    isSelected: (T) -> Boolean,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    panelDescription: String? = null,
    optionDetail: @Composable (T) -> String? = { null },
    closeOnSelect: Boolean = true,
    dimBehind: Boolean = true,
    enabled: Boolean = true,
    multiple: Boolean = false,
) {
    var open by remember { mutableStateOf(false) }
    ActionListItem(
        onClick = { open = true },
        modifier = modifier,
        enabled = enabled,
        headlineContent = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = detail?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
        trailingContent = { Text(value, Modifier.atMostHalf(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
    if (open) {
        ChoicePanel(
            title = title,
            options = options,
            isSelected = isSelected,
            label = label,
            onSelect = onSelect,
            onDismiss = { open = false },
            description = panelDescription,
            optionDetail = optionDetail,
            closeOnSelect = closeOnSelect,
            dimBehind = dimBehind,
            multiple = multiple,
        )
    }
}

/** 最多占这一行的一半：选了几个类型时名字很长，不能把标题挤没。 */
fun Modifier.atMostHalf(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = constraints.maxWidth / 2))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/**
 * 从右侧弹出的选择面板，盖在整个界面上：焦点只在面板里移动，打开时落在选中的那一项。
 * 返回键收起，焦点回到打开它的那一行。选项很多时（比如几百家制作公司）左右键一次跳过十项。
 *
 * 按住确认键打开时（卡片菜单），松开那一下会落在面板上，不算选中：要先重新按下才算。
 *
 * 可以选几项时 [multiple] 设为 true，前面画方框，按一下选中、再按一下取消。
 * 列的是要执行的几个操作（不是在几项里选一项）时，[showSelection] 设为 false，不画单选圆圈。
 */
@Composable
fun <T> ChoicePanel(
    title: String,
    options: List<T>,
    isSelected: (T) -> Boolean,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    description: String? = null,
    optionDetail: @Composable (T) -> String? = { null },
    closeOnSelect: Boolean = true,
    dimBehind: Boolean = true,
    showSelection: Boolean = true,
    multiple: Boolean = false,
    /** 接在选项下面的，比如相关的开关。 */
    footer: LazyListScope.() -> Unit = {},
) {
    SidePanelDialog(title = title, onDismiss = onDismiss, dimBehind = dimBehind) {
        val firstFocus = remember { FocusRequester() }
        val focusIndex = options.indexOfFirst(isSelected).coerceAtLeast(0)
        // 选项多时选中的那一项可能在屏幕外，没排版出来就拿不到焦点：一开始就滚到它上面几行
        val listState = rememberLazyListState(initialFirstVisibleItemIndex = (focusIndex - 3).coerceAtLeast(0))
        // 选项可能是后来才读出来的，焦点所在的那一项也可能被换掉（比如加入组以后只剩“离开”）：
        // 选项变了、面板里又没有焦点时，再把焦点放上去
        var listHasFocus by remember { mutableStateOf(false) }
        var initialFocusPlaced by remember { mutableStateOf(false) }
        LaunchedEffect(options) {
            // 等一帧，新选项排好版、焦点变化也传过来了再看
            withFrameNanos { }
            // 刚打开时对话框会自己把焦点给第一项，这时也要挪到选中的那一项上
            if (!initialFocusPlaced || !listHasFocus) {
                if (firstFocus.tryRequestFocus()) initialFocusPlaced = true
            }
        }
        val paged = options.size > PAGING_THRESHOLD
        var focusedIndex by remember { mutableIntStateOf(focusIndex) }
        var pageTarget by remember { mutableStateOf<Int?>(null) }
        val pageFocus = remember { FocusRequester() }
        LaunchedEffect(pageTarget) {
            val target = pageTarget ?: return@LaunchedEffect
            // 目标一般还没排版出来，先滚过去再给焦点
            listState.scrollToItem((target - 3).coerceAtLeast(0))
            withFrameNanos { }
            pageFocus.tryRequestFocus()
            pageTarget = null
        }
        // 标题和说明固定在上面，只有选项滚动：滚到下面的选项时也看得到在改哪一项
        Column(
            modifier = Modifier
                .ignoreEarlierConfirm()
                .fillMaxSize()
                .padding(start = 16.dp, end = 16.dp, top = KoiDimens.SafeAreaVertical),
        ) {
            val note = listOfNotNull(description, stringResource(R.string.ui_choice_paging).takeIf { paged })
            SidePanelHeader(title, note.ifEmpty { null }?.joinToString("\n"))
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { listHasFocus = it.hasFocus }
                    .onPreviewKeyEvent { event ->
                        val step = when (event.key) {
                            Key.DirectionLeft -> -PAGE_ROWS
                            Key.DirectionRight -> PAGE_ROWS
                            else -> return@onPreviewKeyEvent false
                        }
                        if (!paged) return@onPreviewKeyEvent false
                        if (event.type == KeyEventType.KeyDown) {
                            pageTarget = ((pageTarget ?: focusedIndex) + step).coerceIn(options.indices)
                        }
                        true
                    },
                contentPadding = PaddingValues(bottom = KoiDimens.SafeAreaVertical),
            ) {
                itemsIndexed(options) { index, option ->
                    TrackListItem(
                        headline = label(option),
                        supporting = optionDetail(option),
                        selected = isSelected(option),
                        onClick = {
                            // 先收起再通知：选界面语言会马上重建页面
                            if (closeOnSelect) onDismiss()
                            onSelect(option)
                        },
                        modifier = Modifier
                            .then(if (index == focusIndex) Modifier.focusRequester(firstFocus) else Modifier)
                            .then(if (index == pageTarget) Modifier.focusRequester(pageFocus) else Modifier)
                            .onFocusChanged { if (it.isFocused) focusedIndex = index },
                        showRadio = showSelection,
                        multiple = multiple,
                    )
                }
                footer()
            }
        }
    }
}

/** 选项上方的标题和说明。 */
@Composable
internal fun SidePanelHeader(title: String, description: String?) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleLarge,
        // 面板可能在 Surface 外面打开（卡片菜单），那里的默认文字颜色是黑的
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
    )
    if (description != null) {
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            // 面板开着时会变的说明（移到了第几行）：选了以后焦点不动，要另外念
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).spokenChanges(description),
        )
    }
}

/**
 * 从右侧弹出的面板的外框：盖在整个界面上，返回键收起。[dimBehind] 为 true 时后面的页面变暗。
 * 里面的标题、内容和焦点由 [content] 决定，[title] 给读屏在打开时念。
 */
@Composable
fun SidePanelDialog(title: String, onDismiss: () -> Unit, dimBehind: Boolean = true, content: @Composable () -> Unit) {
    KoiDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            if (dimBehind) {
                window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                window?.setDimAmount(PANEL_DIM_AMOUNT)
            } else {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            }
        }
        val visible = remember { MutableTransitionState(false) }.apply { targetState = true }
        // 点面板外面收起
        Box(modifier = Modifier.fillMaxSize().pointerTap(onDismiss), contentAlignment = Alignment.CenterEnd) {
            AnimatedVisibility(
                visibleState = visible,
                enter = if (LocalInterfaceEffects.current.animations) {
                    slideInHorizontally { it / 3 } + fadeIn()
                } else {
                    EnterTransition.None
                },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(SidePanelWidth + KoiDimens.PanelInset)
                        .announced(title)
                        .blocksPointer()
                        .background(if (dimBehind) KoiTheme.colors.sidePanel else KoiTheme.colors.sidePanelUndimmed)
                        .padding(end = KoiDimens.PanelInset),
                ) { content() }
            }
        }
    }
}
