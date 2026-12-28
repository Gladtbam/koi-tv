package io.github.gladtbam.koi.feature.settings.search

import android.content.res.Resources
import io.github.gladtbam.koi.core.data.text.NameInitials

/** 一项设置在当前界面语言下的文字，和它的首字母缩写（大写，比如“音频直通”是 YPZT）。 */
internal class IndexedSetting(val entry: SettingEntry, val title: String, val detail: String?, val initials: String)

/** 查拼音要几十毫秒，在后台线程上建。 */
internal fun List<SettingEntry>.index(resources: Resources): List<IndexedSetting> = map { entry ->
    val title = resources.getString(entry.title)
    IndexedSetting(entry, title, entry.detail?.let(resources::getString), NameInitials.abbreviationOf(title))
}

/** 按输入的文字找设置。不分大小写，空格和标点不管：“hdr视频”找得到“HDR 视频”。 */
internal object SettingsMatcher {

    /** 只有一个字时说明里到处都有，只看标题。 */
    private const val MIN_DETAIL_LENGTH = 2

    /** 标题开头就是的排最前，然后是标题里有的、首字母缩写对得上的，最后是只有说明里提到的；同一类按页面上的顺序。 */
    fun match(index: List<IndexedSetting>, query: String): List<IndexedSetting> {
        val key = query.squashed()
        if (key.isEmpty()) return emptyList()
        val initials = key.uppercase()
        return index
            .mapNotNull { setting -> rank(setting, key, initials)?.let { it to setting } }
            .sortedBy { (rank, _) -> rank }
            .map { (_, setting) -> setting }
    }

    private fun rank(setting: IndexedSetting, key: String, initials: String): Int? {
        val title = setting.title.squashed()
        return when {
            title.startsWith(key) -> 0
            title.contains(key) -> 1
            setting.initials.startsWith(initials) -> 2
            key.length >= MIN_DETAIL_LENGTH && setting.initials.contains(initials) -> 3
            key.length < MIN_DETAIL_LENGTH -> null
            listOfNotNull(setting.detail, setting.entry.words).any { key in it.squashed() } -> 4
            else -> null
        }
    }

    private fun String.squashed(): String = filter(Char::isLetterOrDigit).lowercase()
}

/** 打开 [this] 时焦点放在哪一行；现在没有这一行、也没有决定它的那一行时为 null。 */
internal fun SettingEntry.rowIn(shown: SettingsShown): String? = if (shown(shown)) row else controlledBy
