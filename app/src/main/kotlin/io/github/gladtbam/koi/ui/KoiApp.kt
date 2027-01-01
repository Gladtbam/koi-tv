package io.github.gladtbam.koi.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.AuthState
import io.github.gladtbam.koi.MainViewModel
import io.github.gladtbam.koi.R
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.data.network.LocalNetworkState
import io.github.gladtbam.koi.core.designsystem.blocksPointer
import io.github.gladtbam.koi.core.ui.LocalNetworkPrompt
import io.github.gladtbam.koi.core.ui.LocalPhoneInput
import io.github.gladtbam.koi.core.ui.LocalReconnections
import io.github.gladtbam.koi.core.ui.LocalServerDown
import io.github.gladtbam.koi.core.ui.PromptDialog
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.navigation.AccountChooserKey
import io.github.gladtbam.koi.navigation.HomeKey
import io.github.gladtbam.koi.navigation.ServerSelectKey

@Composable
fun KoiApp(viewModel: MainViewModel = hiltViewModel(), phoneInput: PhoneInputViewModel = hiltViewModel()) {
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val localNetworkState by viewModel.localNetwork.state.collectAsStateWithLifecycle()
    val askingLocalNetwork = localNetworkState == LocalNetworkState.ASKING
    val root: NavKey? = when (val state = authState) {
        AuthState.Loading -> null
        AuthState.LoggedOut -> ServerSelectKey
        AuthState.ChoosingAccount -> AccountChooserKey
        is AuthState.LoggedIn -> HomeKey(state.account)
    }
    if (root == null) {
        // 读取会话只要几十毫秒，先显示空白背景，避免闪一下登录页；只有一个账号、服务器又有几个地址时要多等一会儿，见下面
        Surface(modifier = Modifier.fillMaxSize()) {}
    } else {
        // 登录前后必须是同一处调用，返回栈才会原地替换；分开调用会整个重建导航，旧页面的状态清理不干净。
        // 换账号也一样：首页的键带着账号，换账号就是换起点，旧账号的页面全部清掉
        var reconnections by remember { mutableIntStateOf(0) }
        val connections by viewModel.downtime.connections.collectAsStateWithLifecycle()
        val down by viewModel.downtime.down.collectAsStateWithLifecycle()
        CompositionLocalProvider(
            LocalReconnections provides reconnections + connections,
            LocalServerDown provides down,
            LocalPhoneInput provides phoneInput,
        ) {
            KoiNavigation(
                root = root,
                startLibrary = (authState as? AuthState.LoggedIn)?.startLibrary,
                onReconnected = { reconnections++ },
                promptsSuppressed = askingLocalNetwork,
            )
        }
    }
    val connecting by viewModel.connecting.collectAsStateWithLifecycle()
    if (connecting) ConnectingOverlay()
    val waking by viewModel.waking.collectAsStateWithLifecycle()
    if (waking) WakingDialog(onSkip = viewModel::skipWaking)
    val localNetwork = viewModel.localNetwork
    LocalNetworkPrompt(
        asking = askingLocalNetwork,
        permission = LocalNetworkAccess.PERMISSION,
        systemAsked = { localNetwork.systemAsked },
        onSystemAsked = { localNetwork.systemAsked = true },
        onAnswer = localNetwork::answer,
        onResume = localNetwork::refresh,
    )
}

/** 服务器没有回应、正在唤醒它时显示，醒了自己关掉。 */
@Composable
private fun WakingDialog(onSkip: () -> Unit) {
    val title = stringResource(R.string.app_waking_server)
    val detail = stringResource(R.string.app_waking_server_detail)
    PromptDialog(spoken = spokenList(title, detail), onDismiss = onSkip) { initialFocus ->
        Text(text = title, style = MaterialTheme.typography.titleLarge)
        Text(
            text = detail,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = onSkip, modifier = Modifier.focusRequester(initialFocus)) {
            Text(stringResource(R.string.app_waking_skip))
        }
    }
}

/** 选好账号、正在找能连的服务器地址时盖住整个页面。焦点还在下面的页面上，再按一次也没有关系。 */
@Composable
private fun ConnectingOverlay() {
    Surface(modifier = Modifier.fillMaxSize().blocksPointer()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(text = stringResource(R.string.app_connecting), style = MaterialTheme.typography.titleLarge)
        }
    }
}
