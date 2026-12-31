package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.SoundOutput
import io.github.gladtbam.koi.core.model.SoundOutputKind
import io.github.gladtbam.koi.core.model.StereoSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FullDepthAudioTest {
    private val effects = AudioEffects()
    private var speed = true
    private var deviceTakesIt = true
    private var asked = 0
    private var output = SoundOutput(SoundOutputKind.HDMI)
    private val refusals = OutputRefusals { output }

    private fun audio(maxChannels: Int? = null) =
        FullDepthAudio(effects, maxChannels, { speed }, { deviceTakesIt.also { asked++ } }, refusals)

    private fun raw(encoding: Int, channels: Int = 2) = Format.Builder()
        .setSampleMimeType(MimeTypes.AUDIO_RAW)
        .setPcmEncoding(encoding)
        .setChannelCount(channels)
        .build()

    private fun compressed(mimeType: String) = Format.Builder().setSampleMimeType(mimeType).setChannelCount(2).build()

    private fun flac(bits: Int) = flacFormat(flacCodecPrivate(maxFrameSize = 9_000, channels = 2, bitsPerSample = bits))

    @Test
    fun `认得出高于 16 位的音轨`() {
        assertTrue(isDeeperThan16Bits(flac(24)))
        assertFalse(isDeeperThan16Bits(flac(16)))
        assertFalse("没有 STREAMINFO 的 FLAC", isDeeperThan16Bits(compressed(MimeTypes.AUDIO_FLAC)))
        assertTrue(isDeeperThan16Bits(raw(C.ENCODING_PCM_24BIT)))
        assertFalse(isDeeperThan16Bits(raw(C.ENCODING_PCM_16BIT)))
        assertTrue(isDeeperThan16Bits(compressed(MimeTypes.AUDIO_TRUEHD)))
        listOf(MimeTypes.AUDIO_AAC, MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_OPUS).forEach {
            assertFalse(it, isDeeperThan16Bits(compressed(it)))
        }
        fun alac(bits: Int) = Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_ALAC)
            .setInitializationData(listOf(byteArrayOf(0, 0, 16, 0, 0, bits.toByte(), 40, 10)))
            .build()
        assertTrue(isDeeperThan16Bits(alac(24)))
        assertFalse(isDeeperThan16Bits(alac(16)))
    }

    @Test
    fun `没有音效、正常速度、设备也收时才按原来的精度`() {
        assertTrue(audio().allows(flac(24)))
        speed = false
        assertFalse(audio().allows(flac(24)))
        speed = true
        deviceTakesIt = false
        assertFalse(audio().allows(flac(24)))
        asked = 0
        assertFalse(audio().allows(flac(16)))
        assertEquals("用不上时不用问系统", 0, asked)
    }

    @Test
    fun `要把声道混少时由 Koi 按 16 位混`() {
        val surround = raw(C.ENCODING_PCM_24BIT, channels = 6)
        assertTrue(audio().allows(surround))
        assertTrue(audio(maxChannels = 6).allows(surround))
        assertFalse(audio(maxChannels = 2).allows(surround))
    }

    @Test
    fun `系统开不了一次以后都不用`() {
        audio().onRefused()
        assertFalse(audio().allows(flac(24)))
    }

    @Test
    fun `会改动声音的音效打开、关掉时各说一次`() {
        var changes = 0
        effects.onAlteringChanged = { changes++ }
        assertFalse(effects.alters(2) || effects.alters(6))
        effects.nightMode = true
        assertTrue(effects.alters(2) && effects.alters(6))
        effects.nightMode = true
        effects.volumeBoostDb = 6
        assertEquals("已经在改动了", 1, changes)
        effects.nightMode = false
        effects.volumeBoostDb = 0
        assertEquals(2, changes)
        effects.volumeLeveling = true
        assertTrue(effects.alters(2))
        effects.volumeLeveling = false
        assertEquals(4, changes)
    }

    @Test
    fun `对白增强只管多声道，单听一边只管立体声`() {
        effects.dialogueBoost = DialogueBoost.entries.last()
        assertTrue(effects.alters(6))
        assertFalse(effects.alters(2))
        effects.dialogueBoost = DialogueBoost.OFF
        effects.stereoSide = StereoSide.LEFT
        assertTrue(effects.alters(2))
        assertFalse(effects.alters(6))
    }

    @Test
    fun `设备报告的格式里有高于 16 位的才算收，没报告的按系统的约定什么都收`() {
        assertTrue(takesMoreThan16Bits(intArrayOf()))
        assertTrue(takesMoreThan16Bits(intArrayOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT)))
        assertFalse(takesMoreThan16Bits(intArrayOf(C.ENCODING_PCM_16BIT, C.ENCODING_AC3)))
    }
}
