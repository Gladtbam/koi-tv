package io.github.gladtbam.koi.core.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.fonts.SubtitleFontStyle
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** 最近一次播放里找不到、用了替代字体的字体。[item] 是在哪个片子里遇到的。 */
@Serializable
data class MissingFont(val name: String, val item: String, val atMillis: Long)

/** 缺字体时的替代规则（[SubstituteRules]），和最近播放里找不到的字体。 */
interface FontRulesRepository {
    val rules: Flow<SubstituteRules>

    /** 最近的在前，最多 [MAX_MISSING] 个，同一个字体名只留最近一次。 */
    val missing: Flow<List<MissingFont>>

    /** [family] 为 null 时改回默认。 */
    suspend fun setStyle(style: SubtitleFontStyle, family: String?)

    /** 给字体名 [name] 单独指定替代字体；[family] 为 null 时改回按风格替代。字体名不区分大小写。 */
    suspend fun setFont(name: String, family: String?)

    /** 播放 [item] 时这些字体找不到。 */
    suspend fun recordMissing(names: Collection<String>, item: String)

    companion object {
        const val MAX_MISSING = 50
    }
}

internal class DataStoreFontRulesRepository(
    private val dataStore: DataStore<StoredFontRules>,
    private val now: () -> Long = System::currentTimeMillis,
) : FontRulesRepository {

    override val rules: Flow<SubstituteRules> = dataStore.data.map { it.toRules() }.distinctUntilChanged()

    override val missing: Flow<List<MissingFont>> = dataStore.data.map { it.missing }.distinctUntilChanged()

    override suspend fun setStyle(style: SubtitleFontStyle, family: String?) {
        dataStore.updateData { stored ->
            stored.copy(styles = if (family == null) stored.styles - style.name else stored.styles + (style.name to family))
        }
    }

    override suspend fun setFont(name: String, family: String?) {
        dataStore.updateData { stored ->
            val others = stored.fonts.filterKeys { !it.equals(name, ignoreCase = true) }
            stored.copy(fonts = if (family == null) others else others + (name to family))
        }
    }

    override suspend fun recordMissing(names: Collection<String>, item: String) {
        val fresh = names.filter { it.isNotBlank() }.distinctBy { it.lowercase() }
        if (fresh.isEmpty()) return
        dataStore.updateData { stored ->
            val time = now()
            val older = stored.missing.filter { old -> fresh.none { it.equals(old.name, ignoreCase = true) } }
            stored.copy(missing = (fresh.map { MissingFont(it, item, time) } + older).take(FontRulesRepository.MAX_MISSING))
        }
    }

    private fun StoredFontRules.toRules() = SubstituteRules(
        styles = styles.mapNotNull { (name, family) ->
            SubtitleFontStyle.entries.firstOrNull { it.name == name }?.let { it to family }
        }.toMap(),
        fonts = fonts,
    )
}

/** 风格按名字存，以后加了或去掉风格，旧文件也读得出来。 */
@Serializable
internal data class StoredFontRules(
    val styles: Map<String, String> = emptyMap(),
    val fonts: Map<String, String> = emptyMap(),
    val missing: List<MissingFont> = emptyList(),
)

internal object StoredFontRulesSerializer : Serializer<StoredFontRules> {

    private val json = Json { ignoreUnknownKeys = true }

    override val defaultValue: StoredFontRules = StoredFontRules()

    override suspend fun readFrom(input: InputStream): StoredFontRules = try {
        json.decodeFromString(StoredFontRules.serializer(), input.readBytes().decodeToString())
    } catch (e: SerializationException) {
        throw CorruptionException("无法解析保存的字体替代规则", e)
    } catch (e: IllegalArgumentException) {
        throw CorruptionException("无法解析保存的字体替代规则", e)
    }

    override suspend fun writeTo(t: StoredFontRules, output: OutputStream) {
        output.write(json.encodeToString(StoredFontRules.serializer(), t).encodeToByteArray())
    }
}
