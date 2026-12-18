package io.github.gladtbam.koi.feature.settings.fonts

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.ApplicationScope
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.fonts.FallbackFontStatus
import io.github.gladtbam.koi.core.data.fonts.FallbackFonts
import io.github.gladtbam.koi.core.data.fonts.FontImportReport
import io.github.gladtbam.koi.core.data.fonts.FontUploadServer
import io.github.gladtbam.koi.core.data.fonts.ImportedFonts
import io.github.gladtbam.koi.core.data.fonts.LocalFont
import io.github.gladtbam.koi.core.model.ServerType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

/** 局域网上传的状态。 */
sealed interface UploadState {
    data object Starting : UploadState

    /** [urls] 为空时没连上局域网。 */
    data class Ready(val urls: List<String>) : UploadState

    /** 端口打不开。 */
    data object Failed : UploadState
}

/** 当前账号的服务器和它的后备字体。 */
data class ServerFonts(val serverName: String, val type: ServerType, val status: FallbackFontStatus?)

data class FontsUiState(
    val upload: UploadState = UploadState.Starting,
    /** 还没读出来时为 null。 */
    val imported: List<LocalFont>? = null,
    /** 这次打开页面后最近一次上传的结果。 */
    val lastImport: FontImportReport? = null,
    val server: ServerFonts? = null,
)

/**
 * 字幕字体页：从局域网导入字体、删除导入的字体、查看和同步当前服务器的后备字体。
 *
 * 页面显示时接收上传（[startUpload]），离开时停止（[stopUpload]），不在后台一直开着端口。
 */
@HiltViewModel
class FontsViewModel @Inject constructor(
    private val importedFonts: ImportedFonts,
    private val fallbackFonts: FallbackFonts,
    private val uploadServer: FontUploadServer,
    sessionRepository: SessionRepository,
    @param:ApplicationScope private val applicationScope: CoroutineScope,
) : ViewModel() {

    private val upload = MutableStateFlow<UploadState>(UploadState.Starting)
    private val lastImport = MutableStateFlow<FontImportReport?>(null)
    private val activeSession = sessionRepository.activeSession.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private var addressJob: Job? = null

    val uiState: StateFlow<FontsUiState> = combine(
        upload,
        importedFonts.fonts,
        lastImport,
        activeSession,
        fallbackFonts.status,
    ) { upload, imported, lastImport, session, status ->
        FontsUiState(
            upload = upload,
            imported = imported,
            lastImport = lastImport,
            server = session?.let { ServerFonts(it.server.name, it.server.type, status[it.server.id]) },
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, FontsUiState())

    init {
        viewModelScope.launch(Dispatchers.IO) { importedFonts.refresh() }
        viewModelScope.launch { uploadServer.reports.collect { lastImport.value = it } }
        viewModelScope.launch { activeSession.filterNotNull().collect { fallbackFonts.load(it.server.id) } }
    }

    /** 开始接收上传。网络可能变（比如换了 Wi-Fi），所以每隔几秒重新读一次地址。 */
    fun startUpload() {
        if (addressJob?.isActive == true) return
        addressJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                uploadServer.start()
            } catch (e: IOException) {
                Log.w(TAG, "上传服务启动失败", e)
                upload.value = UploadState.Failed
                return@launch
            }
            while (isActive) {
                upload.value = UploadState.Ready(uploadServer.urls())
                delay(ADDRESS_REFRESH_MS)
            }
        }
    }

    fun stopUpload() {
        addressJob?.cancel()
        addressJob = null
        uploadServer.stop()
        upload.value = UploadState.Starting
    }

    fun delete(fileName: String) {
        viewModelScope.launch(Dispatchers.IO) { importedFonts.delete(fileName) }
    }

    /** 离开页面也同步完，不要中途停下。 */
    fun syncNow() {
        val session = activeSession.value ?: return
        applicationScope.launch { fallbackFonts.sync(session) }
    }

    override fun onCleared() {
        uploadServer.stop()
    }

    private companion object {
        const val TAG = "FontsViewModel"
        const val ADDRESS_REFRESH_MS = 5_000L
    }
}

/** 一个列表里的字体合计多大。 */
internal fun List<LocalFont>.totalBytes(): Long = sumOf { it.sizeBytes }
