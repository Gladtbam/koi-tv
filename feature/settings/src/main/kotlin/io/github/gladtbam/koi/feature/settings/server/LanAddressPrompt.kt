package io.github.gladtbam.koi.feature.settings.server

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.LanAddresses
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.designsystem.RefuseRemoteInput
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerRoute
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.ui.PromptDialog
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.feature.settings.R
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 在局域网里找到了当前服务器、它又只填了外网地址时，问用户要不要添加局域网的。 */
@Composable
fun LanAddressPrompt(suppressed: Boolean, viewModel: LanAddressPromptViewModel = hiltViewModel()) {
    val question by viewModel.question.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel, suppressed) {
        viewModel.setVisible(!suppressed)
        onStopOrDispose { viewModel.setVisible(false) }
    }
    val asked = question.takeUnless { suppressed }
    // 已经有别的窗口开着（更新、崩溃报告、面板）时等它关掉，不盖在上面。自己打开以后页面也没有窗口焦点，不能因此关掉
    val inFront = LocalWindowInfo.current.isWindowFocused
    var opened by remember { mutableStateOf(false) }
    opened = asked != null && (opened || inFront)
    if (asked != null && opened) {
        LaunchedEffect(asked.server.id) { viewModel.onShown() }
        LanAddressDialog(
            asked,
            onAdd = viewModel::add,
            onLater = viewModel::later,
            onNever = viewModel::never,
        )
    }
}

/** 问的是 [server] 要不要添加 [address]。 */
data class LanAddressQuestion(val server: ServerInfo, val address: String, val step: Step = Step.ASKING) {
    enum class Step { ASKING, CONNECTING, FAILED }

    /** 服务器有 HTTPS 地址，这个却不是：以后不加密了，请求头也不发给它（[ServerRoute.httpsOnly]）。 */
    val losesEncryption: Boolean get() = !address.isHttps && server.allAddresses.any { it.isHttps }

    private val String.isHttps get() = startsWith("https:", ignoreCase = true)
}

@HiltViewModel
class LanAddressPromptViewModel @Inject constructor(
    private val sessions: SessionRepository,
    private val addresses: LanAddresses,
) : ViewModel() {
    private val visible = MutableStateFlow(false)

    private val _question = MutableStateFlow<LanAddressQuestion?>(null)
    val question: StateFlow<LanAddressQuestion?> = _question
    private var addJob: Job? = null

    init {
        viewModelScope.launch {
            val server = sessions.activeSession.map { it?.server }.distinctUntilChangedBy { it?.id }
            combine(server, visible) { server, visible -> server.takeIf { visible } }
                .distinctUntilChanged()
                .collectLatest { server ->
                    // 回来时还没回答的接着问，换了账号就不问了
                    if (server == null || _question.value?.server?.id == server.id) return@collectLatest
                    close()
                    // 刚打开时先让首页读内容
                    delay(SEARCH_DELAY)
                    // 这时的地址可能和进来时不同了：上次问过之后添加了，或者自己填了
                    val now = sessions.activeSession.first()?.server?.takeIf { it.id == server.id }
                        ?: return@collectLatest
                    _question.value = addresses.find(now)?.let { LanAddressQuestion(now, it) }
                }
        }
    }

    fun setVisible(visible: Boolean) {
        this.visible.value = visible
    }

    /** 问题显示出来了。 */
    fun onShown() {
        val asked = _question.value ?: return
        viewModelScope.launch { addresses.asked(asked.server) }
    }

    fun add() {
        val asked = _question.value ?: return
        if (addJob?.isActive == true) return
        _question.value = asked.copy(step = LanAddressQuestion.Step.CONNECTING)
        addJob = viewModelScope.launch {
            val added = addresses.accept(asked.server, asked.address)
            _question.update { it?.copy(step = LanAddressQuestion.Step.FAILED).takeIf { !added } }
        }
    }

    /** 以后再问。正在连接时停下来，什么也不改。 */
    fun later() = close()

    fun never() {
        val asked = _question.value ?: return
        close()
        viewModelScope.launch { addresses.decline(asked.server) }
    }

    private fun close() {
        addJob?.cancel()
        _question.value = null
    }

    companion object {
        val SEARCH_DELAY = 5.seconds
    }
}

@Composable
private fun LanAddressDialog(
    question: LanAddressQuestion,
    onAdd: () -> Unit,
    onLater: () -> Unit,
    onNever: () -> Unit,
) {
    // 手机遥控不能替用户同意：令牌会发到新地址
    RefuseRemoteInput()
    val title = stringResource(R.string.lan_address_title)
    val body = stringResource(R.string.lan_address_body, question.server.name)
    val address = stringResource(R.string.lan_address_value, question.address)
    val warning = stringResource(
        if (question.losesEncryption) R.string.lan_address_warning_unencrypted else R.string.lan_address_warning,
    )
    PromptDialog(spoken = spokenList(title, body, address, warning), onDismiss = onLater, maxWidth = 760.dp) { focus ->
        Text(title, style = MaterialTheme.typography.titleLarge)
        // 名称和地址都是对方报的，再长也不能把说明挤出屏幕
        Text(body, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
        Text(address, style = MaterialTheme.typography.titleSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(warning, style = MaterialTheme.typography.bodyMedium)
        when (question.step) {
            LanAddressQuestion.Step.ASKING -> Unit
            LanAddressQuestion.Step.CONNECTING ->
                StepText(stringResource(R.string.lan_address_connecting), failed = false)
            LanAddressQuestion.Step.FAILED -> StepText(stringResource(R.string.lan_address_failed), failed = true)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // 焦点默认在“以后再说”，连按确认键不会误点
            Button(onClick = onLater, modifier = Modifier.focusRequester(focus)) {
                Text(stringResource(R.string.lan_address_later))
            }
            OutlinedButton(onClick = onAdd) { Text(stringResource(R.string.lan_address_add)) }
            OutlinedButton(onClick = onNever) { Text(stringResource(R.string.lan_address_never)) }
        }
    }
}

@Preview(device = "id:tv_1080p")
@Composable
private fun LanAddressDialogPreview() {
    KoiTheme {
        LanAddressDialog(
            LanAddressQuestion(
                ServerInfo("id", "家里的 NAS", "12.0.0", ServerType.JELLYFIN, "https://media.example.com"),
                "http://192.168.1.5:8096",
            ),
            onAdd = {},
            onLater = {},
            onNever = {},
        )
    }
}
