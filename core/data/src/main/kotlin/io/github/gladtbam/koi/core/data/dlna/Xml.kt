package io.github.gladtbam.koi.core.data.dlna

/** 一个 XML 元素。[name] 和属性名都去掉了命名空间前缀：各家应用写的前缀不一样，有的干脆没有。 */
internal class XmlElement(
    val name: String,
    val attributes: Map<String, String>,
    val children: List<XmlElement>,
    /** 直接写在里面的文字，转义过的已经还原。 */
    val text: String,
    private val document: String,
    private val content: IntRange,
) {
    /** 开始和结束标签之间的原文。 */
    val source: String get() = document.substring(content)

    fun child(name: String): XmlElement? = children.firstOrNull { it.name.equals(name, ignoreCase = true) }

    /** 自己和里面各层元素里第一个叫 [name] 的。 */
    fun find(name: String): XmlElement? =
        if (this.name.equals(name, ignoreCase = true)) this else children.firstNotNullOfOrNull { it.find(name) }
}

/**
 * 读手机发来的 XML。局域网里谁都能发，所以只认元素、属性、文字、CDATA 和注释：有 DOCTYPE 的整个不要，
 * 也就没有外部实体和自定义实体；层数和元素个数有上限。
 *
 * 不用系统的解析器：各版本 Android 对 DOCTYPE 的处理不同，而且它们遇到不合规的地方就整个报错，
 * 而投屏应用常在地址里直接写 `&`。这里认不出的 `&` 当作普通文字。
 */
internal object XmlReader {
    private const val MAX_DEPTH = 24
    private const val MAX_ELEMENTS = 2_000
    private const val MAX_ATTRIBUTES = 64

    private val ENTITIES = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'")
    private const val MAX_ENTITY_LENGTH = 8

    /** 根元素；不是能读懂的 XML 时返回 null。 */
    fun parse(xml: String): XmlElement? = try {
        Parser(xml.removePrefix("\uFEFF")).document()
    } catch (_: MalformedException) {
        null
    }

    private class MalformedException : Exception() {
        override fun fillInStackTrace(): Throwable = this
    }

    private class Parser(private val xml: String) {
        private var position = 0
        private var elements = 0

        fun document(): XmlElement {
            skipProlog()
            return element(depth = 0)
        }

        private fun fail(): Nothing = throw MalformedException()

        /** 跳过根元素前的声明、注释和空白。DOCTYPE 在这里就停下。 */
        private fun skipProlog() {
            while (true) {
                skipWhitespace()
                when {
                    xml.startsWith("<?", position) -> skipPast("?>")
                    xml.startsWith("<!--", position) -> skipPast("-->")
                    else -> return
                }
            }
        }

        private fun element(depth: Int): XmlElement {
            if (depth > MAX_DEPTH || ++elements > MAX_ELEMENTS || peek() != '<') fail()
            position++
            val qualified = name()
            val attributes = attributes()
            if (xml.startsWith("/>", position)) {
                position += 2
                return XmlElement(localName(qualified), attributes, emptyList(), "", xml, IntRange.EMPTY)
            }
            if (peek() != '>') fail()
            position++
            val contentStart = position
            val children = mutableListOf<XmlElement>()
            val text = StringBuilder()
            while (true) {
                val tag = xml.indexOf('<', position)
                if (tag < 0) fail()
                unescapeTo(text, position, tag)
                position = tag
                when {
                    xml.startsWith("</", position) -> {
                        val contentEnd = position
                        position += 2
                        if (name() != qualified) fail()
                        skipWhitespace()
                        if (peek() != '>') fail()
                        position++
                        return XmlElement(
                            localName(qualified),
                            attributes,
                            children,
                            text.toString(),
                            xml,
                            contentStart..<contentEnd,
                        )
                    }
                    xml.startsWith("<!--", position) -> skipPast("-->")
                    xml.startsWith(CDATA, position) -> {
                        val start = position + CDATA.length
                        skipPast("]]>")
                        text.append(xml, start, position - 3)
                    }
                    xml.startsWith("<?", position) -> skipPast("?>")
                    else -> children += element(depth + 1)
                }
            }
        }

        private fun attributes(): Map<String, String> {
            val found = mutableMapOf<String, String>()
            var count = 0
            while (true) {
                skipWhitespace()
                val next = peek()
                if (next == '>' || next == '/') return found
                val name = name()
                skipWhitespace()
                if (peek() != '=') fail()
                position++
                skipWhitespace()
                val quote = peek()
                if (quote != '"' && quote != '\'') fail()
                val end = xml.indexOf(quote, position + 1)
                if (end < 0) fail()
                val value = StringBuilder().also { unescapeTo(it, position + 1, end) }.toString()
                position = end + 1
                if (++count > MAX_ATTRIBUTES) fail()
                // 命名空间声明用不着；不去掉的话 xmlns:title 会被当成 title
                if (!name.startsWith("xmlns")) found[localName(name)] = value
            }
        }

        private fun name(): String {
            val start = position
            while (position < xml.length && xml[position].isNamePart()) position++
            if (position == start) fail()
            return xml.substring(start, position)
        }

        private fun Char.isNamePart(): Boolean =
            isLetterOrDigit() || this == ':' || this == '_' || this == '-' || this == '.'

        private fun localName(qualified: String): String = qualified.substringAfterLast(':')

        private fun peek(): Char = if (position < xml.length) xml[position] else fail()

        private fun skipWhitespace() {
            while (position < xml.length && xml[position].isWhitespace()) position++
        }

        private fun skipPast(end: String) {
            val found = xml.indexOf(end, position)
            if (found < 0) fail()
            position = found + end.length
        }

        /** 把 [start] 到 [end] 之间的原文还原后接到 [output] 后面。 */
        private fun unescapeTo(output: StringBuilder, start: Int, end: Int) {
            var from = start
            while (true) {
                // 只找到 [end]：属性里没有 & 时，一直找到末尾会让很多属性的内容读得很慢
                var ampersand = from
                while (ampersand < end && xml[ampersand] != '&') ampersand++
                if (ampersand == end) break
                output.append(xml, from, ampersand)
                // 只往后看几个字：谁都能发来满是 & 的内容，每个都找到末尾要很久
                val semicolon =
                    (ampersand + 1..<minOf(end, ampersand + MAX_ENTITY_LENGTH + 2)).firstOrNull { xml[it] == ';' }
                val decoded = if (semicolon != null) {
                    decode(xml.substring(ampersand + 1, semicolon))
                } else {
                    null
                }
                output.append(decoded ?: "&")
                from = if (semicolon == null || decoded == null) ampersand + 1 else semicolon + 1
            }
            output.append(xml, from, end)
        }

        private fun decode(entity: String): String? {
            if (!entity.startsWith("#")) return ENTITIES[entity]
            val code = if (entity.startsWith("#x") || entity.startsWith("#X")) {
                entity.drop(2).toIntOrNull(16)
            } else {
                entity.drop(1).toIntOrNull()
            }
            return code?.takeIf(Character::isValidCodePoint)?.let { String(Character.toChars(it)) }
        }
    }

    private const val CDATA = "<![CDATA["
}

/** 放进 XML 里的文字和属性值。XML 1.0 里不能出现的控制字符和半个代理对去掉，不然手机上整份都读不了。 */
internal fun xmlEscape(text: String): String {
    val output = StringBuilder(text.length + 16)
    var index = 0
    while (index < text.length) {
        val code = text.codePointAt(index)
        index += Character.charCount(code)
        when (code) {
            '&'.code -> output.append("&amp;")
            '<'.code -> output.append("&lt;")
            '>'.code -> output.append("&gt;")
            '"'.code -> output.append("&quot;")
            '\''.code -> output.append("&apos;")
            else -> if (isXmlCharacter(code)) output.appendCodePoint(code)
        }
    }
    return output.toString()
}

private fun isXmlCharacter(code: Int): Boolean =
    code == 0x9 || code == 0xA || code == 0xD || code in 0x20..0xD7FF || code in 0xE000..0xFFFD || code >= 0x10000
