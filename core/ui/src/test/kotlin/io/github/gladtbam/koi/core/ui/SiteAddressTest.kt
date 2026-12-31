package io.github.gladtbam.koi.core.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 二维码里写的网站地址：编得进二维码，网站上也有这一页。 */
class SiteAddressTest {

    @Test
    fun `三种语言的地址都编得进二维码，网站上有这一页`() {
        val site = "https://gladtbam.github.io/koi-tv/"
        var checked = 0
        for (language in listOf("values", "values-zh", "values-b+zh+Hant")) {
            val strings = File("src/main/res/$language/strings.xml").readText()
            for (name in listOf("ui_guide_url", "ui_connection_help_url")) {
                val found = Regex("name=\"$name\">([^<]+)<").find(strings)
                val url = checkNotNull(found) { "$language 没有 $name" }.groupValues[1]
                assertNotNull("$url 太长，编不进二维码", QrCode.encode(url))
                assertTrue(url, url.startsWith(site))
                val page = url.removePrefix(site).let { if (it.isEmpty() || it.endsWith("/")) "${it}index" else it }
                assertTrue("网站上没有 $page", File("../../website/$page.md").isFile)
                checked++
            }
        }
        assertEquals(6, checked)
    }
}
