package io.github.gladtbam.koi.feature.settings.category

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.gladtbam.koi.feature.settings.R

/** 按键音。电视系统里关掉了时打开也不响，写明去哪里打开。 */
@Composable
internal fun KeySoundsRow(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val resolver = LocalContext.current.contentResolver
    fun isOffInSystem() = Settings.System.getInt(resolver, Settings.System.SOUND_EFFECTS_ENABLED, 1) == 0
    var offInSystem by remember { mutableStateOf(isOffInSystem()) }
    LifecycleResumeEffect(resolver) {
        offInSystem = isOffInSystem()
        onPauseOrDispose { }
    }
    SwitchSettingRow(
        title = stringResource(R.string.settings_key_sounds),
        checked = checked,
        onChange = onChange,
        modifier = modifier,
        detail = stringResource(
            if (offInSystem) R.string.settings_key_sounds_off_in_system else R.string.settings_key_sounds_detail,
        ),
    )
}
