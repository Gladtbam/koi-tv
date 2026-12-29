package io.github.gladtbam.koi.core.data.boot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class StartOnBootTest {

    private class FakePlatform(override var receiverEnabled: Boolean = false, override var mayOpen: Boolean = false) :
        StartOnBootPlatform

    @Test
    fun `默认关闭，系统允许了才算打开`() {
        val platform = FakePlatform()
        val startOnBoot = StartOnBoot(platform)
        assertEquals(StartOnBootState.OFF, startOnBoot.state.value)

        startOnBoot.set(true)
        assertEquals(StartOnBootState.NEEDS_PERMISSION, startOnBoot.state.value)

        platform.mayOpen = true
        startOnBoot.refresh()
        assertEquals(StartOnBootState.ON, startOnBoot.state.value)
    }

    @Test
    fun `后来在系统设置里收回权限，不再显示为打开`() {
        val platform = FakePlatform(receiverEnabled = true, mayOpen = true)
        val startOnBoot = StartOnBoot(platform)
        assertEquals(StartOnBootState.ON, startOnBoot.state.value)

        platform.mayOpen = false
        startOnBoot.refresh()
        assertEquals(StartOnBootState.NEEDS_PERMISSION, startOnBoot.state.value)

        startOnBoot.set(false)
        assertEquals(StartOnBootState.OFF, startOnBoot.state.value)
        assertFalse(platform.receiverEnabled)
    }
}
