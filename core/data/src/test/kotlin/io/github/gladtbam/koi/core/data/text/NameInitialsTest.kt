package io.github.gladtbam.koi.core.data.text

import org.junit.Assert.assertEquals
import org.junit.Test

/** 汉字要用系统的 ICU，单元测试里没有，只测不经过它的部分；汉字见 feature:library 的设备测试 HanReadingTest。 */
class NameInitialsTest {

    @Test
    fun `拉丁字母取大写`() {
        assertEquals('A', NameInitials.of("akira"))
        assertEquals('Z', NameInitials.of("Zetman"))
    }

    @Test
    fun `开头的空格和符号跳过`() {
        assertEquals('O', NameInitials.of("  【oshi no ko】"))
        assertEquals('R', NameInitials.of("「Re：Zero」"))
    }

    @Test
    fun `数字、只有符号和空名称归到其他`() {
        assertEquals(NameInitials.OTHER, NameInitials.of("86-不存在的战区-"))
        assertEquals(NameInitials.OTHER, NameInitials.of("0000000002 0000000005ci yuan"))
        assertEquals(NameInitials.OTHER, NameInitials.of("!!!"))
        assertEquals(NameInitials.OTHER, NameInitials.of(""))
    }

    @Test
    fun `缩写取每个拉丁词的首字母，数字照搬，符号断开词`() {
        assertEquals("CG", NameInitials.abbreviationOf("Code Geass"))
        assertEquals("AICO", NameInitials.abbreviationOf("A.I.C.O. "))
        assertEquals("RZ", NameInitials.abbreviationOf("Re:Zero"))
        assertEquals("86ES", NameInitials.abbreviationOf("86-Eighty Six"))
        assertEquals("", NameInitials.abbreviationOf("!!! ..."))
    }

    @Test
    fun `跳转栏的顺序是其他在前，然后是 A 到 Z`() {
        assertEquals(27, NameInitials.ALL.size)
        assertEquals(NameInitials.OTHER, NameInitials.ALL.first())
        assertEquals('Z', NameInitials.ALL.last())
    }
}
