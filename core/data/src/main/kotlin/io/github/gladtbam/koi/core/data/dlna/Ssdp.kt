package io.github.gladtbam.koi.core.data.dlna

/** 自动发现（SSDP）用的消息。 */
internal class Ssdp(private val device: RendererDevice) {

    /** 要通告的各项：根设备、设备 ID、设备类型、每个服务。 */
    private val targets: List<String> =
        listOf(ROOT_DEVICE, "uuid:${device.uuid}", RendererDevice.DEVICE_TYPE) + UpnpService.entries.map { it.type }

    /** 手机在找 [searchTarget] 时要回应的各项；不是在找投屏设备时为空。 */
    fun matches(searchTarget: String): List<String> = if (searchTarget.equals(ALL, ignoreCase = true)) {
        targets
    } else {
        targets.filter { it.equals(searchTarget, ignoreCase = true) }
    }

    /** 回应手机的查找。[location] 是设备说明的地址，要用手机连得上的那个网络接口的。 */
    fun response(target: String, location: String): ByteArray = message(
        "HTTP/1.1 200 OK",
        "CACHE-CONTROL" to "max-age=$MAX_AGE_SECONDS",
        "EXT" to "",
        "LOCATION" to location,
        "SERVER" to device.product,
        "ST" to target,
        "USN" to usn(target),
    )

    /** 通告：电视在这里。 */
    fun alive(location: String): List<ByteArray> = targets.map { target ->
        message(
            "NOTIFY * HTTP/1.1",
            "HOST" to "$GROUP:$PORT",
            "CACHE-CONTROL" to "max-age=$MAX_AGE_SECONDS",
            "LOCATION" to location,
            "SERVER" to device.product,
            "NT" to target,
            "NTS" to "ssdp:alive",
            "USN" to usn(target),
        )
    }

    /** 通告：不再接收投屏了。 */
    fun byebye(): List<ByteArray> = targets.map { target ->
        message(
            "NOTIFY * HTTP/1.1",
            "HOST" to "$GROUP:$PORT",
            "NT" to target,
            "NTS" to "ssdp:byebye",
            "USN" to usn(target),
        )
    }

    private fun usn(target: String): String =
        if (target == "uuid:${device.uuid}") target else "uuid:${device.uuid}::$target"

    private fun message(start: String, vararg headers: Pair<String, String>): ByteArray = buildString {
        append(start).append("\r\n")
        headers.forEach { (name, value) -> append(name).append(": ").append(value).append("\r\n") }
        append("\r\n")
    }.toByteArray(Charsets.ISO_8859_1)

    companion object {
        const val GROUP = "239.255.255.250"
        const val PORT = 1900
        const val MAX_AGE_SECONDS = 1800
        private const val ALL = "ssdp:all"
        private const val ROOT_DEVICE = "upnp:rootdevice"

        /** 收到的查找（M-SEARCH）里要找的东西；别的消息返回 null。局域网里别的设备的通告很多，先看开头。 */
        fun searchTarget(data: ByteArray, length: Int): String? {
            if (length < SEARCH.length || SEARCH.indices.any {
                    data[it].toInt().toChar().uppercaseChar() != SEARCH[it]
                }
            ) {
                return null
            }
            val lines = String(data, 0, length, Charsets.ISO_8859_1).split('\n')
            return lines.firstNotNullOfOrNull { line ->
                val colon = line.indexOf(':')
                if (colon > 0 && line.substring(0, colon).trim().equals("ST", ignoreCase = true)) {
                    line.substring(colon + 1).trim()
                } else {
                    null
                }
            }?.takeIf { it.isNotEmpty() }
        }

        private const val SEARCH = "M-SEARCH "
    }
}
