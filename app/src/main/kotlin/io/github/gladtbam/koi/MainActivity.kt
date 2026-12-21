package io.github.gladtbam.koi

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dagger.hilt.android.AndroidEntryPoint
import io.github.gladtbam.koi.core.data.AppLanguageSetting
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeSetting
import io.github.gladtbam.koi.core.designsystem.theme.savedKoiThemeStyle
import io.github.gladtbam.koi.ui.KoiApp

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    // 设置里选了界面语言时，在创建页面之前换掉语言
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        AppLanguageSetting.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        KoiThemeSetting.applyWindowBackground(this)
        setContent {
            KoiTheme(style = savedKoiThemeStyle()) {
                KoiApp()
            }
        }
    }
}
