package io.github.gladtbam.koi.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation3.runtime.NavKey
import io.github.gladtbam.koi.core.model.PinCheck
import io.github.gladtbam.koi.core.ui.EnterPinDialog
import io.github.gladtbam.koi.feature.settings.SettingsLockViewModel
import io.github.gladtbam.koi.navigation.ServerSelectKey
import io.github.gladtbam.koi.navigation.SettingsKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 设置上了锁时，先输入 PIN 再打开设置、添加或者退出账号。 */
@Stable
internal class SettingsGuard(private val locked: StateFlow<Boolean?>, private val scope: CoroutineScope) {

    /** 输对 PIN 以后要做的事；没有在问时为 null。 */
    var asking by mutableStateOf<(() -> Unit)?>(null)
        private set

    fun open(action: () -> Unit) {
        when (locked.value) {
            false -> action()
            true -> asking = action
            // 刚启动，还没读到有没有锁
            null -> scope.launch { if (locked.filterNotNull().first()) asking = action else action() }
        }
    }

    fun dismiss() {
        asking = null
    }
}

/**
 * 离开设置后重新锁上；锁上时还在设置里（离开 Koi 很久、系统恢复了上次的页面）就退出来。
 *
 * 起点 [root] 变了（换账号、回到选账号）就不再问：那时输对了，会绕过新账号自己的 PIN 打开设置。
 */
@Composable
internal fun rememberSettingsGuard(
    root: NavKey,
    backStack: MutableList<NavKey>,
    viewModel: SettingsLockViewModel = hiltViewModel(),
): SettingsGuard {
    val scope = rememberCoroutineScope()
    val guard = remember(viewModel, root) { SettingsGuard(viewModel.locked, scope) }
    LaunchedEffect(viewModel, backStack) {
        launch { snapshotFlow { backStack.firstLocked() >= 0 }.collect { inside -> if (!inside) viewModel.relock() } }
        viewModel.locked.collect { if (it == true) backStack.leaveLocked() }
    }
    guard.asking?.let { action ->
        EnterPinDialog(
            userName = null,
            onPin = { pin ->
                viewModel.unlock(pin).also {
                    if (it == PinCheck.Right) {
                        guard.dismiss()
                        action()
                        // 没有打开设置（在首页退出账号）：不会有离开设置的那一刻，这里就锁上
                        if (backStack.firstLocked() < 0) viewModel.relock()
                    }
                }
            },
            onDismiss = guard::dismiss,
        )
    }
    return guard
}

/** 返回栈里从第几页开始要解锁：设置，或者添加账号。一个账号也没有时起点就是登录，不用。没有时为 -1。 */
internal fun List<NavKey>.firstLocked(): Int =
    if (firstOrNull() == ServerSelectKey) -1 else indexOfFirst { it == SettingsKey || it == ServerSelectKey }

internal fun MutableList<NavKey>.leaveLocked() {
    val from = firstLocked()
    if (from <= 0) return
    Snapshot.withMutableSnapshot { while (size > from) removeAt(lastIndex) }
}
