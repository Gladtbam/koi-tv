package io.github.gladtbam.koi.core.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AccountAvatarTest {

    @Test
    fun `首字取第一个字，字母用大写`() {
        assertEquals("K", initialOf("koi-test"))
        assertEquals("小", initialOf(" 小明"))
        assertEquals(
            "É",
            initialOf("e\u0301lise").let { java.text.Normalizer.normalize(it, java.text.Normalizer.Form.NFC) },
        )
        assertEquals("\uD83D\uDC1F", initialOf("\uD83D\uDC1Fkoi"))
        assertEquals("", initialOf(""))
    }
}
