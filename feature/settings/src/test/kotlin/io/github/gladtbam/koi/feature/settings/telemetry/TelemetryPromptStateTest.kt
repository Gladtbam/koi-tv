package io.github.gladtbam.koi.feature.settings.telemetry

import io.github.gladtbam.koi.core.model.PendingCrash
import io.github.gladtbam.koi.core.model.TelemetryConsent
import org.junit.Assert.assertEquals
import org.junit.Test

class TelemetryPromptStateTest {

    private val crash = PendingCrash(0L, "IllegalStateException")

    @Test
    fun `没有错误报告功能时什么都不问`() {
        assertEquals(TelemetryPromptState.None, telemetryPromptState(false, TelemetryConsent.UNASKED, crash))
    }

    @Test
    fun `先问开不开，再问崩溃发不发`() {
        assertEquals(TelemetryPromptState.AskConsent, telemetryPromptState(true, TelemetryConsent.UNASKED, crash))
        assertEquals(TelemetryPromptState.AskSendCrash(crash), telemetryPromptState(true, TelemetryConsent.DISABLED, crash))
        assertEquals(TelemetryPromptState.None, telemetryPromptState(true, TelemetryConsent.DISABLED, null))
        assertEquals(TelemetryPromptState.None, telemetryPromptState(true, TelemetryConsent.ENABLED, crash))
    }
}
