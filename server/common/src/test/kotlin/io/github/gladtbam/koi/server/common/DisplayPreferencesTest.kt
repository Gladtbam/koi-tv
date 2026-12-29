package io.github.gladtbam.koi.server.common

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DisplayPreferencesTest {

    /** Jellyfin 返回的样子：表里有服务器自己的几项，有的没有值。 */
    private val jellyfin = """
        {"Id":"3ce5b65d-e116-d731-65d1-efc4a30ec35c","SortBy":"SortName","RememberIndexing":false,"PrimaryImageHeight":250,
        "CustomPrefs":{"chromecastVersion":"stable","skipForwardLength":"30000","dashboardTheme":null},
        "ScrollDirection":"Horizontal","SortOrder":"Ascending","Client":"koi","NewField":{"a":[1,2]}}
    """.trimIndent()

    private fun json(text: String?) = Json.parseToJsonElement(text!!)

    @Test
    fun `只读出有值的键`() {
        assertEquals(
            mapOf("chromecastVersion" to "stable", "skipForwardLength" to "30000"),
            DisplayPreferences.parse(jellyfin)?.values,
        )
        assertEquals(
            emptyMap<String, String>(),
            DisplayPreferences.parse("""{"SortOrder":"Ascending","Client":"koi"}""")?.values,
        )
        assertEquals(emptyMap<String, String>(), DisplayPreferences.parse("""{"CustomPrefs":null}""")?.values)
        assertEquals(mapOf("a" to "1"), DisplayPreferences.parse("""{"CustomPrefs":{"a":"1","b":2,"c":{}}}""")?.values)
    }

    @Test
    fun `写回时只动给出的键，其余的包括没有值的和不认识的都不变`() {
        val edited = DisplayPreferences.edit(jellyfin, mapOf("koi.home" to """{"a":"b"}"""))
        assertEquals(
            json(
                jellyfin.replace(
                    "\"dashboardTheme\":null",
                    "\"dashboardTheme\":null,\"koi.home\":\"{\\\"a\\\":\\\"b\\\"}\"",
                ),
            ),
            json(edited),
        )
        assertEquals("""{"a":"b"}""", DisplayPreferences.parse(edited!!)?.values?.get("koi.home"))
        // 去掉以后和原来一样
        assertEquals(
            json(jellyfin),
            json(DisplayPreferences.edit(edited, mapOf("koi.home" to null, "koi.gone" to null))),
        )
    }

    @Test
    fun `还没有那张表时补上`() {
        assertEquals(
            json("""{"Client":"koi","CustomPrefs":{"a":"1"}}"""),
            json(DisplayPreferences.edit("""{"Client":"koi"}""", mapOf("a" to "1"))),
        )
        assertEquals(
            json("""{"CustomPrefs":{"a":"1"}}"""),
            json(DisplayPreferences.edit("""{"CustomPrefs":null}""", mapOf("a" to "1"))),
        )
    }

    @Test
    fun `读不懂的回应不当成空的`() {
        assertNull(DisplayPreferences.parse("<html>login</html>"))
        assertNull(DisplayPreferences.parse(""))
        assertNull(DisplayPreferences.parse("[]"))
        assertNull(DisplayPreferences.edit("[]", mapOf("a" to "1")))
    }
}
