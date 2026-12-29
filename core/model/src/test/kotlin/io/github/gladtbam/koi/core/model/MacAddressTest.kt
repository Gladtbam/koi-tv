package io.github.gladtbam.koi.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MacAddressTest {

    @Test
    fun `几种写法都认得`() {
        for (text in listOf(
            "00:11:32:aa:bb:cc",
            " 00-11-32-AA-BB-CC ",
            "001132aabbcc",
            "0011.32aa.bbcc",
            "00：11：32：AA：BB：CC",
            "00 11 32 aa bb cc",
        )) {
            assertEquals(text, "00:11:32:AA:BB:CC", normalizeMacAddress(text))
        }
    }

    @Test
    fun `不是网卡地址的不认`() {
        for (text in listOf(
            "",
            "00:11:32:AA:BB",
            "00:11:32:AA:BB:CC:DD",
            "00:11:32:AA:BB:CG",
            "192.168.1.10",
            "00:00:00:00:00:00",
            "FF:FF:FF:FF:FF:FF",
            "01:00:5E:00:00:FB",
        )) {
            assertNull(text, normalizeMacAddress(text))
        }
    }
}
