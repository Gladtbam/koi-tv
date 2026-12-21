package io.github.gladtbam.koi.core.telemetry

import io.sentry.Breadcrumb
import io.sentry.SentryEvent

/**
 * 发出报告前去掉能认出用户的内容：网址、服务器的主机名和 IP、令牌、媒体文件路径，以及 Sentry 默认带上的
 * 安装编号。调用栈里的类名、方法名和行号保留，那是修问题要用的。
 */
internal object ReportScrubber {

    private const val URL_MARK = "<url>"
    private const val HOST_MARK = "<host>"
    private const val SECRET_MARK = "<redacted>"
    private const val PATH_MARK = "<path>"

    private val URL = Regex("""\b[A-Za-z][A-Za-z0-9+.-]*://[^\s"'<>]+""")

    /** `api_key=…`、`X-Emby-Token: …`、`Token="…"`、`DeviceId="…"`，以及 JSON 里的 `"AccessToken":"…"` 这类。 */
    private val SECRET = Regex(
        """(?i)\b(api_?key|access_?token|x-emby-token|x-mediabrowser-token|token|password|pw|device_?id|play_?session_?id)("?\s*[=:]\s*)("?)[^\s"&,;]+""",
    )

    /** 解析 JSON 出错时异常信息会附上一段原文，里面可能有令牌、用户名和片名，整段去掉。 */
    private val JSON_INPUT = Regex("""(?is)(JSON input:).*""")

    /** 异常信息里出现主机名的几种写法，比如 `Unable to resolve host "example.org"`、`connect to example.org/…`。 */
    private val HOST_PHRASE = Regex("""(?i)\b(resolve host |connect to |hostname |host )"?([A-Za-z0-9.-]+\.[A-Za-z]{2,}|\[[0-9A-Fa-f:]+])"?""")

    private val IPV4 = Regex("""(?<![\d.])(?:\d{1,3}\.){3}\d{1,3}(?::\d{1,5})?(?![\d.])""")

    /** IPv6 地址，比如 `/2408:8207::5`；至少两个冒号，至少一个数字。 */
    private val IPV6 = Regex("""(?<![\w:.])(?=[0-9A-Fa-f:]*[0-9A-Fa-f])(?:[0-9A-Fa-f]{0,4}:){2,7}[0-9A-Fa-f]{0,4}(?:%\w+)?(?![\w:.])""")

    /** 绝对路径里媒体库和存储卡的部分可能带片名；应用自己和系统的目录留着。 */
    private const val NOT_MEDIA_ROOT = """(?!(?:data|system|apex|vendor|product|proc|dev|sys)/)"""
    private const val MEDIA_EXTENSIONS =
        """(?:mkv|mp4|m4v|avi|ts|m2ts|mov|wmv|flv|webm|rmvb|iso|ass|ssa|srt|sup|mks|vtt|flac|mp3|m4a|ttf|otf|ttc)"""

    /** 片名里常有空格和括号，比如 `/mnt/media/Movie (2020)/Movie (2020).mkv`：到媒体文件的扩展名为止整段去掉。 */
    private val MEDIA_FILE = Regex("""(?i)(?<![\w.:/])/$NOT_MEDIA_ROOT[^\n"'<>]*?\.$MEDIA_EXTENSIONS\b""")
    private val WINDOWS_MEDIA_FILE = Regex("""(?i)\b[A-Za-z]:\\[^\n"'<>]*?\.$MEDIA_EXTENSIONS\b""")

    /** 其他路径到空白为止；空白后面紧跟的一段还带 `/` 的，也算同一个路径（文件夹名里有空格）。 */
    private val MEDIA_PATH = Regex(
        """(?<![\w.:/])/$NOT_MEDIA_ROOT[^\s"':,;()]+/[^\s"':,;()]+(?:[ ()]+[^\s"':,;()]*/[^\s"':,;()]*)*""",
    )
    private val WINDOWS_PATH = Regex("""\b[A-Za-z]:\\[^\s"':,;]+""")

    /**
     * 线程名里的主机名：OkHttp 用服务器的主机名给连接线程命名，原生层只留最后 15 个字符，比如
     * `mby.example.org`、`example.org/...`；OkHttp 还会把线程改名成任务名，比如 `OkHttp example.org ping`。
     * 只认全小写、到名字末尾或空格、`/`、`:`、`[` 为止的，不碰 `kotlinx.coroutines.DefaultExecutor` 这类。
     */
    private val HOST_IN_NAME = Regex("""[a-z0-9-]+(?:\.[a-z0-9-]+)*\.[a-z]{2,}(?=$|[\s/:\[])""")

    /** 报告里放线程名的标签。 */
    private const val THREAD_TAG = "thread"

    fun text(value: String?): String? {
        if (value.isNullOrEmpty()) return value
        var result = JSON_INPUT.replace(value) { "${it.groupValues[1]} $SECRET_MARK" }
        result = URL.replace(result, URL_MARK)
        result = SECRET.replace(result) { "${it.groupValues[1]}${it.groupValues[2]}${it.groupValues[3]}$SECRET_MARK" }
        result = HOST_PHRASE.replace(result) { "${it.groupValues[1]}$HOST_MARK" }
        result = IPV4.replace(result, HOST_MARK)
        result = IPV6.replace(result, HOST_MARK)
        result = MEDIA_FILE.replace(result, PATH_MARK)
        result = WINDOWS_MEDIA_FILE.replace(result, PATH_MARK)
        result = MEDIA_PATH.replace(result, PATH_MARK)
        result = WINDOWS_PATH.replace(result, PATH_MARK)
        return result
    }

    /** 线程名：先按 [text] 处理，再去掉像主机名的部分；应用自己的包名（原生层截短后的）保留。 */
    fun threadName(name: String?, appPackage: String): String? {
        val scrubbed = text(name) ?: return null
        if (scrubbed.isNotEmpty() && appPackage.endsWith(scrubbed)) return scrubbed
        return HOST_IN_NAME.replace(scrubbed, HOST_MARK)
    }

    fun event(event: SentryEvent, appPackage: String): SentryEvent {
        event.message?.let { message ->
            message.formatted = text(message.formatted)
            message.message = text(message.message)
        }
        event.exceptions?.forEach { it.value = text(it.value) }
        // 原生崩溃和卡死的报告带着所有线程，线程名里可能有服务器的主机名
        event.threads?.forEach { it.name = threadName(it.name, appPackage) }
        event.breadcrumbs?.forEach(::breadcrumb)
        event.tags?.toMap()?.forEach { (key, value) ->
            // 补发的崩溃记录把线程名放在标签里
            val scrubbed = if (key == THREAD_TAG) threadName(value, appPackage) else text(value)
            event.setTag(key, scrubbed.orEmpty())
        }
        event.extras?.toMap()?.forEach { (key, value) -> if (value is String) event.setExtra(key, text(value).orEmpty()) }
        // Sentry 默认把随机的安装编号当作用户和设备的编号，Koi 不需要认出是哪台设备
        event.user = null
        event.contexts.device?.let { device ->
            device.id = null
            device.name = null
        }
        event.serverName = null
        event.request = null
        return event
    }

    fun breadcrumb(breadcrumb: Breadcrumb): Breadcrumb {
        breadcrumb.message = text(breadcrumb.message)
        breadcrumb.data.toMap().forEach { (key, value) ->
            if (value is String) breadcrumb.setData(key, text(value).orEmpty())
        }
        return breadcrumb
    }
}
