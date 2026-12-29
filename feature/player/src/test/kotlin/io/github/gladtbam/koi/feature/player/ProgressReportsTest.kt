package io.github.gladtbam.koi.feature.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProgressReportsTest {

    private val sent = mutableListOf<String>()

    @Test
    fun `上一条有了结果才发下一条，等着的只留最新的`() = runTest {
        val reports = ProgressReports(backgroundScope)
        val stuck = CompletableDeferred<Unit>()
        reports.send {
            sent += "开始"
            stuck.await()
        }
        reports.send { sent += "10 秒" }
        reports.send { sent += "20 秒" }
        runCurrent()
        assertEquals(listOf("开始"), sent)

        stuck.complete(Unit)
        runCurrent()
        assertEquals(listOf("开始", "20 秒"), sent)
        reports.send { sent += "30 秒" }
        runCurrent()
        assertEquals(listOf("开始", "20 秒", "30 秒"), sent)
    }

    @Test
    fun `结束时等着的不发，正在发的等它有结果`() = runTest {
        val reports = ProgressReports(backgroundScope)
        val stuck = CompletableDeferred<Unit>()
        reports.send { sent += "开始" }
        runCurrent()
        reports.send {
            stuck.await()
            sent += "10 秒"
        }
        runCurrent()
        reports.send { sent += "20 秒" }
        val last = checkNotNull(reports.finish())
        runCurrent()
        assertFalse(last.isCompleted)

        // 下一集不用等上一集的
        reports.send { sent += "下一集开始" }
        runCurrent()
        assertEquals(listOf("开始", "下一集开始"), sent)

        stuck.complete(Unit)
        runCurrent()
        assertTrue(last.isCompleted)
        assertEquals(listOf("开始", "下一集开始", "10 秒"), sent)
    }

    @Test
    fun `没报告过时没有要等的，没有正在发的时马上结束`() = runTest {
        val reports = ProgressReports(backgroundScope)
        assertNull(reports.finish())
        reports.send { sent += "开始" }
        runCurrent()
        val last = checkNotNull(reports.finish())
        runCurrent()
        assertTrue(last.isCompleted)
    }
}
