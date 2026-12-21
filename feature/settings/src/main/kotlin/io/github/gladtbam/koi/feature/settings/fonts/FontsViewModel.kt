package io.github.gladtbam.koi.feature.settings.fonts

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.ApplicationScope
import io.github.gladtbam.koi.core.data.FontRulesRepository
import io.github.gladtbam.koi.core.data.MissingFont
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.fonts.FallbackFontStatus
import io.github.gladtbam.koi.core.data.fonts.FallbackFonts
import io.github.gladtbam.koi.core.data.fonts.FontImportReport
import io.github.gladtbam.koi.core.data.fonts.FontPackState
import io.github.gladtbam.koi.core.data.fonts.FontPacks
import io.github.gladtbam.koi.core.data.fonts.FontUploadServer
import io.github.gladtbam.koi.core.data.fonts.ImportedFonts
import io.github.gladtbam.koi.core.data.fonts.LocalFont
import io.github.gladtbam.koi.core.fonts.FontDirs
import io.github.gladtbam.koi.core.fonts.FontPack
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.fonts.SubtitleFontStyle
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
    val packs: Map<FontPack, FontPackState> = emptyMap(),
    /** 系统里自带 Noto Serif CJK。 */
    val systemHasSerif: Boolean = false,
    val rules: SubstituteRules = SubstituteRules(),
    val missing: List<MissingFont> = emptyList(),
) {
    /** 有没有 Noto Serif CJK 可以当宋体的替代字体：下载了宋体字体包，或者系统里自带。 */
    val serifAvailable: Boolean
        get() = systemHasSerif || packs[FontPack.SERIF] == FontPackState.Installed

    /** 可以选作替代字体的：内置的黑体、有的话 Noto Serif CJK、导入的字体（按字体名去重）。 */
    val substituteChoices: List<String>
        get() = substituteChoices(serifAvailable, imported.orEmpty())
}

/** 见 [FontsUiState.substituteChoices]。 */
internal fun substituteChoices(serifAvailable: Boolean, imported: List<LocalFont>): List<String> = buildList {
    add(SubstituteRules.NOTO_SANS_CJK)
    if (serifAvailable) add(SubstituteRules.NOTO_SERIF_CJK)
    imported.flatMap { font -> font.faces.map { it.family } }
        .distinctBy { it.lowercase() }
        .filter { family -> none { it.equals(family, ignoreCase = true) } }
        .forEach(::add)
}

/**
 * 字体名 [style] 风格的缺失字体实际会用什么替代：选了的就是选的，没选的按默认。
 * 返回字体名（[SubstituteRules.NOTO_SANS_CJK] 等），等宽默认用系统字体时返回 null。
 */
internal fun resolvedSubstitute(rules: SubstituteRules, style: SubtitleFontStyle, serifAvailable: Boolean): String? =
    rules.styles[style] ?: when (style) {
        SubtitleFontStyle.SANS -> SubstituteRules.NOTO_SANS_CJK
        SubtitleFontStyle.SERIF ->
            if (serifAvailable) SubstituteRules.NOTO_SERIF_CJK else resolvedSubstitute(rules, SubtitleFontStyle.SANS, false)
        SubtitleFontStyle.KAI -> resolvedSubstitute(rules, SubtitleFontStyle.SERIF, serifAvailable)
        SubtitleFontStyle.ROUNDED -> resolvedSubstitute(rules, SubtitleFontStyle.SANS, serifAvailable)
        SubtitleFontStyle.MONOSPACE -> null
    }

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
    private val fontPacks: FontPacks,
    private val fontRules: FontRulesRepository,
) : ViewModel() {

    private val upload = MutableStateFlow<UploadState>(UploadState.Starting)
    private val lastImport = MutableStateFlow<FontImportReport?>(null)
    private val activeSession = sessionRepository.activeSession.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private var addressJob: Job? = null
    private val systemHasSerif = MutableStateFlow(false)

    private val substitution = combine(fontPacks.states, systemHasSerif, fontRules.rules, fontRules.missing) {
            packs, systemHasSerif, rules, missing ->
        FontsUiState(packs = packs, systemHasSerif = systemHasSerif, rules = rules, missing = missing)
    }

    private val main = combine(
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
    }

    val uiState: StateFlow<FontsUiState> = combine(main, substitution) { main, substitution ->
        main.copy(
            packs = substitution.packs,
            systemHasSerif = substitution.systemHasSerif,
            rules = substitution.rules,
            missing = substitution.missing,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, FontsUiState())

    init {
        viewModelScope.launch(Dispatchers.IO) { importedFonts.refresh() }
        viewModelScope.launch(Dispatchers.IO) { systemHasSerif.value = FontDirs.systemHasSerifCjk() }
        viewModelScope.launch { uploadServer.reports.collect { lastImport.value = it } }
        viewModelScope.launch { activeSession.filterNotNull().collect { fallbackFonts.load(it.server.id) } }
    }

    /** 页面要不要上传服务开着。在后台线程上启动，启动完再看一眼：启动期间页面已经不要了就关掉。 */
    @Volatile
    private var uploadWanted = false

    /** 开始接收上传。网络可能变（比如换了 Wi-Fi），所以每隔几秒重新读一次地址。 */
    fun startUpload() {
        uploadWanted = true
        if (addressJob?.isActive == true) return
        addressJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                uploadServer.start()
            } catch (e: IOException) {
                Log.w(TAG, "上传服务启动失败", e)
                upload.value = UploadState.Failed
                return@launch
            }
            if (!uploadWanted) {
                uploadServer.stop()
                return@launch
            }
            while (isActive) {
                upload.value = UploadState.Ready(uploadServer.urls())
                delay(ADDRESS_REFRESH_MS)
            }
        }
    }

    fun stopUpload() {
        uploadWanted = false
        addressJob?.cancel()
        addressJob = null
        uploadServer.stop()
        upload.value = UploadState.Starting
    }

    fun delete(fileName: String) {
        viewModelScope.launch(Dispatchers.IO) { importedFonts.delete(fileName) }
    }

    /** 离开页面也会接着下完。 */
    fun downloadPack(pack: FontPack) = fontPacks.download(pack)

    fun cancelPack(pack: FontPack) = fontPacks.cancel(pack)

    fun deletePack(pack: FontPack) {
        viewModelScope.launch(Dispatchers.IO) { fontPacks.delete(pack) }
    }

    /** [family] 为 null 时改回默认。 */
    fun setStyleSubstitute(style: SubtitleFontStyle, family: String?) {
        applicationScope.launch { fontRules.setStyle(style, family) }
    }

    /** [family] 为 null 时改回按风格替代。 */
    fun setFontSubstitute(name: String, family: String?) {
        applicationScope.launch { fontRules.setFont(name, family) }
    }

    /** 离开页面也同步完，不要中途停下。 */
    fun syncNow() {
        val session = activeSession.value ?: return
        applicationScope.launch { fallbackFonts.sync(session) }
    }

    override fun onCleared() {
        uploadWanted = false
        uploadServer.stop()
    }

    private companion object {
        const val TAG = "FontsViewModel"
        const val ADDRESS_REFRESH_MS = 5_000L
    }
}

/** 一个列表里的字体合计多大。 */
internal fun List<LocalFont>.totalBytes(): Long = sumOf { it.sizeBytes }
