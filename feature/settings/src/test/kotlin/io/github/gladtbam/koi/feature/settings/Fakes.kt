package io.github.gladtbam.koi.feature.settings

import io.github.gladtbam.koi.core.data.PosterSizeSetting
import io.github.gladtbam.koi.core.data.TitleDisplaySetting
import io.github.gladtbam.koi.core.data.UiScaleSetting
import io.github.gladtbam.koi.core.data.update.AppUpdates
import io.github.gladtbam.koi.core.data.update.AvailableUpdate
import io.github.gladtbam.koi.core.data.update.UpdateDownload
import io.github.gladtbam.koi.core.data.update.UpdateStatus
import io.github.gladtbam.koi.core.model.PosterSize
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerType
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TitleDisplay
import io.github.gladtbam.koi.core.model.UiScale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

private val server = ServerInfo(
    id = "server-1",
    name = "家里的 NAS",
    version = "12.0.0",
    type = ServerType.JELLYFIN,
    baseUrl = "http://192.168.1.10:8096",
)

val xiaoming = Session(server, userId = "user-1", userName = "小明", accessToken = "token-1")
val xiaohong = Session(server, userId = "user-2", userName = "小红", accessToken = "token-2")
val xiaogang = Session(server, userId = "user-3", userName = "小刚", accessToken = "token-3")

/** 记下调用，状态由测试直接改。 */
class FakeAppUpdates(
    override val available: Boolean = true,
    override val currentVersion: String = "0.8.0",
    override val currentCommit: String? = null,
) : AppUpdates {
    override val autoCheck = MutableStateFlow(true)
    override val testChannel = MutableStateFlow(false)
    override val status = MutableStateFlow<UpdateStatus>(UpdateStatus.Idle(null))
    override val download = MutableStateFlow<UpdateDownload>(UpdateDownload.None)
    override val prompt = MutableStateFlow<AvailableUpdate?>(null)
    val calls = mutableListOf<String>()

    override fun checkIfDue() {
        calls += "checkIfDue"
    }

    override fun check() {
        calls += "check"
    }

    override fun setAutoCheck(enabled: Boolean) {
        autoCheck.value = enabled
    }

    override fun setTestChannel(enabled: Boolean) {
        testChannel.value = enabled
    }

    override fun dismissPrompt() {
        prompt.value = null
    }

    override fun skip(update: AvailableUpdate) {
        calls += "skip ${update.versionName}"
        prompt.value = null
    }

    override fun startDownload(update: AvailableUpdate) {
        calls += "download ${update.versionName}"
    }

    override fun reinstall() {
        calls += "reinstall"
    }

    override fun cancelDownload() {
        calls += "cancel"
    }
}

internal class FakeUiScale : UiScaleSetting {
    override val scale = MutableStateFlow(UiScale.STANDARD)

    override fun set(scale: UiScale) {
        this.scale.value = scale
    }
}

internal class FakePosterSize : PosterSizeSetting {
    override val size = MutableStateFlow(PosterSize.MEDIUM)

    override fun set(size: PosterSize) {
        this.size.value = size
    }
}

internal class FakeTitleDisplay : TitleDisplaySetting {
    override val display = MutableStateFlow(TitleDisplay.TRANSLATED)

    override fun set(display: TitleDisplay) {
        this.display.value = display
    }
}
