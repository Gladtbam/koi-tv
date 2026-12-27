package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.InterfaceCommand
import io.github.gladtbam.koi.core.model.InterfaceCommand.EnterText
import io.github.gladtbam.koi.core.model.InterfaceCommand.Open
import io.github.gladtbam.koi.core.model.InterfaceCommand.Press
import io.github.gladtbam.koi.core.model.RemoteButton
import io.github.gladtbam.koi.core.model.RemotePage

/**
 * 通用指令里操作界面的那些，两种服务器的名字一样。手机上只显示声明过的按钮。
 *
 * 服务器让有权限的用户遥控别人的设备。播放、暂停这些没关系，但能操作界面就等于在用这个账号，
 * 所以只接受登录了同一个账号的手机发来的。
 */
object InterfaceCommands {

    private const val SEND_STRING = "SendString"

    /** 搜索词到不了这么长；手机传上来的搜索词也是这个限制。 */
    private const val MAX_TEXT_LENGTH = 100

    private val plain: Map<String, InterfaceCommand> = mapOf(
        "MoveUp" to Press(RemoteButton.UP),
        "MoveDown" to Press(RemoteButton.DOWN),
        "MoveLeft" to Press(RemoteButton.LEFT),
        "MoveRight" to Press(RemoteButton.RIGHT),
        "Select" to Press(RemoteButton.SELECT),
        "Back" to Press(RemoteButton.BACK),
        "ToggleContextMenu" to Press(RemoteButton.MENU),
        "GoHome" to Open(RemotePage.HOME),
        "GoToSearch" to Open(RemotePage.SEARCH),
        "GoToSettings" to Open(RemotePage.SETTINGS),
    )

    val NAMES: Set<String> = plain.keys + SEND_STRING

    /** 不是操作界面的、不是同一个账号发来的（[isOwn] 为 false）返回 null；[argument] 按名字取参数。 */
    fun parse(name: String?, isOwn: Boolean, argument: (String) -> String?): InterfaceCommand? = when {
        !isOwn -> null
        name == SEND_STRING -> argument("String")?.let { EnterText(it.take(MAX_TEXT_LENGTH)) }
        else -> plain[name]
    }
}
