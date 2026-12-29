package io.github.gladtbam.koi.feature.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnsavedChangesTest {
    private val changes = UnsavedChanges<Boolean>()

    @Test
    fun `没存上时退回原来的`() {
        assertEquals(false, changes.change(current = false, value = true)())
        // 退回以后再改，又从现在的样子算起
        assertEquals(false, changes.change(current = false, value = true)())
    }

    @Test
    fun `连着按两下都没存上，退回最开始的`() {
        val first = changes.change(current = false, value = true)
        val second = changes.change(current = true, value = false)
        assertNull("后面又改过，等那一次的结果", first())
        assertEquals(false, second())
    }

    @Test
    fun `前一下存上了，退回它改成的样子`() {
        changes.change(current = false, value = true)
        assertEquals(true, changes.change(current = true, value = false)())
    }

    @Test
    fun `按了三下，中间那次没存上不算`() {
        changes.change(current = false, value = true)
        val second = changes.change(current = true, value = false)
        val third = changes.change(current = false, value = true)
        assertNull(second())
        assertEquals(true, third())
    }
}
