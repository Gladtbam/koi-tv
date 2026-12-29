package io.github.gladtbam.koi.core.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text

/**
 * Android 17 起，连接局域网要用户允许：先说明为什么要，再弹出系统的询问。每个可能要用局域网的 Activity 放一份。
 *
 * 系统的询问被拒绝过几次后不再弹出，请求会马上返回不允许：[systemAsked] 说以前弹出过没有，据此改成带用户去系统设置。
 * 从系统设置回来时调 [onResume] 重新看。[mayLeave] 为 false 时不带用户去系统设置，当作没有允许：播放页一离开就结束播放。
 */
@Composable
fun LocalNetworkPrompt(
    asking: Boolean,
    permission: String,
    systemAsked: () -> Boolean,
    onSystemAsked: () -> Unit,
    onAnswer: (allowed: Boolean) -> Unit,
    onResume: () -> Unit,
    mayLeave: Boolean = true,
) {
    val activity = LocalActivity.current ?: return
    // 重建页面（系统的询问还开着时）以后也要接得上结果
    var couldExplain by rememberSaveable { mutableStateOf(false) }
    var blocked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val refusedBefore = systemAsked()
        onSystemAsked()
        when {
            granted -> onAnswer(true)
            // 弹出过、又不让再解释，就是系统不再问了
            mayLeave && refusedBefore && !couldExplain && !activity.shouldShowRequestPermissionRationale(permission) ->
                blocked =
                    true
            else -> onAnswer(false)
        }
    }
    LifecycleResumeEffect(Unit) {
        onResume()
        onPauseOrDispose { }
    }
    LaunchedEffect(asking) { if (!asking) blocked = false }
    if (!asking) return
    val title = stringResource(R.string.ui_local_network_title)
    val detail = stringResource(if (blocked) R.string.ui_local_network_blocked else R.string.ui_local_network_detail)
    PromptDialog(spoken = spokenList(title, detail), onDismiss = { onAnswer(false) }) { initialFocus ->
        Text(text = title, style = MaterialTheme.typography.titleLarge)
        Text(
            text = detail,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = {
                    if (blocked) {
                        if (!openAppSettings(activity)) onAnswer(false)
                    } else {
                        couldExplain = activity.shouldShowRequestPermissionRationale(permission)
                        launcher.launch(permission)
                    }
                },
                modifier = Modifier.focusRequester(initialFocus),
            ) {
                Text(
                    stringResource(
                        if (blocked) R.string.ui_local_network_open_settings else R.string.ui_local_network_continue,
                    ),
                )
            }
            OutlinedButton(onClick = { onAnswer(false) }) { Text(stringResource(R.string.ui_local_network_later)) }
        }
    }
}

private fun openAppSettings(activity: Activity): Boolean = try {
    activity.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)),
    )
    true
} catch (_: ActivityNotFoundException) {
    false
}
