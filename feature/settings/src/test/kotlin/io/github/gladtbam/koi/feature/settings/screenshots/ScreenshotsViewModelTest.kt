package io.github.gladtbam.koi.feature.settings.screenshots

import io.github.gladtbam.koi.core.data.screenshots.Screenshot
import io.github.gladtbam.koi.core.data.screenshots.ScreenshotAlbum
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class ScreenshotsViewModelTest {

    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    private val shots = listOf("c", "b", "a").mapIndexed { index, name -> Screenshot(File(name), 1_000L - index) }

    private val album = object : ScreenshotAlbum {
        var kept = shots

        override suspend fun all() = kept

        override suspend fun delete(screenshot: Screenshot) {
            kept = kept - screenshot
        }
    }

    private val viewModel by lazy { ScreenshotsViewModel(album).apply { refresh() } }
    private val viewing get() = viewModel.uiState.value.viewing?.file?.name
    private val lastViewed get() = viewModel.uiState.value.lastViewed?.file?.name

    @Test
    fun `左右翻看，到头绕到另一头，回到列表时记得最后看的是哪张`() {
        assertEquals(shots, viewModel.uiState.value.shots)
        viewModel.view(shots[1])
        viewModel.move(forward = true)
        assertEquals("a", viewing)
        viewModel.move(forward = true)
        assertEquals("c", viewing)
        viewModel.move(forward = false)
        assertEquals("a", viewing)
        viewModel.close()
        assertNull(viewing)
        assertEquals("a", lastViewed)
        // 没有放大时按键不起作用
        viewModel.move(forward = true)
        assertNull(viewing)
    }

    @Test
    fun `删掉正在看的，接着看下一张，都删完了回到列表`() {
        viewModel.view(shots[1])
        viewModel.delete()
        assertEquals("a", viewing)
        viewModel.delete()
        assertEquals("c", viewing)
        viewModel.delete()
        assertNull(viewing)
        assertNull(lastViewed)
        assertEquals(emptyList<Screenshot>(), viewModel.uiState.value.shots)
    }

    @Test
    fun `离开的时候有几张过期了，回来时看的是还在的`() {
        viewModel.view(shots[2])
        album.kept = shots.take(1)
        viewModel.refresh()
        assertEquals("c", viewing)
        viewModel.close()
        album.kept = emptyList()
        viewModel.refresh()
        assertNull(lastViewed)
    }
}
