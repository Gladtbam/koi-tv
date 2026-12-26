package io.github.gladtbam.koi.feature.settings.transfer

import android.content.Context
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.gladtbam.koi.core.data.lan.LanPageController
import io.github.gladtbam.koi.core.data.lan.LanPageState
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.data.transfer.SettingsImport
import io.github.gladtbam.koi.core.data.transfer.SettingsTransferServer
import io.github.gladtbam.koi.core.data.transfer.ThemeStore
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeSetting
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeStyle
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

/** 导出和导入设置页：页面显示时在局域网里开着下载和上传的网页，离开时停止。 */
@HiltViewModel
class SettingsTransferViewModel @Inject constructor(server: SettingsTransferServer, localNetwork: LocalNetworkAccess) : ViewModel() {

    private val lanPage = LanPageController(server, localNetwork, viewModelScope)

    val page: StateFlow<LanPageState> = lanPage.state

    /** 这次打开页面后最近一次导入的结果。 */
    val lastImport: StateFlow<SettingsImport?> = server.imports.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun start() = lanPage.start()

    fun stop() = lanPage.stop()

    override fun onCleared() = lanPage.stop()
}

@Module
@InstallIn(SingletonComponent::class)
internal object ThemeStoreModule {

    @Provides
    fun themeStore(@ApplicationContext context: Context): ThemeStore = object : ThemeStore {
        // 主题的状态第一次读时才创建，不能在快照里创建：别处这时读不到它
        override val themes: Flow<String> = snapshotFlow { current() }.onStart { current() }

        override fun current(): String = KoiThemeSetting.get(context).storedValue

        override fun isKnown(theme: String): Boolean = KoiThemeStyle.entries.any { it.storedValue == theme }

        override fun set(theme: String) {
            KoiThemeStyle.entries.firstOrNull { it.storedValue == theme }?.let { KoiThemeSetting.set(context, it) }
        }
    }
}
