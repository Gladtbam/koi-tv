package io.github.gladtbam.koi

import java.io.IOException
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL

/** 往电视上投视频的手机：按 DLNA 的 AVTransport 接口跟 Koi 说话，和真的投屏应用走同一条路。 */
internal class CastingPhone {

    /** 投 [FakeEmbyServer] 的片子，开始播放。 */
    fun cast() {
        call("SetAVTransportURI", "CurrentURI" to FILM_URL, "CurrentURIMetaData" to "")
        call("Play", "Speed" to "1")
    }

    /** 电视说自己在做什么，比如 PLAYING。 */
    val state: String get() = call("GetTransportInfo").value("CurrentTransportState")

    /** 电视说播到了哪里，“时:分:秒”。 */
    val position: String get() = call("GetPositionInfo").value("RelTime")

    /** Koi 开始接收投屏了。 */
    fun findsTv(): Boolean = try {
        state.isNotEmpty()
    } catch (_: IOException) {
        false
    }

    fun call(action: String, vararg arguments: Pair<String, String>): String {
        val service = "urn:schemas-upnp-org:service:AVTransport:1"
        val parameters = (listOf("InstanceID" to "0") + arguments).joinToString("") { (name, value) ->
            "<$name>$value</$name>"
        }
        val body = """<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"
            s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:$action xmlns:u="$service">
            $parameters</u:$action></s:Body></s:Envelope>"""
        val connection = URL(CONTROL_URL).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MILLIS
        connection.readTimeout = TIMEOUT_MILLIS
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("SOAPACTION", "\"$service#$action\"")
        connection.outputStream.use { it.write(body.encodeToByteArray()) }
        check(connection.responseCode == 200) {
            "$action 没做成：${connection.errorStream?.use { it.readBytes().decodeToString() }}"
        }
        return connection.inputStream.use { it.readBytes().decodeToString() }
    }

    private fun String.value(name: String) = substringAfter("<$name>", "").substringBefore("</$name>")

    private companion object {
        /** Koi 投屏用的端口，见 DlnaHttpServer。 */
        const val CONTROL_URL = "http://127.0.0.1:49790/AVTransport/control"
        const val TIMEOUT_MILLIS = 5_000

        /** 投来的地址不能指着电视自己，用它在局域网里的地址。 */
        val FILM_URL: String by lazy {
            val address = NetworkInterface.getNetworkInterfaces().asSequence().flatMap { it.inetAddresses.asSequence() }
                .first { it is Inet4Address && it.isSiteLocalAddress }
            "http://${address.hostAddress}:${FakeEmbyServer.PORT}/Videos/${FakeEmbyServer.FILM}/stream"
        }
    }
}
