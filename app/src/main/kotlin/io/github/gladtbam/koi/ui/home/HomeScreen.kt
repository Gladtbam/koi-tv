package io.github.gladtbam.koi.ui.home

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.R
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.player.engine.DeviceTier

/** 占位首页：登录后先显示当前用户和退出登录，之后换成媒体库首页。 */
@Composable
fun HomeScreen(
    versionName: String,
    deviceTier: DeviceTier,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    HomeContent(
        userName = uiState.session?.userName.orEmpty(),
        serverName = uiState.session?.server?.name.orEmpty(),
        versionName = versionName,
        deviceTier = deviceTier,
        loggingOut = uiState.loggingOut,
        onLogout = viewModel::logout,
        modifier = modifier,
    )
}

@Composable
private fun HomeContent(
    userName: String,
    serverName: String,
    versionName: String,
    deviceTier: DeviceTier,
    loggingOut: Boolean,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val logoutFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { logoutFocus.requestFocus() }

    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.padding(
                horizontal = KoiDimens.SafeAreaHorizontal,
                vertical = KoiDimens.SafeAreaVertical,
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
            Text(
                text = stringResource(R.string.home_signed_in_as, userName, serverName),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = stringResource(R.string.home_build_info, versionName, stringResource(deviceTier.labelRes)),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = onLogout, modifier = Modifier.focusRequester(logoutFocus)) {
                Text(text = stringResource(if (loggingOut) R.string.home_logging_out else R.string.home_logout))
            }
        }
    }
}

@get:StringRes
private val DeviceTier.labelRes: Int
    get() = when (this) {
        DeviceTier.HIGH -> R.string.device_tier_high
        DeviceTier.MID -> R.string.device_tier_mid
        DeviceTier.LOW -> R.string.device_tier_low
    }

@Preview(device = "id:tv_1080p")
@Composable
private fun HomePreview() {
    KoiTheme {
        HomeContent(
            userName = "小明",
            serverName = "家里的 NAS",
            versionName = "0.1.0-dev",
            deviceTier = DeviceTier.MID,
            loggingOut = false,
            onLogout = {},
        )
    }
}
