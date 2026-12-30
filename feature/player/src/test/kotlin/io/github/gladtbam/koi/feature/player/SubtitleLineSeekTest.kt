package io.github.gladtbam.koi.feature.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SubtitleLineSeekTest {
    private val log = mutableListOf<String>()

    private val host = object : SubtitleLineSeek.Host {
        override var player: Any? = Any()
        override var positionMillis = 60_000L
        var line = CompletableDeferred<Long?>()

        override suspend fun linePosition(next: Boolean) = line.await()

        override fun seekTo(positionMillis: Long) {
            log += "跳到 $positionMillis"
        }

        override fun onNone() {
            log += "没有了"
        }
    }

    @Test
    fun `找到了就跳过去；没有下一句时提示，没读到上一句时后退几秒`() = runTest {
        val lines = SubtitleLineSeek(backgroundScope, host)
        host.line.complete(42_000)
        lines.seek(next = true)
        runCurrent()
        host.line = CompletableDeferred(value = null)
        lines.seek(next = true)
        runCurrent()
        lines.seek(next = false)
        runCurrent()
        host.positionMillis = 2_000
        lines.seek(next = false)
        runCurrent()
        assertEquals(listOf("跳到 42000", "没有了", "跳到 55000", "跳到 0"), log)
    }

    @Test
    fun `找的时候换了播放器、又按了一次时，原来那次不算`() = runTest {
        val lines = SubtitleLineSeek(backgroundScope, host)
        lines.seek(next = true)
        runCurrent()
        host.player = Any()
        host.line.complete(42_000)
        runCurrent()
        assertEquals(emptyList<String>(), log)

        val slow = CompletableDeferred<Long?>().also { host.line = it }
        lines.seek(next = true)
        runCurrent()
        host.line = CompletableDeferred(value = 10_000)
        lines.seek(next = false)
        runCurrent()
        slow.complete(42_000)
        runCurrent()
        assertEquals(listOf("跳到 10000"), log)

        host.player = null
        lines.seek(next = true)
        runCurrent()
        assertEquals(1, log.size)
    }
}
