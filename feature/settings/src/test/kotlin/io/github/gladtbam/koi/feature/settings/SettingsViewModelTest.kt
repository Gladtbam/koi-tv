package io.github.gladtbam.koi.feature.settings

import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.LanguagePreference
import io.github.gladtbam.koi.core.data.update.UpdateStatus
import io.github.gladtbam.koi.core.model.HdrVideoMode
import io.github.gladtbam.koi.core.model.NoTelemetry
import io.github.gladtbam.koi.core.model.PinCheck
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.testing.FakeAccountGate
import io.github.gladtbam.koi.core.testing.FakeLocalNetworkAccess
import io.github.gladtbam.koi.core.testing.FakePlaybackSettingsRepository
import io.github.gladtbam.koi.core.testing.FakeSessionRepository
import io.github.gladtbam.koi.core.testing.MainDispatcherRule
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SettingsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val playbackSettings = FakePlaybackSettingsRepository()
    private val updates = FakeAppUpdates(currentCommit = "dd3fc36")
    private var localNetwork = FakeLocalNetworkAccess()
    private val parallelLoading = mutableListOf<Pair<String, Boolean>>()

    private fun viewModel(repository: FakeSessionRepository, gate: AccountGate = FakeAccountGate(repository)) =
        SettingsViewModel(
            repository,
            gate,
            playbackSettings,
            { repository.remove(it.key) },
            NoTelemetry,
            updates,
            FakePosterSize(),
            FakeUiScale(),
            FakeTitleDisplay(),
            localNetwork,
            { server, enabled -> parallelLoading += server.id to enabled },
        )

    @Test
    fun `多连接加载改的是当前账号的服务器`() {
        val allowed = xiaoming.copy(server = xiaoming.server.copy(parallelLoading = true))
        val viewModel = viewModel(FakeSessionRepository(listOf(allowed), active = allowed))
        assertEquals(true, viewModel.uiState.value.activeAccount?.parallelLoading)
        viewModel.setParallelLoading(false)
        assertEquals(listOf(xiaoming.server.id to false), parallelLoading)
    }

    @Test
    fun `打开接收投屏时问能不能用局域网，允许后设置里不再列出`() {
        localNetwork = FakeLocalNetworkAccess(allowed = false)
        val viewModel = viewModel(FakeSessionRepository(listOf(xiaoming), active = xiaoming))
        assertTrue(viewModel.localNetworkBlocked.value)

        viewModel.setCastReceiver(false)
        assertEquals(0, localNetwork.requests.size)
        viewModel.setCastReceiver(true)
        assertTrue(playbackSettings.current.castReceiver)
        assertEquals(1, localNetwork.requests.size)

        localNetwork.answer(allowed = true)
        assertFalse(viewModel.localNetworkBlocked.value)
    }

    @Test
    fun `自动切换刷新率默认打开，关掉后保存下来`() {
        val viewModel = viewModel(FakeSessionRepository(listOf(xiaoming), active = xiaoming))
        assertTrue(viewModel.uiState.value.playback.autoFrameRate)
        viewModel.updatePlayback { it.copy(autoFrameRate = false) }
        assertFalse(playbackSettings.current.autoFrameRate)
        assertFalse(viewModel.uiState.value.playback.autoFrameRate)
    }

    @Test
    fun `夜间模式默认关着，打开后保存下来`() {
        val viewModel = viewModel(FakeSessionRepository(listOf(xiaoming), active = xiaoming))
        assertFalse(viewModel.uiState.value.playback.nightMode)
        viewModel.updatePlayback { it.copy(nightMode = true) }
        val languages = LanguagePreference(audio = "ja", subtitle = "zh-Hans", hideOtherSubtitles = true)
        viewModel.updatePlayback { it.copy(languages = languages) }
        assertEquals(languages, viewModel.uiState.value.playback.languages)
        assertTrue(playbackSettings.current.nightMode)
        assertTrue(viewModel.uiState.value.playback.nightMode)
    }

    @Test
    fun `显示记下了几类软解跟不上的视频，可以清除`() = runTest {
        val viewModel = viewModel(FakeSessionRepository(listOf(xiaoming), active = xiaoming))
        assertEquals(0, viewModel.uiState.value.playback.slowSoftwareDecoding.size)
        playbackSettings.update { it.copy(slowSoftwareDecoding = it.slowSoftwareDecoding + "video/wvc1@1080") }
        playbackSettings.update { it.copy(slowSoftwareDecoding = it.slowSoftwareDecoding + "video/avc@720") }
        assertEquals(2, viewModel.uiState.value.playback.slowSoftwareDecoding.size)
        viewModel.updatePlayback { it.copy(slowSoftwareDecoding = emptySet()) }
        assertEquals(0, viewModel.uiState.value.playback.slowSoftwareDecoding.size)
        assertTrue(playbackSettings.current.slowSoftwareDecoding.isEmpty())
    }

    @Test
    fun `HDR 视频默认自动，改了以后保存下来；账号不能转码视频时标出来`() {
        val viewModel = viewModel(FakeSessionRepository(listOf(xiaoming), active = xiaoming))
        assertEquals(HdrVideoMode.AUTO, viewModel.uiState.value.playback.hdrVideo)
        // 还没读到权限时当作能
        assertTrue(viewModel.uiState.value.canTranscodeVideo)
        viewModel.updatePlayback { it.copy(hdrVideo = HdrVideoMode.SDR_ON_SERVER) }
        assertEquals(HdrVideoMode.SDR_ON_SERVER, playbackSettings.current.hdrVideo)
        assertEquals(HdrVideoMode.SDR_ON_SERVER, viewModel.uiState.value.playback.hdrVideo)

        val remuxOnly =
            xiaoming.copy(
                permissions = PlaybackPermissions(remux = true, videoTranscoding = false, audioTranscoding = true),
            )
        assertFalse(
            viewModel(FakeSessionRepository(listOf(remuxOnly), active = remuxOnly)).uiState.value.canTranscodeVideo,
        )
    }

    @Test
    fun `网速不够时自动降画质默认打开，关掉后保存下来`() {
        val viewModel = viewModel(FakeSessionRepository(listOf(xiaoming), active = xiaoming))
        assertTrue(viewModel.uiState.value.playback.lowerQualityOnSlowNetwork)
        viewModel.updatePlayback { it.copy(lowerQualityOnSlowNetwork = false) }
        assertFalse(playbackSettings.current.lowerQualityOnSlowNetwork)
        assertFalse(viewModel.uiState.value.playback.lowerQualityOnSlowNetwork)
    }

    @Test
    fun `默认画质是原画，选了以后保存下来`() {
        val viewModel = viewModel(FakeSessionRepository(listOf(xiaoming), active = xiaoming))
        assertEquals(StreamQuality.AUTO, viewModel.uiState.value.playback.defaultQuality)
        viewModel.updatePlayback { it.copy(defaultQuality = StreamQuality.P1080_10M) }
        assertEquals(StreamQuality.P1080_10M, playbackSettings.current.defaultQuality)
        assertEquals(StreamQuality.P1080_10M, viewModel.uiState.value.playback.defaultQuality)
    }

    @Test
    fun `列出所有账号并标出当前账号`() {
        val repository = FakeSessionRepository(listOf(xiaoming, xiaohong), active = xiaohong)
        val accounts = viewModel(repository).uiState.value.accounts
        assertEquals(listOf("小明", "小红"), accounts.map { it.userName })
        assertEquals(listOf(false, true), accounts.map { it.isActive })
    }

    @Test
    fun `选另一个账号就切换过去`() {
        val repository = FakeSessionRepository(listOf(xiaoming, xiaohong), active = xiaohong)
        viewModel(repository).switchTo(xiaoming.key)
        assertEquals(xiaoming.key, repository.activeKey)
    }

    @Test
    fun `换到有 PIN 的账号要输对`() = runTest {
        val repository = FakeSessionRepository(listOf(xiaoming, xiaohong), active = xiaohong)
        val viewModel = viewModel(repository, FakeAccountGate(repository, mutableMapOf(xiaoming.key to "1234")))
        assertEquals(listOf(true, false), viewModel.uiState.value.accounts.map { it.locked })
        assertEquals(PinCheck.Wrong, viewModel.unlock(xiaoming.key, "0000"))
        assertEquals(xiaohong.key, repository.activeKey)
        assertEquals(PinCheck.Right, viewModel.unlock(xiaoming.key, "1234"))
        assertEquals(xiaoming.key, repository.activeKey)
    }

    @Test
    fun `PIN 只加在当前账号上，去掉时要输对`() = runTest {
        val repository = FakeSessionRepository(listOf(xiaoming, xiaohong), active = xiaohong)
        val gate = FakeAccountGate(repository)
        val viewModel = viewModel(repository, gate)
        viewModel.setPin("1234")
        assertEquals(mapOf(xiaohong.key to "1234"), gate.pins)
        assertEquals(PinCheck.Wrong, viewModel.clearPin("4321"))
        assertEquals(PinCheck.Right, viewModel.clearPin("1234"))
        assertFalse(viewModel.uiState.value.activeAccount!!.locked)
        viewModel.setAskAccountOnStart(false)
        assertFalse(viewModel.uiState.value.askAccountOnStart)
    }

    @Test
    fun `退出的是当前账号，正在退出时不能切换账号`() {
        val repository = FakeSessionRepository(listOf(xiaoming, xiaohong), active = xiaohong)
        val viewModel = viewModel(repository)
        viewModel.signOut()
        assertEquals(listOf(xiaoming.key), repository.savedKeys)
        assertTrue(viewModel.uiState.value.signingOut)
        viewModel.switchTo(xiaoming.key)
        assertNull(repository.activeKey)
    }

    @Test
    fun `检查更新的几行跟着更新的状态，操作转给更新模块`() {
        val viewModel = viewModel(FakeSessionRepository(emptyList(), null))
        assertEquals("0.8.0 · dd3fc36", viewModel.updateState.value.installedVersion)
        updates.status.value = UpdateStatus.Checking
        assertEquals(UpdateStatus.Checking, viewModel.updateState.value.status)
        viewModel.setTestUpdates(true)
        viewModel.setAutoCheckUpdates(false)
        assertEquals(true, viewModel.updateState.value.testChannel)
        assertEquals(false, viewModel.updateState.value.autoCheck)
        viewModel.checkForUpdates()
        viewModel.cancelUpdate()
        assertEquals(listOf("check", "cancel"), updates.calls)
    }
}
