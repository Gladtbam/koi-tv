package io.github.gladtbam.koi.core.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageLoadTest {

    private val pageLoad = PageLoad(CoroutineScope(Dispatchers.Unconfined))
    private val done = mutableListOf<String>()

    @Test
    fun `正在读时的刷新等读完再做，几次并成一次`() {
        val gate = CompletableDeferred<Unit>()
        pageLoad.load {
            gate.await()
            done += "load"
        }
        pageLoad.refresh { done += "refresh1" }
        pageLoad.refresh { done += "refresh2" }
        assertTrue(done.isEmpty())
        gate.complete(Unit)
        assertEquals(listOf("load", "refresh2"), done)
        assertFalse(pageLoad.isActive)
    }

    @Test
    fun `刷新时又有变化，刷新完再来一次`() {
        val gate = CompletableDeferred<Unit>()
        pageLoad.refresh {
            gate.await()
            done += "first"
        }
        pageLoad.refresh { done += "second" }
        gate.complete(Unit)
        assertEquals(listOf("first", "second"), done)
    }

    @Test
    fun `一开始读就有变化也算正在读`() {
        pageLoad.load {
            pageLoad.refresh { done += "refresh" }
            done += "load"
        }
        assertEquals(listOf("load", "refresh"), done)
    }

    @Test
    fun `整页重新读打断正在做的，等着的刷新也不用做了`() {
        val gate = CompletableDeferred<Unit>()
        pageLoad.load {
            gate.await()
            done += "old"
        }
        pageLoad.refresh { done += "refresh" }
        pageLoad.load { done += "new" }
        gate.complete(Unit)
        assertEquals(listOf("new"), done)
    }
}
