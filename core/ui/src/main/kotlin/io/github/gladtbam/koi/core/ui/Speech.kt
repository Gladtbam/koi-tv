package io.github.gladtbam.koi.core.ui

import android.content.Context
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * 读屏（TalkBack）念的内容。控件里的文字它自己会念，这里补上看得见、念不出来的：只有图片的卡片、开关的状态、
 * 刚打开的页面和面板的标题、过一会儿就消失的提示。读屏跟着焦点走，不能获得焦点的文字不会念。
 */

/** 读屏是不是开着。 */
@Composable
fun isScreenReaderOn(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
    }
}

/** 焦点移上来时念 [text]，里面的文字不再念。 */
fun Modifier.spokenAs(text: String): Modifier = semantics { contentDescription = text }

/** 不念：同样的内容已经由旁边能获得焦点的控件念了。 */
fun Modifier.notSpoken(): Modifier = clearAndSetSemantics { }

/**
 * 页面、面板和对话框打开时念标题 [title]，为 null 时不念。一个窗口里只放一个，标题出现后也不要变：
 * TalkBack 把它当作窗口的名字，几个一起变时只念最后的。页面里别的内容用 [spokenNow]。
 */
fun Modifier.announced(title: String?): Modifier = if (title == null) this else semantics { paneTitle = title }

/**
 * 出现时、[text] 变化时马上念：状态、出错、结果、正在输入的内容、“再按一次确认”。为 null 时不念。
 * 可能打断正在念的，所以打开页面时就有的内容不用它，接在 [announced] 的标题后面。
 * [delayMillis] 是等多久再念，这段时间里消失或变了就不念：“加载中”用 [LOADING_SPEECH_DELAY_MS]。
 */
fun Modifier.spokenNow(text: String?, delayMillis: Long = 300): Modifier =
    this then SpokenNowElement(text, delayMillis, SpokenWhen.SHOWN_OR_CHANGED)

/** 加载超过这么久才念“加载中”，很快就好时不打断别的。 */
const val LOADING_SPEECH_DELAY_MS = 2_000L

/**
 * 控件现在的状态：开着还是关着、调到了多少。焦点移上来时和名字一起念，用左右键改了也念。
 * 界面上写着同样内容的文字要用 [notSpoken] 去掉，不然念两遍。按确认键切换的用 [spokenToggle]。
 */
fun Modifier.spokenState(text: String): Modifier = semantics { stateDescription = text }

/** 按确认键切换的状态（收藏、看过），同 [spokenState]。TalkBack 不念按下以后状态的变化，变了在这里念。 */
fun Modifier.spokenToggle(text: String): Modifier = spokenState(text).spokenWhenChanged(text)

/**
 * 焦点在这个控件上时，[text] 变了就念：按下以后控件上的文字变了，焦点没动，TalkBack 自己不会念。为 null 时不念。
 * 焦点不在时不念：页面刚打开、内容还在读的时候也会变。
 */
fun Modifier.spokenWhenChanged(text: String?): Modifier =
    this then SpokenNowElement(text, delayMillis = 300, SpokenWhen.CHANGED_IN_FOCUS)

/** 同 [spokenWhenChanged]，用在不能获得焦点的文字上，比如面板的说明。 */
internal fun Modifier.spokenChanges(text: String?): Modifier =
    this then SpokenNowElement(text, delayMillis = 300, SpokenWhen.CHANGED)

/** 进度在变时读屏念的内容，配合 [spokenNow]、[spokenWhenChanged]：[stage] 变了，或者 [percent] 每过四分之一才换成现在的 [text]，不一直念。 */
@Composable
fun spokenProgress(stage: Any, percent: Int, text: String): String = remember(stage, percent / 25) { text }

/** 所在的内容消失时，正在念的停下来：长的说明关掉以后，不再接着念完剩下的几句。 */
@Composable
fun StopSpeakingWhenGone() {
    val context = LocalContext.current
    DisposableEffect(context) {
        onDispose { stopSpeaking(context) }
    }
}

/** 正在念的停下来。 */
fun stopSpeaking(context: Context) {
    val manager = context.getSystemService(AccessibilityManager::class.java)
    // 刚好在这时关掉读屏会抛异常
    if (manager?.isEnabled == true) runCatching { manager.interrupt() }
}

/** 把几段内容连成一句，念的时候中间有停顿；空的跳过。 */
@Composable
@ReadOnlyComposable
fun spokenList(vararg parts: String?): String =
    parts.filterNot { it.isNullOrBlank() }.joinToString(stringResource(R.string.ui_spoken_separator))

/** 播放位置念成“12 分 34 秒”；写成 12:34 会念成几点几分。 */
@Composable
fun spokenTime(millis: Long): String {
    val seconds = millis.coerceAtLeast(0) / 1000
    val locale = LocalConfiguration.current.locales[0]
    // 播放时进度一直在刷新，秒数没变就不重新生成
    return remember(seconds, locale) {
        val measures = listOf(
            Measure(seconds / 3600, MeasureUnit.HOUR),
            Measure(seconds / 60 % 60, MeasureUnit.MINUTE),
            Measure(seconds % 60, MeasureUnit.SECOND),
        ).dropWhile { it.unit != MeasureUnit.SECOND && it.number.toLong() == 0L }
        MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.WIDE).formatMeasures(*measures.toTypedArray())
    }
}

private enum class SpokenWhen { SHOWN_OR_CHANGED, CHANGED, CHANGED_IN_FOCUS }

private data class SpokenNowElement(val text: String?, val delayMillis: Long, val spokenWhen: SpokenWhen) :
    ModifierNodeElement<SpokenNowNode>() {
    override fun create() = SpokenNowNode(text, delayMillis, spokenWhen)

    override fun update(node: SpokenNowNode) = node.update(text, delayMillis)

    override fun InspectorInfo.inspectableProperties() {
        name = "spokenNow"
        properties["text"] = text
    }
}

private class SpokenNowNode(
    private var text: String?,
    private var delayMillis: Long,
    private val spokenWhen: SpokenWhen,
) : Modifier.Node(),
    CompositionLocalConsumerModifierNode,
    FocusEventModifierNode {

    private var job: Job? = null
    private var focused = false

    override fun onAttach() {
        if (spokenWhen == SpokenWhen.SHOWN_OR_CHANGED) speak()
    }

    override fun onFocusEvent(focusState: FocusState) {
        focused = focusState.hasFocus
    }

    fun update(text: String?, delayMillis: Long) {
        this.delayMillis = delayMillis
        if (text == this.text) return
        this.text = text
        if (spokenWhen != SpokenWhen.CHANGED_IN_FOCUS || focused) speak()
    }

    private fun speak() {
        job?.cancel()
        val message = text ?: return
        job = coroutineScope.launch {
            // 连着变的内容（打字、搜索）只念最后停下来的
            delay(delayMillis)
            // 官方建议改用窗格标题或实时区域，这里都不合适：窗格标题一个窗口只能有一个，实时区域刚出现时不念
            @Suppress("DEPRECATION")
            currentValueOf(LocalView).announceForAccessibility(message)
        }
    }
}
