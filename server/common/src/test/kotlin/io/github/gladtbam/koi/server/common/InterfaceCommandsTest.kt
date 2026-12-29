package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.InterfaceCommand
import io.github.gladtbam.koi.core.model.RemoteButton
import io.github.gladtbam.koi.core.model.RemotePage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InterfaceCommandsTest {

    private fun parse(name: String?, vararg arguments: Pair<String, String>, isOwn: Boolean = true) =
        InterfaceCommands.parse(name, isOwn, arguments.toMap()::get)

    @Test
    fun `声明的都认得，每个按钮和页面都有`() {
        val parsed = InterfaceCommands.NAMES.map { checkNotNull(parse(it, "String" to "你好")) }
        assertEquals(
            RemoteButton.entries.toSet(),
            parsed.filterIsInstance<InterfaceCommand.Press>().map { it.button }.toSet(),
        )
        assertEquals(
            RemotePage.entries.toSet(),
            parsed.filterIsInstance<InterfaceCommand.Open>().map { it.page }.toSet(),
        )
        assertEquals(listOf(InterfaceCommand.EnterText("你好")), parsed.filterIsInstance<InterfaceCommand.EnterText>())
    }

    @Test
    fun `别的指令、没带文字的不管`() {
        assertNull(parse("VolumeUp"))
        assertNull(parse("SendString"))
        assertNull(parse(null))
    }

    @Test
    fun `别的账号发来的一个也不接受`() {
        InterfaceCommands.NAMES.forEach { assertNull(it, parse(it, "String" to "你好", isOwn = false)) }
    }

    @Test
    fun `太长的文字只留前面一段`() {
        val text = (parse("SendString", "String" to "长".repeat(1_000_000)) as InterfaceCommand.EnterText).text
        assertEquals("长".repeat(100), text)
    }
}
