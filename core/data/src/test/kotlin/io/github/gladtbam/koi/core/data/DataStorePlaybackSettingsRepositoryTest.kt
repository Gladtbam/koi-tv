package io.github.gladtbam.koi.core.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStoreFactory
import io.github.gladtbam.koi.core.model.HdrVideoMode
import io.github.gladtbam.koi.core.model.RemoteAction
import io.github.gladtbam.koi.core.model.SecondarySubtitlePosition
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.core.model.TextSubtitleColor
import io.github.gladtbam.koi.core.model.TextSubtitleEdge
import io.github.gladtbam.koi.core.model.TextSubtitleMargin
import io.github.gladtbam.koi.core.model.TextSubtitleSize
import io.github.gladtbam.koi.core.model.TextSubtitleStyle
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DataStorePlaybackSettingsRepositoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun file() = File(tmp.root, "playback_settings.json")

    private fun repository(scope: CoroutineScope) = DataStorePlaybackSettingsRepository(
        DataStoreFactory.create(serializer = PlaybackSettingsSerializer, scope = scope, produceFile = { file() }),
    )

    @Test
    fun remoteKeysAreSavedAndReset() = runTest {
        val first = Job()
        val repository = repository(CoroutineScope(coroutineContext + first))
        repository.update {
            it.withRemoteKeyAction(listOf(android.view.KeyEvent.KEYCODE_MENU), RemoteAction.AUDIO_PANEL)
        }
        repository.update {
            it.withRemoteLongPressAction(listOf(android.view.KeyEvent.KEYCODE_DPAD_UP), RemoteAction.QUALITY_PANEL)
        }
        repository.update { it.copy(autoPlayNext = false) }
        repository.update { it.copy(nightMode = true) }
        repository.update { it.copy(languages = LanguagePreference(audio = "ja", subtitle = "zh-Hans")) }
        repository.update { it.copy(audioDelayMillis = -150) }
        first.cancelAndJoin()

        val second = Job()
        val reopened = repository(CoroutineScope(coroutineContext + second))
        val saved = reopened.settings.first().remoteKeyBindings
        assertEquals(RemoteAction.AUDIO_PANEL, RemoteKeyBindings.resolve(saved)[android.view.KeyEvent.KEYCODE_MENU])
        val savedLong = reopened.settings.first().remoteLongPressBindings
        assertEquals(
            RemoteAction.QUALITY_PANEL,
            RemoteKeyBindings.resolveLongPress(saved, savedLong)[android.view.KeyEvent.KEYCODE_DPAD_UP],
        )
        assertEquals(false, reopened.settings.first().autoPlayNext)
        assertEquals(true, reopened.settings.first().nightMode)
        assertEquals(LanguagePreference(audio = "ja", subtitle = "zh-Hans"), reopened.settings.first().languages)
        assertEquals(-150L, reopened.settings.first().audioDelayMillis)
        reopened.update { it.withDefaultRemoteKeys() }
        assertTrue(reopened.settings.first().remoteKeyBindings.isEmpty())
        assertTrue(reopened.settings.first().remoteLongPressBindings.isEmpty())
        // 重置按键不动其他设置
        assertEquals(false, reopened.settings.first().autoPlayNext)
        second.cancelAndJoin()
    }

    @Test
    fun oldSubtitleBrightnessIsUsedForHdrToo() {
        val old = StoredJson.decodeFromString<SubtitleLook>("""{"assSizePercent":120,"brightnessPercent":70}""")
        assertEquals(SubtitleLook(assSizePercent = 120, brightnessPercent = 70, hdrBrightnessPercent = 70), old)

        // 改了普通画面的，HDR 的还是原来的，存了再读也一样
        val changed = old.brightened(hdr = false, steps = 3)
        assertEquals(70, changed.hdrBrightnessPercent)
        assertEquals(changed, StoredJson.decodeFromString<SubtitleLook>(StoredJson.encodeToString(changed)))
    }

    @Test
    fun subtitleLookStaysInRangeAndIsSaved() = runTest {
        val first = Job()
        val repository = repository(CoroutineScope(coroutineContext + first))
        assertEquals(SubtitleLook(100, 100), repository.settings.first().subtitleLook)
        // 按住方向键：到头就停
        repeat(15) {
            repository.update { it.copy(subtitleLook = it.subtitleLook.resized(1).brightened(hdr = false, 1)) }
        }
        assertEquals(SubtitleLook(200, 100), repository.settings.first().subtitleLook)
        repeat(20) {
            repository.update { it.copy(subtitleLook = it.subtitleLook.resized(-1).brightened(hdr = false, -1)) }
        }
        repository.update { it.copy(subtitleLook = it.subtitleLook.brightened(hdr = false, 2)) }
        repository.update { it.copy(subtitleLook = it.subtitleLook.brightened(hdr = true, -5)) }
        first.cancelAndJoin()

        val second = Job()
        assertEquals(
            SubtitleLook(50, 40, 50),
            repository(CoroutineScope(coroutineContext + second)).settings.first().subtitleLook,
        )
        second.cancelAndJoin()
    }

    @Test
    fun autoFrameRateIsOnByDefault() = runTest {
        val job = Job()
        val repository = repository(CoroutineScope(coroutineContext + job))
        assertTrue(repository.settings.first().autoFrameRate)
        job.cancelAndJoin()
    }

    @Test
    fun savedSettingSurvivesReopening() = runTest {
        val first = Job()
        repository(CoroutineScope(coroutineContext + first)).update { it.copy(autoFrameRate = false) }
        first.cancelAndJoin()

        val second = Job()
        assertFalse(repository(CoroutineScope(coroutineContext + second)).settings.first().autoFrameRate)
        second.cancelAndJoin()
    }

    @Test
    fun secondaryPositionIsSavedAndOlderFilesReadAsAvoid() = runTest {
        val older = PlaybackSettingsSerializer.readFrom("""{"autoFrameRate":true}""".byteInputStream())
        assertEquals(SecondarySubtitlePosition.AVOID, older.secondarySubtitlePosition)
        val first = Job()
        repository(CoroutineScope(coroutineContext + first)).update {
            it.copy(secondarySubtitlePosition = SecondarySubtitlePosition.TOP)
        }
        first.cancelAndJoin()

        val second = Job()
        val reopened = repository(CoroutineScope(coroutineContext + second)).settings.first()
        assertEquals(SecondarySubtitlePosition.TOP, reopened.secondarySubtitlePosition)
        second.cancelAndJoin()
    }

    @Test
    fun textSubtitleStyleIsSavedAndOlderFilesReadAsDefault() = runTest {
        val older = PlaybackSettingsSerializer.readFrom("""{"autoFrameRate":true}""".byteInputStream())
        assertEquals(TextSubtitleStyle(), older.textSubtitleStyle)
        val style = TextSubtitleStyle(
            size = TextSubtitleSize.LARGE,
            margin = TextSubtitleMargin.HIGH,
            edge = TextSubtitleEdge.BACKGROUND,
            color = TextSubtitleColor.YELLOW,
        )
        val first = Job()
        repository(CoroutineScope(coroutineContext + first)).update { it.copy(textSubtitleStyle = style) }
        first.cancelAndJoin()

        val second = Job()
        assertEquals(style, repository(CoroutineScope(coroutineContext + second)).settings.first().textSubtitleStyle)
        second.cancelAndJoin()
    }

    @Test
    fun lowerQualityOnSlowNetworkIsOnByDefaultAndCanBeTurnedOff() = runTest {
        assertEquals(
            true,
            PlaybackSettingsSerializer
                .readFrom("""{"autoFrameRate":true}""".byteInputStream()).lowerQualityOnSlowNetwork,
        )
        val first = Job()
        repository(CoroutineScope(coroutineContext + first)).update { it.copy(lowerQualityOnSlowNetwork = false) }
        first.cancelAndJoin()

        val second = Job()
        assertEquals(
            false,
            repository(CoroutineScope(coroutineContext + second)).settings.first().lowerQualityOnSlowNetwork,
        )
        second.cancelAndJoin()
    }

    @Test
    fun defaultQualityIsSavedAndOlderFilesReadAsAuto() = runTest {
        assertEquals(
            StreamQuality.AUTO,
            PlaybackSettingsSerializer.readFrom("""{"autoFrameRate":true}""".byteInputStream()).defaultQuality,
        )
        val first = Job()
        repository(CoroutineScope(coroutineContext + first)).update { it.copy(defaultQuality = StreamQuality.P720_3M) }
        first.cancelAndJoin()

        val second = Job()
        assertEquals(
            StreamQuality.P720_3M,
            repository(CoroutineScope(coroutineContext + second)).settings.first().defaultQuality,
        )
        second.cancelAndJoin()
    }

    @Test
    fun hdrVideoIsSavedAndOlderFilesReadAsAuto() = runTest {
        val older = PlaybackSettingsSerializer.readFrom("""{"autoFrameRate":true}""".byteInputStream())
        assertEquals(HdrVideoMode.AUTO, older.hdrVideo)
        val first = Job()
        repository(CoroutineScope(coroutineContext + first)).update { it.copy(hdrVideo = HdrVideoMode.SDR_ON_SERVER) }
        first.cancelAndJoin()

        val second = Job()
        assertEquals(
            HdrVideoMode.SDR_ON_SERVER,
            repository(CoroutineScope(coroutineContext + second)).settings.first().hdrVideo,
        )
        second.cancelAndJoin()
    }

    @Test
    fun slowSoftwareDecodingIsRecordedOnceAndCleared() = runTest {
        val older = PlaybackSettingsSerializer.readFrom("""{"autoFrameRate":true}""".byteInputStream())
        assertEquals(emptySet<String>(), older.slowSoftwareDecoding)
        val first = Job()
        repository(CoroutineScope(coroutineContext + first)).apply {
            update { it.copy(slowSoftwareDecoding = it.slowSoftwareDecoding + "video/wvc1@1080") }
            update { it.copy(slowSoftwareDecoding = it.slowSoftwareDecoding + "video/wvc1@1080") }
            update { it.copy(slowSoftwareDecoding = it.slowSoftwareDecoding + "video/avc@720") }
        }
        first.cancelAndJoin()

        val second = Job()
        val reopened = repository(CoroutineScope(coroutineContext + second))
        assertEquals(setOf("video/wvc1@1080", "video/avc@720"), reopened.settings.first().slowSoftwareDecoding)
        reopened.update { it.copy(slowSoftwareDecoding = emptySet()) }
        assertEquals(emptySet<String>(), reopened.settings.first().slowSoftwareDecoding)
        second.cancelAndJoin()
    }

    @Test
    fun unknownKeysFromNewerVersionsAreIgnored() = runTest {
        val settings = PlaybackSettingsSerializer.readFrom("""{"autoFrameRate":false,"later":1}""".byteInputStream())
        assertEquals(PlaybackSettings(autoFrameRate = false), settings)
    }

    @Test
    fun unreadableValuesFallBackToDefaultsInsteadOfResettingTheFile() = runTest {
        val settings = PlaybackSettingsSerializer.readFrom(
            """{"autoFrameRate":false,"defaultQuality":"P8K_999M","hdrVideo":"LATER"}""".byteInputStream(),
        )
        assertEquals(PlaybackSettings(autoFrameRate = false), settings)
    }

    @Test(expected = CorruptionException::class)
    fun brokenFileIsReportedAsCorrupt() = runTest {
        PlaybackSettingsSerializer.readFrom("{".byteInputStream())
    }
}
