package io.github.gladtbam.koi.core.telemetry

import io.sentry.SentryLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashRecordTest {

    private fun crash(): Throwable {
        val cause = IllegalStateException("读不到 https://example.org/a?api_key=123")
        return RuntimeException("外层", cause)
    }

    @Test
    fun `从外层异常到原因依次记下`() {
        val record = CrashRecord.of(crash(), thread = "main", timeMillis = 1_000L)
        assertEquals(listOf("RuntimeException", "IllegalStateException"), record.exceptions.map { it.type })
        assertEquals("java.lang", record.exceptions.first().module)
        assertTrue(record.exceptions.first().frames.isNotEmpty())
    }

    @Test
    fun `摘要去掉网址`() {
        val record = CrashRecord.of(IllegalStateException("读不到 https://example.org/a"), "main", 0L)
        assertEquals("IllegalStateException: 读不到 <url>", record.summary())
    }

    @Test
    fun `转成 Sentry 事件时原因在前，调用栈从最早的调用开始`() {
        val record = CrashRecord.of(crash(), thread = "main", timeMillis = 1_000L)
        val event = record.toSentryEvent()
        assertEquals(SentryLevel.FATAL, event.level)
        val exceptions = event.exceptions!!
        assertEquals(listOf("IllegalStateException", "RuntimeException"), exceptions.map { it.type })
        val frames = exceptions.last().stacktrace!!.frames!!
        val original = record.exceptions.first().frames
        assertEquals(original.first().function, frames.last().function)
        assertEquals(original.last().function, frames.first().function)
        assertFalse(exceptions.last().mechanism!!.isHandled!!)
        assertEquals("deferred", event.getTag("report"))
    }

    @Test
    fun `存成 JSON 再读回来`() {
        val record = CrashRecord.of(crash(), thread = "main", timeMillis = 42L)
        val restored = CrashRecord.fromJson(record.toJson())
        assertNotNull(restored)
        assertEquals(record, restored)
        assertEquals(null, CrashRecord.fromJson("不是 JSON"))
    }
}
