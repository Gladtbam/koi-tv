package io.github.gladtbam.koi.core.ui

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription

/*
 * 读屏（TalkBack）念的内容。控件里的文字它自己会念，这里补上看得见、念不出来的：只有图片的卡片、开关的状态、
 * 刚打开的页面和面板的标题、过一会儿就消失的提示。读屏跟着焦点走，不能获得焦点的文字不会念。
 */

/** 读屏是不是开着。 */
@Composable
fun isScreenReaderOn(): Boolean {
    val context = LocalContext.current
    return remember(context) { context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true }
}

/** 焦点移上来时念 [text]，里面的文字不再念。 */
fun Modifier.spokenAs(text: String): Modifier = semantics { contentDescription = text }

/** 不念：同样的内容已经由旁边能获得焦点的控件念了。 */
fun Modifier.notSpoken(): Modifier = clearAndSetSemantics { }

/** 出现时、[text] 变化时马上念：页面、面板和对话框用标题，提示和出错用整句话。为 null 时不念。 */
fun Modifier.announced(text: String?): Modifier = if (text == null) this else semantics { paneTitle = text }

/** 同上，用于打字这类变得很快的内容：文字变了不用重组。为 null 时不念。 */
fun Modifier.announced(text: () -> String?): Modifier = semantics { text()?.let { paneTitle = it } }

/**
 * 控件现在的状态：开着还是关着、调到了多少。焦点移上来时和名字一起念，焦点没动、状态变了时也念。
 * 界面上写着同样内容的文字要用 [notSpoken] 去掉，不然念两遍。为 null 时没有状态：“再按一次确认”只在等确认时才有。
 */
fun Modifier.spokenState(text: String?): Modifier = if (text == null) this else semantics { stateDescription = text }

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
