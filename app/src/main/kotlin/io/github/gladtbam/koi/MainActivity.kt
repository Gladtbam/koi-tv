package io.github.gladtbam.koi

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dagger.hilt.android.AndroidEntryPoint
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.player.engine.DeviceTier
import io.github.gladtbam.koi.ui.HomePlaceholder
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var deviceTier: DeviceTier

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            KoiTheme {
                HomePlaceholder(versionName = BuildConfig.VERSION_NAME, deviceTier = deviceTier)
            }
        }
    }
}
