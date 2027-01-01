package io.github.gladtbam.koi.feature.settings.legal

import io.github.gladtbam.koi.core.ui.Paragraph

/** 设置里能看的两份文档，原文在仓库的 docs/legal，构建时放进 assets 的 legal/ 目录。 */
enum class LegalDocument(internal val fileName: String) {
    PRIVACY("privacy"),
    TERMS("terms"),
}

/** 文档里的一块：标题、段落或列表项。 */
internal sealed interface LegalBlock {
    data class Heading(val text: String) : LegalBlock
    data class Paragraph(val text: String) : LegalBlock
    data class Bullet(val text: String) : LegalBlock
}

internal data class ParsedLegalDocument(val title: String, val blocks: List<LegalBlock>)

/**
 * 读 docs/legal 里用到的那一小部分 Markdown：`# ` 是文档标题，`## ` 是小标题，`- ` 是列表项，
 * 其他连续的行合成一段。
 */
internal fun parseLegalDocument(text: String): ParsedLegalDocument {
    var title = ""
    val blocks = mutableListOf<LegalBlock>()
    val paragraph = StringBuilder()

    fun flush() {
        if (paragraph.isNotEmpty()) {
            blocks += LegalBlock.Paragraph(paragraph.toString())
            paragraph.clear()
        }
    }

    text.lineSequence().map(String::trim).forEach { line ->
        when {
            line.isEmpty() -> flush()
            line.startsWith("## ") -> {
                flush()
                blocks += LegalBlock.Heading(line.removePrefix("## ").trim())
            }
            line.startsWith("# ") -> {
                flush()
                if (title.isEmpty()) {
                    title = line.removePrefix("# ").trim()
                } else {
                    blocks += LegalBlock.Heading(line.drop(2).trim())
                }
            }
            line.startsWith("- ") -> {
                flush()
                blocks += LegalBlock.Bullet(line.removePrefix("- ").trim())
            }
            else -> {
                if (paragraph.isNotEmpty()) paragraph.append(' ')
                paragraph.append(line)
            }
        }
    }
    flush()
    return ParsedLegalDocument(title, blocks)
}
