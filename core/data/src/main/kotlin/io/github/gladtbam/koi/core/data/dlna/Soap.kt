package io.github.gladtbam.koi.core.data.dlna

/** 手机发来的一次调用。参数名换成了小写：各家应用大小写写得不一样，比如 `InstanceId`。 */
internal class SoapCall(val action: String, private val arguments: Map<String, String>) {

    /** 参数的值；没带时为 null。 */
    operator fun get(name: String): String? = arguments[name.lowercase()]
}

/** SOAP 的收发。 */
internal object Soap {

    /** 读不懂时返回 null。只看正文，不管 `SOAPACTION` 头：有的应用漏写或者写错。 */
    fun parse(body: String): SoapCall? {
        val action = XmlReader.parse(body)?.takeIf { it.name.equals("Envelope", ignoreCase = true) }
            ?.child("Body")?.children?.firstOrNull() ?: return null
        val arguments = action.children.associate { argument ->
            // DIDL-Lite 应该转义后放进来，有的应用直接放，这时参数里是元素，取原文
            argument.name.lowercase() to if (argument.children.isEmpty()) argument.text else argument.source.trim()
        }
        return SoapCall(action.name, arguments)
    }

    /** [values] 按参数名取，顺序按服务说明里的来。 */
    fun response(service: UpnpService, action: UpnpAction, values: Map<String, String>): String = envelope {
        append("<u:").append(action.name).append("Response xmlns:u=\"").append(service.type).append("\">")
        action.outputs.forEach { (name, _) ->
            append('<')
                .append(name)
                .append('>')
                .append(xmlEscape(values.getValue(name)))
                .append("</")
                .append(name)
                .append('>')
        }
        append("</u:").append(action.name).append("Response>")
    }

    fun fault(error: UpnpException): String = envelope {
        append("<s:Fault><faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring><detail>")
        append("<UPnPError xmlns=\"urn:schemas-upnp-org:control-1-0\"><errorCode>").append(error.code)
        append("</errorCode><errorDescription>").append(xmlEscape(error.description))
        append("</errorDescription></UPnPError></detail></s:Fault>")
    }

    private inline fun envelope(body: StringBuilder.() -> Unit): String = buildString {
        append(XML_DECLARATION)
        append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" ")
        append("s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>")
        body()
        append("</s:Body></s:Envelope>")
    }
}
