package io.github.gladtbam.koi.feature.settings

import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.LanguagePreference
import io.github.gladtbam.koi.core.data.StoppedReports
import io.github.gladtbam.koi.core.data.update.UpdateStatus
import io.github.gladtbam.koi.core.model.HdrVideoMode
import io.github.gladtbam.koi.core.model.NoTelemetry
import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.PlaybackReport
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.StreamQuality
import kotlinx.coroutines.CoroutineScope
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

    private val authenticator = FakeServerAuthenticator()

    private val playbackSettings = FakePlaybackSettingsRepository()
    private val searchHistory = FakeSearchHistoryRepository()
    private val stoppedReports = object : StoppedReports {
        val cleared = mutableListOf<String>()
        override fun start(scope: CoroutineScope) = error("用不到")
        override suspend fun report(session: Session, report: PlaybackReport) = error("用不到")
        override suspend fun clear(accountKey: String) {
            cleared += accountKey
        }
    }
    private val updates = FakeAppUpdates(currentCommit = "dd3fc36")

    private fun viewModel(repository: FakeSessionRepository, gate: AccountGate = FakeAccountGate(repository)) =
        SettingsViewModel(repository, gate, authenticator, playbackSettings, searchHistory, stoppedReports, NoTelemetry, updates, FakePosterSize(), FakeUiScale())

    @Test
    fun `自动切换刷新率默认打开，关掉后保存下来`() {
        val viewModel = viewModel(FakeSessionRepository(listOf(xiaoming), active = xiaoming))
        assertTrue(viewModel.uiState.value.autoFrameRate)
        viewModel.setAutoFrameRate(false)
        assertFalse(playbackSettings.current.autoFrameRate)
        assertFalse(viewModel.uiState.value.autoFrameRate)
    }

    @Test
    fun `夜间模式默认关着，打开后保存下来`() {
        val viewModel = viewModel(FakeSessionRepository(listOf(xiaoming), active = xiaoming))
        assertFalse(viewModel.uiState.value.nightMode)
        viewModel.setNightMode(true)
        val languages = LanguagePreference(audio = "ja", subtitle = "zh-Hans", hideOtherSubtitles = true)
        viewModel.setLanguages(languages)
        assertEquals(languages, viewModel.uiState.value.languages)
        assertTrue(playbackSettings.current.nightMode)
        assertTrue(viewModel.uiState.value.nightMode)
    }

    @Test
    fun `显示记下了几类软解跟不上的视频，可以清除`() = runTest {
        val viewModel = viewModel(FakeSessionRepository(listOf(xiaoming), active = xiaoming))
        assertEquals(0, viewModel.uiState.value.slowDecodingRecords)
        playbackSettings.recordSlowSoftwareDecoding("video/wvc1@1080")
        playbackSettings.recordSlowSoftwareDecoding("video/avc@720")
        assertEquals(2, viewModel.uiState.value.slowDecodingRecords)
        viewModel.clearDecodeRecords()
        assertEquals(0, viewModel.uiState.value.slowDecodingRecords)
        assertTrue(playbackSettings.current.slowSoftwareDecoding.isEmpty())
    }

    @Test
    fun `HDR 视频默认自动，改了以后保存下来；账号不能转码视频时标出来`() {
        val viewModel = viewModel(FakeSessionRepository(listOf(xiaoming), active = xiaoming))
        assertEquals(HdrVideoMode.AUTO, viewModel.uiState.value.hdrVideo)
        // 还没读到权限时当作能
        assertTrue(viewModel.uiState.value.canTranscodeVideo)
        viewModel.setHdrVideo(HdrVideoMode.SDR_ON_SERVER)
        assertEquals(HdrVideoMode.SDR_ON_SERVER, playbackSettings.current.hdrVideo)
        assertEquals(HdrVideoMode.SDR_ON_SERVER, viewModel.uiState.value.hdrVideo)

        val remuxOnly = xiaoming.copy(permissions = PlaybackPermissions(remux = true, videoTranscoding = false, audioTranscoding = true))
        assertFalse(viewModel(FakeSessionRepository(listOf(remuxOnly), active = remuxOnly)).uiState.value.canTranscodeVideo)
    }

    @Test
    fun `网速不够时自动降画质默认打开，关掉后保存下来`() {
        val viewModel = viewModel(FakeSessionRepository(listOf(xiaoming), active = xiaoming))
        assertTrue(viewModel.uiState.value.lowerQualityOnSlowNetwork)
        viewModel.setLowerQualityOnSlowNetwork(false)
        assertFalse(playbackSettings.current.lowerQualityOnSlowNetwork)
        assertFalse(viewModel.uiState.value.lowerQualityOnSlowNetwork)
    }

    @Test
    fun `默认画质是原画，选了以后保存下来`() {
        val viewModel = viewModel(FakeSessionRepository(listOf(xiaoming), active = xiaoming))
        assertEquals(StreamQuality.AUTO, viewModel.uiState.value.defaultQuality)
        viewModel.setDefaultQuality(StreamQuality.P1080_10M)
        assertEquals(StreamQuality.P1080_10M, playbackSettings.current.defaultQuality)
        assertEquals(StreamQuality.P1080_10M, viewModel.uiState.value.defaultQuality)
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
        assertFalse(viewModel.unlock(xiaoming.key, "0000"))
        assertEquals(xiaohong.key, repository.activeKey)
        assertTrue(viewModel.unlock(xiaoming.key, "1234"))
        assertEquals(xiaoming.key, repository.activeKey)
    }

    @Test
    fun `PIN 只加在当前账号上，去掉时要输对`() = runTest {
        val repository = FakeSessionRepository(listOf(xiaoming, xiaohong), active = xiaohong)
        val gate = FakeAccountGate(repository)
        val viewModel = viewModel(repository, gate)
        viewModel.setPin("1234")
        assertEquals(mapOf(xiaohong.key to "1234"), gate.pins)
        assertFalse(viewModel.clearPin("4321"))
        assertTrue(viewModel.clearPin("1234"))
        assertFalse(viewModel.uiState.value.activeAccount!!.locked)
        viewModel.setAskAccountOnStart(false)
        assertFalse(viewModel.uiState.value.askAccountOnStart)
    }

    @Test
    fun `退出当前账号后改用最近登录的另一个账号`() {
        val repository = FakeSessionRepository(listOf(xiaoming, xiaohong, xiaogang), active = xiaohong)
        searchHistory.accounts.value = mapOf(xiaohong.key to listOf("冰海"), xiaoming.key to listOf("虫师"))
        viewModel(repository).signOut()
        assertEquals(listOf(xiaohong.key), authenticator.loggedOut)
        assertEquals(setOf(xiaoming.key), searchHistory.accounts.value.keys)
        assertEquals(listOf(xiaohong.key), stoppedReports.cleared)
        assertEquals(listOf(xiaoming.key, xiaogang.key), repository.savedKeys)
        assertEquals(xiaogang.key, repository.activeKey)
    }

    @Test
    fun `退出唯一的账号后回到未登录`() {
        val repository = FakeSessionRepository(listOf(xiaoming), active = xiaoming)
        val viewModel = viewModel(repository)
        viewModel.signOut()
        assertNull(repository.activeKey)
        assertTrue(repository.savedKeys.isEmpty())
        assertTrue(viewModel.uiState.value.signingOut)
    }

    @Test
    fun `正在退出时不能切换账号`() {
        val repository = FakeSessionRepository(listOf(xiaoming, xiaohong), active = xiaohong)
        val viewModel = viewModel(repository)
        viewModel.signOut()
        viewModel.switchTo(xiaohong.key)
        // 退出后已经改用小明，退出过程中再选小红不会生效
        assertEquals(xiaoming.key, repository.activeKey)
        assertFalse(repository.savedKeys.contains(xiaohong.key))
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
