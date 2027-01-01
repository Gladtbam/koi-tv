package io.github.gladtbam.koi.feature.settings.search

import io.github.gladtbam.koi.feature.settings.SettingsCategory
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsMatcherTest {
    private val index = listOf(
        setting("HDR 视频", "HSP", "电视不支持 HDR 时怎么播放"),
        setting("音频直通", "YPZT", "按电视或功放报告的支持情况", words = "AC-3 DTS TrueHD"),
        setting("夜间模式", "YJMS", "压低响的声音"),
        setting("字幕字体", "ZMZT", null),
        setting("提示对齐外挂字幕", "TSDQWGZM", "片子里也有字幕时比较两者的时间"),
        setting("对白放进下方黑边", "DBFJXFHB", "不挡画面，SRT 等文字字幕也能放"),
        setting("声音测试", "SYCS", "逐个测试音箱，校准音画同步", detailInitials = "ZGCSYXJZYHTB", pinyin = "sheng yin ce shi"),
        setting("Night mode", "NM", "Makes loud sounds quieter"),
    )

    private fun setting(
        title: String,
        initials: String,
        detail: String?,
        words: String? = null,
        detailInitials: String = "",
        pinyin: String = "",
    ) = IndexedSetting(
        SettingEntry(SettingsCategory.AUDIO, title, 0, words = words),
        title,
        detail,
        initials,
        detailInitials,
        pinyin,
    )

    private fun find(query: String) = SettingsMatcher.match(index, query).map { it.title }

    @Test
    fun `标题开头对得上的在前，然后是标题里有的，最后是只在说明里提到的`() {
        assertEquals(listOf("字幕字体", "提示对齐外挂字幕", "对白放进下方黑边"), find("字幕"))
    }

    @Test
    fun `不分大小写，不管空格和标点`() {
        assertEquals(listOf("HDR 视频"), find("hdr视频"))
        assertEquals(listOf("HDR 视频"), find(" HDR "))
        assertEquals(listOf("音频直通"), find("ac3"))
        assertEquals(listOf("Night mode"), find("nightm"))
    }

    @Test
    fun `按拼音首字母找，开头的在前`() {
        assertEquals(listOf("夜间模式"), find("yjms"))
        assertEquals(listOf("字幕字体", "提示对齐外挂字幕"), find("zm"))
        assertEquals(listOf("音频直通", "夜间模式"), find("y"))
        // 说明里的词也能按首字母找，太短的不算
        assertEquals(listOf("声音测试"), find("yhtb"))
        assertEquals(emptyList<String>(), find("yh"))
    }

    @Test
    fun `一个字时不看说明，没输入时不列`() {
        assertEquals(listOf("字幕字体", "提示对齐外挂字幕"), find("字"))
        assertEquals(emptyList<String>(), find("  "))
        assertEquals(emptyList<String>(), find("，。"))
        assertEquals(emptyList<String>(), find("蓝牙"))
    }

    @Test
    fun `按标题的全拼找，不用打完`() {
        assertEquals(listOf("声音测试"), find("shengy"))
        assertEquals(listOf("声音测试"), find("ceshi"))
        assertEquals(emptyList<String>(), find("s h e n g b"))
    }
}
