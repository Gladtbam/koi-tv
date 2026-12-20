package io.github.gladtbam.koi.feature.settings.startup

import io.github.gladtbam.koi.core.model.PendingCrash
import io.github.gladtbam.koi.core.model.TelemetryConsent
import org.junit.Assert.assertEquals
import org.junit.Test

class StartupPromptStateTest {

    private val crash = PendingCrash(0L, "IllegalStateException")

    @Test
    fun `第一次打开先看说明页，有没有错误报告开关看版本`() {
        assertEquals(StartupPromptState.Notice(false), startupPromptState(false, false, TelemetryConsent.UNASKED, null))
        assertEquals(StartupPromptState.Notice(true), startupPromptState(false, true, TelemetryConsent.UNASKED, crash))
    }

    @Test
    fun `没有错误报告功能时看过说明页就不再问`() {
        assertEquals(StartupPromptState.None, startupPromptState(true, false, TelemetryConsent.UNASKED, crash))
    }

    @Test
    fun `看说明页时没有错误报告，后来的版本有了，再看一次`() {
        assertEquals(StartupPromptState.Notice(true), startupPromptState(true, true, TelemetryConsent.UNASKED, null))
    }

    @Test
    fun `没开错误报告时崩溃过，问这一份发不发`() {
        assertEquals(StartupPromptState.SendCrash(crash), startupPromptState(true, true, TelemetryConsent.DISABLED, crash))
        assertEquals(StartupPromptState.None, startupPromptState(true, true, TelemetryConsent.DISABLED, null))
        assertEquals(StartupPromptState.None, startupPromptState(true, true, TelemetryConsent.ENABLED, crash))
    }
}
