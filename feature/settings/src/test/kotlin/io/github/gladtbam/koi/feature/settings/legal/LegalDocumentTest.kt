package io.github.gladtbam.koi.feature.settings.legal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LegalDocumentTest {

    @Test
    fun `标题、小标题、段落和列表项`() {
        val parsed = parseLegalDocument(
            """
            # 隐私政策

            生效日期：今天

            ## 保存的数据

            - 第一项
            - 第二项
            这一段
            接着这一段。
            """.trimIndent(),
        )
        assertEquals("隐私政策", parsed.title)
        assertEquals(
            listOf(
                LegalBlock.Paragraph("生效日期：今天"),
                LegalBlock.Heading("保存的数据"),
                LegalBlock.Bullet("第一项"),
                LegalBlock.Bullet("第二项"),
                LegalBlock.Paragraph("这一段 接着这一段。"),
            ),
            parsed.blocks,
        )
    }

    @Test
    fun `每份文档都有中英文，两种语言的小标题数目一样`() {
        // 单元测试的工作目录是模块目录
        val folder = File("../../docs/legal")
        LegalDocument.entries.forEach { document ->
            val headings = listOf("en", "zh").map { language ->
                val file = File(folder, "${document.fileName}.$language.md")
                assertTrue("缺少 $file", file.isFile)
                val parsed = parseLegalDocument(file.readText())
                assertTrue(parsed.title.isNotEmpty())
                parsed.blocks.count { it is LegalBlock.Heading }
            }
            assertEquals("${document.fileName} 中英文的小标题数目不同", headings[0], headings[1])
        }
    }
}
