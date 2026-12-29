package io.github.gladtbam.koi

import android.app.Application
import android.content.Intent
import android.view.KeyEvent
import android.widget.Toast
import io.github.gladtbam.koi.core.data.AppLanguageSetting
import io.github.gladtbam.koi.core.data.ReadySession
import io.github.gladtbam.koi.core.data.remote.RemoteControl
import io.github.gladtbam.koi.core.designsystem.RemoteInput
import io.github.gladtbam.koi.core.model.InterfaceCommand
import io.github.gladtbam.koi.core.model.RemoteButton
import io.github.gladtbam.koi.core.model.RemotePage
import io.github.gladtbam.koi.feature.player.PlayerActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 把手机遥控接到应用上：没有播放页时，播放指令打开播放页，消息弹出提示；操作界面的指令送到当前的窗口。
 * 有页面显示、选好了账号时才连接服务器，见 [ReadySession]。
 */
internal class RemoteControlLauncher(private val application: Application, private val remoteControl: RemoteControl) {
    private var isVisible = false
    private var refusal: Toast? = null

    fun start(scope: CoroutineScope) {
        application.registerActivityLifecycleCallbacks(
            AppForeground(countDream = true) { visible -> isVisible = visible },
        )
        remoteControl.start(scope)
        // 打开页面、弹提示都在主线程上做
        scope.launch(Dispatchers.Main) {
            remoteControl.playRequests.collect { request ->
                application.startActivity(
                    PlayerActivity.intent(application, request).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
        scope.launch(Dispatchers.Main) {
            remoteControl.idleMessages.collect { message ->
                val text = listOfNotNull(message.header?.takeIf { it.isNotBlank() }, message.text).joinToString("\n")
                Toast.makeText(application, text, Toast.LENGTH_LONG).show()
            }
        }
        scope.launch(Dispatchers.Main) {
            remoteControl.interfaceCommands.collect { command ->
                when {
                    // 刚离开 Koi 时还连着，不能盖到别的应用上面去。Koi 的屏保显示着时可以
                    command is InterfaceCommand.Open -> if (isVisible) open(command.page)
                    RemoteInput.isRefused -> showRefusal()
                    command is InterfaceCommand.Press -> RemoteInput.press(
                        command.button.keyCode,
                        long = command.button == RemoteButton.MENU,
                    )
                    command is InterfaceCommand.EnterText -> enterText(command.text)
                }
            }
        }
    }

    /** 按了没反应会以为坏了，说明一下；连着按时不排队。 */
    private fun showRefusal() {
        refusal?.cancel()
        val text = AppLanguageSetting.localized(application).getString(R.string.remote_refused)
        refusal = Toast.makeText(application, text, Toast.LENGTH_SHORT).apply { show() }
    }

    /** 盖在主页面上的播放页、投屏页都关掉，和按主页键离开它们一样。 */
    private fun open(page: RemotePage) {
        remoteControl.openPage(page)
        application.startActivity(
            Intent(application, MainActivity::class.java)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
                ),
        )
    }

    /** 页面上没有输入框时多半是想搜索：打开搜索页再填。播放时、弹窗开着时不打断。 */
    private suspend fun enterText(text: String) {
        if (RemoteInput.enterText(text) || !RemoteInput.isOnPage || remoteControl.hasPlayer.first()) return
        remoteControl.openPage(RemotePage.SEARCH)
        repeat(SEARCH_PAGE_TRIES) {
            delay(SEARCH_PAGE_WAIT_MS)
            if (RemoteInput.enterText(text)) return
        }
    }

    private val RemoteButton.keyCode: Int
        get() = when (this) {
            RemoteButton.UP -> KeyEvent.KEYCODE_DPAD_UP
            RemoteButton.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
            RemoteButton.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
            RemoteButton.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
            RemoteButton.SELECT, RemoteButton.MENU -> KeyEvent.KEYCODE_DPAD_CENTER
            RemoteButton.BACK -> KeyEvent.KEYCODE_BACK
        }

    private companion object {
        const val SEARCH_PAGE_TRIES = 20
        const val SEARCH_PAGE_WAIT_MS = 100L
    }
}
