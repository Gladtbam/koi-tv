package io.github.gladtbam.koi.core.data.update

import kotlinx.coroutines.flow.StateFlow

/**
 * 应用内更新：检查有没有新版本，下载、核对后交给系统安装。实现见 [GitHubUpdates]。
 */
interface AppUpdates {
    /** 这个安装包检查不检查更新（本机构建的调试版不检查）。 */
    val available: Boolean

    /** 现在装的版本号。 */
    val currentVersion: String

    /** 现在装的 CI 构建的提交号（7 位）；正式版为 null。 */
    val currentCommit: String?

    /** 打开 Koi 时自动检查，默认开。 */
    val autoCheck: StateFlow<Boolean>

    /** 收不收测试版。没选过时 CI 构建收、其他不收。 */
    val testChannel: StateFlow<Boolean>

    val status: StateFlow<UpdateStatus>

    val download: StateFlow<UpdateDownload>

    /** 自动检查找到、还没跳过的新版本，进首页后提示一次；提示过（以后再说、跳过）就清掉。 */
    val prompt: StateFlow<AvailableUpdate?>

    /** 说明页看过以后调用：开着自动检查、距上次检查满一天时检查一次。 */
    fun checkIfDue()

    /** 在设置里手动检查。找到的新版本不放进 [prompt]，由设置页直接显示。 */
    fun check()

    fun setAutoCheck(enabled: Boolean)

    /** 改收不收测试版：之前的检查结果和下载作废，马上按新渠道检查一次。 */
    fun setTestChannel(enabled: Boolean)

    /** 这次先不更新；下次检查到还会提示。 */
    fun dismissPrompt()

    /** 跳过这个版本：以后自动检查到它不再提示，设置里仍然可以手动更新。 */
    fun skip(update: AvailableUpdate)

    /** 下载并安装；已经在下载时什么都不做。 */
    fun startDownload(update: AvailableUpdate)

    /**
     * 交给系统安装后，用户关掉了系统的安装界面（比如在“不允许安装未知应用”的提示上按了取消）时，系统不会告诉
     * Koi 结果：用已经下载、核对过的安装包重新打开系统的安装界面，不用再下载一次。
     */
    fun reinstall()

    /** 取消下载；已经交给系统安装或者失败了的，回到没开始的样子。 */
    fun cancelDownload()
}
