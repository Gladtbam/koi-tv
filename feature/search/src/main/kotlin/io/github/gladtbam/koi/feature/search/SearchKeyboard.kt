package io.github.gladtbam.koi.feature.search

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.screenWidth

/** 按了键盘上的一个键后的搜索词。 */
internal sealed interface SearchKey {
    data class Type(val char: Char) : SearchKey

    data object Delete : SearchKey

    data object Clear : SearchKey
}

/** 开头的空格没有用，不输入。 */
internal fun SearchKey.applyTo(text: String): String = when (this) {
    is SearchKey.Type -> if (char == ' ' && text.isBlank()) text else text + char
    SearchKey.Delete -> text.dropLast(1)
    SearchKey.Clear -> ""
}

/** 总是接在末尾，在输入法里移动过光标也一样。 */
internal fun TextFieldState.press(key: SearchKey) = setTextAndPlaceCursorAtEnd(key.applyTo(text.toString()))

/** 遥控器上的数字键、外接键盘上的字母和退格键，不用先移到对应的键上；别的键为 null。 */
internal fun searchKeyOf(event: KeyEvent): SearchKey? {
    if (event.type != KeyEventType.KeyDown) return null
    if (event.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_DEL) return SearchKey.Delete
    val char = event.nativeKeyEvent.unicodeChar.takeIf { it > 0 }?.toChar() ?: return null
    return SearchKey.Type(char).takeIf { char.isLetterOrDigit() }
}

/** 字母和数字键的排列，每行 [COLUMNS] 个，正好六行。 */
internal val SEARCH_KEYS: List<String> = (('a'..'z') + ('1'..'9') + '0').chunked(COLUMNS) { it.joinToString("") }

private const val COLUMNS = 6

/**
 * 搜索页左边的键盘：用方向键选字母和数字，不用每次打开系统输入法，配合拼音首字母找中文片名。
 */
@Composable
internal fun SearchKeyboard(onKey: (SearchKey) -> Unit, focusMemory: FocusMemory, modifier: Modifier = Modifier) {
    val keySize = searchKeySize()
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(KeyGap)) {
        SEARCH_KEYS.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(KeyGap)) {
                row.forEach { char ->
                    Key(
                        label = char.toString(),
                        width = keySize,
                        height = keySize,
                        onClick = { onKey(SearchKey.Type(char)) },
                        modifier = Modifier.restorableFocus(focusMemory, key = "$KEY_PREFIX$char", isDefault = char == 'a'),
                    )
                }
            }
        }
        val actionWidth = keySize * 2 + KeyGap
        Row(horizontalArrangement = Arrangement.spacedBy(KeyGap)) {
            ActionKey(stringResource(R.string.search_key_space), SearchKey.Type(' '), actionWidth, keySize, onKey, focusMemory)
            ActionKey(stringResource(R.string.search_key_delete), SearchKey.Delete, actionWidth, keySize, onKey, focusMemory)
            ActionKey(stringResource(R.string.search_key_clear), SearchKey.Clear, actionWidth, keySize, onKey, focusMemory)
        }
    }
}

/** 界面放得很大时屏幕也就矮了，键小一些才放得下六行。 */
@Composable
private fun searchKeySize(): Dp = if (screenWidth() < 840.dp) 34.dp else 42.dp

@Composable
internal fun searchKeyboardWidth(): Dp = searchKeySize() * COLUMNS + KeyGap * (COLUMNS - 1)

@Composable
private fun ActionKey(
    label: String,
    key: SearchKey,
    width: Dp,
    height: Dp,
    onKey: (SearchKey) -> Unit,
    focusMemory: FocusMemory,
) = Key(
    label = label,
    width = width,
    height = height,
    onClick = { onKey(key) },
    modifier = Modifier.restorableFocus(focusMemory, key = "$KEY_PREFIX$key"),
    small = true,
)

@Composable
private fun Key(label: String, width: Dp, height: Dp, onClick: () -> Unit, modifier: Modifier = Modifier, small: Boolean = false) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(width, height),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
    ) {
        Box(modifier = Modifier.size(width, height), contentAlignment = Alignment.Center) {
            Text(text = label, style = if (small) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium, maxLines = 1)
        }
    }
}

private val KeyGap = 4.dp
private const val KEY_PREFIX = "key/"
