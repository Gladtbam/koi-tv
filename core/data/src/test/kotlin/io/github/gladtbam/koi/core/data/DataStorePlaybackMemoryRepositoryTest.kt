package io.github.gladtbam.koi.core.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStoreFactory
import io.github.gladtbam.koi.core.model.Loudness
import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.StereoSide
import io.github.gladtbam.koi.core.model.SubtitleTiming
import io.github.gladtbam.koi.core.model.VideoDecoding
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DataStorePlaybackMemoryRepositoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun file() = File(tmp.root, "playback_memory.json")

    private var clock = 0L

    private fun TestScope.repository(job: Job, maxEntries: Int = 500) = DataStorePlaybackMemoryRepository(
        DataStoreFactory.create(
            serializer = PlaybackMemorySerializer,
            scope = CoroutineScope(coroutineContext + job),
            produceFile = { file() },
        ),
        maxEntries = maxEntries,
        now = { ++clock },
    )

    private fun session(server: String = "s1", user: String = "u1") = Session(
        server = ServerInfo(
            id = server,
            name = server,
            baseUrl = "http://$server",
            version = "10.11",
            type = ServerType.JELLYFIN,
        ),
        userId = user,
        userName = user,
        accessToken = "token",
    )

    private val japanese = AudioTrackTraits(language = "jpn", codec = "flac", channels = 2)
    private val simplified = SubtitleTrackTraits(language = "chi", title = "简体中文", codec = "ass")

    @Test
    fun `音轨和字幕分开记，互不覆盖，重新打开还在`() = runTest {
        val english = SubtitleTrackTraits(language = "eng", title = "English", codec = "PGSSUB")
        val first = Job()
        repository(first).apply {
            rememberAudio(session(), "series", japanese)
            rememberSubtitle(session(), "series", simplified)
            rememberSecondarySubtitle(session(), "series", english)
        }
        first.cancelAndJoin()

        val second = Job()
        val reopened = repository(second)
        assertEquals(
            TrackPreference(audio = japanese, subtitle = simplified, secondarySubtitle = english),
            reopened.trackPreference(session(), "series"),
        )
        // 不要第二条了：只清掉第二条
        reopened.rememberSecondarySubtitle(session(), "series", null)
        assertEquals(
            TrackPreference(audio = japanese, subtitle = simplified),
            reopened.trackPreference(session(), "series"),
        )
        second.cancelAndJoin()
    }

    @Test
    fun `各用户各记各的，字幕延迟同一台服务器上共用`() = runTest {
        val job = Job()
        val repository = repository(job)
        repository.rememberSubtitle(session(user = "u1"), "series", null)
        assertNull(repository.trackPreference(session(user = "u2"), "series"))
        assertNull(repository.trackPreference(session(server = "s2"), "series"))

        repository.rememberSubtitleDelay(session(user = "u1"), "item", "v", 300)
        assertEquals(300, repository.subtitleDelayMillis(session(user = "u2"), "item", "v"))
        assertEquals(0, repository.subtitleDelayMillis(session(), "item", "other"))
        assertEquals(0, repository.subtitleDelayMillis(session(server = "s2"), "item", "v"))
        job.cancelAndJoin()
    }

    @Test
    fun `字幕快慢按剧记住，取消后删掉`() = runTest {
        val job = Job()
        val repository = repository(job)
        repository.rememberSubtitleDrift(session(), "series", 40_959)
        assertEquals(40_959, repository.subtitleDriftPpm(session(), "series"))
        assertEquals(0, repository.subtitleDriftPpm(session(), "other"))
        repository.rememberSubtitleDrift(session(), "series", 0)
        assertEquals(0, repository.subtitleDriftPpm(session(), "series"))
        assertEquals("{}", file().readText())
        job.cancelAndJoin()
    }

    @Test
    fun `单独对齐过的字幕按文件和字幕各记各的，名字里有斜杠也不混`() = runTest {
        val job = Job()
        val repository = repository(job)
        repository.rememberAlignedSubtitle(
            session(),
            "item",
            "v",
            "3|ass|chi|简/繁",
            AlignedSubtitle(SubtitleTiming(2_300, 1_001)),
        )
        repository.rememberAlignedSubtitle(
            session(),
            "item",
            "v",
            "4|srt|eng|",
            AlignedSubtitle(SubtitleTiming(-500), settled = true),
        )
        repository.rememberAlignedSubtitle(
            session(),
            "item",
            "v",
            "5|srt|jpn|",
            AlignedSubtitle(timing = null, settled = true),
        )
        repository.rememberAlignedSubtitle(
            session(),
            "item",
            "v2",
            "3|ass|chi|简/繁",
            AlignedSubtitle(SubtitleTiming(100)),
        )
        assertEquals(
            mapOf(
                "3|ass|chi|简/繁" to AlignedSubtitle(SubtitleTiming(2_300, 1_001)),
                "4|srt|eng|" to AlignedSubtitle(SubtitleTiming(-500), settled = true),
                "5|srt|jpn|" to AlignedSubtitle(timing = null, settled = true),
            ),
            repository.alignedSubtitles(session(), "item", "v"),
        )
        assertEquals(0, repository.subtitleDelayMillis(session(), "item", "v"))
        job.cancelAndJoin()
    }

    @Test
    fun `字幕延迟调回 0 就删掉`() = runTest {
        val job = Job()
        val repository = repository(job)
        repository.rememberSubtitleDelay(session(), "item", "v", -1500)
        assertEquals(-1500, repository.subtitleDelayMillis(session(), "item", "v"))
        repository.rememberSubtitleDelay(session(), "item", "v", 0)
        assertEquals(0, repository.subtitleDelayMillis(session(), "item", "v"))
        assertEquals("{}", file().readText())
        job.cancelAndJoin()
    }

    @Test
    fun stereoSideIsRememberedPerSeriesUntilSetBackToBoth() = runTest {
        val job = Job()
        val repository = repository(job)
        assertEquals(StereoSide.BOTH, repository.stereoSide(session(), "series"))
        repository.rememberStereoSide(session(), "series", StereoSide.RIGHT)
        assertEquals(StereoSide.RIGHT, repository.stereoSide(session(), "series"))
        assertEquals(StereoSide.BOTH, repository.stereoSide(session(), "other"))
        repository.rememberStereoSide(session(), "series", StereoSide.BOTH)
        assertEquals("{}", file().readText())
        job.cancelAndJoin()
    }

    @Test
    fun volumeBoostIsRememberedPerSeriesUntilSetBackToZero() = runTest {
        val job = Job()
        val repository = repository(job)
        assertEquals(0, repository.volumeBoostDb(session(), "series"))
        repository.rememberVolumeBoost(session(), "series", 6)
        assertEquals(6, repository.volumeBoostDb(session(), "series"))
        assertEquals(0, repository.volumeBoostDb(session(), "other"))
        assertEquals(0, repository.volumeBoostDb(session(user = "u2"), "series"))
        repository.rememberVolumeBoost(session(), "series", 0)
        assertEquals(0, repository.volumeBoostDb(session(), "series"))
        job.cancelAndJoin()
    }

    @Test
    fun `量到的响度按用户和剧分别记，退出账号时删掉`() = runTest {
        val job = Job()
        val repository = repository(job)
        assertNull(repository.loudness(session(), "series"))
        repository.rememberLoudness(session(), "series", Loudness(-18.5f, 200f))
        repository.rememberLoudness(session(), "series", Loudness(-19f, 700f))
        assertEquals(Loudness(-19f, 700f), repository.loudness(session(), "series"))
        assertNull(repository.loudness(session(), "other"))
        assertNull(repository.loudness(session(user = "u2"), "series"))
        repository.rememberLoudness(session(user = "u2"), "series", Loudness(-20f, 700f))
        repository.clearLoudness(session().key)
        assertNull(repository.loudness(session(), "series"))
        assertEquals(Loudness(-20f, 700f), repository.loudness(session(user = "u2"), "series"))
        job.cancelAndJoin()
    }

    @Test
    fun `视频解码方式按用户和剧分别记，选回自动就删掉`() = runTest {
        val job = Job()
        val repository = repository(job)
        assertEquals(VideoDecoding.AUTO, repository.videoDecoding(session(), "series"))
        repository.rememberVideoDecoding(session(), "series", VideoDecoding.SOFTWARE)
        assertEquals(VideoDecoding.SOFTWARE, repository.videoDecoding(session(), "series"))
        assertEquals(VideoDecoding.AUTO, repository.videoDecoding(session(), "other"))
        assertEquals(VideoDecoding.AUTO, repository.videoDecoding(session(user = "u2"), "series"))
        repository.rememberVideoDecoding(session(), "series", VideoDecoding.AUTO)
        assertEquals("{}", file().readText())
        job.cancelAndJoin()
    }

    @Test
    fun `选的版本按用户和剧分别记，改回自动就删掉`() = runTest {
        val job = Job()
        val repository = repository(job)
        val version = VersionTraits("4K HDR", 2160, hdr = true)
        assertEquals(null, repository.version(session(), "series"))
        repository.rememberVersion(session(), "series", version)
        assertEquals(version, repository.version(session(), "series"))
        assertEquals(null, repository.version(session(user = "u2"), "series"))
        repository.rememberVersion(session(), "series", null)
        assertEquals("{}", file().readText())
        job.cancelAndJoin()
    }

    @Test
    fun `画面比例按用户和剧分别记，选回原比例就删掉`() = runTest {
        val job = Job()
        val repository = repository(job)
        assertEquals(PictureSize.ORIGINAL, repository.pictureSize(session(), "series"))
        repository.rememberPictureSize(session(), "series", PictureSize.FILL)
        assertEquals(PictureSize.FILL, repository.pictureSize(session(), "series"))
        assertEquals(PictureSize.ORIGINAL, repository.pictureSize(session(), "other"))
        assertEquals(PictureSize.ORIGINAL, repository.pictureSize(session(user = "u2"), "series"))
        repository.rememberPictureSize(session(), "series", PictureSize.ORIGINAL)
        assertEquals("{}", file().readText())
        job.cancelAndJoin()
    }

    @Test
    fun `超过上限时丢掉最久没改的`() = runTest {
        val job = Job()
        val repository = repository(job, maxEntries = 2)
        repository.rememberAudio(session(), "a", japanese)
        repository.rememberAudio(session(), "b", japanese)
        repository.rememberAudio(session(), "a", japanese)
        repository.rememberAudio(session(), "c", japanese)
        assertEquals(TrackPreference(audio = japanese), repository.trackPreference(session(), "a"))
        assertNull(repository.trackPreference(session(), "b"))
        assertEquals(TrackPreference(audio = japanese), repository.trackPreference(session(), "c"))
        job.cancelAndJoin()
    }

    @Test(expected = CorruptionException::class)
    fun brokenFileIsReportedAsCorrupt() = runTest {
        PlaybackMemorySerializer.readFrom("[".byteInputStream())
    }
}
