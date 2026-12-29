package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.FontRulesRepository
import io.github.gladtbam.koi.core.model.Loudness
import io.github.gladtbam.koi.core.model.PlayMethod
import io.github.gladtbam.koi.core.testing.FakePlaybackMemoryRepository
import io.github.gladtbam.koi.core.testing.FakeSeriesSoundsRepository
import io.github.gladtbam.koi.core.testing.unused
import io.github.gladtbam.koi.player.engine.EpisodeSound
import io.github.gladtbam.koi.player.engine.FontSubstitution
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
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

    private fun font(name: String, partial: Boolean = false) =
        FontSubstitution(name, listOf("Noto"), partial, missingGlyphs = 0)

    private val sounds = FakeSeriesSoundsRepository()

    private fun TestScope.records() =
        PlaybackRecords(fontRules, memory, sounds, this, StandardTestDispatcher(testScheduler))

    @Test
    fun `记下找不到的字体和量到的响度`() = runTest {
        val measured = Loudness(-18f, 700f)
        records().keep(item, recorded = true, listOf(font("甲"), font("乙", partial = true)), measured)
        advanceUntilIdle()
        assertEquals(listOf(listOf("甲")), missing)
        assertEquals(measured, memory.loudness[key])
        assertEquals(measured, item.loudness)
    }

    @Test
    fun `不记录的播放、量得不够久时不存，但换播放器时接着用`() = runTest {
        val measured = Loudness(-18f, 700f)
        records().keep(item, recorded = false, listOf(font("甲")), measured)
        assertEquals(measured, item.loudness)
        val short = Loudness(-30f, 100f)
        records().keep(item, recorded = true, emptyList(), short)
        assertEquals(short, item.loudness)
        advanceUntilIdle()
        assertTrue(missing.isEmpty())
        assertTrue(memory.loudness.isEmpty())
    }

    @Test
    fun `短片量满三分之一就存`() = runTest {
        val short = playing(episode("e2").copy(runTimeMillis = 6 * 60_000))
        records().keep(short, recorded = true, emptyList(), Loudness(-18f, 130f))
        advanceUntilIdle()
        assertEquals(1, memory.loudness.size)
    }

    @Test
    fun `没量到响度时留着以前的`() = runTest {
        val before = Loudness(-20f, 700f)
        item.loudness = before
        records().keep(item, recorded = true, emptyList(), loudness = null)
        advanceUntilIdle()
        assertEquals(before, item.loudness)
        assertNull(memory.loudness[key])
        assertTrue(missing.isEmpty())
    }

    @Test
    fun `换了音轨或者播放方式，以前量到的只作参考`() {
        item.loudness = Loudness(-20f, 700f)
        assertEquals(700f, item.loudnessFor(1, PlayMethod.DIRECT_PLAY)!!.seconds)
        assertEquals(700f, item.loudnessFor(1, PlayMethod.DIRECT_PLAY)!!.seconds)
        assertEquals(Loudness.UNSURE_SECONDS, item.loudnessFor(2, PlayMethod.DIRECT_PLAY)!!.seconds)
        item.loudness = Loudness(-20f, 700f)
        assertEquals(Loudness.UNSURE_SECONDS, item.loudnessFor(2, PlayMethod.TRANSCODE)!!.seconds)
    }

    @Test
    fun `不记录的播放不存听到的声音`() = runTest {
        val sound = EpisodeSound(24 * 60_000L) {}
        repeat(3_000) { sound.hear(it, it + 1) }
        item.heard = HeardEpisode(sound)
        records().keep(item, recorded = false, emptyList(), loudness = null)
        advanceUntilIdle()
        assertTrue(sounds.saved.isEmpty())
        records().keep(item, recorded = true, emptyList(), loudness = null)
        advanceUntilIdle()
        assertEquals("e1", sounds.saved.values.single().opening?.itemId)
    }
}
