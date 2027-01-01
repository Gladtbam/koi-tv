package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.model.LeadingSilence
import org.junit.Assert.assertEquals
import org.junit.Test

class EngineSettingsTest {
    @Test
    fun `跟着一起看的组时不送开头的静音，卡住了也不多等，别的照旧`() {
        val tuning = PlaybackSettings(leadingSilence = LeadingSilence.TWO_SECONDS).toTuning()
        assertEquals(LeadingSilence.TWO_SECONDS, tuning.inGroup(following = false).leadingSilence)
        assertEquals(
            tuning.copy(leadingSilence = LeadingSilence.OFF, longerRebuffer = false),
            tuning.inGroup(following = true),
        )
    }
}
