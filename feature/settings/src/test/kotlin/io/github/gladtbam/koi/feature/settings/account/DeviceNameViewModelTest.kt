package io.github.gladtbam.koi.feature.settings.account

import io.github.gladtbam.koi.core.testing.FakeDeviceName
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class DeviceNameViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val setting = FakeDeviceName()
    private val viewModel by lazy { DeviceNameViewModel(setting) }

    @Test
    fun `起了名字就用它，清空后恢复成系统里的`() = runTest {
        assertEquals(DeviceNameUiState("电视", "电视"), viewModel.uiState.value)
        viewModel.rename("  客厅 ")
        runCurrent()
        assertEquals("客厅", setting.current())
        assertEquals(DeviceNameUiState("客厅", "电视"), viewModel.uiState.value)
        viewModel.rename("   ")
        runCurrent()
        assertNull(setting.custom.value)
        assertEquals("电视", viewModel.uiState.value.name)
    }

    @Test
    fun `没改就保存，不把系统里的名字固定下来`() {
        viewModel.rename("电视")
        assertNull(setting.custom.value)
    }

    @Test
    fun `太长的截短，不把表情从中间切开`() {
        viewModel.rename("客".repeat(29) + "😀卧室")
        assertEquals("客".repeat(29), setting.custom.value)
    }
}
