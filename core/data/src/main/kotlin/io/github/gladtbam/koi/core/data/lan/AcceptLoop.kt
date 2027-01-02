package io.github.gladtbam.koi.core.data.lan

import android.util.Log
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/** 接收连接出错后歇这么久再接。 */
private const val ACCEPT_RETRY_MS = 200L

/**
 * 一直接收连接，到这个端口关掉为止，每个交给 [onConnection]。
 *
 * 端口开在所有网络接口上，宽带给电视分了公网 IPv6 地址时外网也连得上：不是局域网里的（[isLanPeer]）直接断开。
 * 接收出错（比如一时打开的文件太多）时歇一下再接，不会就此停下，也不会空转。
 */
internal fun ServerSocket.acceptUntilClosed(
    tag: String,
    isLanPeer: (InetAddress) -> Boolean,
    onConnection: (Socket) -> Unit,
) {
    while (!isClosed) {
        val socket = try {
            accept()
        } catch (e: IOException) {
            if (isClosed) return
            Log.w(tag, "接收连接出错", e)
            try {
                Thread.sleep(ACCEPT_RETRY_MS)
            } catch (_: InterruptedException) {
                return
            }
            continue
        }
        if (isLanPeer(socket.inetAddress)) {
            onConnection(socket)
        } else {
            closeQuietly(socket)
        }
    }
}

/** 关的时候出错不要紧：反正不用了。 */
internal fun closeQuietly(closeable: AutoCloseable) {
    try {
        closeable.close()
    } catch (_: IOException) {
    }
}
