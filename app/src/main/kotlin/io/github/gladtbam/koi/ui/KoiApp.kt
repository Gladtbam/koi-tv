package io.github.gladtbam.koi.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.tv.material3.Surface
import io.github.gladtbam.koi.AuthState
import io.github.gladtbam.koi.MainViewModel
import io.github.gladtbam.koi.feature.login.LoginScreen
import io.github.gladtbam.koi.feature.login.ServerSelectScreen
import io.github.gladtbam.koi.navigation.HomeKey
import io.github.gladtbam.koi.navigation.LoginKey
import io.github.gladtbam.koi.navigation.ServerSelectKey
import io.github.gladtbam.koi.player.engine.DeviceTier
import io.github.gladtbam.koi.ui.home.HomeScreen

// 低端设备上过渡动画越短越好，只用淡入淡出
private const val TRANSITION_MILLIS = 150

@Composable
fun KoiApp(
    versionName: String,
    deviceTier: DeviceTier,
    viewModel: MainViewModel = hiltViewModel(),
) {
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val root: NavKey? = when (authState) {
        AuthState.LOADING -> null
        AuthState.LOGGED_OUT -> ServerSelectKey
        AuthState.LOGGED_IN -> HomeKey
    }
    if (root == null) {
        // 读取会话只要几十毫秒，先显示空白背景，避免闪一下登录页
        Surface(modifier = Modifier.fillMaxSize()) {}
    } else {
        // 登录前后必须是同一处调用，返回栈才会原地替换；分开调用会整个重建导航，旧页面的状态清理不干净
        KoiNavigation(root = root, versionName = versionName, deviceTier = deviceTier)
    }
}

@Composable
private fun KoiNavigation(root: NavKey, versionName: String, deviceTier: DeviceTier) {
    val backStack = rememberNavBackStack(root)

    // 登录或退出登录后整个返回栈换成新的起点，按返回键不会回到登录页或已退出的页面
    LaunchedEffect(root) {
        if (backStack.firstOrNull() != root) {
            Snapshot.withMutableSnapshot {
                backStack.clear()
                backStack.add(root)
            }
        }
    }

    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        transitionSpec = { fadeIn(tween(TRANSITION_MILLIS)) togetherWith fadeOut(tween(TRANSITION_MILLIS)) },
        popTransitionSpec = { fadeIn(tween(TRANSITION_MILLIS)) togetherWith fadeOut(tween(TRANSITION_MILLIS)) },
        entryProvider = entryProvider {
            entry<ServerSelectKey> {
                ServerSelectScreen(onServerConnected = { server -> backStack.add(LoginKey(server)) })
            }
            entry<LoginKey> { key -> LoginScreen(server = key.server) }
            entry<HomeKey> { HomeScreen(versionName = versionName, deviceTier = deviceTier) }
        },
    )
}
