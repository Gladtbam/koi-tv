package io.github.gladtbam.koi.feature.search

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.IconButton
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.search.PhoneQuery
import io.github.gladtbam.koi.core.designsystem.component.KoiTextField
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.icons.KoiIcon
import io.github.gladtbam.koi.core.icons.KoiIcons
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.Person
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.CardRow
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.LOADING_SPEECH_DELAY_MS
import io.github.gladtbam.koi.core.ui.LanUrls
import io.github.gladtbam.koi.core.ui.LetterKeyboard
import io.github.gladtbam.koi.core.ui.OtherServerTitles
import io.github.gladtbam.koi.core.ui.PersonCard
import io.github.gladtbam.koi.core.ui.PosterCard
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.ThumbCard
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.letterKeyOf
import io.github.gladtbam.koi.core.ui.letterKeyboardWidth
import io.github.gladtbam.koi.core.ui.loadErrorMessage
import io.github.gladtbam.koi.core.ui.press
import io.github.gladtbam.koi.core.ui.refocusWhenGone
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.returnFocusOnEnter
import io.github.gladtbam.koi.core.ui.returnFocusToLast
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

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
    viewModel: SearchViewModel = hiltViewModel(),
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

    val context = LocalContext.current
    val voicePrompt = stringResource(R.string.search_voice_prompt)
    val voiceIntent = remember(voicePrompt) {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, voicePrompt)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    }
    // Android 11 起要在清单的 <queries> 里声明，才查得到别的应用
    val voiceAvailable = remember(voiceIntent) { voiceIntent.resolveActivity(context.packageManager) != null }
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (result.resultCode == Activity.RESULT_OK && !spoken.isNullOrEmpty()) {
            textState.setTextAndPlaceCursorAtEnd(spoken)
            viewModel.submit(spoken)
        }
    }

    SearchContent(
        uiState = uiState,
        textState = textState,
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
        onVoiceSearch = if (voiceAvailable) {
            {
                try {
                    voiceLauncher.launch(voiceIntent)
                } catch (_: ActivityNotFoundException) {
                    // 语音输入在页面打开后被卸载或停用了，按了没反应就是
                }
            }
        } else {
            null
        },
        modifier = modifier,
    )
}

@Composable
internal fun SearchContent(
    uiState: SearchUiState,
    textState: TextFieldState,
    onSubmit: () -> Unit,
    onRetry: () -> Unit,
    onItemClick: (MediaItem) -> Unit,
    onItemMenu: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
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

    Row(
        // 从左侧导航回来时回到原来的控件
        modifier = modifier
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
        Column(
            modifier = Modifier
                .padding(start = KoiDimens.SafeAreaHorizontal, top = KoiDimens.SafeAreaVertical)
                .width(letterKeyboardWidth())
                .focusRequester(inputArea)
                // 从结果回来时焦点在上次按的键上
                .returnFocusToLast(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                // 按钮和输入框的框对齐，不和上面的标题对齐
                verticalAlignment = Alignment.Bottom,
            ) {
                KoiTextField(
                    state = textState,
                    label = stringResource(R.string.search_label),
                    placeholder = stringResource(R.string.search_placeholder),
                    imeAction = ImeAction.Search,
                    onImeAction = onSubmit,
                    modifier = Modifier
                        .weight(1f)
                        .restorableFocus(focusMemory, key = FIELD_KEY),
                )
                if (onVoiceSearch != null) {
                    VoiceButton(
                        onClick = onVoiceSearch,
                        modifier = Modifier.restorableFocus(focusMemory, key = VOICE_KEY),
                    )
                }
            }
            LetterKeyboard(onKey = textState::press, focusMemory = focusMemory)
            SpokenQuery(textState)
        }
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
                .focusProperties { onExit = { if (requestedFocusDirection == FocusDirection.Up) cancelFocusChange() } }
                .returnFocusToLast(),
            contentPadding = PaddingValues(vertical = KoiDimens.SafeAreaVertical),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            results(
                uiState = uiState,
                focusMemory = focusMemory,
                history = history,
                phoneUrls = phoneUrls,
                onRetry = { fromInputArea(onRetry) },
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

/** 右边能获得焦点的控件，用来判断焦点所在的那一项还在不在。 */
private fun SearchUiState.focusKeys(history: List<String>): Set<String> = buildSet {
    fun addRows(prefix: String, rows: List<SearchRow>) =
        rows.forEach { row -> row.items.forEach { add(resultKey(prefix, row, it)) } }
    when (val content = content) {
        is SearchContent.Results -> {
            addRows("", content.rows)
            content.people.forEach { add(personKey(it)) }
        }
        is SearchContent.Error -> add(RETRY_KEY)
        SearchContent.Idle -> if (history.isNotEmpty()) {
            history.forEach { add("$HISTORY_KEY/$it") }
            add("$HISTORY_KEY-clear")
        }
        SearchContent.Loading, SearchContent.NoResults -> Unit
    }
    if (content != SearchContent.Loading) others.forEach { addRows("${it.account}/", it.rows) }
}

private fun resultKey(prefix: String, row: SearchRow, item: MediaItem) = "$prefix${row.category}/${item.id}"

private fun personKey(person: Person) = "$PEOPLE_KEY/${person.id}"

/** 焦点在键盘上，读屏不念输入框里的字：每按一个键念一遍输入的内容。单独一个函数，打字时不用重组整个页面。 */
@Composable
private fun SpokenQuery(textState: TextFieldState) {
    Spacer(Modifier.spokenNow(textState.text.toString().ifEmpty { null }))
}

/** 键盘右边的内容：搜索结果，或者最近搜过的词。 */
private fun LazyListScope.results(
    uiState: SearchUiState,
    focusMemory: FocusMemory,
    history: List<String>,
    phoneUrls: List<String>,
    onRetry: () -> Unit,
    onItemClick: (MediaItem) -> Unit,
    onItemMenu: (MediaItem) -> Unit,
    onOtherItemClick: (account: String, item: MediaItem) -> Unit,
    onOpenPerson: (personId: String) -> Unit,
    onHistoryClick: (String) -> Unit,
    onClearHistory: () -> Unit,
) {
    when (val content = uiState.content) {
        SearchContent.Idle -> {
            item(key = STATUS_KEY) {
                Column(modifier = Modifier.padding(ResultsPadding), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    StatusText(stringResource(R.string.search_hint))
                    if (phoneUrls.isNotEmpty()) PhoneInput(phoneUrls)
                }
            }
            historyItems(history, focusMemory, onHistoryClick, onClearHistory)
        }
        SearchContent.Loading -> item(key = STATUS_KEY) {
            val text = stringResource(R.string.search_loading)
            StatusText(text, Modifier.padding(ResultsPadding).spokenNow(text, LOADING_SPEECH_DELAY_MS))
        }
        SearchContent.NoResults -> item(key = STATUS_KEY) {
            val text = stringResource(R.string.search_no_results, uiState.query)
            StatusText(text, Modifier.padding(ResultsPadding).spokenNow(text))
        }
        is SearchContent.Error -> item(key = STATUS_KEY) { ErrorMessage(content.error, focusMemory, onRetry) }
        is SearchContent.Results -> {
            items(content.rows, key = { it.category.name }) { row ->
                ResultRow(row, row.category.title(), focusMemory, focusKeyPrefix = "", onItemClick, onItemMenu)
            }
            if (content.people.isNotEmpty()) {
                item(key = PEOPLE_KEY) { PeopleRow(content.people, focusMemory, onOpenPerson) }
            }
        }
    }
    // 当前账号的还没搜完时先不列，免得后面插进来的行把焦点挤走
    if (uiState.content == SearchContent.Loading) return
    uiState.others.forEach { other ->
        items(other.rows, key = { "${other.account}/${it.category.name}" }) { row ->
            OtherServerTitles {
                ResultRow(
                    row = row,
                    title = joinWithDot(listOf(row.category.title(), other.serverName)),
                    focusMemory = focusMemory,
                    focusKeyPrefix = "${other.account}/",
                    onItemClick = { onOtherItemClick(other.account, it) },
                    // 卡片菜单里的操作都是对当前账号做的
                    onItemMenu = null,
                )
            }
        }
    }
}

/** 一类结果一行。[onItemMenu] 为 null 时长按没有菜单。 */
@Composable
private fun ResultRow(
    row: SearchRow,
    title: String,
    focusMemory: FocusMemory,
    focusKeyPrefix: String,
    onItemClick: (MediaItem) -> Unit,
    onItemMenu: ((MediaItem) -> Unit)?,
) {
    CardRow(title = title, startPadding = ResultsStartPadding) {
        items(row.items, key = { it.id }) { item ->
            val cardModifier = Modifier.restorableFocus(focusMemory, key = resultKey(focusKeyPrefix, row, item))
            val onLongClick = onItemMenu?.let { { it(item) } }
            if (row.category.landscape) {
                ThumbCard(item, onClick = { onItemClick(item) }, modifier = cardModifier, onLongClick = onLongClick)
            } else {
                PosterCard(item, onClick = { onItemClick(item) }, modifier = cardModifier, onLongClick = onLongClick)
            }
        }
    }
}

/** 名字匹配的演职人员，卡片和详情页的“演职人员”一样。 */
@Composable
private fun PeopleRow(people: List<Person>, focusMemory: FocusMemory, onOpenPerson: (personId: String) -> Unit) {
    CardRow(title = stringResource(R.string.search_row_people), startPadding = ResultsStartPadding) {
        items(people, key = { it.id }) { person ->
            PersonCard(
                name = person.name,
                subtitle = null,
                image = person.image,
                onClick = { onOpenPerson(person.id) },
                modifier = Modifier.restorableFocus(focusMemory, key = personKey(person)),
            )
        }
    }
}

/** 在手机上输入用的二维码和地址。 */
@Composable
private fun PhoneInput(urls: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.search_phone),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LanUrls(urls, style = MaterialTheme.typography.titleMedium, compact = true)
    }
}

/** 最近搜过的词，一行一个，最后是清空按钮。 */
private fun LazyListScope.historyItems(
    history: List<String>,
    focusMemory: FocusMemory,
    onClick: (String) -> Unit,
    onClear: () -> Unit,
) {
    if (history.isEmpty()) return
    item(key = HISTORY_KEY) {
        // 各行放在同一项里，行距比搜索结果小
        Column(modifier = Modifier.padding(ResultsPadding)) {
            Text(
                text = stringResource(R.string.search_history),
                modifier = Modifier.padding(bottom = 4.dp),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            history.forEach { query ->
                key(query) {
                    ActionListItem(
                        onClick = { onClick(query) },
                        modifier = Modifier.restorableFocus(focusMemory, key = "$HISTORY_KEY/$query"),
                        headlineContent = { Text(query, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            Button(
                onClick = onClear,
                modifier = Modifier.padding(top = 12.dp).restorableFocus(focusMemory, key = "$HISTORY_KEY-clear"),
            ) {
                Text(stringResource(R.string.search_history_clear))
            }
        }
    }
}

@Composable
private fun VoiceButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    IconButton(
        onClick = onClick,
        modifier = modifier
            .size(VoiceButtonSize)
            .onFocusChanged { focused = it.isFocused },
    ) {
        KoiIcon(icon = KoiIcons.Mic, contentDescription = stringResource(R.string.search_voice), filled = focused)
    }
}

@Composable
private fun StatusText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ErrorMessage(error: ServerError, focusMemory: FocusMemory, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.padding(ResultsPadding),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val text = stringResource(error.loadErrorMessage())
        StatusText(text, Modifier.spokenNow(text))
        Button(onClick = onRetry, modifier = Modifier.restorableFocus(focusMemory, key = RETRY_KEY)) {
            Text(stringResource(UiR.string.ui_retry))
        }
    }
}

/** 单集和视频用横版卡片，其余用竖版海报。 */
private val SearchCategory.landscape: Boolean
    get() = this == SearchCategory.EPISODES || this == SearchCategory.VIDEOS

@Composable
private fun SearchCategory.title(): String = stringResource(
    when (this) {
        SearchCategory.MOVIES -> R.string.search_row_movies
        SearchCategory.SERIES -> R.string.search_row_series
        SearchCategory.EPISODES -> R.string.search_row_episodes
        SearchCategory.VIDEOS -> R.string.search_row_videos
        SearchCategory.COLLECTIONS -> R.string.search_row_collections
    },
)

private const val FIELD_KEY = "field"
private const val VOICE_KEY = "voice"
private const val RETRY_KEY = "retry"
private const val STATUS_KEY = "status"
private const val HISTORY_KEY = "history"
private const val PEOPLE_KEY = "people"

/** 结果离左边键盘的距离，卡片获得焦点放大时不会碰到键盘。 */
private val ResultsStartPadding = 32.dp
private val ResultsPadding = PaddingValues(start = ResultsStartPadding, end = KoiDimens.SafeAreaHorizontal)

/** 和输入框的框一样高：上下各 12dp 内边距加一行 24sp 的文字。 */
private val VoiceButtonSize = 48.dp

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
