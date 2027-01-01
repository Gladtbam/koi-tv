package io.github.gladtbam.koi.core.data.sync

import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.data.HomeLayout
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.fonts.SubtitleFontStyle
import io.github.gladtbam.koi.core.model.BrowseKind
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.SkipMode
import io.github.gladtbam.koi.core.model.SkipPreferences
import io.github.gladtbam.koi.core.model.SubtitleLook
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 一台服务器、几台电视，改动、断网、同时写按各种先后发生。规则里没有时间，电视的时钟准不准都一样。 */
class SyncRulesTest {

    private class Server {
        var values = mapOf("chromecastVersion" to "stable")
        var writes = 0

        fun section(name: String): JsonObject = Json.parseToJsonElement(values.getValue("koi.$name")).jsonObject

        fun edit(name: String, transform: (Map<String, JsonElement>) -> Map<String, JsonElement>) {
            values = values + (
                "koi.$name" to JsonObject(transform(values["koi.$name"]?.let { section(name) }.orEmpty())).toString()
                )
        }
    }

    /** 一台电视：设置、记着的进度，都在关掉 Koi 后留着。 */
    private class Tv(
        private val server: Server,
        id: String,
        var settings: SyncedSettings = SyncedSettings(theme = "blue"),
    ) {
        val rules =
            SyncRules(
                SyncedSettingsCodec(
                    isKnownTheme = { it in setOf("blue", "matcha", "black") },
                    isKnownThemeMode = { it == "fixed" },
                ),
            )
        var progress = SyncProgress(id)
        private var read = emptyMap<String, String>()

        fun change(transform: (PlaybackSettings) -> PlaybackSettings) {
            settings = settings.copy(playback = transform(settings.playback))
        }

        fun changeHome(transform: (HomeLayout) -> HomeLayout) {
            settings = settings.copy(home = transform(settings.home))
        }

        val hasChanges get() = rules.hasChanges(progress, settings)

        /** 开同步，用服务器上的那一份。 */
        fun join(): Tv = apply {
            progress = progress.copy(synced = rules.encode(settings))
            sync()
        }

        /** 读服务器，换上该换的，返回要写的；写不写得成另说，见 [send]。 */
        fun begin(playing: Boolean = false): SyncPlan {
            read = server.values
            val plan = rules.plan(progress, ServerSettings(read), settings, apply = !playing)
            settings = plan.settings
            progress = plan.progress
            return plan
        }

        /** 整份换掉服务器上的，依据的是 [begin] 时读到的。 */
        fun send(plan: SyncPlan) {
            if (plan.changes.isEmpty()) return
            server.values = read + plan.changes
            server.writes++
        }

        fun sync(playing: Boolean = false) = send(begin(playing))
    }

    private val server = Server()

    /** 客厅的电视先开同步，把自己的写上去；卧室的后开，用服务器上的。 */
    private fun twoTvs(): Pair<Tv, Tv> {
        val living = Tv(server, "living").apply { sync() }
        living.sync()
        return living to Tv(server, "bedroom").join()
    }

    private val skipIntro: (PlaybackSettings) -> PlaybackSettings = {
        it.copy(skipPreferences = it.skipPreferences.copy(intro = SkipMode.AUTO))
    }

    @Test
    fun `第一台写上全部，服务器自己的几项不动，写完再读一次就确认了`() {
        val tv = Tv(server, "living", SyncedSettings(PlaybackSettings(pauseInfo = false), theme = "matcha"))
        assertTrue(tv.hasChanges)
        tv.sync()
        assertEquals("stable", server.values["chromecastVersion"])
        assertEquals(
            SyncedSettingsCodec.SECTIONS.map { "koi.$it" }.toSet() + "koi.sync",
            server.values.keys - "chromecastVersion",
        )
        assertFalse(tv.hasChanges)
        assertTrue(tv.progress.synced == null && tv.progress.unconfirmed != null)

        tv.sync()
        assertTrue(tv.progress.synced != null && tv.progress.unconfirmed == null)
        assertEquals(1, server.writes)
    }

    @Test
    fun `第二台用服务器上的，换上以后不会又写回去`() {
        val living =
            Tv(server, "living", SyncedSettings(PlaybackSettings(pauseInfo = false), theme = "matcha")).apply { sync() }
        val bedroom =
            Tv(server, "bedroom", SyncedSettings(PlaybackSettings(autoPlayNext = false), theme = "blue")).join()
        assertEquals(living.settings, bedroom.settings)
        assertFalse(bedroom.hasChanges)

        repeat(5) {
            living.sync()
            bedroom.sync()
        }
        assertEquals(1, server.writes)
    }

    @Test
    fun `两台各改各的，都留得下来，同一组里的也是`() {
        val (living, bedroom) = twoTvs()
        living.change(skipIntro)
        bedroom.change {
            it.copy(skipPreferences = it.skipPreferences.copy(outro = SkipMode.NEVER), autoPlayCollection = true)
        }
        bedroom.settings = bedroom.settings.copy(posterSize = PosterSize.SMALL)
        living.sync()
        bedroom.sync()
        living.sync()
        val both = SkipPreferences(intro = SkipMode.AUTO, outro = SkipMode.NEVER)
        assertEquals(both, living.settings.playback.skipPreferences)
        assertEquals(living.settings, bedroom.settings)
        assertEquals(PosterSize.SMALL, living.settings.posterSize)
        assertTrue(living.settings.playback.autoPlayCollection)
    }

    @Test
    fun `都改了同一项时，后写上去的算数`() {
        val (living, bedroom) = twoTvs()
        living.change { it.copy(resumeRewindSeconds = 5) }
        living.sync()
        bedroom.sync()
        bedroom.change { it.copy(resumeRewindSeconds = 10) }
        bedroom.sync()
        living.sync()
        assertEquals(10, living.settings.playback.resumeRewindSeconds)

        // 客厅断网时改了，卧室后来又改过；连上后客厅的才写上去
        living.change { it.copy(resumeRewindSeconds = 30) }
        bedroom.change { it.copy(resumeRewindSeconds = 15) }
        bedroom.sync()
        living.sync()
        bedroom.sync()
        assertEquals(30, bedroom.settings.playback.resumeRewindSeconds)
        assertEquals(30, living.settings.playback.resumeRewindSeconds)
    }

    @Test
    fun `改了又改回去的不写，也不盖掉别的电视改的`() {
        val (living, bedroom) = twoTvs()
        living.change { it.copy(pauseInfo = false) }
        living.change { it.copy(pauseInfo = true) }
        bedroom.change { it.copy(pauseInfo = false) }
        bedroom.sync()
        assertFalse(living.hasChanges)
        living.sync()
        assertFalse(living.settings.playback.pauseInfo)
    }

    @Test
    fun `改回默认、去掉按键和自己加的行也会同步`() {
        val (living, bedroom) = twoTvs()
        living.change { it.copy(remoteKeyBindings = mapOf(183 to "STOP", 184 to "NEXT"), resumeRewindSeconds = 10) }
        living.changeHome { it.withCustomRow(row("动画")).withCustomRow(row("纪录片")) }
        living.settings = living.settings.copy(
            fonts = SubstituteRules(mapOf(SubtitleFontStyle.KAI to "楷体"), mapOf("甲" to "乙")),
        )
        living.sync()
        bedroom.sync()
        assertEquals(living.settings, bedroom.settings)

        bedroom.change { it.copy(remoteKeyBindings = mapOf(184 to "NEXT", 185 to "MENU"), resumeRewindSeconds = 0) }
        bedroom.changeHome { it.withoutCustomRow(row("动画").key) }
        bedroom.settings = bedroom.settings.copy(fonts = SubstituteRules())
        // 同时客厅又加了一个
        living.change { it.copy(remoteKeyBindings = it.remoteKeyBindings + (186 to "PAUSE")) }
        bedroom.sync()
        living.sync()
        bedroom.sync()
        for (tv in listOf(living, bedroom)) {
            assertEquals(mapOf(184 to "NEXT", 185 to "MENU", 186 to "PAUSE"), tv.settings.playback.remoteKeyBindings)
            assertEquals(0, tv.settings.playback.resumeRewindSeconds)
            assertEquals(listOf("纪录片"), tv.settings.home.customRows.map { it.name })
            assertEquals(SubstituteRules(), tv.settings.fonts)
        }
    }

    @Test
    fun `同时写时先写的被盖掉，下次读到后补上`() {
        val (living, bedroom) = twoTvs()
        living.change(skipIntro)
        bedroom.change { it.copy(autoPlayNext = false) }
        // 两台都先读，再先后写
        val one = living.begin()
        val two = bedroom.begin()
        living.send(one)
        bedroom.send(two)
        assertEquals(
            "ASK",
            (
                server.section("playback").getValue("skipPreferences")
                    .jsonObject.getValue("intro") as JsonPrimitive
                ).content,
        )

        living.sync()
        bedroom.sync()
        assertEquals(living.settings, bedroom.settings)
        assertEquals(SkipMode.AUTO, bedroom.settings.playback.skipPreferences.intro)
        assertFalse(living.settings.playback.autoPlayNext)
        // 都确认了，不再写
        val writes = server.writes
        repeat(3) {
            living.sync()
            bedroom.sync()
        }
        assertEquals(writes, server.writes)
    }

    @Test
    fun `没发出去的和发出去没收到回应的，下次都对得上`() {
        val (living, bedroom) = twoTvs()
        living.change { it.copy(resumeRewindSeconds = 5) }
        // 读到了，写的时候断网
        living.begin()
        assertFalse(living.hasChanges)
        bedroom.sync()
        assertEquals(0, bedroom.settings.playback.resumeRewindSeconds)
        living.sync()
        bedroom.sync()
        assertEquals(5, bedroom.settings.playback.resumeRewindSeconds)

        // 服务器收到了，电视不知道；卧室在这之后又改了，客厅不能把旧的再写一次
        living.change { it.copy(resumeRewindSeconds = 10) }
        living.send(living.begin())
        bedroom.sync()
        bedroom.change { it.copy(resumeRewindSeconds = 15) }
        bedroom.sync()
        living.sync()
        assertEquals(15, living.settings.playback.resumeRewindSeconds)
    }

    @Test
    fun `被盖掉之前又改了别的，两处都补得上`() {
        val (living, bedroom) = twoTvs()
        living.change { it.copy(resumeRewindSeconds = 5) }
        val one = living.begin()
        val two = bedroom.apply { change { it.copy(pauseInfo = false) } }.begin()
        living.send(one)
        bedroom.send(two)
        living.change(skipIntro)
        living.sync()
        bedroom.sync()
        assertEquals(living.settings, bedroom.settings)
        with(bedroom.settings.playback) {
            assertEquals(5, resumeRewindSeconds)
            assertEquals(false, pauseInfo)
            assertEquals(SkipMode.AUTO, skipPreferences.intro)
        }
    }

    @Test
    fun `播放时不换电视上的，改了的照样写上去，播完再换`() {
        val (living, bedroom) = twoTvs()
        bedroom.change { it.copy(pauseInfo = false) }
        bedroom.sync()

        living.change { it.copy(subtitleLook = SubtitleLook(assSizePercent = 130)) }
        living.sync(playing = true)
        assertTrue(living.settings.playback.pauseInfo)
        assertFalse(living.hasChanges)
        bedroom.sync()
        assertEquals(130, bedroom.settings.playback.subtitleLook.assSizePercent)
        assertFalse(bedroom.settings.playback.pauseInfo)

        living.sync()
        assertEquals(bedroom.settings, living.settings)
    }

    @Test
    fun `算完之后正好又改了的，不被盖掉`() {
        val (living, bedroom) = twoTvs()
        bedroom.change { it.copy(pauseInfo = false, resumeRewindSeconds = 5) }
        bedroom.sync()
        val before = living.settings
        val plan = living.begin()
        val now = before.copy(playback = before.playback.copy(resumeRewindSeconds = 30))
        living.settings = living.rules.settle(plan, now)
        assertFalse(living.settings.playback.pauseInfo)
        assertEquals(30, living.settings.playback.resumeRewindSeconds)
        assertTrue(living.hasChanges)
    }

    @Test
    fun `算完之后改了不同步的，也不换回去`() {
        val (living, bedroom) = twoTvs()
        bedroom.change { it.copy(pauseInfo = false) }
        bedroom.sync()
        val before = living.settings
        val plan = living.begin()
        living.settings = living.rules.settle(
            plan,
            before.copy(playback = before.playback.copy(nightMode = true, audioDelayMillis = 150)),
        )
        assertFalse(living.settings.playback.pauseInfo)
        assertTrue(living.settings.playback.nightMode)
        assertEquals(150, living.settings.playback.audioDelayMillis)
    }

    @Test
    fun `旧版本不认识的字段、选项和组不会丢，也不影响它`() {
        val (living, _) = twoTvs()
        // 新版本的电视写过
        server.edit("playback") {
            it + ("spokenChapters" to JsonPrimitive(true)) + (
                "skipPreferences" to JsonObject(
                    mapOf("intro" to JsonPrimitive("BY_VOICE"), "recap" to JsonPrimitive("AUTO")),
                )
                )
        }
        server.edit("home") { home ->
            // 一行读不懂，一行读得懂但另有这个版本不认识的内容，所以键不同
            val newer = Json.parseToJsonElement("""{"parentId":"q","name":"更新的","kind":"FOLDER","later":1}""")
            home + (
                "customRows" to JsonObject(
                    mapOf(
                        "custom-new" to JsonObject(mapOf("kind" to JsonPrimitive("HOLOGRAM"))),
                        "custom-q~later" to newer,
                    ),
                )
                )
        }
        server.edit("appearance") { it + ("theme" to JsonPrimitive("rainbow")) }
        server.edit("orchestra") { mapOf("size" to JsonPrimitive(80)) }
        val orchestra = server.values["koi.orchestra"]

        living.sync()
        assertEquals(SkipMode.ASK, living.settings.playback.skipPreferences.intro)
        assertEquals("blue", living.settings.theme)
        assertEquals(emptyList<CustomHomeRow>(), living.settings.home.customRows)
        assertFalse(living.hasChanges)

        // 旧版本改同一组里的别的
        living.change { it.copy(skipPreferences = it.skipPreferences.copy(outro = SkipMode.NEVER)) }
        living.changeHome { it.withCustomRow(row("动画")) }
        living.settings = living.settings.copy(posterSize = PosterSize.SMALL)
        living.sync()
        val playback = server.section("playback")
        assertEquals(JsonPrimitive(true), playback["spokenChapters"])
        assertEquals(
            Json.parseToJsonElement(
                """{"intro":"BY_VOICE","recap":"AUTO","outro":"NEVER","preview":"ASK","askInFirstEpisode":false}""",
            ),
            playback["skipPreferences"],
        )
        assertEquals(
            setOf("custom-new", "custom-q~later", row("动画").key),
            server.section("home").getValue("customRows").jsonObject.keys,
        )
        assertEquals(JsonPrimitive("rainbow"), server.section("appearance")["theme"])
        assertEquals(orchestra, server.values["koi.orchestra"])

        // 真的在旧版本上选了，才换掉
        living.settings = living.settings.copy(theme = "black")
        living.sync()
        assertEquals(JsonPrimitive("black"), server.section("appearance")["theme"])
    }

    @Test
    fun `旧版本没写的字段，新版本留着自己的，有改动时补齐`() {
        val (living, bedroom) = twoTvs()
        // 当作服务器上这一组是没有 pauseInfo 的旧版本写的
        bedroom.change { it.copy(pauseInfo = false) }
        bedroom.sync()
        server.edit("playback") { it - "pauseInfo" }
        bedroom.sync()
        assertFalse(bedroom.settings.playback.pauseInfo)
        assertEquals(null, server.section("playback")["pauseInfo"])

        bedroom.change(skipIntro)
        bedroom.sync()
        assertEquals(JsonPrimitive(false), server.section("playback")["pauseInfo"])
        living.sync()
        assertFalse(living.settings.playback.pauseInfo)
    }

    @Test
    fun `升级后多出来的设置，没改过的不盖掉别的电视改过的`() {
        val (living, bedroom) = twoTvs()
        bedroom.change { it.copy(pauseInfo = false) }
        bedroom.sync()
        // 客厅的电视刚升级，之前记的进度里还没有 pauseInfo
        fun JsonObject.withoutPauseInfo() =
            JsonObject(this + ("playback" to JsonObject(getValue("playback").jsonObject - "pauseInfo")))
        living.progress = living.progress.copy(synced = living.progress.synced!!.withoutPauseInfo())
        assertFalse(living.hasChanges)
        living.sync()
        assertFalse(living.settings.playback.pauseInfo)
    }

    @Test
    fun `升级后行多出来的几项不算改动，别的电视改的名字、去掉的行都照它的`() {
        val (living, bedroom) = twoTvs()
        living.changeHome { it.copy(customRows = listOf(row("动画"), row("纪录片"))) }
        living.sync()
        living.sync()
        bedroom.sync()
        // 客厅的电视刚升级，之前记的行里还没有 view 和 listName
        fun JsonObject.asBefore(): JsonObject {
            val home = getValue("home").jsonObject
            val rows =
                home.getValue("customRows").jsonObject.mapValues { (_, row) ->
                    JsonObject(row.jsonObject - "view" - "listName")
                }
            return JsonObject(this + ("home" to JsonObject(home + ("customRows" to JsonObject(rows)))))
        }
        living.progress = living.progress.copy(synced = living.progress.synced!!.asBefore())
        assertFalse(living.hasChanges)

        bedroom.changeHome { it.copy(customRows = listOf(row("动画").copy(name = "周末看"))) }
        bedroom.sync()
        living.sync()
        assertEquals(listOf("周末看"), living.settings.home.customRows.map { it.name })
        assertEquals(setOf(row("动画").key), server.section("home").getValue("customRows").jsonObject.keys)
    }

    @Test
    fun `坏了的内容当作没有，这一组有改动时才覆盖`() {
        val (living, bedroom) = twoTvs()
        server.values = server.values + mapOf(
            "koi.playback" to "{\"autoPlayNext\":fal",
            "koi.home" to "42",
            "koi.sync" to "[]",
        )
        val broken = server.values
        living.sync()
        assertEquals(broken, server.values)

        living.change { it.copy(pauseInfo = false) }
        living.sync()
        assertEquals("42", server.values["koi.home"])
        bedroom.sync()
        assertFalse(bedroom.settings.playback.pauseInfo)
        assertEquals(living.settings, bedroom.settings)
    }

    @Test
    fun `服务器上整张按键表没了时，改一个键不会把其余的都删掉`() {
        val (living, bedroom) = twoTvs()
        living.change { it.copy(remoteKeyBindings = mapOf(183 to "STOP", 184 to "NEXT")) }
        living.sync()
        bedroom.sync()
        server.edit("playback") { it - "remoteKeyBindings" }
        living.change { it.copy(remoteKeyBindings = it.remoteKeyBindings + (185 to "MENU")) }
        living.sync()
        bedroom.sync()
        assertEquals(setOf(183, 184, 185), living.settings.playback.remoteKeyBindings.keys)
        assertEquals(living.settings, bedroom.settings)
    }

    @Test
    fun `用这台电视的，服务器上的整份换掉，只留不认识的`() {
        val (living, bedroom) = twoTvs()
        living.change { it.copy(remoteKeyBindings = mapOf(183 to "STOP"), pauseInfo = false) }
        living.sync()
        server.edit("playback") { it + ("spokenChapters" to JsonPrimitive(true)) }

        val kitchen =
            Tv(
                server,
                "kitchen",
                SyncedSettings(PlaybackSettings(remoteKeyBindings = mapOf(200 to "NEXT")), theme = "black"),
            )
        kitchen.sync()
        living.sync()
        bedroom.sync()
        assertEquals(kitchen.settings, living.settings)
        assertEquals(kitchen.settings, bedroom.settings)
        assertEquals(mapOf(200 to "NEXT"), living.settings.playback.remoteKeyBindings)
        assertEquals(JsonPrimitive(true), server.section("playback")["spokenChapters"])
    }

    @Test
    fun `很多台电视写过后，服务器上记的次数不会一直变长`() {
        twoTvs()
        repeat(40) { n -> Tv(server, "tv-$n").join().apply { change { it.copy(resumeRewindSeconds = n + 1) } }.sync() }
        assertEquals(20, server.section("sync").getValue("writers").jsonObject.size)
        val last = Tv(server, "last").join()
        assertEquals(40, last.settings.playback.resumeRewindSeconds)
    }

    @Test
    fun `随便怎么交错，最后都一样，也不会没完没了地写`() {
        val random = kotlin.random.Random(7)
        repeat(200) {
            server.values = emptyMap()
            val (living, bedroom) = twoTvs()
            val tvs = listOf(living, bedroom, Tv(server, "kitchen").join())
            val sending = mutableMapOf<Tv, SyncPlan>()
            repeat(30) { step ->
                val tv = tvs.random(random)
                when (random.nextInt(6)) {
                    0 -> tv.change { it.copy(resumeRewindSeconds = step) }
                    1 -> tv.change {
                        it.copy(remoteKeyBindings = it.remoteKeyBindings + (random.nextInt(4) to "A$step"))
                    }
                    2 -> tv.change { it.copy(remoteKeyBindings = it.remoteKeyBindings - random.nextInt(4)) }
                    3 -> tv.changeHome { it.withRowShown("row-${random.nextInt(3)}", random.nextBoolean()) }
                    // 读了以后过一会儿才写上去，或者一直没写成
                    4 -> sending[tv] = tv.begin(playing = random.nextBoolean())
                    5 -> sending.remove(tv)?.let(tv::send)
                }
            }
            repeat(4) { tvs.forEach { it.sync() } }
            assertEquals(living.settings, bedroom.settings)
            assertEquals(living.settings, tvs.last().settings)
            val writes = server.writes
            tvs.forEach { it.sync() }
            assertEquals(writes, server.writes)
            assertTrue(tvs.none { it.hasChanges })
        }
    }

    /** 像 v0.34 以前写的：没有 HDR 画面的字幕亮度。 */
    private fun JsonObject.withoutHdrBrightness(): JsonObject {
        val subtitles = getValue("subtitles").jsonObject
        val look = subtitles.getValue("subtitleLook").jsonObject - "hdrBrightnessPercent"
        return JsonObject(this + ("subtitles" to JsonObject(subtitles + ("subtitleLook" to JsonObject(look)))))
    }

    private fun Server.forgetHdrBrightness() = edit("subtitles") {
        it + ("subtitleLook" to JsonObject(it.getValue("subtitleLook").jsonObject - "hdrBrightnessPercent"))
    }

    private fun Tv.look() = settings.playback.subtitleLook

    @Test
    fun `两台电视先后更新，调过的 HDR 字幕亮度不被盖掉`() {
        val (living, bedroom) = twoTvs()
        living.change { it.copy(subtitleLook = SubtitleLook(brightnessPercent = 60)) }
        living.sync()
        living.sync()
        bedroom.sync()
        // 都还是旧版本时的样子：服务器上和记着的里面都没有这一项
        server.forgetHdrBrightness()
        for (tv in listOf(living, bedroom)) {
            tv.progress = tv.progress.copy(synced = tv.progress.synced?.withoutHdrBrightness())
        }
        val writes = server.writes

        // 更新了，什么都没改：不算改动，也不用写
        assertFalse(living.hasChanges)
        living.sync()
        assertEquals(SubtitleLook(brightnessPercent = 60, hdrBrightnessPercent = 60), living.look())
        assertEquals(writes, server.writes)

        living.change { it.copy(subtitleLook = it.subtitleLook.copy(hdrBrightnessPercent = 30)) }
        living.sync()
        // 后更新的那台不能把它盖掉
        assertFalse(bedroom.hasChanges)
        bedroom.sync()
        assertEquals(SubtitleLook(brightnessPercent = 60, hdrBrightnessPercent = 30), bedroom.look())
        living.sync()
        assertEquals(30, living.look().hdrBrightnessPercent)
    }

    @Test
    fun `旧版本的电视改了亮度，HDR 画面的跟着变`() {
        val (living, bedroom) = twoTvs()
        server.forgetHdrBrightness()
        server.edit("subtitles") {
            val look = it.getValue("subtitleLook").jsonObject + ("brightnessPercent" to JsonPrimitive(40))
            it + ("subtitleLook" to JsonObject(look))
        }
        living.sync()
        assertEquals(SubtitleLook(brightnessPercent = 40, hdrBrightnessPercent = 40), living.look())
        bedroom.sync()
        assertEquals(living.settings, bedroom.settings)
    }

    @Test
    fun `换回更新前存起来的账号，HDR 画面的字幕亮度和平时的一样`() {
        val tv = Tv(server, "living")
        tv.change { it.copy(subtitleLook = SubtitleLook(brightnessPercent = 60)) }
        val parked = tv.rules.shared(tv.settings).withoutHdrBrightness()
        val back = tv.rules.withShared(SyncedSettings(theme = "blue"), parked)
        assertEquals(SubtitleLook(brightnessPercent = 60, hdrBrightnessPercent = 60), back.playback.subtitleLook)
    }

    private fun row(name: String) = CustomHomeRow(parentId = "id-$name", name = name, kind = BrowseKind.entries.first())
}
