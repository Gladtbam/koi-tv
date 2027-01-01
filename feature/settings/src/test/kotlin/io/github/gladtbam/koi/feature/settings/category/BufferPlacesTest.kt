package io.github.gladtbam.koi.feature.settings.category

import io.github.gladtbam.koi.core.model.BufferVolume
import io.github.gladtbam.koi.player.engine.ConnectedVolume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BufferPlacesTest {

    private val stick = BufferVolume("AAAA-1111", "U 盘")
    private val card = BufferVolume("BBBB-2222", "存储卡")
    private val saved = mutableListOf<BufferVolume?>()
    private val speeds = mutableMapOf<String, CompletableDeferred<Long?>>()

    private fun TestScope.places() = BufferPlaces(
        backgroundScope,
        MutableStateFlow(listOf(ConnectedVolume(stick, 1), ConnectedVolume(card, 1))),
        measure = { speeds.getOrPut(it) { CompletableDeferred() }.await() },
    )

    private fun BufferPlaces.choose(volume: BufferVolume?) = choose(volume) { saved += it }

    @Test
    fun `够快的测完才换过去`() = runTest {
        val places = places()
        places.choose(stick)
        runCurrent()
        assertEquals(PlaceTest.Running, places.test.value)
        assertTrue(saved.isEmpty())

        speeds.getValue(stick.id).complete(25_000_000)
        runCurrent()
        assertEquals(PlaceTest.Passed(25_000_000), places.test.value)
        assertEquals(listOf<BufferVolume?>(stick), saved)
    }

    @Test
    fun `太慢的和写不进去的不换`() = runTest {
        speeds[stick.id] = CompletableDeferred(BufferPlaces.MIN_BYTES_PER_SECOND - 1)
        speeds[card.id] = CompletableDeferred(value = null)
        val places = places()
        places.choose(stick)
        runCurrent()
        assertEquals(PlaceTest.TooSlow(BufferPlaces.MIN_BYTES_PER_SECOND - 1), places.test.value)
        places.choose(card)
        runCurrent()
        assertEquals(PlaceTest.Failed, places.test.value)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `测到一半又改回自带的，测完也不换`() = runTest {
        val places = places()
        places.choose(stick)
        runCurrent()
        places.choose(null)
        speeds.getValue(stick.id).complete(25_000_000)
        runCurrent()
        assertNull(places.test.value)
        assertEquals(listOf<BufferVolume?>(null), saved)
    }

    @Test
    fun `没插着、也没选过时不显示这一行`() {
        assertFalse(offersBufferPlaces(null, null))
        assertFalse(offersBufferPlaces(emptyList(), null))
        assertTrue(offersBufferPlaces(emptyList(), stick))
        assertTrue(offersBufferPlaces(listOf(ConnectedVolume(stick, 0)), null))
    }
}
