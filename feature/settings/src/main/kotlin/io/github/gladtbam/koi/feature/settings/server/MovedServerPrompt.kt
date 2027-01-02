package io.github.gladtbam.koi.feature.settings.server

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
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
import io.github.gladtbam.koi.core.data.MovedAddress
import io.github.gladtbam.koi.core.data.ServerAddresses
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.designsystem.RefuseRemoteInput
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.ui.PromptDialog
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.feature.settings.R
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 当前服务器换了域名时，给出新旧两个地址，问用户要不要改用新的。改好以后调用 [onFollowed]，页面可以重新读了。 */
@Composable
fun MovedServerPrompt(
    suppressed: Boolean,
    onFollowed: () -> Unit,
    viewModel: MovedServerPromptViewModel = hiltViewModel(),
) {
    val question by viewModel.question.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel) {
        viewModel.askAgain()
        onStopOrDispose { }
    }
    if (suppressed) return
    question?.let {
        MovedServerDialog(it, onFollow = { viewModel.follow(it, onFollowed) }, onDismiss = { viewModel.dismiss(it) })
    }
}

/** 问的是 [server] 的 [address]。 */
data class MovedServer(val server: ServerInfo, val address: MovedAddress, val step: Step = Step.ASKING) {
    enum class Step { ASKING, CONNECTING, FAILED }
}

@HiltViewModel
class MovedServerPromptViewModel @Inject constructor(
    sessions: SessionRepository,
    private val addresses: ServerAddresses,
) : ViewModel() {

    /** 用户没有改用的，下次打开 Koi 时再问。 */
    private val dismissed = MutableStateFlow(emptySet<MovedAddress>())

    /** 正在改用哪个、到哪一步了。问别的地址时从头问起。 */
    private val following = MutableStateFlow<Pair<MovedAddress, MovedServer.Step>?>(null)
    private var followJob: Job? = null

    val question: StateFlow<MovedServer?> =
        combine(sessions.activeSession, addresses.moved, dismissed, following) { session, moved, dismissed, following ->
            val server = session?.server ?: return@combine null
            val address = moved[server.id]?.takeIf { it !in dismissed } ?: return@combine null
            val step = following?.takeIf { it.first == address }?.second ?: MovedServer.Step.ASKING
            MovedServer(server, address, step)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun askAgain() {
        dismissed.value = emptySet()
    }

    /** 不改用。已经在连新地址时停下来，什么也不改。 */
    fun dismiss(question: MovedServer) {
        followJob?.cancel()
        following.value = null
        dismissed.update { it + question.address }
    }

    fun follow(question: MovedServer, onFollowed: () -> Unit) {
        if (followJob?.isActive == true) return
        following.value = question.address to MovedServer.Step.CONNECTING
        followJob = viewModelScope.launch {
            val followed = addresses.follow(question.server, question.address)
            following.value = if (followed) null else question.address to MovedServer.Step.FAILED
            if (followed) onFollowed()
        }
    }
}

@Composable
private fun MovedServerDialog(question: MovedServer, onFollow: () -> Unit, onDismiss: () -> Unit) {
    // 手机遥控不能替用户同意：令牌会发到新地址
    RefuseRemoteInput()
    val title = stringResource(R.string.moved_server_title)
    val body = stringResource(R.string.moved_server_body, question.server.name)
    val old = stringResource(R.string.moved_server_old, question.address.from)
    val new = stringResource(R.string.moved_server_new, question.address.to)
    val warning = stringResource(R.string.moved_server_warning)
    PromptDialog(
        spoken = spokenList(title, body, old, new, warning),
        onDismiss = onDismiss,
        maxWidth = 760.dp,
    ) { initialFocus ->
        Text(title, style = MaterialTheme.typography.titleLarge)
        // 名称和地址都是对方报的，再长也不能把说明挤出屏幕。域名最长 253 个字符，要显示完整：看不到末尾会认错
        Text(body, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (line in listOf(old, new)) {
                Text(
                    line,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(warning, style = MaterialTheme.typography.bodyMedium)
        when (question.step) {
            MovedServer.Step.ASKING -> Unit
            MovedServer.Step.CONNECTING -> StepText(stringResource(R.string.moved_server_connecting), failed = false)
            MovedServer.Step.FAILED -> StepText(stringResource(R.string.moved_server_failed), failed = true)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // 焦点默认在“暂不改用”，连按确认键不会误点
            Button(onClick = onDismiss, modifier = Modifier.focusRequester(initialFocus)) {
                Text(stringResource(R.string.moved_server_keep))
            }
            OutlinedButton(onClick = onFollow) { Text(stringResource(R.string.moved_server_use)) }
        }
    }
}

/** 正在连、连不上时写在按钮上面，读屏马上念。 */
@Composable
internal fun StepText(text: String, failed: Boolean) {
    Text(
        text,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium,
        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Preview(device = "id:tv_1080p")
@Composable
private fun MovedServerDialogPreview() {
    KoiTheme {
        MovedServerDialog(
            question = MovedServer(
                server = ServerInfo("id", "家里的 NAS", "12.0.0", ServerType.JELLYFIN, "https://media.example.com"),
                address = MovedAddress("https://media.example.com", "https://tv.example.com"),
                step = MovedServer.Step.FAILED,
            ),
            onFollow = {},
            onDismiss = {},
        )
    }
}
