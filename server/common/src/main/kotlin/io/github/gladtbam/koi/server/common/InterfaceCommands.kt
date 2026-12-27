package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.InterfaceCommand
import io.github.gladtbam.koi.core.model.InterfaceCommand.EnterText
import io.github.gladtbam.koi.core.model.InterfaceCommand.Open
import io.github.gladtbam.koi.core.model.InterfaceCommand.Press
import io.github.gladtbam.koi.core.model.RemoteButton
import io.github.gladtbam.koi.core.model.RemotePage

/** 通用指令里操作界面的那些，两种服务器的名字一样。手机上只显示声明过的按钮。 */
object InterfaceCommands {

    private const val SEND_STRING = "SendString"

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

    /** 不是操作界面的返回 null；[argument] 按名字取参数。 */
    fun parse(name: String?, argument: (String) -> String?): InterfaceCommand? =
        if (name == SEND_STRING) argument("String")?.let(::EnterText) else plain[name]
}
