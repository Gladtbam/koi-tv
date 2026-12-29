package io.github.gladtbam.koi.core.data.dlna

/** UPnP 的错误，[code] 是规范里的错误码。 */
internal class UpnpException(val code: Int) : Exception(DESCRIPTIONS[code]) {
    /** 错误码的英文说明，跟着错误码发给手机。 */
    val description: String get() = DESCRIPTIONS[code] ?: "Action Failed"

    // 手机发错请求很常见，用不着调用栈
    override fun fillInStackTrace(): Throwable = this

    companion object {
        const val INVALID_ACTION = 401
        const val INVALID_ARGS = 402
        const val ACTION_FAILED = 501

        /** AVTransport：现在的状态下不能这样做，比如没有视频时播放。 */
        const val TRANSITION_NOT_AVAILABLE = 701
        const val SEEK_MODE_NOT_SUPPORTED = 710
        const val ILLEGAL_SEEK_TARGET = 711
        const val ILLEGAL_MIME_TYPE = 714
        const val RESOURCE_NOT_FOUND = 716
        const val PLAY_SPEED_NOT_SUPPORTED = 717
        const val INVALID_INSTANCE = 718

        /** RenderingControl 的错误码和 AVTransport 不同。 */
        const val INVALID_PRESET = 701
        const val INVALID_RENDERING_INSTANCE = 702

        /** ConnectionManager。 */
        const val INVALID_CONNECTION = 706

        private val DESCRIPTIONS = mapOf(
            INVALID_ACTION to "Invalid Action",
            INVALID_ARGS to "Invalid Args",
            ACTION_FAILED to "Action Failed",
            TRANSITION_NOT_AVAILABLE to "Transition not available",
            INVALID_RENDERING_INSTANCE to "Invalid InstanceID",
            INVALID_CONNECTION to "Invalid connection reference",
            SEEK_MODE_NOT_SUPPORTED to "Seek mode not supported",
            ILLEGAL_SEEK_TARGET to "Illegal seek target",
            ILLEGAL_MIME_TYPE to "Illegal MIME-Type",
            RESOURCE_NOT_FOUND to "Resource not found",
            PLAY_SPEED_NOT_SUPPORTED to "Play speed not supported",
            INVALID_INSTANCE to "Invalid InstanceID",
        )
    }
}

/** 服务说明（SCPD）里的一个状态变量。[allowed] 是能取的值，[max] 是数值的上限（从 0 起）。 */
internal class StateVariable(
    val name: String,
    val type: String = "string",
    val events: Boolean = false,
    val allowed: List<String> = emptyList(),
    val max: Int? = null,
)

/** 参数名和它对应的状态变量名。 */
internal typealias UpnpArgument = Pair<String, String>

internal class UpnpAction(
    val name: String,
    val inputs: List<UpnpArgument> = emptyList(),
    val outputs: List<UpnpArgument> = emptyList(),
)

/** 投屏接收端（MediaRenderer:1）的三个服务。服务说明和回应里参数的顺序都从这里来，两边不会对不上。 */
internal enum class UpnpService(
    serviceName: String,
    val actions: List<UpnpAction>,
    val variables: List<StateVariable>,
) {
    AV_TRANSPORT(
        "AVTransport",
        actions = listOf(
            UpnpAction(
                "SetAVTransportURI",
                listOf(INSTANCE, "CurrentURI" to "AVTransportURI", "CurrentURIMetaData" to "AVTransportURIMetaData"),
            ),
            UpnpAction(
                "SetNextAVTransportURI",
                listOf(INSTANCE, "NextURI" to "NextAVTransportURI", "NextURIMetaData" to "NextAVTransportURIMetaData"),
            ),
            UpnpAction(
                "GetMediaInfo",
                listOf(INSTANCE),
                listOf(
                    "NrTracks" to "NumberOfTracks",
                    "MediaDuration" to "CurrentMediaDuration",
                    "CurrentURI" to "AVTransportURI",
                    "CurrentURIMetaData" to "AVTransportURIMetaData",
                    "NextURI" to "NextAVTransportURI",
                    "NextURIMetaData" to "NextAVTransportURIMetaData",
                    "PlayMedium" to "PlaybackStorageMedium",
                    "RecordMedium" to "RecordStorageMedium",
                    "WriteStatus" to "RecordMediumWriteStatus",
                ),
            ),
            UpnpAction(
                "GetTransportInfo",
                listOf(INSTANCE),
                listOf(
                    "CurrentTransportState" to "TransportState",
                    "CurrentTransportStatus" to "TransportStatus",
                    "CurrentSpeed" to "TransportPlaySpeed",
                ),
            ),
            UpnpAction(
                "GetPositionInfo",
                listOf(INSTANCE),
                listOf(
                    "Track" to "CurrentTrack",
                    "TrackDuration" to "CurrentTrackDuration",
                    "TrackMetaData" to "CurrentTrackMetaData",
                    "TrackURI" to "CurrentTrackURI",
                    "RelTime" to "RelativeTimePosition",
                    "AbsTime" to "AbsoluteTimePosition",
                    "RelCount" to "RelativeCounterPosition",
                    "AbsCount" to "AbsoluteCounterPosition",
                ),
            ),
            UpnpAction(
                "GetDeviceCapabilities",
                listOf(INSTANCE),
                listOf(
                    "PlayMedia" to "PossiblePlaybackStorageMedia",
                    "RecMedia" to "PossibleRecordStorageMedia",
                    "RecQualityModes" to "PossibleRecordQualityModes",
                ),
            ),
            UpnpAction(
                "GetTransportSettings",
                listOf(INSTANCE),
                listOf("PlayMode" to "CurrentPlayMode", "RecQualityMode" to "CurrentRecordQualityMode"),
            ),
            UpnpAction("GetCurrentTransportActions", listOf(INSTANCE), listOf("Actions" to "CurrentTransportActions")),
            UpnpAction("Stop", listOf(INSTANCE)),
            UpnpAction("Play", listOf(INSTANCE, "Speed" to "TransportPlaySpeed")),
            UpnpAction("Pause", listOf(INSTANCE)),
            UpnpAction("Seek", listOf(INSTANCE, "Unit" to "A_ARG_TYPE_SeekMode", "Target" to "A_ARG_TYPE_SeekTarget")),
            UpnpAction("Next", listOf(INSTANCE)),
            UpnpAction("Previous", listOf(INSTANCE)),
        ),
        variables = listOf(
            StateVariable("LastChange", events = true),
            StateVariable("TransportState", allowed = TransportState.entries.map { it.name }),
            StateVariable("TransportStatus", allowed = listOf("OK", "ERROR_OCCURRED")),
            StateVariable("TransportPlaySpeed", allowed = listOf("1")),
            StateVariable("PlaybackStorageMedium"),
            StateVariable("RecordStorageMedium"),
            StateVariable("PossiblePlaybackStorageMedia"),
            StateVariable("PossibleRecordStorageMedia"),
            StateVariable("CurrentPlayMode", allowed = listOf("NORMAL")),
            StateVariable("RecordMediumWriteStatus"),
            StateVariable("CurrentRecordQualityMode"),
            StateVariable("PossibleRecordQualityModes"),
            StateVariable("NumberOfTracks", "ui4", max = 1),
            StateVariable("CurrentTrack", "ui4", max = 1),
            StateVariable("CurrentTrackDuration"),
            StateVariable("CurrentMediaDuration"),
            StateVariable("CurrentTrackMetaData"),
            StateVariable("CurrentTrackURI"),
            StateVariable("AVTransportURI"),
            StateVariable("AVTransportURIMetaData"),
            StateVariable("NextAVTransportURI"),
            StateVariable("NextAVTransportURIMetaData"),
            StateVariable("RelativeTimePosition"),
            StateVariable("AbsoluteTimePosition"),
            StateVariable("RelativeCounterPosition", "i4"),
            StateVariable("AbsoluteCounterPosition", "i4"),
            StateVariable("CurrentTransportActions"),
            StateVariable("A_ARG_TYPE_SeekMode", allowed = listOf("TRACK_NR", "REL_TIME", "ABS_TIME")),
            StateVariable("A_ARG_TYPE_SeekTarget"),
            StateVariable("A_ARG_TYPE_InstanceID", "ui4"),
        ),
    ),

    RENDERING_CONTROL(
        "RenderingControl",
        actions = listOf(
            UpnpAction("ListPresets", listOf(INSTANCE), listOf("CurrentPresetNameList" to "PresetNameList")),
            UpnpAction("SelectPreset", listOf(INSTANCE, "PresetName" to "A_ARG_TYPE_PresetName")),
            UpnpAction("GetMute", listOf(INSTANCE, CHANNEL), listOf("CurrentMute" to "Mute")),
            UpnpAction("SetMute", listOf(INSTANCE, CHANNEL, "DesiredMute" to "Mute")),
            UpnpAction("GetVolume", listOf(INSTANCE, CHANNEL), listOf("CurrentVolume" to "Volume")),
            UpnpAction("SetVolume", listOf(INSTANCE, CHANNEL, "DesiredVolume" to "Volume")),
        ),
        variables = listOf(
            StateVariable("LastChange", events = true),
            StateVariable("PresetNameList"),
            StateVariable("Mute", "boolean"),
            StateVariable("Volume", "ui2", max = MAX_VOLUME),
            StateVariable("A_ARG_TYPE_Channel", allowed = listOf("Master")),
            StateVariable("A_ARG_TYPE_InstanceID", "ui4"),
            StateVariable("A_ARG_TYPE_PresetName", allowed = listOf(FACTORY_DEFAULTS)),
        ),
    ),

    CONNECTION_MANAGER(
        "ConnectionManager",
        actions = listOf(
            UpnpAction(
                "GetProtocolInfo",
                outputs = listOf("Source" to "SourceProtocolInfo", "Sink" to "SinkProtocolInfo"),
            ),
            UpnpAction("GetCurrentConnectionIDs", outputs = listOf("ConnectionIDs" to "CurrentConnectionIDs")),
            UpnpAction(
                "GetCurrentConnectionInfo",
                listOf("ConnectionID" to "A_ARG_TYPE_ConnectionID"),
                listOf(
                    "RcsID" to "A_ARG_TYPE_RcsID",
                    "AVTransportID" to "A_ARG_TYPE_AVTransportID",
                    "ProtocolInfo" to "A_ARG_TYPE_ProtocolInfo",
                    "PeerConnectionManager" to "A_ARG_TYPE_ConnectionManager",
                    "PeerConnectionID" to "A_ARG_TYPE_ConnectionID",
                    "Direction" to "A_ARG_TYPE_Direction",
                    "Status" to "A_ARG_TYPE_ConnectionStatus",
                ),
            ),
        ),
        variables = listOf(
            StateVariable("SourceProtocolInfo", events = true),
            StateVariable("SinkProtocolInfo", events = true),
            StateVariable("CurrentConnectionIDs", events = true),
            StateVariable(
                "A_ARG_TYPE_ConnectionStatus",
                allowed = listOf(
                    "OK",
                    "ContentFormatMismatch",
                    "InsufficientBandwidth",
                    "UnreliableChannel",
                    "Unknown",
                ),
            ),
            StateVariable("A_ARG_TYPE_ConnectionManager"),
            StateVariable("A_ARG_TYPE_Direction", allowed = listOf("Input", "Output")),
            StateVariable("A_ARG_TYPE_ProtocolInfo"),
            StateVariable("A_ARG_TYPE_ConnectionID", "i4"),
            StateVariable("A_ARG_TYPE_AVTransportID", "i4"),
            StateVariable("A_ARG_TYPE_RcsID", "i4"),
        ),
    ),
    ;

    val type: String = "urn:schemas-upnp-org:service:$serviceName:1"
    val id: String = "urn:upnp-org:serviceId:$serviceName"
    val descriptionPath: String = "/$serviceName/scpd.xml"
    val controlPath: String = "/$serviceName/control"
    val eventPath: String = "/$serviceName/event"

    /** 动作名不分大小写。 */
    fun action(name: String): UpnpAction? = actions.firstOrNull { it.name.equals(name, ignoreCase = true) }

    /** 服务说明（SCPD）。 */
    fun description(): String = buildString {
        append(XML_DECLARATION)
        append(
            "<scpd xmlns=\"urn:schemas-upnp-org:service-1-0\"><specVersion><major>1</major><minor>0</minor>" +
                "</specVersion><actionList>",
        )
        actions.forEach { action ->
            append("<action><name>").append(action.name).append("</name>")
            if (action.inputs.isNotEmpty() || action.outputs.isNotEmpty()) {
                append("<argumentList>")
                action.inputs.forEach { appendArgument(it, "in") }
                action.outputs.forEach { appendArgument(it, "out") }
                append("</argumentList>")
            }
            append("</action>")
        }
        append("</actionList><serviceStateTable>")
        variables.forEach { variable ->
            append("<stateVariable sendEvents=\"").append(if (variable.events) "yes" else "no").append("\"><name>")
            append(variable.name).append("</name><dataType>").append(variable.type).append("</dataType>")
            if (variable.allowed.isNotEmpty()) {
                append("<allowedValueList>")
                variable.allowed.forEach { append("<allowedValue>").append(it).append("</allowedValue>") }
                append("</allowedValueList>")
            }
            variable.max?.let {
                append("<allowedValueRange><minimum>0</minimum><maximum>").append(it)
                append("</maximum><step>1</step></allowedValueRange>")
            }
            append("</stateVariable>")
        }
        append("</serviceStateTable></scpd>")
    }

    private fun StringBuilder.appendArgument(argument: UpnpArgument, direction: String) {
        append("<argument><name>").append(argument.first).append("</name><direction>").append(direction)
        append("</direction><relatedStateVariable>").append(argument.second).append(
            "</relatedStateVariable></argument>",
        )
    }
}

internal const val XML_DECLARATION = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
internal const val MAX_VOLUME = 100
internal const val FACTORY_DEFAULTS = "FactoryDefaults"

private val INSTANCE: UpnpArgument = "InstanceID" to "A_ARG_TYPE_InstanceID"
private val CHANNEL: UpnpArgument = "Channel" to "A_ARG_TYPE_Channel"

/**
 * 这台电视在局域网里的身份。[uuid] 一直不变，手机靠它认出是同一台；[name] 是手机上显示的名字。
 */
internal class RendererDevice(val uuid: String, name: String, val version: String, val osVersion: String) {

    /** 规范要求短于 64 个字符。 */
    val name: String = name.take(MAX_NAME_LENGTH).trimEnd { it.isHighSurrogate() }

    /** `SERVER` 头。 */
    val product: String = "Android/${osVersion.headerSafe()} UPnP/1.0 Koi/${version.headerSafe()}"

    /** 设备说明，手机按 SSDP 里的地址来取。 */
    fun description(): String = buildString {
        append(XML_DECLARATION)
        append(
            "<root xmlns=\"urn:schemas-upnp-org:device-1-0\"><specVersion><major>1</major><minor>0</minor>" +
                "</specVersion><device>",
        )
        append("<deviceType>").append(DEVICE_TYPE).append("</deviceType>")
        append("<friendlyName>").append(xmlEscape(name)).append("</friendlyName>")
        append(
            "<manufacturer>Koi</manufacturer><modelDescription>Koi for Android TV</modelDescription><modelName>" +
                "Koi</modelName>",
        )
        append("<modelNumber>").append(xmlEscape(version)).append("</modelNumber>")
        append("<UDN>uuid:").append(uuid).append("</UDN>")
        append("<dlna:X_DLNADOC xmlns:dlna=\"urn:schemas-dlna-org:device-1-0\">DMR-1.50</dlna:X_DLNADOC><serviceList>")
        UpnpService.entries.forEach { service ->
            append("<service><serviceType>").append(service.type).append("</serviceType><serviceId>").append(service.id)
            append("</serviceId><SCPDURL>")
                .append(service.descriptionPath)
                .append("</SCPDURL><controlURL>")
                .append(service.controlPath)
            append("</controlURL><eventSubURL>").append(service.eventPath).append("</eventSubURL></service>")
        }
        append("</serviceList></device></root>")
    }

    private fun String.headerSafe(): String =
        filter { (it.isLetterOrDigit() && it.code < 0x80) || it in ".-_" }.ifEmpty { "0" }

    companion object {
        const val DEVICE_TYPE = "urn:schemas-upnp-org:device:MediaRenderer:1"
        const val DESCRIPTION_PATH = "/description.xml"
        private const val MAX_NAME_LENGTH = 63
    }
}
