package io.github.gladtbam.koi.core.data.transfer

import androidx.datastore.core.DataStoreFactory
import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.data.DataStoreFontRulesRepository
import io.github.gladtbam.koi.core.data.DataStoreHomeLayoutRepository
import io.github.gladtbam.koi.core.data.DataStorePlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.FakePosterSize
import io.github.gladtbam.koi.core.data.FakeTheme
import io.github.gladtbam.koi.core.data.FakeTitleDisplay
import io.github.gladtbam.koi.core.data.FakeUiScale
import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.data.HomeRowView
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.PlaybackSettingsSerializer
import io.github.gladtbam.koi.core.data.SessionStores
import io.github.gladtbam.koi.core.data.StartLibrary
import io.github.gladtbam.koi.core.data.StoredFontRulesSerializer
import io.github.gladtbam.koi.core.data.StoredHomeLayoutsSerializer
import io.github.gladtbam.koi.core.data.StoredSessionsSerializer
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.fonts.SubtitleFontStyle
import io.github.gladtbam.koi.core.model.AudioDelays
import io.github.gladtbam.koi.core.model.BrowseFilter
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.BrowseSort
import io.github.gladtbam.koi.core.model.BufferSize
import io.github.gladtbam.koi.core.model.BufferVolume
import io.github.gladtbam.koi.core.model.LeadingSilence
import io.github.gladtbam.koi.core.model.PcmChannels
import io.github.gladtbam.koi.core.model.PlayingClock
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.ServerHeader
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.SkipMode
import io.github.gladtbam.koi.core.model.SkipPreferences
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.core.model.SubtitleResolution
import io.github.gladtbam.koi.core.model.ThemeSwitching
import io.github.gladtbam.koi.core.model.TitleDisplay
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.model.UiScale
import io.github.gladtbam.koi.core.testing.checkMangled
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsTransferTest {

    @get:Rule
    val folder = TemporaryFolder()

    /** 用真的后台线程：网页服务在自己的线程上等设置读写完，和测试共用一个线程会互相等。 */
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @After
    fun close() = scope.cancel()

    private val xiaoming = session("xiaoming")
    private val xiaohong = session("xiaohong")

    private fun session(user: String) = Session(
        server = ServerInfo(
            id = "server-id-1",
            name = "家里",
            version = "10.11.0",
            baseUrl = "http://192.168.1.10:8096",
            type = ServerType.JELLYFIN,
        ),
        userId = "id-of-$user",
        userName = user,
        accessToken = "secret-$user",
    )

    /** 一台电视：自己的设置文件、登录的账号和主题。 */
    private inner class Tv(name: String, model: String = "Mi Box S") {
        private val dir = folder.newFolder(name)
        val sessions =
            SessionStores(DataStoreFactory.create(StoredSessionsSerializer, scope = scope) { File(dir, "s") })
        val playback =
            DataStorePlaybackSettingsRepository(
                DataStoreFactory.create(PlaybackSettingsSerializer, scope = scope) { File(dir, "p") },
            )
        val layouts =
            DataStoreHomeLayoutRepository(
                DataStoreFactory.create(StoredHomeLayoutsSerializer, scope = scope) { File(dir, "h") },
            )
        val fonts =
            DataStoreFontRulesRepository(
                DataStoreFactory.create(StoredFontRulesSerializer, scope = scope) { File(dir, "f") },
            )
        val theme = FakeTheme()
        val posters = FakePosterSize()
        val uiScale = FakeUiScale()
        val titles = FakeTitleDisplay()
        var hasSpace = true
        val transfer =
            SettingsTransfer(sessions, playback, layouts, fonts, theme, posters, uiScale, titles, model) { hasSpace }
    }

    /** 各样设置都改过的电视。 */
    private suspend fun Tv.customize() {
        sessions.setActive(xiaoming)
        sessions.setActive(xiaohong)
        sessions.putHeader("server-id-1", ServerHeader("CF-Access-Client-Secret", "header-value"))
        playback.update {
            PlaybackSettings(
                autoFrameRate = false,
                defaultQuality = StreamQuality.entries.last(),
                remoteKeyBindings = mapOf(183 to "STOP"),
                audioDelayMillis = 150,
                audioDelayByOutput = mapOf("BLUETOOTH:Flip 5" to 200L),
                slowSoftwareDecoding = setOf("vc1-1080"),
                subtitleResolution = SubtitleResolution.P2160,
                bufferSize = BufferSize.MAX,
                bufferToStorage = true,
                bufferVolume = BufferVolume("3B36-190C", "U 盘"),
                pictureBrightnessPercent = 60,
                pcmChannels = PcmChannels.STEREO,
                leadingSilence = LeadingSilence.ONE_SECOND,
                castReceiver = true,
                resumeOnOpen = true,
                animations = false,
                backdropFollowsFocus = false,
                posterColors = false,
            )
        }
        layouts.update(xiaoming.key) { HomeLayout(hiddenRows = setOf("next-up")) }
        fonts.setStyle(SubtitleFontStyle.KAI, "霞鹜文楷")
        fonts.setFont("方正准圆_GBK", "Noto Sans CJK")
        fonts.recordMissing(xiaoming.key, listOf("华康少女"), "葬送的芙莉莲")
        theme.value = "matcha"
        theme.switchings.value = ThemeSwitching("time", light = "mint", dayStartHour = 8)
        posters.set(PosterSize.LARGE)
        uiScale.set(UiScale.EXTRA_LARGE)
        titles.set(TitleDisplay.ORIGINAL)
    }

    @Test(timeout = 60_000)
    fun `设置文件坏了时要么说不是设置文件，要么导入的都在范围里`() {
        val old = Tv("old")
        val new = Tv("new")
        val file = runBlocking {
            old.customize()
            new.sessions.setActive(xiaoming)
            old.transfer.export()
        }
        checkMangled(listOf(file, file), rounds = 400) { bytes ->
            runBlocking {
                new.transfer.import(bytes)
                val settings = new.playback.settings.first()
                assertEquals(settings.coerced(), settings)
            }
        }
        assertEquals(SettingsImport.NotSettings, runBlocking { new.transfer.import("[".repeat(200_000).toByteArray()) })
        val deep = """{"app":"koi","format":1,"later":""" + """{"a":""".repeat(100_000)
        assertEquals(SettingsImport.NotSettings, runBlocking { new.transfer.import(deep.toByteArray()) })
    }

    @Test
    fun `电视存满了时提示失败，什么都不改`() = runTest {
        val old = Tv("old").apply { customize() }
        val new = Tv("new").apply { hasSpace = false }
        assertEquals(SettingsImport.Failed, new.transfer.import(old.transfer.export()))
        assertEquals(PlaybackSettings(), new.playback.settings.first())
    }

    @Test
    fun `换到同型号的电视，除了接收投屏和缓冲到 U 盘都照原样恢复`() = runTest {
        val old = Tv("old").apply { customize() }
        val new = Tv("new").apply {
            sessions.setActive(xiaoming)
            sessions.setActive(xiaohong)
            layouts.update(xiaohong.key) { HomeLayout(hiddenRows = setOf("resume")) }
        }

        assertEquals(SettingsImport.Done(skippedHomeLayouts = 0), new.transfer.import(old.transfer.export()))

        // 接收投屏要在每台电视上自己打开，盘插在哪台上就是哪台的
        assertEquals(
            old.playback.settings.first().copy(castReceiver = false, bufferVolume = null, bufferToStorage = false),
            new.playback.settings.first(),
        )
        assertEquals(HomeLayout(hiddenRows = setOf("next-up")), new.layouts.layout(xiaoming.key).first())
        // 旧电视上没改过的，新电视上也改回默认
        assertEquals(HomeLayout(), new.layouts.layout(xiaohong.key).first())
        assertEquals(
            SubstituteRules(mapOf(SubtitleFontStyle.KAI to "霞鹜文楷"), mapOf("方正准圆_GBK" to "Noto Sans CJK")),
            new.fonts.rules.first(),
        )
        assertEquals("matcha", new.theme.value)
        assertEquals(ThemeSwitching("time", light = "mint", dayStartHour = 8), new.theme.switchings.value)
        assertEquals(PosterSize.LARGE, new.posters.size.value)
        assertEquals(TitleDisplay.ORIGINAL, new.titles.display.value)
        assertEquals(UiScale.EXTRA_LARGE, new.uiScale.scale.value)
    }

    @Test
    fun `缓冲放在 U 盘上的不跟着导入，不然会改成写自带的存储空间`() = runTest {
        for (stick in listOf(BufferVolume("3B36-190C", "U 盘"), null)) {
            val old = Tv("old-$stick").apply {
                playback.update { it.copy(bufferToStorage = true, bufferVolume = stick) }
            }
            val exported = old.transfer.export()
            assertFalse("3B36" in exported.decodeToString())
            for (own in listOf(PlaybackSettings(), PlaybackSettings(bufferVolume = BufferVolume("AAAA-BBBB", "别的盘")))) {
                val new = Tv("new-$stick-${own.bufferVolume}").apply { playback.update { own } }
                new.transfer.import(exported)
                assertEquals(own.copy(bufferToStorage = stick == null), new.playback.settings.first())
            }
        }
    }

    @Test
    fun `更旧的版本导出的文件里没有的设置，保持这台电视自己的`() = runTest {
        val exported = Tv("old").apply { sessions.setActive(xiaoming) }.transfer.export().decodeToString()
        // 那个版本还没有“播放时显示时钟”，也没有深浅主题切换
        assertTrue("\"pauseInfo\"," in exported)
        val older = exported.replace(Regex("\"playingClock\",\\s*"), "")
            .replace(Regex("\"themeSwitching\": \\{[^}]*\\},?\\s*"), "")
        assertFalse("playingClock" in older || "themeSwitching" in older)
        val new = Tv("new").apply {
            playback.update { it.copy(playingClock = PlayingClock.ALWAYS, pauseInfo = false) }
            theme.switchings.value = ThemeSwitching("time", light = "mint", dayStartHour = 8)
        }

        new.transfer.import(older.encodeToByteArray())

        val settings = new.playback.settings.first()
        assertEquals(PlayingClock.ALWAYS, settings.playingClock)
        assertEquals(PlaybackSettings().pauseInfo, settings.pauseInfo)
        // 导入的是一直用同一套的主题，要看得到它；别的几项留着
        assertEquals(ThemeSwitching("fixed", light = "mint", dayStartHour = 8), new.theme.switchings.value)
    }

    @Test
    fun `v0_34 以前导出的文件里没有的小项，保持这台电视自己的`() = runTest {
        val old = Tv("old").apply {
            sessions.setActive(xiaoming)
            playback.update { it.copy(subtitleLook = SubtitleLook(assSizePercent = 120)) }
            layouts.update(xiaoming.key) { HomeLayout(hiddenRows = setOf("next-up")) }
        }
        val exported = old.transfer.export().decodeToString()
        val older = exported.replace(Regex("\"homeFields\": \\[[^]]*],?\\s*"), "")
            .replace(Regex("\"\\w+\\.\\w+\",?\\s*"), "")
            .replace(Regex(",(\\s*])"), "$1")
        assertTrue("\"subtitleLook\"" in older && !Regex("\\w\\.\\w").containsMatchIn(older) && "homeFields" !in older)
        val start = StartLibrary("lib-1", "动画", BrowseKind.TV_SHOWS)
        for (file in listOf(older, exported)) {
            val new = Tv(if (file === older) "new" else "newer").apply {
                sessions.setActive(xiaoming)
                playback.update {
                    it.copy(
                        subtitleLook = SubtitleLook(hdrBrightnessPercent = 50, bitmapSizePercent = 130),
                        skipPreferences = SkipPreferences(intro = SkipMode.AUTO, askInFirstEpisode = true),
                    )
                }
                layouts.update(xiaoming.key) { HomeLayout(mergeNextUp = true, startLibrary = start) }
            }
            assertEquals(SettingsImport.Done(0), new.transfer.import(file.encodeToByteArray()))

            val isOlder = file === older
            val settings = new.playback.settings.first()
            assertEquals(
                if (isOlder) SubtitleLook(120, 100, 50, 130) else SubtitleLook(assSizePercent = 120),
                settings.subtitleLook,
            )
            assertEquals(SkipPreferences(askInFirstEpisode = isOlder), settings.skipPreferences)
            assertEquals(
                HomeLayout(hiddenRows = setOf("next-up"), startLibrary = start.takeIf { isOlder }),
                new.layouts.layout(xiaoming.key).first(),
            )
        }
    }

    @Test
    fun `旧版本读不懂的首页行另外写，新版本照原来的顺序导入`() = runTest {
        val rows = listOf(
            CustomHomeRow(
                "lib",
                "没看过的",
                BrowseKind.TV_SHOWS,
                view = HomeRowView(BrowseSort.RATING, BrowseFilter(genreIds = setOf("1", "2"))),
            ),
            CustomHomeRow("box", "合集", BrowseKind.FOLDER),
            CustomHomeRow("lib", "动画", BrowseKind.TV_SHOWS, facet = TitleFacet(TitleFacet.Kind.GENRE, "g1", "动画")),
        )
        val old = Tv("old").apply {
            sessions.setActive(xiaoming)
            layouts.update(xiaoming.key) { HomeLayout(customRows = rows) }
        }
        val exported = old.transfer.export()
        // v0.22 只读 homeLayouts
        val layouts =
            Json.parseToJsonElement(exported.decodeToString()).jsonObject.getValue("homeLayouts").jsonObject.values
                .single().jsonObject
        assertEquals(
            listOf("合集"),
            layouts.getValue("customRows").jsonArray.map { it.jsonObject.getValue("name").jsonPrimitive.content },
        )

        val new = Tv("new").apply { sessions.setActive(xiaoming) }
        assertEquals(SettingsImport.Done(skippedHomeLayouts = 0), new.transfer.import(exported))
        assertEquals(rows, new.layouts.layout(xiaoming.key).first().customRows)
        assertEquals(SettingsImport.Done(skippedHomeLayouts = 1), Tv("other").transfer.import(exported))
    }

    @Test
    fun `换到别的型号，跟着设备的几项保持这台电视自己的`() = runTest {
        val old = Tv("old").apply { customize() }
        val new = Tv("new", model = "BRAVIA").apply {
            playback.update {
                it.copy(
                    audioDelayMillis = -50,
                    audioDelayByOutput = mapOf("ARC" to 100L),
                    slowSoftwareDecoding = setOf("hevc-2160"),
                    subtitleResolution = SubtitleResolution.P720,
                    bufferSize = BufferSize.LARGE,
                    pcmChannels = PcmChannels.SURROUND_5_1,
                )
            }
        }

        // 小明的首页布局改过，这台电视上没登录；小红的没改过，不算
        assertEquals(SettingsImport.Done(skippedHomeLayouts = 1), new.transfer.import(old.transfer.export()))
        val settings = new.playback.settings.first()
        assertTrue(settings.autoFrameRate)
        assertEquals(StreamQuality.AUTO, settings.defaultQuality)
        assertEquals(mapOf(183 to "STOP"), settings.remoteKeyBindings)
        assertEquals(AudioDelays(mapOf("ARC" to 100L), otherwise = -50L), settings.audioDelays)
        assertEquals(setOf("hevc-2160"), settings.slowSoftwareDecoding)
        assertEquals(SubtitleResolution.P720, settings.subtitleResolution)
        assertEquals(BufferSize.LARGE, settings.bufferSize)
        assertEquals(PcmChannels.SURROUND_5_1, settings.pcmChannels)
        assertFalse(settings.castReceiver)
    }

    @Test
    fun `文件里没有账号、地址、令牌和片名`() = runTest {
        val text = Tv("old").apply { customize() }.transfer.export().decodeToString()
        for (secret in listOf(
            "xiaoming", "xiaohong", "server-id-1", "192.168", "家里", "secret", "CF-Access", "header-value", "芙莉莲",
            "华康少女",
        )) {
            assertFalse(secret, secret in text)
        }
    }

    @Test
    fun `文件不对时什么都不改`() = runTest {
        val tv = Tv("tv").apply { customize() }
        val before = tv.transfer.export().decodeToString()
        suspend fun import(text: String) = tv.transfer.import(text.encodeToByteArray())

        assertEquals(SettingsImport.NotSettings, import(""))
        assertEquals(SettingsImport.NotSettings, import("not json"))
        assertEquals(SettingsImport.NotSettings, import("[1, 2]"))
        assertEquals(SettingsImport.NotSettings, import("""{"name": "别的应用"}"""))
        assertEquals(SettingsImport.NotSettings, import("""{"app": "other", "format": 1}"""))
        assertEquals(SettingsImport.NotSettings, import("""{"app": "koi", "format": 1, "playback": 3}"""))
        assertEquals(SettingsImport.TooNew, import("""{"app": "koi", "format": 2, "playback": 3}"""))
        assertEquals(before, tv.transfer.export().decodeToString())
    }

    @Test
    fun `认不出的值用默认，超出范围的收回来`() = runTest {
        val tv = Tv("tv")
        val text = """{"app": "koi", "format": 1, "device": "Mi Box S", "future": {}, "theme": "matcha",
            "playback": {"defaultQuality": "SUPER", "audioDelayMillis": 99999999, "audioDelayByOutput": {"HDMI": -99999999, "USB": 50}, "autoPlayNext": false,
                "subtitleLook": {"assSizePercent": 900, "brightnessPercent": 0}, "pictureBrightnessPercent": 0},
            "fontRules": {"styles": {"KAI": "霞鹜文楷", "FANCY": "x"}}}"""
        assertEquals(SettingsImport.Done(0), tv.transfer.import(text.encodeToByteArray()))
        assertEquals(
            PlaybackSettings(
                autoPlayNext = false,
                audioDelayMillis = 1_000,
                audioDelayByOutput = mapOf("HDMI" to -1_000L, "USB" to 50L),
                subtitleLook = SubtitleLook(assSizePercent = 200, brightnessPercent = 20),
                pictureBrightnessPercent = 20,
            ),
            tv.playback.settings.first(),
        )
        assertEquals(SubstituteRules(mapOf(SubtitleFontStyle.KAI to "霞鹜文楷")), tv.fonts.rules.first())
    }

    @Test
    fun `在网页上下载，再上传回来`() = runTest {
        val tv = Tv("tv").apply { customize() }
        val server = SettingsTransferServer(tv.transfer, File(folder.root, "upload")) { LocalDate.of(2026, 12, 22) }
        fun request(raw: String) = ByteArrayOutputStream().also {
            server.handle(ByteArrayInputStream(raw.toByteArray()), it)
        }.toString(Charsets.UTF_8.name())

        val page = request("GET / HTTP/1.1\r\nAccept-Language: zh-CN\r\n\r\n")
        assertTrue(page.contains("下载设置文件"))
        val download = request("GET /settings.json HTTP/1.1\r\n\r\n")
        assertTrue(download.contains("Content-Disposition: attachment; filename=\"koi-settings-2026-12-22.json\"\r\n"))
        val file = download.substringAfter("\r\n\r\n")

        fun upload(content: String): String {
            val body = "--b\r\nContent-Disposition: form-data; name=\"settings\"; filename=\"koi.json\"\r\n\r\n" +
                "$content\r\n--b--\r\n"
            return request(
                "POST /upload HTTP/1.1\r\nAccept-Language: zh-CN\r\nContent-Type: multipart/form-data; boundary=b\r\n" +
                    "Content-Length: ${body.toByteArray().size}\r\n\r\n" + body,
            )
        }
        tv.theme.value = "black"
        assertTrue(upload(file).contains("设置已导入。"))
        assertEquals("matcha", tv.theme.value)
        assertTrue(upload("hi").contains("这不是 Koi 的设置文件"))
        assertTrue(upload("x".repeat(1024 * 1024)).startsWith("HTTP/1.1 413"))
        assertTrue(request("GET /other HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 404"))
    }
}
