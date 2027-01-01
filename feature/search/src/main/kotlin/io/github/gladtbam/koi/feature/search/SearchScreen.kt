package io.github.gladtbam.koi.feature.search

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import io.github.gladtbam.koi.core.data.search.PhoneQuery
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.Person
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.ui.LetterKeyboard
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.letterKeyOf
import io.github.gladtbam.koi.core.ui.press
import io.github.gladtbam.koi.core.ui.refocusWhenGone
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.returnFocusOnEnter
import io.github.gladtbam.koi.core.ui.returnFocusToLast
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * 搜索页：左边是输入框和 Koi 自己的键盘（[LetterKeyboard]），右边每一类结果一行，边输入边出。
 *
 * 进入页面时焦点在键盘的第一个键上。要输入汉字时移到输入框上按确认键，打开系统的输入法。
 * 从详情页返回时焦点回到原来那张卡片，输入的文字和结果都还在。
 *
 * 输入框右边的麦克风按钮打开系统的语音输入，说完把文字填进输入框并马上搜。
 * 很多盒子没有语音输入，这时不显示这个按钮。Koi 自己不录音，不用麦克风权限。
 *
 * 没输入时右边列出最近搜过的词，选一个直接搜；上面是二维码，手机扫开后在手机上输入，电视上跟着出结果。
 *
 * [onOtherItemClick] 打开的是另一台服务器上的条目，[SearchViewModel.switchTo] 会接着换到那个账号。
 */
@Composable
fun SearchScreen(
    onItemClick: (MediaItem) -> Unit,
    onItemMenu: (MediaItem) -> Unit,
    onOtherItemClick: (account: String, item: MediaItem) -> Unit,
    onOpenPerson: (personId: String) -> Unit,
    modifier: Modifier = Modifier,
    /** 只搜这个媒体库，为 null 时搜全部。[libraryName] 是它的名称。 */
    libraryId: String? = null,
    libraryName: String? = null,
    viewModel: SearchViewModel = hiltViewModel<SearchViewModel, SearchViewModel.Factory>(
        creationCallback = { factory -> factory.create(libraryId) },
    ),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val phonePage by viewModel.phonePage.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel) {
        viewModel.startPhoneInput()
        onStopOrDispose { viewModel.stopPhoneInput() }
    }
    // 文字跟着页面状态保存，从详情页返回时还在
    val textState = rememberTextFieldState()
    LaunchedEffect(textState) {
        snapshotFlow { textState.text.toString() }.collect(viewModel::onQueryChange)
    }

    val voiceSearch = rememberVoiceSearch { spoken ->
        textState.setTextAndPlaceCursorAtEnd(spoken)
        viewModel.submit(spoken)
    }

    SearchContent(
        uiState = uiState,
        textState = textState,
        libraryName = libraryName,
        onSubmit = { viewModel.submit(textState.text.toString()) },
        onRetry = viewModel::retry,
        onItemMenu = onItemMenu,
        onItemClick = {
            viewModel.onResultOpened()
            onItemClick(it)
        },
        onOtherItemClick = { account, item ->
            viewModel.onResultOpened()
            onOtherItemClick(account, item)
            viewModel.switchTo(account)
        },
        onOpenPerson = {
            viewModel.onResultOpened()
            onOpenPerson(it)
        },
        history = history,
        onHistoryClick = { query ->
            textState.setTextAndPlaceCursorAtEnd(query)
            viewModel.submit(query)
        },
        onClearHistory = viewModel::clearHistory,
        phoneUrls = phonePage.addresses.orEmpty(),
        phoneQueries = viewModel.phoneQueries,
        onVoiceSearch = voiceSearch,
        modifier = modifier,
    )
}

@Composable
internal fun SearchContent(
    uiState: SearchUiState,
    textState: TextFieldState,
    onSubmit: () -> Unit,
    onRetry: (byUser: Boolean) -> Unit,
    onItemClick: (MediaItem) -> Unit,
    onItemMenu: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    libraryName: String? = null,
    onOtherItemClick: (account: String, item: MediaItem) -> Unit = { _, _ -> },
    onOpenPerson: (personId: String) -> Unit = {},
    history: List<String> = emptyList(),
    onHistoryClick: (String) -> Unit = {},
    onClearHistory: () -> Unit = {},
    phoneUrls: List<String> = emptyList(),
    phoneQueries: Flow<PhoneQuery> = emptyFlow(),
    onVoiceSearch: (() -> Unit)? = null,
) {
    val focusMemory = rememberFocusMemory()
    RestoreFocusEffect(focusMemory, Unit)
    val inputArea = remember { FocusRequester() }
    var inResults by remember { mutableStateOf(false) }
    val found = (uiState.content as? SearchContent.Results)?.let { results ->
        val people = stringResource(R.string.search_row_people).takeIf { results.people.isNotEmpty() }
        results.rows.map { it.category.title() } + listOfNotNull(people)
    }

    /** 焦点所在的控件会因为 [action] 消失，先把焦点交给左边，免得丢掉。 */
    fun fromInputArea(action: () -> Unit) {
        inputArea.tryRequestFocus()
        action()
    }

    val currentOnSubmit by rememberUpdatedState(onSubmit)
    LaunchedEffect(phoneQueries) {
        phoneQueries.collect { query ->
            fun apply() {
                textState.setTextAndPlaceCursorAtEnd(query.text)
                if (query.submit) currentOnSubmit()
            }
            // 焦点在结果或历史上时，文字一变它们就换掉了
            if (inResults) fromInputArea(::apply) else apply()
        }
    }

    val label = libraryName?.let { stringResource(R.string.search_label_library, it) }
        ?: stringResource(R.string.search_label)
    // 只搜一个媒体库时是单独的一页，没有侧栏给它底色和文字颜色；进来时读屏先念搜的是哪个库
    Surface(
        modifier = modifier.fillMaxSize().announced(libraryName?.let { label }),
        // 键盘上没有焦点的键是 surface 色，底色也用它就看不出来了
        colors = SurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
    ) {
        Row(
            // 从左侧导航回来时回到原来的控件
            modifier = Modifier
                .fillMaxSize()
                .focusMemoryContainer(focusMemory)
                .returnFocusOnEnter(focusMemory)
                .focusGroup()
                .onKeyEvent { event ->
                    val key = letterKeyOf(event) ?: return@onKeyEvent false
                    // 焦点在结果上时，文字一变结果就换掉了
                    if (inResults) fromInputArea { textState.press(key) } else textState.press(key)
                    true
                },
        ) {
            SearchInput(
                textState = textState,
                label = label,
                focusMemory = focusMemory,
                onSubmit = onSubmit,
                onVoiceSearch = onVoiceSearch,
                // 从结果回来时焦点在上次按的键上
                modifier = Modifier.focusRequester(inputArea).returnFocusToLast(),
            )
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    // 刚打完字就移过来，旧的结果马上会换成新的：右边还没有能停的地方时回到左边
                    .refocusWhenGone(
                        memory = focusMemory,
                        replacement = { gone -> gone.takeIf { it !in uiState.focusKeys(history) } },
                        onEmpty = { inputArea.tryRequestFocus() },
                    )
                    .onFocusChanged { inResults = it.hasFocus }
                    .spokenNow(found?.let { spokenList(*it.toTypedArray()) })
                    // 在第一行上按上键时留在原处，不跳到左上角的输入框或语音按钮
                    .focusProperties {
                        onExit = { if (requestedFocusDirection == FocusDirection.Up) cancelFocusChange() }
                    }
                    .returnFocusToLast(),
                contentPadding = PaddingValues(vertical = KoiDimens.SafeAreaVertical),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                searchResults(
                    uiState = uiState,
                    libraryName = libraryName,
                    focusMemory = focusMemory,
                    history = history,
                    phoneUrls = phoneUrls,
                    onRetry = { if (it || inResults) fromInputArea { onRetry(it) } else onRetry(false) },
                    onItemClick = onItemClick,
                    onItemMenu = onItemMenu,
                    onOtherItemClick = onOtherItemClick,
                    onOpenPerson = onOpenPerson,
                    onHistoryClick = { fromInputArea { onHistoryClick(it) } },
                    onClearHistory = { fromInputArea(onClearHistory) },
                )
            }
        }
    }
}

@Preview(device = "id:tv_1080p")
@Composable
private fun SearchResultsPreview() {
    val rows = listOf(
        SearchRow(
            SearchCategory.SERIES,
            listOf(MediaItem(id = "1", type = MediaType.SERIES, name = "冰海战记", productionYear = 2019)),
        ),
        SearchRow(
            SearchCategory.EPISODES,
            listOf(
                MediaItem(
                    id = "2",
                    type = MediaType.EPISODE,
                    name = "这里以外的另一个地方",
                    seriesName = "冰海战记",
                    seasonNumber = 1,
                    episodeNumber = 1,
                ),
            ),
        ),
    )
    KoiTheme {
        SearchContent(
            uiState = SearchUiState(
                query = "冰海",
                content = SearchContent.Results(rows, listOf(Person("3", "冰海 某", image = null))),
            ),
            textState = rememberTextFieldState("冰海"),
            onSubmit = {},
            onRetry = {},
            onItemClick = {},
            onItemMenu = {},
        )
    }
}
