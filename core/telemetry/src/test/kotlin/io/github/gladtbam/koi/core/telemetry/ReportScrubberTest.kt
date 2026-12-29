package io.github.gladtbam.koi.core.telemetry

import io.sentry.Breadcrumb
import io.sentry.SentryEvent
import io.sentry.protocol.DebugImage
import io.sentry.protocol.DebugMeta
import io.sentry.protocol.Device
import io.sentry.protocol.Message
import io.sentry.protocol.SentryException
import io.sentry.protocol.SentryStackFrame
import io.sentry.protocol.SentryStackTrace
import io.sentry.protocol.SentryThread
import io.sentry.protocol.User
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReportScrubberTest {

    @Test
    fun `去掉网址和令牌`() {
        assertEquals(
            "打开 <url> 失败",
            ReportScrubber.text("打开 https://media.example.org/Videos/abc/stream?api_key=0123abcd 失败"),
        )
        assertEquals("api_key=<redacted>&x=1", ReportScrubber.text("api_key=0123abcd&x=1"))
        assertEquals("""Token="<redacted>", Client="Koi"""", ReportScrubber.text("""Token="0123abcd", Client="Koi""""))
        assertEquals("X-Emby-Token: <redacted>", ReportScrubber.text("X-Emby-Token: 0123abcd"))
        assertEquals(
            """DeviceId="<redacted>", PlaySessionId=<redacted>""",
            ReportScrubber.text("""DeviceId="abc123", PlaySessionId=def456"""),
        )
        assertEquals("""{"AccessToken":"<redacted>"}""", ReportScrubber.text("""{"AccessToken":"0123abcd"}"""))
        assertEquals(
            "Unexpected JSON token at offset 3. JSON input: <redacted>",
            ReportScrubber.text(
                """Unexpected JSON token at offset 3. JSON input: {"User":{"Name":"小明"},"AccessToken":"x"}""",
            ),
        )
    }

    @Test
    fun `去掉主机名和 IP`() {
        assertEquals(
            "Unable to resolve host <host>: No address associated with hostname",
            ReportScrubber.text("""Unable to resolve host "media.example.org": No address associated with hostname"""),
        )
        assertEquals(
            "failed to connect to <host>/<host> after 8000ms",
            ReportScrubber.text("failed to connect to media.example.org/192.168.1.20:8096 after 8000ms"),
        )
        assertEquals(
            "failed to connect to /<host> (port 8096) from /<host> (port 41234)",
            ReportScrubber.text("failed to connect to /2408:8207::5 (port 8096) from /2408:8207:24a0::1b (port 41234)"),
        )
        assertEquals("at 12:34:56.789", ReportScrubber.text("at 12:34:56.789"))
        assertEquals("Foo::bar", ReportScrubber.text("Foo::bar"))
    }

    @Test
    fun `去掉媒体路径，保留应用和系统路径`() {
        assertEquals("open <path> failed", ReportScrubber.text("open /mnt/remote/Anime/某部动画/S01E01.mkv failed"))
        assertEquals("open <path> failed", ReportScrubber.text("""open D:\Media\Movie.mkv failed"""))
        assertEquals(
            "open <path> failed: ENOENT",
            ReportScrubber.text("open /mnt/media/Movie (2020)/Movie (2020).mkv failed: ENOENT"),
        )
        assertEquals("open <path> failed", ReportScrubber.text("""open D:\My Media\Movie (2020).mkv failed"""))
        assertEquals("list <path> failed", ReportScrubber.text("list /mnt/media/Some Show/Season failed"))
        assertEquals(
            "/data/user/0/io.github.gladtbam.koi/files/fonts/a.ttf",
            ReportScrubber.text("/data/user/0/io.github.gladtbam.koi/files/fonts/a.ttf"),
        )
    }

    @Test
    fun `原生崩溃里看得出是哪个库，安装目录的随机部分去掉`() {
        val installed = "/data/app/~~aB1==/io.github.gladtbam.koi-xY2=="
        assertEquals(
            "/data/app/io.github.gladtbam.koi/base.apk!/lib/arm64-v8a/libass.so",
            ReportScrubber.text("$installed/base.apk!/lib/arm64-v8a/libass.so"),
        )
        assertEquals(
            "/data/app/io.github.gladtbam.koi/lib/arm/libkoiffmpeg.so",
            ReportScrubber.text(
                "/mnt/expand/0f1e2d3c-aaaa/app/~~aB1==/io.github.gladtbam.koi-xY2==/lib/arm/libkoiffmpeg.so",
            ),
        )
        assertEquals("/system_ext/lib64/libfoo.so", ReportScrubber.text("/system_ext/lib64/libfoo.so"))
        assertEquals("/odm/lib64/libfoo.so", ReportScrubber.text("/odm/lib64/libfoo.so"))
        assertEquals("<path>", ReportScrubber.text("/mnt/expand/0f1e2d3c-aaaa/media/某部动画"))
    }

    @Test
    fun `类名和普通信息不变`() {
        val text = "io.github.gladtbam.koi.Foo cannot be cast to java.lang.String (index 3 of 10)"
        assertEquals(text, ReportScrubber.text(text))
        assertEquals("1.2.3", ReportScrubber.text("1.2.3"))
    }

    @Test
    fun `线程名里的主机名去掉，应用包名和普通线程名保留`() {
        assertEquals("<host>", ReportScrubber.threadName("mby.example.org", APP))
        assertEquals("<host>/...", ReportScrubber.threadName("example.org/...", APP))
        assertEquals("OkHttp <url>", ReportScrubber.threadName("OkHttp https://media.example.org/...", APP))
        assertEquals("OkHttp <host>", ReportScrubber.threadName("OkHttp media.example.org", APP))
        assertEquals("OkHttp <host> ping", ReportScrubber.threadName("OkHttp media.example.org ping", APP))
        assertEquals(
            "OkHttp <host>[3] onStream",
            ReportScrubber.threadName("OkHttp media.example.org[3] onStream", APP),
        )
        assertEquals("dtbam.koi.debug", ReportScrubber.threadName("dtbam.koi.debug", APP))
        assertEquals(
            "kotlinx.coroutines.DefaultExecutor",
            ReportScrubber.threadName("kotlinx.coroutines.DefaultExecutor", APP),
        )
        assertEquals("Binder:15119_1", ReportScrubber.threadName("Binder:15119_1", APP))
    }

    @Test
    fun `事件里的信息、异常、面包屑都处理，去掉安装编号`() {
        val event = SentryEvent().apply {
            message = Message().apply { formatted = "GET https://example.org/x" }
            exceptions = listOf(SentryException().apply { value = "resolve host \"example.org\"" })
            breadcrumbs = listOf(
                Breadcrumb("visited https://example.org").apply { setData("url", "https://example.org/a") },
            )
            setTag("server", "http://192.168.1.2:8096")
            user = User().apply { id = "installation-id" }
            contexts.setDevice(Device().apply { id = "installation-id" })
            threads = listOf(SentryThread().apply { name = "mby.example.org" })
            setTag("thread", "OkHttp media.example.org")
        }
        ReportScrubber.event(event, APP)
        assertEquals("GET <url>", event.message?.formatted)
        assertEquals("resolve host <host>", event.exceptions!!.single().value)
        assertEquals("visited <url>", event.breadcrumbs!!.single().message)
        assertEquals("<url>", event.breadcrumbs!!.single().getData("url"))
        assertEquals("<url>", event.getTag("server"))
        assertNull(event.user)
        assertNull(event.contexts.device?.id)
        assertEquals("<host>", event.threads!!.single().name)
        assertEquals("OkHttp <host>", event.getTag("thread"))
    }

    @Test
    fun `只有一段的主机名也去掉，普通单词不碰`() {
        assertEquals("Unable to resolve host \"<host>\": x", ReportScrubber.text("Unable to resolve host \"nas\": x"))
        assertEquals(
            "Failed to connect to <host>/<host>",
            ReportScrubber.text("Failed to connect to nas/192.168.1.2:8096"),
        )
        assertEquals("Hostname <host> not verified:", ReportScrubber.text("Hostname nas not verified:"))
        assertEquals("Failed to connect to server", ReportScrubber.text("Failed to connect to server"))
        assertEquals("OkHttp <host> ping", ReportScrubber.threadName("OkHttp nas ping", APP))
        assertEquals("OkHttp <host>[3] onStream", ReportScrubber.threadName("OkHttp nas[3] onStream", APP))
        assertEquals("OkHttp TaskRunner", ReportScrubber.threadName("OkHttp TaskRunner", APP))
        assertEquals("OkHttp Dispatcher", ReportScrubber.threadName("OkHttp Dispatcher", APP))
    }

    @Test
    fun `安装目录里的随机字符去掉，调用栈和动态库列表里的也一样`() {
        val installed = "/data/app/~~kX9_a-b==/io.github.gladtbam.koi-Zz1_-Q==/lib/arm64/libffmpegJNI.so"
        val clean = "/data/app/io.github.gladtbam.koi/lib/arm64/libffmpegJNI.so"
        assertEquals("dlopen $clean failed", ReportScrubber.text("dlopen $installed failed"))
        assertEquals("$clean", ReportScrubber.text("/data/app/io.github.gladtbam.koi-1/lib/arm64/libffmpegJNI.so"))
        assertEquals(
            "/data/app/io.github.gladtbam.koi/base.apk!classes.dex",
            ReportScrubber.text("/data/app/~~a==/io.github.gladtbam.koi-b==/base.apk!classes.dex"),
        )

        val event = SentryEvent().apply {
            exceptions = listOf(
                SentryException().apply {
                    stacktrace = SentryStackTrace(listOf(SentryStackFrame().apply { `package` = installed }))
                },
            )
            debugMeta = DebugMeta().apply { images = listOf(DebugImage().apply { codeFile = installed }) }
        }
        ReportScrubber.event(event, APP)
        assertEquals(clean, event.exceptions!!.single().stacktrace!!.frames!!.single().`package`)
        assertEquals(clean, event.debugMeta!!.images!!.single().codeFile)
    }

    private companion object {
        const val APP = "io.github.gladtbam.koi.debug"
    }
}
