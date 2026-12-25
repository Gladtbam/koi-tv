package io.github.gladtbam.koi.core.data.transfer

import android.content.Context
import android.os.Build
import android.os.StatFs
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.data.FontRulesRepository
import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.data.HomeLayoutRepository
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.PosterSizeSetting
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.StoredJson
import io.github.gladtbam.koi.core.data.UiScaleSetting
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.fonts.SubtitleFontStyle
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.UiScale
import java.security.MessageDigest
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** 界面主题的存取。主题在 core:designsystem 里，这里看不到，由设置模块提供。 */
interface ThemeStore {
    /** 现在的主题，换了时再发一次，见 [current]。 */
    val themes: Flow<String>

    /** 现在的主题，存在设置文件里的名字。 */
    fun current(): String

    /** 这个版本有没有这个主题。 */
    fun isKnown(theme: String): Boolean

    /** 换成 [theme]；认不出这个名字时不变。 */
    fun set(theme: String)
}

/** 导入设置文件的结果。 */
sealed interface SettingsImport {
    /** [skippedHomeLayouts] 个账号的首页布局没有导入：这台电视上没登录这些账号。 */
    data class Done(val skippedHomeLayouts: Int) : SettingsImport

    /** 不是 Koi 导出的设置文件，或者文件坏了。 */
    data object NotSettings : SettingsImport

    /** 更新版本的 Koi 导出的，这个版本读不懂。 */
    data object TooNew : SettingsImport

    /** 存不进去，比如存储空间不足。 */
    data object Failed : SettingsImport
}

/**
 * 把设置导出成一个文件，换电视或重装后导入：播放设置（包括字幕样式和遥控器按键）、首页和侧栏布局、
 * 字体替代规则、主题、海报大小、界面大小。
 *
 * 文件可能会发给别人，所以不放账号、服务器地址、令牌、PIN，也不放片名（缺字体的记录里有）。
 * 首页布局按账号分，文件里只写账号标识的哈希，导入时和这台电视上登录的账号对上。
 *
 * 音画同步、软解跟不上的记录、字幕渲染的分辨率、缓冲大小和 PCM 声道数是跟着设备的，
 * 只有型号相同的电视才导入，其他电视保持自己的。
 */
class SettingsTransfer internal constructor(
    private val sessions: SessionRepository,
    private val playbackSettings: PlaybackSettingsRepository,
    private val homeLayouts: HomeLayoutRepository,
    private val fontRules: FontRulesRepository,
    private val theme: ThemeStore,
    private val posterSize: PosterSizeSetting,
    private val uiScale: UiScaleSetting,
    private val device: String,
    /** 电视上还有没有空间存设置。 */
    private val hasSpace: () -> Boolean = { true },
) {
    @Inject
    constructor(
        sessions: SessionRepository,
        playbackSettings: PlaybackSettingsRepository,
        homeLayouts: HomeLayoutRepository,
        fontRules: FontRulesRepository,
        theme: ThemeStore,
        posterSize: PosterSizeSetting,
        uiScale: UiScaleSetting,
        @ApplicationContext context: Context,
    ) : this(
        sessions,
        playbackSettings,
        homeLayouts,
        fontRules,
        theme,
        posterSize,
        uiScale,
        device = "${Build.MANUFACTURER} ${Build.MODEL}",
        hasSpace = { StatFs(context.filesDir.path).availableBytes >= MIN_FREE_BYTES },
    )

    suspend fun export(): ByteArray {
        val rules = fontRules.rules.first()
        val file = SettingsFile(
            app = APP,
            format = FORMAT,
            device = device,
            playback = playbackSettings.settings.first(),
            // 没改过的也写上，导入时才知道要改回默认
            homeLayouts = sessions.sessions.first().associate { hash(it.key) to homeLayouts.layout(it.key).first() },
            fontRules = SettingsFile.FontRules(rules.styles.mapKeys { (style, _) -> style.name }, rules.fonts),
            theme = theme.current(),
            posterSize = posterSize.size.value.name,
            uiScale = uiScale.scale.value.name,
        )
        return FileJson.encodeToString(SettingsFile.serializer(), file).encodeToByteArray()
    }

    /** 导入 [bytes]：文件里有的设置全部替换。文件不对时什么都不改。 */
    suspend fun import(bytes: ByteArray): SettingsImport {
        val header = decode(SettingsFile.Header.serializer(), bytes)?.takeIf { it.app == APP } ?: return SettingsImport.NotSettings
        if (header.format > FORMAT) return SettingsImport.TooNew
        val file = decode(SettingsFile.serializer(), bytes) ?: return SettingsImport.NotSettings
        if (!hasSpace()) return SettingsImport.Failed

        playbackSettings.update { current ->
            val imported = file.playback.copy(subtitleLook = file.playback.subtitleLook.coerced())
            if (file.device == device) {
                imported.copy(
                    audioDelayMillis = imported.audioDelayMillis
                        .coerceIn(-PlaybackSettings.MAX_AUDIO_DELAY_MILLIS, PlaybackSettings.MAX_AUDIO_DELAY_MILLIS),
                )
            } else {
                imported.copy(
                    audioDelayMillis = current.audioDelayMillis,
                    slowSoftwareDecoding = current.slowSoftwareDecoding,
                    subtitleResolution = current.subtitleResolution,
                    bufferSize = current.bufferSize,
                    pcmChannels = current.pcmChannels,
                    // 会让局域网里的设备连到这台电视，要在每台上自己打开
                    castReceiver = current.castReceiver,
                )
            }
        }
        val accounts = sessions.sessions.first().associate { hash(it.key) to it.key }
        for ((hash, layout) in file.homeLayouts) accounts[hash]?.let { key -> homeLayouts.update(key) { layout.coerced() } }
        val styles = file.fontRules.styles.mapNotNull { (name, family) ->
            SubtitleFontStyle.entries.firstOrNull { it.name == name }?.let { it to family }
        }
        fontRules.replace(SubstituteRules(styles.toMap(), file.fontRules.fonts))
        theme.set(file.theme)
        PosterSize.entries.firstOrNull { it.name == file.posterSize }?.let(posterSize::set)
        UiScale.entries.firstOrNull { it.name == file.uiScale }?.let(uiScale::set)
        return SettingsImport.Done(file.homeLayouts.count { (hash, layout) -> hash !in accounts && layout != HomeLayout() })
    }

    private fun <T> decode(serializer: KSerializer<T>, bytes: ByteArray): T? = try {
        FileJson.decodeFromString(serializer, bytes.decodeToString().removePrefix("\uFEFF"))
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun hash(accountKey: String): String =
        MessageDigest.getInstance("SHA-256").digest(accountKey.encodeToByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val APP = "koi"

        /** 设置文件都很小，留这么多就够重写一遍。 */
        const val MIN_FREE_BYTES = 1024L * 1024

        /** 以后改得旧版本读不懂时加一；只是多几个字段时不用加。 */
        const val FORMAT = 1

        val FileJson = Json(StoredJson) { prettyPrint = true }
    }
}

/** 设置文件的内容。和默认值相同的项不写进文件。 */
@Serializable
internal data class SettingsFile(
    val app: String,
    val format: Int,
    val device: String = "",
    val playback: PlaybackSettings = PlaybackSettings(),
    /** 键是账号标识的 SHA-256。 */
    val homeLayouts: Map<String, HomeLayout> = emptyMap(),
    val fontRules: FontRules = FontRules(),
    val theme: String = "",
    val posterSize: String = "",
    val uiScale: String = "",
) {
    @Serializable
    data class FontRules(val styles: Map<String, String> = emptyMap(), val fonts: Map<String, String> = emptyMap())

    /** 先只读这两项，看是不是 Koi 的文件、这个版本读不读得懂。 */
    @Serializable
    data class Header(val app: String, val format: Int)
}
