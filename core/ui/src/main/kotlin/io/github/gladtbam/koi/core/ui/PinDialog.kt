package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import io.github.gladtbam.koi.core.designsystem.RefuseRemoteInput
import io.github.gladtbam.koi.core.model.PinCheck
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 用方向键在数字盘上输入 PIN，遥控器有数字键时也可以直接按。输满 [length] 位自动提交，不用再按确认。
 *
 * [onPin] 核对不对时清空已输入的，并显示 [errorText]；输错太多次时说明要等多久，期间不接收输入。
 * 对了由调用方关掉对话框，或者换一个标题接着输下一遍。手机上按的键不接收，见 [RefuseRemoteInput]。
 */
@Composable
fun PinDialog(
    title: String,
    errorText: String,
    length: Int,
    onPin: suspend (String) -> PinCheck,
    onDismiss: () -> Unit,
    detail: String? = null,
) {
    var pin by remember { mutableStateOf("") }
    var last by remember { mutableStateOf<PinCheck>(PinCheck.Right) }
    val scope = rememberCoroutineScope()
    RefuseRemoteInput()
    LaunchedEffect(last) {
        val blocked = last as? PinCheck.Blocked ?: return@LaunchedEffect
        delay(blocked.waitMillis)
        last = PinCheck.Right
    }

    fun add(digit: Int) {
        // 正在核对刚输满的那一次时不再接收
        if (pin.length >= length || last is PinCheck.Blocked) return
        last = PinCheck.Right
        pin += digit
        if (pin.length < length) return
        val entered = pin
        scope.launch {
            last = onPin(entered)
            pin = ""
        }
    }

    fun delete() {
        if (pin.length < length) pin = pin.dropLast(1)
    }

    NumberDialog(
        title = title,
        // 说明和出错提示占同一个位置，出错时数字盘不会上下跳
        note = when (val check = last) {
            PinCheck.Right -> detail.orEmpty()
            PinCheck.Wrong -> errorText
            is PinCheck.Blocked -> blockedText(check.waitMillis)
        },
        isError = last != PinCheck.Right,
        onDigit = ::add,
        onDelete = ::delete,
        onDismiss = onDismiss,
    ) { PinDots(entered = pin.length, length = length) }
}

@Composable
private fun blockedText(waitMillis: Long): String {
    val seconds = ((waitMillis + 999) / 1000).toInt()
    if (seconds <= 60) return pluralStringResource(R.plurals.ui_pin_blocked_seconds, seconds, seconds)
    val minutes = (seconds + 59) / 60
    return pluralStringResource(R.plurals.ui_pin_blocked_minutes, minutes, minutes)
}

/** 账号的 PIN 有几位。 */
const val PIN_LENGTH = 4

/** 进入有 PIN 的账号 [userName] 前输入 PIN，选账号页和设置页共用。 */
@Composable
fun EnterPinDialog(userName: String, onPin: suspend (String) -> PinCheck, onDismiss: () -> Unit) {
    PinDialog(
        title = stringResource(R.string.ui_pin_title, userName),
        errorText = stringResource(R.string.ui_pin_wrong),
        length = PIN_LENGTH,
        onPin = onPin,
        onDismiss = onDismiss,
    )
}

/** 设置上了锁，打开它之前输入 PIN。 */
@Composable
fun EnterSettingsPinDialog(onPin: suspend (String) -> PinCheck, onDismiss: () -> Unit) {
    PinDialog(
        title = stringResource(R.string.ui_settings_pin_title),
        errorText = stringResource(R.string.ui_pin_wrong),
        length = PIN_LENGTH,
        onPin = onPin,
        onDismiss = onDismiss,
    )
}

/** 输入了几位就填几个点，不显示数字。 */
@Composable
private fun PinDots(entered: Int, length: Int) {
    val description = pluralStringResource(R.plurals.ui_pin_entered, entered, entered)
    Row(
        modifier = Modifier.spokenNow(description.takeIf { entered > 0 }).spokenAs(description),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        repeat(length) { index ->
            val color = MaterialTheme.colorScheme.onSurface
            Box(
                Modifier
                    .size(14.dp)
                    .then(
                        if (index < entered) {
                            Modifier.background(color, CircleShape)
                        } else {
                            Modifier.border(
                                1.5.dp,
                                color,
                                CircleShape,
                            )
                        },
                    ),
            )
        }
    }
}
