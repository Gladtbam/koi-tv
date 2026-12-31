package io.github.gladtbam.koi.core.model

/**
 * 服务器通过长连接发来的消息，见 [RemoteControlService.messages]：手机的遥控指令（[RemoteCommand]），
 * 或者服务器上的内容变了（[ServerChange]）。
 */
sealed interface ServerMessage

/** 服务器上的内容变了，页面上的可能已经旧了。 */
sealed interface ServerChange : ServerMessage {

    /** 连上了服务器，包括断线后重连。断着的时候变了什么，服务器不会补发。 */
    data object Connected : ServerChange

    /**
     * 当前账号看过了、收藏了或者标记了什么。在哪台设备上改的都会发来，这台电视自己改的也会。
     * 不带条目：两种服务器都只列出变了的那几集和它们的季，不列剧集，按它判断不出一个页面受不受影响。
     */
    data object UserDataChanged : ServerChange

    /** 媒体库里的内容变了，比如扫描到了新的。 */
    data class LibraryChanged(
        /** 有新加的条目。只记有没有：第一次扫描时可能有几万个。 */
        val added: Boolean,
        /** 信息改了的和删掉了的条目。 */
        val changedIds: Set<String>,
        /** 变了的条目在哪些媒体库里；服务器没说时为空。 */
        val libraryIds: Set<String>,
    ) : ServerChange

    /** 服务器正常停下之前发来的。突然断电、崩溃时没有。 */
    data class GoingDown(val down: ServerDown) : ServerChange
}

/** 服务器说过自己要停下，还没恢复。 */
enum class ServerDown {
    /** 马上再启动。 */
    RESTARTING,

    /** 只说要关闭。用 Docker 重启、更新时也是这样，过一会儿可能就好。 */
    STOPPED,
}
