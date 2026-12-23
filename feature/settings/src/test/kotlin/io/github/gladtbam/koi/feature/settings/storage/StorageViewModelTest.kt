package io.github.gladtbam.koi.feature.settings.storage

import io.github.gladtbam.koi.feature.settings.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class StorageViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeStorage : KoiStorage {
        var sizes = mapOf(StorageKind.IMAGES to 100L, StorageKind.IMPORTED_FONTS to 40L, StorageKind.SUBTITLES to 0L)
        val cleared = mutableListOf<StorageKind>()

        /** 清除要等它完成。 */
        var gate = CompletableDeferred(Unit)

        override suspend fun usage() = StorageUsage(totalBytes = sizes.values.sum() + 20, freeBytes = 1_000, clearable = sizes)

        override suspend fun clear(kind: StorageKind) {
            cleared += kind
            gate.await()
            sizes = sizes + (kind to 0L)
        }
    }

    private val storage = FakeStorage()

    @Test
    fun `清除一类后重新计算`() {
        val viewModel = StorageViewModel(storage)
        assertEquals(160L, viewModel.uiState.value.usage?.totalBytes)
        assertEquals(20L, viewModel.uiState.value.usage?.otherBytes)

        storage.gate = CompletableDeferred()
        viewModel.clear(StorageKind.IMAGES)
        assertEquals(StorageKind.IMAGES, viewModel.uiState.value.clearing)
        storage.gate.complete(Unit)

        assertNull(viewModel.uiState.value.clearing)
        assertEquals(60L, viewModel.uiState.value.usage?.totalBytes)
        assertEquals(0L, viewModel.uiState.value.usage?.clearable?.get(StorageKind.IMAGES))
    }

    @Test
    fun `空的不清除，正在清除时不接受下一次`() {
        val viewModel = StorageViewModel(storage)
        viewModel.clear(StorageKind.SUBTITLES)
        assertEquals(emptyList<StorageKind>(), storage.cleared)

        storage.gate = CompletableDeferred()
        viewModel.clear(StorageKind.IMAGES)
        viewModel.clear(StorageKind.IMPORTED_FONTS)
        assertEquals(listOf(StorageKind.IMAGES), storage.cleared)
    }
}
