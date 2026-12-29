package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStoreFactory
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.fonts.SubtitleFontStyle
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DataStoreFontRulesRepositoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private var clock = 1_000L

    private fun repository(scope: CoroutineScope) = DataStoreFontRulesRepository(
        DataStoreFactory.create(
            serializer = StoredFontRulesSerializer,
            scope = scope,
            produceFile = { File(tmp.root, "font_rules.json") },
        ),
        now = { clock },
    )

    @Test
    fun `规则保存后重新打开还在，改回默认就去掉`() = runTest {
        val first = Job()
        repository(CoroutineScope(coroutineContext + first)).apply {
            setStyle(SubtitleFontStyle.ROUNDED, "Zen Maru Gothic")
            setStyle(SubtitleFontStyle.SERIF, SubstituteRules.NOTO_SERIF_CJK)
            setFont("方正准圆_GBK", "Zen Maru Gothic")
        }
        first.cancelAndJoin()

        val second = Job()
        val repository = repository(CoroutineScope(coroutineContext + second))
        assertEquals(
            SubstituteRules(
                styles = mapOf(
                    SubtitleFontStyle.ROUNDED to "Zen Maru Gothic",
                    SubtitleFontStyle.SERIF to SubstituteRules.NOTO_SERIF_CJK,
                ),
                fonts = mapOf("方正准圆_GBK" to "Zen Maru Gothic"),
            ),
            repository.rules.first(),
        )
        repository.setStyle(SubtitleFontStyle.SERIF, null)
        repository.setFont("方正准圆_gbk", null)
        assertEquals(
            SubstituteRules(styles = mapOf(SubtitleFontStyle.ROUNDED to "Zen Maru Gothic")),
            repository.rules.first(),
        )
        second.cancelAndJoin()
    }

    @Test
    fun `单独指定的字体名不区分大小写，后指定的替换前面的`() = runTest {
        val job = Job()
        val repository = repository(CoroutineScope(coroutineContext + job))
        repository.setFont("SimHei", "A")
        repository.setFont("simhei", "B")
        assertEquals(mapOf("simhei" to "B"), repository.rules.first().fonts)
        job.cancelAndJoin()
    }

    @Test
    fun `缺的字体最近的在前，同名只留最近一次，最多 50 个`() = runTest {
        val job = Job()
        val repository = repository(CoroutineScope(coroutineContext + job))
        repository.recordMissing(MING, listOf("方正准圆_GBK", "华康少女"), "第 1 集")
        clock = 2_000
        repository.recordMissing(MING, listOf("方正准圆_gbk", "", "方正准圆_gbk"), "第 2 集")
        assertEquals(
            listOf(MissingFont("方正准圆_gbk", "第 2 集", 2_000, MING), MissingFont("华康少女", "第 1 集", 1_000, MING)),
            repository.missing(MING).first(),
        )
        repository.recordMissing(MING, (1..60).map { "字体 $it" }, "第 3 集")
        val missing = repository.missing(MING).first()
        assertEquals(FontRulesRepository.MAX_MISSING, missing.size)
        assertEquals("字体 1", missing.first().name)
        job.cancelAndJoin()
    }

    @Test
    fun `读不出的风格名跳过`() = runTest {
        val stored =
            StoredFontRulesSerializer.readFrom("""{"styles":{"GOTHIC":"X","KAI":"Y"},"extra":1}""".byteInputStream())
        File(tmp.root, "font_rules.json").writeBytes(
            java.io.ByteArrayOutputStream().also { StoredFontRulesSerializer.writeTo(stored, it) }.toByteArray(),
        )
        val job = Job()
        assertEquals(
            mapOf(SubtitleFontStyle.KAI to "Y"),
            repository(CoroutineScope(coroutineContext + job)).rules.first().styles,
        )
        job.cancelAndJoin()
    }

    @Test
    fun `缺的字体按账号分开，退出的账号不留，以前没记账号的也不显示`() = runTest {
        val job = Job()
        val old = """{"missing":[{"name":"旧字体","item":"不知道谁看的","atMillis":1}]}"""
        File(tmp.root, "font_rules.json").writeText(old)
        val repository = repository(CoroutineScope(coroutineContext + job))
        assertEquals(emptyList<MissingFont>(), repository.missing(MING).first())

        repository.recordMissing(MING, listOf("华康少女"), "小明看的")
        repository.recordMissing(HONG, listOf("华康少女"), "小红看的")
        assertEquals(listOf("小明看的"), repository.missing(MING).first().map { it.item })
        assertEquals(listOf("小红看的"), repository.missing(HONG).first().map { it.item })

        repository.clearMissing(MING)
        assertEquals(emptyList<MissingFont>(), repository.missing(MING).first())
        assertEquals(1, repository.missing(HONG).first().size)
        job.cancelAndJoin()
    }

    private companion object {
        const val MING = "server/ming"
        const val HONG = "server/hong"
    }
}
