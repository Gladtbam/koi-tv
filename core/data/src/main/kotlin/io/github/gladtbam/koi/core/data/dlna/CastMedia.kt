package io.github.gladtbam.koi.core.data.dlna

/** 手机投来的一个视频。[url] 和 [title] 可能带着个人信息，不能写进日志。 */
class CastMedia(
    /** http 或 https 地址，见 [CastUrl.normalize]。 */
    val url: String,
    val title: String? = null,
    /** 手机说的 MIME 类型，不一定对；没说时为 null。 */
    val mimeType: String? = null,
    /** 手机说的时长，播放器读出来之前先用它。 */
    val durationMillis: Long? = null,
    /** 手机给的地址和 DIDL-Lite 原文，手机来问时原样还给它：有的应用靠它认是不是自己投的。 */
    internal val originalUrl: String = url,
    internal val metadata: String = "",
)

/** 检查手机投来的地址。 */
internal object CastUrl {
    private const val MAX_LENGTH = 8 * 1024

    /** 地址里要转义、又常被直接写出来的 ASCII 字符。 */
    private const val UNSAFE = " \"<>\\^`{|}"

    /** 指向电视自己的主机名。 */
    private val LOCAL_HOST =
        Regex("""localhost|127(\.\d{1,3}){0,3}|0(\.0){0,3}|\[(::1?|::ffff:127\..*)]""", RegexOption.IGNORE_CASE)

    /**
     * 能播放的地址；不能用的返回 null。只要 http 和 https：别的协议能读到电视上的文件。
     * 一看就知道指向电视自己的也不要，马上告诉手机放不了；别的写法、域名和重定向，播放器每次连接前还会再看。
     * 有的应用在地址里直接写空格和中文，这里替它转义好。
     */
    fun normalize(raw: String): String? {
        val url = raw.trim()
        if (url.length > MAX_LENGTH || url.any { it.isISOControl() }) return null
        val scheme = url.substringBefore("://", "").lowercase()
        if (scheme != "http" && scheme != "https") return null
        val rest = url.substring(scheme.length + 3)
        val authority = rest.takeWhile { it != '/' && it != '?' && it != '#' }
        // 反斜杠在有的解析器里算斜杠，两边对主机的理解就不一样了
        if (authority.any { it.code > 0x7F || it in UNSAFE }) return null
        val hostAndPort = authority.substringAfterLast('@')
        val host = if (hostAndPort.startsWith("[")) {
            hostAndPort.substringBefore(']', "") + "]"
        } else {
            hostAndPort.substringBefore(':')
        }
        if (host.isEmpty() || host == "]" || LOCAL_HOST.matches(host.trimEnd('.'))) return null
        return buildString(url.length + 16) {
            append(scheme).append("://").append(authority)
            appendEscaped(rest.substring(authority.length))
        }
    }

    private fun StringBuilder.appendEscaped(text: String) {
        var index = 0
        while (index < text.length) {
            val code = text.codePointAt(index)
            val size = Character.charCount(code)
            if (code in 0x21..0x7E && code.toChar() !in UNSAFE) {
                append(code.toChar())
            } else {
                text.substring(index, index + size).toByteArray(Charsets.UTF_8).forEach { byte ->
                    append('%')
                    append(HEX[byte.toInt() shr 4 and 0xF])
                    append(HEX[byte.toInt() and 0xF])
                }
            }
            index += size
        }
    }

    private const val HEX = "0123456789ABCDEF"
}

/** 手机投屏时附带的说明（DIDL-Lite）。很多应用不带，或者只带一部分。 */
internal class DidlLite(val title: String?, val upnpClass: String?, val mimeType: String?, val durationMillis: Long?) {

    /** 是图片。Koi 只播放视频和音频。 */
    val isImage: Boolean
        get() = mimeType?.startsWith("image/") == true || upnpClass?.contains("imageItem", ignoreCase = true) == true

    companion object {
        private const val MAX_TITLE_LENGTH = 200
        private val EMPTY = DidlLite(null, null, null, null)

        /** [url] 是要播放的地址：一个条目可以有几种格式，取地址相同的那个，没有时取第一个。 */
        fun parse(metadata: String, url: String): DidlLite {
            val root = metadata.takeIf { it.isNotBlank() }?.let(XmlReader::parse) ?: return EMPTY
            val item = root.find("item") ?: root
            val resources = item.children.filter { it.name.equals("res", ignoreCase = true) }
            val resource = resources.firstOrNull { it.text.trim() == url.trim() } ?: resources.firstOrNull()
            return DidlLite(
                title = item.child("title")?.text?.let(::cleanTitle),
                upnpClass = item.child("class")?.text?.trim(),
                // http-get:*:video/mp4:DLNA.ORG_OP=01
                mimeType = resource?.attributes?.get("protocolInfo")?.split(':')?.getOrNull(2)
                    ?.substringBefore(';')?.trim()?.lowercase()?.takeIf { '/' in it && '*' !in it },
                durationMillis = resource?.attributes?.get("duration")?.let(UpnpTime::parse)?.takeIf { it > 0 },
            )
        }

        /** 换行和控制字符当作空格，太长的截断：标题只在屏幕上显示一行。 */
        private fun cleanTitle(text: String): String? = text
            .map { if (it.isISOControl()) ' ' else it }.joinToString("")
            .trim()
            .let {
                if (it.length > MAX_TITLE_LENGTH) {
                    it.take(MAX_TITLE_LENGTH).trimEnd { last -> last.isHighSurrogate() }
                } else {
                    it
                }
            }
            .ifEmpty { null }
    }
}
