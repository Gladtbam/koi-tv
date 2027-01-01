package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.model.PhoneField
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** 手机要打开的网页。[urls] 为 null 时还在启动，为空时没连上局域网。 */
data class PhoneInputPage(val urls: List<String>? = null, val failed: Boolean = false, val notAllowed: Boolean = false)

/** 在手机上填电视页面上的输入框，由应用提供，见 [PhoneInputButton]。 */
interface PhoneInput {
    val page: StateFlow<PhoneInputPage>

    /** 手机上发来的内容，没填的不在里面。 */
    val answers: Flow<Map<PhoneField, String>>

    /** 打开网页，[form] 是要填的输入框和现在的内容。 */
    fun open(form: Map<PhoneField, String>)

    fun close()
}

/** 没有时（预览、测试）不显示“用手机输入”。 */
val LocalPhoneInput = staticCompositionLocalOf<PhoneInput?> { null }

/**
 * “用手机输入”按钮，和“保存”“添加”放在一行。按下后右侧显示二维码，手机上发来的内容交给 [onFilled] 填进输入框，
 * 面板收起；用户再按一次保存才生效，所以 [onFilled] 最好把焦点移到保存的按钮上。[form] 是要填的输入框和现在的内容。
 */
@Composable
fun PhoneInputButton(
    form: () -> Map<PhoneField, String>,
    onFilled: (Map<PhoneField, String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val phone = LocalPhoneInput.current ?: return
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = modifier) { Text(stringResource(R.string.ui_phone_input)) }
    if (open) {
        PhoneInputPanel(
            phone = phone,
            form = form,
            onFilled = {
                // 先收起再通知：通知后焦点会移动
                open = false
                onFilled(it)
            },
            onDismiss = { open = false },
        )
    }
}

@Composable
private fun PhoneInputPanel(
    phone: PhoneInput,
    form: () -> Map<PhoneField, String>,
    onFilled: (Map<PhoneField, String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val page by phone.page.collectAsStateWithLifecycle()
    val filled by rememberUpdatedState(onFilled)
    LifecycleStartEffect(phone) {
        phone.open(form())
        onStopOrDispose { phone.close() }
    }
    LaunchedEffect(phone) { phone.answers.collect { filled(it) } }
    val title = stringResource(R.string.ui_phone_input)
    SidePanelDialog(title = title, onDismiss = onDismiss) {
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            focus.tryRequestFocus()
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = KoiDimens.SafeAreaVertical)) {
            SidePanelHeader(title, description = null)
            LanAddress(
                urls = page.urls,
                failed = page.failed,
                notAllowed = page.notAllowed,
                hint = stringResource(R.string.ui_phone_input_hint),
                modifier = Modifier.focusRequester(focus),
            )
        }
    }
}
