package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.FontRulesRepository
import io.github.gladtbam.koi.core.testing.FakePlaybackMemoryRepository
import io.github.gladtbam.koi.core.testing.unused
import io.github.gladtbam.koi.player.engine.FontSubstitution
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackRecordsTest {
    private val missing = mutableListOf<List<String>>()
    private val fontRules = object : FontRulesRepository by unused() {
        override suspend fun recordMissing(account: String, names: Collection<String>, item: String) {
            missing += names.toList()
        }
    }
    private val memory = FakePlaybackMemoryRepository()
    private val item = playing(episode("e1"))
    private val key = "${item.session.key}/${item.group}"

    private fun font(name: String, partial: Boolean = false) = FontSubstitution(name, listOf("Noto"), partial, missingGlyphs = 0)

    private fun TestScope.records() = PlaybackRecords(fontRules, memory, this)

    @Test
    fun `记下找不到的字体和量到的响度`() = runTest {
        records().keep(item, recorded = true, listOf(font("甲"), font("乙", partial = true)), loudness = -18f)
        advanceUntilIdle()
        assertEquals(listOf(listOf("甲")), missing)
        assertEquals(-18f, memory.loudness[key])
        assertEquals(-18f, item.loudness)
    }

    @Test
    fun `不记录的播放不存，但换播放器时接着用量到的响度`() = runTest {
        records().keep(item, recorded = false, listOf(font("甲")), loudness = -18f)
        advanceUntilIdle()
        assertTrue(missing.isEmpty())
        assertTrue(memory.loudness.isEmpty())
        assertEquals(-18f, item.loudness)
    }

    @Test
    fun `没量到响度时留着以前的`() = runTest {
        item.loudness = -20f
        records().keep(item, recorded = true, emptyList(), loudness = null)
        advanceUntilIdle()
        assertEquals(-20f, item.loudness)
        assertNull(memory.loudness[key])
        assertTrue(missing.isEmpty())
    }
}
