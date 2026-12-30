package io.github.gladtbam.koi.core.data.update

import io.github.gladtbam.koi.core.data.MirroredRequests
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GitHubUpdatesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val api = "https://api.example.invalid/repos/o/r"
    private val apk = ByteArray(300_000) { (it % 251).toByte() }
    private val apkSha = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
    private val ciCommit = "1234567890abcdef1234567890abcdef12345678"
    private val dir get() = File(folder.root, "updates")

    private class FakePrefs(
        override var autoCheck: Boolean = true,
        override var testChannel: Boolean? = null,
        override var lastCheckAt: Long = 0,
        override var skipped: String? = null,
    ) : UpdatePrefs

    /** 按地址返回内容：没有的地址当作 404；[failing] 里的地址抛 IOException。 */
    private inner class FakeHttp(
        val texts: MutableMap<String, String> = mutableMapOf(),
        val failing: MutableSet<String> = mutableSetOf(),
        var download: () -> InputStream = { ByteArrayInputStream(apk) },
    ) : UpdateHttp {
        val requested = mutableListOf<String>()

        override fun getText(url: String): String? {
            requested += url
            if (url in failing) throw IOException("连不上")
            return texts[url]
        }

        override fun open(url: String): InputStream {
            requested += url
            if (url in failing) throw IOException("连不上")
            return download()
        }
    }

    private fun releaseJson(
        tag: String,
        vararg names: String,
        target: String = "main",
        digest: Boolean = true,
    ): String {
        val assets = names.joinToString(",") { name ->
            val digestField = if (digest && name.endsWith(".apk")) ""","digest":"sha256:$apkSha"""" else ""
            """{"name":"$name","size":${apk.size},"browser_download_url":"https://dl.example.invalid/$name""" +
                """"$digestField}"""
        }
        return """{"tag_name":"$tag","target_commitish":"$target","published_at":"2026-12-21T08:00:00Z",""" +
            """"assets":[$assets]}"""
    }

    private var clock = 1_000_000_000_000L
    private val installed = mutableListOf<File>()
    private var verifyResult: UpdateError? = null
    private var onVerify: () -> Unit = {}

    private fun updates(
        scope: CoroutineScope,
        http: FakeHttp,
        prefs: FakePrefs = FakePrefs(),
        commit: String? = null,
        apiBase: String? = api,
        free: Long = Long.MAX_VALUE,
        mirror: String? = null,
        io: CoroutineContext = EmptyCoroutineContext,
        install: (File) -> Unit = {
            installed += it.copyTo(File(folder.root, "installed-${installed.size}.apk"))
        },
    ) = GitHubUpdates(
        target = UpdateTarget(
            apiBase = apiBase,
            versionName = "0.8.0",
            commit = commit,
            assetSuffix = "-arm64-v8a.apk",
        ),
        prefs = prefs,
        scope = scope,
        io = io,
        http = http,
        requests = MirroredRequests({ mirror }, { _, _ -> }),
        dir = dir,
        allocatableBytes = { free },
        verify = { _, _ ->
            onVerify()
            verifyResult
        },
        install = install,
        now = { clock },
        log = { _, _ -> },
    )

    private fun releaseHttp(version: String = "0.9.0") = FakeHttp(
        texts = mutableMapOf("$api/releases/latest" to releaseJson("v$version", "koi-$version-arm64-v8a.apk")),
    )

    private fun available(updates: GitHubUpdates) = (updates.status.value as UpdateStatus.Available).update

    @Test
    fun `自动检查找到新版本时提示`() = runTest {
        val prefs = FakePrefs()
        val updates = updates(this, releaseHttp(), prefs)
        updates.checkIfDue()
        advanceUntilIdle()
        val update = available(updates)
        assertEquals(UpdateChannel.RELEASE, update.channel)
        assertEquals("0.9.0", update.versionName)
        assertEquals(apkSha, update.apk.sha256)
        assertEquals(update, updates.prompt.value)
        assertEquals(clock, prefs.lastCheckAt)
    }

    @Test
    fun `二十四小时内不再自动检查`() = runTest {
        val http = releaseHttp()
        val updates = updates(this, http, FakePrefs(lastCheckAt = clock - GitHubUpdates.CHECK_INTERVAL_MS + 1))
        updates.checkIfDue()
        advanceUntilIdle()
        assertEquals(emptyList<String>(), http.requested)
        assertTrue(updates.status.value is UpdateStatus.Idle)
        // 手动检查不受限制
        updates.check()
        advanceUntilIdle()
        assertTrue(updates.status.value is UpdateStatus.Available)
        // 手动检查找到的不放进启动提示
        assertNull(updates.prompt.value)
    }

    @Test
    fun `关掉自动检查或调试版不检查`() = runTest {
        val http = releaseHttp()
        updates(this, http, FakePrefs(autoCheck = false)).checkIfDue()
        val debug = updates(this, http, apiBase = null)
        debug.checkIfDue()
        debug.check()
        advanceUntilIdle()
        assertEquals(emptyList<String>(), http.requested)
        assertEquals(UpdateStatus.Unavailable, debug.status.value)
    }

    @Test
    fun `跳过的版本不再提示`() = runTest {
        val prefs = FakePrefs()
        val first = updates(this, releaseHttp(), prefs)
        first.checkIfDue()
        advanceUntilIdle()
        first.skip(checkNotNull(first.prompt.value))
        assertNull(first.prompt.value)

        clock += GitHubUpdates.CHECK_INTERVAL_MS
        val again = updates(this, releaseHttp(), prefs)
        again.checkIfDue()
        advanceUntilIdle()
        assertTrue(again.status.value is UpdateStatus.Available)
        assertNull(again.prompt.value)

        // 更新的版本又会提示
        clock += GitHubUpdates.CHECK_INTERVAL_MS
        val newer = updates(this, releaseHttp("0.10.0"), prefs)
        newer.checkIfDue()
        advanceUntilIdle()
        assertEquals("0.10.0", newer.prompt.value?.versionName)
    }

    @Test
    fun `没有发布或连不上时`() = runTest {
        val none = updates(this, FakeHttp())
        none.check()
        advanceUntilIdle()
        assertEquals(UpdateStatus.UpToDate(clock), none.status.value)

        val http = FakeHttp(failing = mutableSetOf("$api/releases/latest"))
        val offlinePrefs = FakePrefs()
        val offline = updates(this, http, offlinePrefs)
        offline.check()
        advanceUntilIdle()
        assertEquals(UpdateStatus.Failed(UpdateError.NETWORK), offline.status.value)
        // 连不上不算检查过，下次打开时还会自动检查
        assertEquals(0L, offlinePrefs.lastCheckAt)

        val garbled = updates(this, FakeHttp(texts = mutableMapOf("$api/releases/latest" to "<html>")))
        garbled.check()
        advanceUntilIdle()
        assertEquals(UpdateStatus.Failed(UpdateError.NETWORK), garbled.status.value)
    }

    @Test
    fun `没有摘要时从 SHA256SUMS 找，都没有时不提供更新`() = runTest {
        val sumsUrl = "https://dl.example.invalid/SHA256SUMS"
        val http = FakeHttp(
            texts = mutableMapOf(
                "$api/releases/latest" to
                    releaseJson("v0.9.0", "koi-0.9.0-arm64-v8a.apk", "SHA256SUMS", digest = false),
                sumsUrl to "$apkSha  koi-0.9.0-arm64-v8a.apk\n",
            ),
        )
        val updates = updates(this, http)
        updates.check()
        advanceUntilIdle()
        assertEquals(apkSha, available(updates).apk.sha256)

        http.texts.remove(sumsUrl)
        updates.check()
        advanceUntilIdle()
        assertEquals(UpdateStatus.Failed(UpdateError.NO_CHECKSUM), updates.status.value)
    }

    @Test
    fun `CI 构建默认收测试版，按提交先后判断`() = runTest {
        val own = "fedcba9876543210fedcba9876543210fedcba98"
        val compareUrl = "$api/compare/${own.take(7)}...$ciCommit?per_page=1&page=2"
        val http = FakeHttp(
            texts = mutableMapOf(
                "$api/releases/tags/ci" to releaseJson("ci", "koi-ci-0.9.0-arm64-v8a.apk", target = ciCommit),
                compareUrl to """{"status":"ahead","ahead_by":3}""",
            ),
        )
        val updates = updates(this, http, commit = own.take(7))
        assertTrue(updates.testChannel.value)
        updates.check()
        advanceUntilIdle()
        val update = available(updates)
        assertEquals(UpdateChannel.TEST, update.channel)
        assertEquals(ciCommit.take(7), update.commit)
        assertEquals("0.9.0", update.versionName)

        // 预发布还没更新到比自己新的提交
        http.texts[compareUrl] = """{"status":"behind"}"""
        updates.check()
        advanceUntilIdle()
        assertTrue(updates.status.value is UpdateStatus.UpToDate)
    }

    @Test
    fun `测试版改收正式版时，版本号相同的按提交先后判断`() = runTest {
        val own = ciCommit.take(7)
        val compareUrl = "$api/compare/$own...v0.8.0?per_page=1&page=2"
        val http = releaseHttp("0.8.0")
        http.texts[compareUrl] = """{"status":"ahead"}"""
        val updates = updates(this, http, FakePrefs(testChannel = false), commit = own)
        updates.check()
        advanceUntilIdle()
        val update = available(updates)
        assertEquals(UpdateChannel.RELEASE, update.channel)
        assertEquals("0.8.0", update.versionName)
        assertTrue("${http.requested}", compareUrl in http.requested)

        // 正式版就是这个提交，或者装着的测试版是发版以后的
        for (status in listOf("identical", "behind")) {
            http.texts[compareUrl] = """{"status":"$status"}"""
            updates.check()
            advanceUntilIdle()
            assertTrue(status, updates.status.value is UpdateStatus.UpToDate)
        }

        // 版本号更高的不用比较
        val newer = releaseHttp("0.9.0")
        val direct = updates(this, newer, FakePrefs(testChannel = false), commit = own)
        direct.check()
        advanceUntilIdle()
        assertEquals("0.9.0", available(direct).versionName)
        assertTrue("${newer.requested}", newer.requested.none { "/compare/" in it })
    }

    @Test
    fun `正式版选了收测试版时用版本标签比较`() = runTest {
        val http = FakeHttp(
            texts = mutableMapOf(
                "$api/releases/latest" to releaseJson("v0.8.0", "koi-0.8.0-arm64-v8a.apk"),
                "$api/releases/tags/ci" to releaseJson("ci", "koi-ci-0.9.0-arm64-v8a.apk", target = ciCommit),
                "$api/compare/v0.8.0...$ciCommit?per_page=1&page=2" to """{"status":"ahead"}""",
            ),
        )
        val prefs = FakePrefs()
        val updates = updates(this, http, prefs)
        assertEquals(false, updates.testChannel.value)
        updates.check()
        advanceUntilIdle()
        assertTrue(updates.status.value is UpdateStatus.UpToDate)

        // 改成收测试版时马上按新渠道检查
        updates.setTestChannel(true)
        advanceUntilIdle()
        assertEquals(true, prefs.testChannel)
        assertEquals(UpdateChannel.TEST, available(updates).channel)
        // 比较没取到时也当作有新的，所以另外看取的是哪个地址
        assertTrue("${http.requested}", "$api/compare/v0.8.0...$ciCommit?per_page=1&page=2" in http.requested)
    }

    @Test
    fun `下载核对后打开系统的安装界面，关掉后可以重新打开`() = runTest {
        val updates = updates(this, releaseHttp())
        updates.check()
        advanceUntilIdle()
        updates.startDownload(available(updates))
        advanceUntilIdle()
        assertEquals(UpdateDownload.Installing, updates.download.value)
        assertTrue(installed.single().readBytes().contentEquals(apk))
        // 留着核对过的安装包，安装界面被关掉时不用重新下载
        assertEquals(listOf("update.apk"), dir.list().orEmpty().toList())
        updates.reinstall()
        advanceUntilIdle()
        assertEquals(UpdateDownload.Installing, updates.download.value)
        assertEquals(2, installed.size)
        assertTrue(installed.last().readBytes().contentEquals(apk))
        assertEquals(listOf("update.apk"), dir.list().orEmpty().toList())
    }

    @Test
    fun `关掉提示后过一会儿删掉留着的安装包，不再重新打开安装界面`() = runTest {
        val updates = updates(this, releaseHttp())
        updates.check()
        advanceUntilIdle()
        updates.startDownload(available(updates))
        advanceUntilIdle()
        assertEquals(UpdateDownload.Installing, updates.download.value)
        updates.cancelDownload()
        assertEquals(UpdateDownload.None, updates.download.value)
        updates.reinstall()
        runCurrent()
        assertEquals("系统可能正在读", listOf("update.apk"), dir.list().orEmpty().toList())
        advanceUntilIdle()
        assertEquals(emptyList<String>(), dir.list().orEmpty().toList())
        assertEquals(1, installed.size)
    }

    @Test
    fun `关掉提示后马上又下载，新的安装包不会被删掉`() = runTest {
        val updates = updates(this, releaseHttp())
        updates.check()
        advanceUntilIdle()
        updates.startDownload(available(updates))
        runCurrent()
        assertEquals(UpdateDownload.Installing, updates.download.value)
        updates.cancelDownload()
        updates.startDownload(available(updates))
        advanceUntilIdle()
        assertEquals(UpdateDownload.Installing, updates.download.value)
        assertEquals(listOf("update.apk"), dir.list().orEmpty().toList())
        assertEquals(2, installed.size)
    }

    @Test(timeout = 20_000)
    fun `正在打开安装界面时取消，留着安装包给系统读`() {
        val scope = CoroutineScope(Dispatchers.IO)
        try {
            val opening = CountDownLatch(1)
            val cancelled = CountDownLatch(1)
            val updates = updates(scope, releaseHttp(), io = Dispatchers.IO, install = {
                opening.countDown()
                cancelled.await(200, TimeUnit.MILLISECONDS)
            })
            updates.check()
            waitUntil { updates.status.value is UpdateStatus.Available }
            updates.startDownload(available(updates))
            opening.await()
            updates.cancelDownload()
            cancelled.countDown()
            // 接着又按了一次返回键
            updates.cancelDownload()
            Thread.sleep(100)
            assertEquals(UpdateDownload.None, updates.download.value)
            assertTrue(File(dir, "update.apk").readBytes().contentEquals(apk))
        } finally {
            scope.cancel()
        }
    }

    @Test(timeout = 20_000)
    fun `核对时取消，不打开安装界面`() {
        val scope = CoroutineScope(Dispatchers.IO)
        try {
            val verifying = CountDownLatch(1)
            val cancelled = CountDownLatch(1)
            onVerify = {
                verifying.countDown()
                cancelled.await()
            }
            val updates = updates(scope, releaseHttp(), io = Dispatchers.IO)
            updates.check()
            waitUntil { updates.status.value is UpdateStatus.Available }
            updates.startDownload(available(updates))
            verifying.await()
            updates.cancelDownload()
            cancelled.countDown()
            Thread.sleep(100)
            assertEquals(UpdateDownload.None, updates.download.value)
            assertEquals(emptyList<File>(), installed)
            assertEquals(emptyList<String>(), dir.list().orEmpty().toList())
        } finally {
            scope.cancel()
        }
    }

    @Test(timeout = 20_000)
    fun `取消后马上重新下载，原来那次卡住了后来才结束，不影响新的`() {
        val scope = CoroutineScope(Dispatchers.IO)
        try {
            val http = releaseHttp()
            val updates = updates(scope, http, io = Dispatchers.IO)
            updates.check()
            waitUntil { updates.status.value is UpdateStatus.Available }
            val update = available(updates)

            val reading = CountDownLatch(1)
            val stalled = CountDownLatch(1)
            val closed = CountDownLatch(1)
            http.download = {
                object : ByteArrayInputStream(apk) {
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        reading.countDown()
                        stalled.await()
                        return super.read(b, off, len)
                    }

                    override fun close() = closed.countDown()
                }
            }
            updates.startDownload(update)
            reading.await()
            http.download = { ByteArrayInputStream(apk) }
            updates.cancelDownload()
            assertEquals("不等原来那次结束", UpdateDownload.None, updates.download.value)
            updates.cancelDownload()
            updates.startDownload(update)
            waitUntil { updates.download.value == UpdateDownload.Installing }

            stalled.countDown()
            closed.await()
            waitUntil { dir.list().orEmpty().toList() == listOf("update.apk") }
            Thread.sleep(100)
            assertEquals(UpdateDownload.Installing, updates.download.value)
            assertEquals(listOf("update.apk"), dir.list().orEmpty().toList())
            assertTrue(File(dir, "update.apk").readBytes().contentEquals(apk))
            assertEquals(1, installed.size)
        } finally {
            scope.cancel()
        }
    }

    private fun waitUntil(condition: () -> Boolean) {
        while (!condition()) Thread.sleep(5)
    }

    @Test
    fun `核对不上、签名不同、空间不够时不安装`() = runTest {
        val http = releaseHttp()
        val updates = updates(this, http)
        updates.check()
        advanceUntilIdle()
        val update = available(updates)

        http.download = { ByteArrayInputStream(apk.copyOf().also { it[0] = 1 }) }
        updates.startDownload(update)
        advanceUntilIdle()
        assertEquals(UpdateDownload.Failed(UpdateError.CHECKSUM), updates.download.value)

        http.download = { ByteArrayInputStream(apk + apk) }
        updates.startDownload(update)
        advanceUntilIdle()
        assertEquals(UpdateDownload.Failed(UpdateError.CHECKSUM), updates.download.value)

        http.download = { ByteArrayInputStream(apk) }
        verifyResult = UpdateError.SIGNATURE
        updates.startDownload(update)
        advanceUntilIdle()
        assertEquals(UpdateDownload.Failed(UpdateError.SIGNATURE), updates.download.value)
        assertEquals(emptyList<File>(), installed)
        assertEquals(emptyList<File>(), dir.listFiles().orEmpty().toList())

        val full = updates(this, http, free = apk.size.toLong())
        full.startDownload(update)
        advanceUntilIdle()
        assertEquals(UpdateDownload.Failed(UpdateError.NO_SPACE), full.download.value)
    }

    @Test
    fun `下载中断和打不开安装界面`() = runTest {
        val http = releaseHttp()
        val updates = updates(this, http, install = { throw IOException("没有安装界面") })
        updates.check()
        advanceUntilIdle()
        val update = available(updates)
        updates.startDownload(update)
        advanceUntilIdle()
        assertEquals(UpdateDownload.Failed(UpdateError.INSTALL), updates.download.value)

        val refused = updates(this, http, install = { throw SecurityException("系统不让打开") })
        refused.startDownload(update)
        advanceUntilIdle()
        assertEquals(UpdateDownload.Failed(UpdateError.INSTALL), refused.download.value)
        assertEquals(emptyList<String>(), dir.list().orEmpty().toList())

        http.failing += update.apk.url
        updates.startDownload(update)
        advanceUntilIdle()
        assertEquals(UpdateDownload.Failed(UpdateError.NETWORK), updates.download.value)
        updates.cancelDownload()
        assertEquals(UpdateDownload.None, updates.download.value)
    }

    @Test
    fun `测试版正在换新时查不到，不算检查过，下次打开再查`() = runTest {
        val prefs = FakePrefs()
        val updates = updates(this, FakeHttp(), prefs, commit = "fedcba9")
        updates.check()
        advanceUntilIdle()
        assertEquals(UpdateStatus.Failed(UpdateError.TEST_UNAVAILABLE), updates.status.value)
        assertEquals(0L, prefs.lastCheckAt)
    }

    @Test
    fun `连不上 GitHub 时检查和下载都经过镜像`() = runTest {
        val mirror = "https://gh.example.com"
        val name = "koi-0.9.0-arm64-v8a.apk"
        // 有的镜像把下载地址也改写成经过它的
        val json =
            releaseJson("v0.9.0", name).replace(
                "https://dl.example.invalid/",
                "$mirror/https://github.com/o/r/releases/download/v0.9.0/",
            )
        val file = "https://github.com/o/r/releases/download/v0.9.0/$name"
        val http =
            FakeHttp(
                texts = mutableMapOf("$mirror/$api/releases/latest" to json),
                failing = mutableSetOf("$api/releases/latest", file),
            )
        val updates = updates(this, http, mirror = mirror)
        updates.check()
        advanceUntilIdle()
        assertEquals(file, available(updates).apk.url)
        updates.startDownload(available(updates))
        advanceUntilIdle()
        assertEquals(UpdateDownload.Installing, updates.download.value)
        assertEquals(
            listOf("$api/releases/latest", "$mirror/$api/releases/latest", file, "$mirror/$file"),
            http.requested,
        )
    }

    @Test
    fun `镜像不转发接口时算连不上，不当成已是最新`() = runTest {
        val prefs = FakePrefs()
        val http = FakeHttp(failing = mutableSetOf("$api/releases/latest"))
        val updates = updates(this, http, prefs, mirror = "https://gh.example.com")
        updates.check()
        advanceUntilIdle()
        assertEquals(UpdateStatus.Failed(UpdateError.NETWORK), updates.status.value)
        assertEquals(0L, prefs.lastCheckAt)
    }

    @Test
    fun `镜像说没有这次比较，或者返回网页时算连不上，不当成有新版本`() = runTest {
        val mirror = "https://gh.example.com"
        val own = "fedcba9876543210fedcba9876543210fedcba98"
        val compareUrl = "$api/compare/${own.take(7)}...$ciCommit?per_page=1&page=2"
        val http = FakeHttp(
            texts = mutableMapOf(
                "$api/releases/tags/ci" to releaseJson("ci", "koi-ci-0.9.0-arm64-v8a.apk", target = ciCommit),
            ),
            failing = mutableSetOf(compareUrl),
        )
        val updates = updates(this, http, commit = own.take(7), mirror = mirror)
        updates.check()
        advanceUntilIdle()
        assertEquals(UpdateStatus.Failed(UpdateError.NETWORK), updates.status.value)

        http.texts["$mirror/$compareUrl"] = "<html></html>"
        updates.check()
        advanceUntilIdle()
        assertEquals(UpdateStatus.Failed(UpdateError.NETWORK), updates.status.value)

        // 连得上 GitHub 以后照常比较，没有被镜像挡住
        http.failing.clear()
        http.texts[compareUrl] = """{"status":"behind"}"""
        updates.check()
        advanceUntilIdle()
        assertTrue(updates.status.value is UpdateStatus.UpToDate)
    }

    @Test
    fun `镜像给的下载地址不是 GitHub 的时不用`() = runTest {
        val mirror = "https://gh.example.com"
        val http = FakeHttp(
            texts = mutableMapOf("$mirror/$api/releases/latest" to releaseJson("v0.9.0", "koi-0.9.0-arm64-v8a.apk")),
            failing = mutableSetOf("$api/releases/latest"),
        )
        val updates = updates(this, http, mirror = mirror)
        updates.check()
        advanceUntilIdle()
        assertEquals(UpdateStatus.Failed(UpdateError.NO_APK), updates.status.value)
    }
}
