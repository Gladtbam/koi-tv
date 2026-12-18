package io.github.gladtbam.koi.core.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStoreFactory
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
    fun autoFrameRateIsOnByDefault() = runTest {
        val job = Job()
        val repository = repository(CoroutineScope(coroutineContext + job))
        assertTrue(repository.settings.first().autoFrameRate)
        job.cancelAndJoin()
    }

    @Test
    fun savedSettingSurvivesReopening() = runTest {
        val first = Job()
        repository(CoroutineScope(coroutineContext + first)).setAutoFrameRate(false)
        first.cancelAndJoin()

        val second = Job()
        assertFalse(repository(CoroutineScope(coroutineContext + second)).settings.first().autoFrameRate)
        second.cancelAndJoin()
    }

    @Test
    fun unknownKeysFromNewerVersionsAreIgnored() = runTest {
        val settings = PlaybackSettingsSerializer.readFrom("""{"autoFrameRate":false,"later":1}""".byteInputStream())
        assertEquals(PlaybackSettings(autoFrameRate = false), settings)
    }

    @Test(expected = CorruptionException::class)
    fun brokenFileIsReportedAsCorrupt() = runTest {
        PlaybackSettingsSerializer.readFrom("{".byteInputStream())
    }
}
