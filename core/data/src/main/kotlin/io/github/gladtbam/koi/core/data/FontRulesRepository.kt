package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.fonts.SubtitleFontStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

/**
 * 最近一次播放里找不到、用了替代字体的字体。[item] 是在哪个片子里遇到的，[account] 是当时的账号
 * （[io.github.gladtbam.koi.core.model.Session.key]）：别的账号不该看到这个账号看过什么。以前没记账号的不再显示。
 */
@Serializable
data class MissingFont(val name: String, val item: String, val atMillis: Long, val account: String? = null)

/** 缺字体时的替代规则（[SubstituteRules]），和最近播放里找不到的字体。 */
interface FontRulesRepository {
    val rules: Flow<SubstituteRules>

    /** 账号 [account] 遇到的，最近的在前，最多 [MAX_MISSING] 个，同一个字体名只留最近一次。 */
    fun missing(account: String): Flow<List<MissingFont>>

    /** [family] 为 null 时改回默认。 */
    suspend fun setStyle(style: SubtitleFontStyle, family: String?)

    /** 给字体名 [name] 单独指定替代字体；[family] 为 null 时改回按风格替代。字体名不区分大小写。 */
    suspend fun setFont(name: String, family: String?)

    /** 全部换成 [rules]，导入设置时用。找不到的字体的记录不变。 */
    suspend fun replace(rules: SubstituteRules)

    /** 账号 [account] 播放 [item] 时这些字体找不到。 */
    suspend fun recordMissing(account: String, names: Collection<String>, item: String)

    /** 忘掉账号 [account] 遇到的，退出这个账号时用。 */
    suspend fun clearMissing(account: String)

    companion object {
        const val MAX_MISSING = 50
    }
}

internal class DataStoreFontRulesRepository(
    private val dataStore: DataStore<StoredFontRules>,
    private val now: () -> Long = System::currentTimeMillis,
) : FontRulesRepository {

    override val rules: Flow<SubstituteRules> = dataStore.data.map { it.toRules() }.distinctUntilChanged()

    override fun missing(account: String): Flow<List<MissingFont>> =
        dataStore.data.map { stored -> stored.missing.filter { it.account == account } }.distinctUntilChanged()

    override suspend fun setStyle(style: SubtitleFontStyle, family: String?) {
        dataStore.updateData { stored ->
            stored.copy(
                styles = if (family == null) stored.styles - style.name else stored.styles + (style.name to family),
            )
        }
    }

    override suspend fun setFont(name: String, family: String?) {
        dataStore.updateData { stored ->
            val others = stored.fonts.filterKeys { !it.equals(name, ignoreCase = true) }
            stored.copy(fonts = if (family == null) others else others + (name to family))
        }
    }

    override suspend fun replace(rules: SubstituteRules) {
        dataStore.updateData {
            it.copy(styles = rules.styles.mapKeys { (style, _) -> style.name }, fonts = rules.fonts)
        }
    }

    override suspend fun recordMissing(account: String, names: Collection<String>, item: String) {
        val fresh = names.filter { it.isNotBlank() }.distinctBy { it.lowercase() }
        if (fresh.isEmpty()) return
        dataStore.updateData { stored ->
            val time = now()
            val (own, others) = stored.missing.filter { it.account != null }.partition { it.account == account }
            val older = own.filter { old -> fresh.none { it.equals(old.name, ignoreCase = true) } }
            val updated =
                (fresh.map { MissingFont(it, item, time, account) } + older).take(FontRulesRepository.MAX_MISSING)
            stored.copy(missing = updated + others)
        }
    }

    override suspend fun clearMissing(account: String) {
        dataStore.updateData { stored ->
            stored.copy(missing = stored.missing.filter { it.account != null && it.account != account })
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

internal object StoredFontRulesSerializer : Serializer<StoredFontRules> by StoredJsonSerializer(
    StoredFontRules.serializer(),
    StoredFontRules(),
    "字体替代规则",
)
