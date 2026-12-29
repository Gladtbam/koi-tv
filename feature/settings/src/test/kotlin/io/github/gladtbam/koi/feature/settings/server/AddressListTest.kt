package io.github.gladtbam.koi.feature.settings.server

import org.junit.Assert.assertEquals
import org.junit.Test

class AddressListTest {

    private val addresses = listOf("a", "b", "c")

    @Test
    fun `移动和删除`() {
        assertEquals(listOf("b", "a", "c"), addresses.after("b", AddressAction.MOVE_UP))
        assertEquals(listOf("a", "c", "b"), addresses.after("b", AddressAction.MOVE_DOWN))
        assertEquals(listOf("a", "c"), addresses.after("b", AddressAction.REMOVE))
        assertEquals(addresses, addresses.after("别的", AddressAction.REMOVE))
    }

    @Test
    fun `只列出现在能做的操作`() {
        assertEquals(
            listOf(AddressAction.MOVE_DOWN, AddressAction.REMOVE),
            addresses.actionsFor("a", automatic = false),
        )
        assertEquals(
            listOf(AddressAction.USE_FIRST, AddressAction.MOVE_UP, AddressAction.REMOVE),
            addresses.actionsFor("c", automatic = false),
        )
        // 第二个上移就是优先使用，不列两遍
        assertEquals(
            listOf(AddressAction.USE_FIRST, AddressAction.MOVE_DOWN, AddressAction.REMOVE),
            addresses.actionsFor("b", automatic = false),
        )
        // 自动用最快的时，顺序不起作用
        assertEquals(listOf(AddressAction.REMOVE), addresses.actionsFor("b", automatic = true))
        assertEquals(emptyList<AddressAction>(), listOf("a").actionsFor("a", automatic = false))
    }
}
