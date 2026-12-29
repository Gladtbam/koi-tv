package io.github.gladtbam.koi.core.data.dlna

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 电视的音量，0 到 [MAX_VOLUME]。 */
internal interface RendererVolume {
    var volume: Int
    var muted: Boolean
}

/** 执行手机的调用：把 [UpnpService] 里声明的动作对应到 [renderer] 和 [volume] 上。 */
internal class RendererControl(private val renderer: CastRenderer, private val volume: RendererVolume) {

    private val _volumeChanges = MutableStateFlow(0)

    /** 手机每改一次音量加一。 */
    val volumeChanges: StateFlow<Int> = _volumeChanges.asStateFlow()

    /** 返回各个输出参数的值；做不到时抛出 [UpnpException]。 */
    fun perform(service: UpnpService, action: UpnpAction, call: SoapCall): Map<String, String> = when (service) {
        UpnpService.AV_TRANSPORT -> transport(action.name, call)
        UpnpService.RENDERING_CONTROL -> rendering(action.name, call)
        UpnpService.CONNECTION_MANAGER -> connection(action.name, call)
    }

    private fun transport(action: String, call: SoapCall): Map<String, String> {
        call.requireInstance(UpnpException.INVALID_INSTANCE)
        when (action) {
            "SetAVTransportURI" -> {
                val url = call["CurrentURI"] ?: throw UpnpException(UpnpException.INVALID_ARGS)
                if (url.isBlank()) {
                    renderer.clear()
                } else {
                    renderer.setMedia(media(url, call["CurrentURIMetaData"].orEmpty()))
                }
            }
            "SetNextAVTransportURI" -> {
                val url = call["NextURI"] ?: throw UpnpException(UpnpException.INVALID_ARGS)
                renderer.setNext(if (url.isBlank()) null else media(url, call["NextURIMetaData"].orEmpty()))
            }
            "Play" -> {
                if (call["Speed"].orEmpty().trim() !in NORMAL_SPEEDS) {
                    throw UpnpException(UpnpException.PLAY_SPEED_NOT_SUPPORTED)
                }
                renderer.play()
            }
            "Pause" -> renderer.pause()
            "Stop" -> renderer.stop()
            "Seek" -> seek(call)
            "Next" -> renderer.next()
            // 只有一个视频，没有上一个
            "Previous" -> throw UpnpException(UpnpException.ILLEGAL_SEEK_TARGET)
            "GetTransportInfo" -> renderer.status.value.let { status ->
                return mapOf(
                    "CurrentTransportState" to status.state.name,
                    "CurrentTransportStatus" to status.transportStatus,
                    "CurrentSpeed" to "1",
                )
            }
            "GetPositionInfo" -> return positionInfo()
            "GetMediaInfo" -> return mediaInfo()
            "GetDeviceCapabilities" -> return mapOf(
                "PlayMedia" to NETWORK_MEDIUM,
                "RecMedia" to NOT_IMPLEMENTED,
                "RecQualityModes" to NOT_IMPLEMENTED,
            )
            "GetTransportSettings" -> return mapOf("PlayMode" to "NORMAL", "RecQualityMode" to NOT_IMPLEMENTED)
            "GetCurrentTransportActions" -> return mapOf("Actions" to renderer.status.value.transportActions)
            else -> throw UpnpException(UpnpException.INVALID_ACTION)
        }
        return emptyMap()
    }

    private fun media(rawUrl: String, rawMetadata: String): CastMedia {
        val url = CastUrl.normalize(rawUrl) ?: throw UpnpException(UpnpException.RESOURCE_NOT_FOUND)
        val metadata = rawMetadata.takeIf { it.length <= MAX_METADATA_LENGTH && it.trim() != NOT_IMPLEMENTED }.orEmpty()
        val description = DidlLite.parse(metadata, rawUrl)
        if (description.isImage) throw UpnpException(UpnpException.ILLEGAL_MIME_TYPE)
        return CastMedia(
            url = url,
            title = description.title,
            mimeType = description.mimeType,
            durationMillis = description.durationMillis,
            originalUrl = rawUrl.trim(),
            metadata = metadata,
        )
    }

    private fun seek(call: SoapCall) {
        val target = call["Target"] ?: throw UpnpException(UpnpException.INVALID_ARGS)
        when (call["Unit"].orEmpty().trim().uppercase()) {
            // 只有一个视频，两种算法是一样的
            "REL_TIME", "ABS_TIME" ->
                renderer.seek(UpnpTime.parse(target) ?: throw UpnpException(UpnpException.ILLEGAL_SEEK_TARGET))
            "TRACK_NR" -> if (target.trim() == "1") {
                renderer.seek(0)
            } else {
                throw UpnpException(UpnpException.ILLEGAL_SEEK_TARGET)
            }
            else -> throw UpnpException(UpnpException.SEEK_MODE_NOT_SUPPORTED)
        }
    }

    private fun positionInfo(): Map<String, String> {
        val status = renderer.status.value
        val position = UpnpTime.format(renderer.positionMillis())
        return mapOf(
            "Track" to status.trackCount,
            "TrackDuration" to UpnpTime.format(status.durationMillis),
            "TrackMetaData" to status.media?.metadata.orEmpty(),
            "TrackURI" to status.media?.originalUrl.orEmpty(),
            "RelTime" to position,
            "AbsTime" to position,
            "RelCount" to NO_COUNTER,
            "AbsCount" to NO_COUNTER,
        )
    }

    private fun mediaInfo(): Map<String, String> {
        val status = renderer.status.value
        return mapOf(
            "NrTracks" to status.trackCount,
            "MediaDuration" to UpnpTime.format(status.durationMillis),
            "CurrentURI" to status.media?.originalUrl.orEmpty(),
            "CurrentURIMetaData" to status.media?.metadata.orEmpty(),
            "NextURI" to status.next?.originalUrl.orEmpty(),
            "NextURIMetaData" to status.next?.metadata.orEmpty(),
            "PlayMedium" to if (status.media == null) "NONE" else NETWORK_MEDIUM,
            "RecordMedium" to NOT_IMPLEMENTED,
            "WriteStatus" to NOT_IMPLEMENTED,
        )
    }

    private fun rendering(action: String, call: SoapCall): Map<String, String> {
        call.requireInstance(UpnpException.INVALID_RENDERING_INSTANCE)
        when (action) {
            "ListPresets" -> return mapOf("CurrentPresetNameList" to FACTORY_DEFAULTS)
            // 唯一的预设就是不改
            "SelectPreset" -> if (call["PresetName"]?.trim() != FACTORY_DEFAULTS) {
                throw UpnpException(UpnpException.INVALID_PRESET)
            }
            "GetVolume" -> return mapOf("CurrentVolume" to volume.volume.toString())
            "GetMute" -> return mapOf("CurrentMute" to if (volume.muted) "1" else "0")
            "SetVolume" -> {
                val wanted = call["DesiredVolume"]?.trim()?.toIntOrNull()
                    ?: throw UpnpException(UpnpException.INVALID_ARGS)
                volume.volume = wanted.coerceIn(0, MAX_VOLUME)
                _volumeChanges.value++
            }
            "SetMute" -> {
                volume.muted = when (call["DesiredMute"]?.trim()?.lowercase()) {
                    "1", "true", "yes" -> true
                    "0", "false", "no" -> false
                    else -> throw UpnpException(UpnpException.INVALID_ARGS)
                }
                _volumeChanges.value++
            }
            else -> throw UpnpException(UpnpException.INVALID_ACTION)
        }
        return emptyMap()
    }

    private fun connection(action: String, call: SoapCall): Map<String, String> = when (action) {
        "GetProtocolInfo" -> mapOf("Source" to "", "Sink" to SINK_PROTOCOLS)
        "GetCurrentConnectionIDs" -> mapOf("ConnectionIDs" to "0")
        "GetCurrentConnectionInfo" -> {
            if (call["ConnectionID"].orEmpty().trim() !in DEFAULT_INSTANCES) {
                throw UpnpException(UpnpException.INVALID_CONNECTION)
            }
            mapOf(
                "RcsID" to "0",
                "AVTransportID" to "0",
                "ProtocolInfo" to "",
                "PeerConnectionManager" to "",
                "PeerConnectionID" to "-1",
                "Direction" to "Input",
                "Status" to "OK",
            )
        }
        else -> throw UpnpException(UpnpException.INVALID_ACTION)
    }

    /** 只有 0 号实例；没写的当作 0。 */
    private fun SoapCall.requireInstance(error: Int) {
        if (this["InstanceID"].orEmpty().trim() !in DEFAULT_INSTANCES) throw UpnpException(error)
    }

    // ---- 事件 ----

    /** [service] 现在的状态，写成事件里的各个变量。 */
    fun events(service: UpnpService): Map<String, String> = when (service) {
        UpnpService.AV_TRANSPORT -> mapOf("LastChange" to transportChange())
        UpnpService.RENDERING_CONTROL -> mapOf("LastChange" to renderingChange())
        UpnpService.CONNECTION_MANAGER -> mapOf(
            "SourceProtocolInfo" to "",
            "SinkProtocolInfo" to SINK_PROTOCOLS,
            "CurrentConnectionIDs" to "0",
        )
    }

    private fun transportChange(): String {
        val status = renderer.status.value
        val url = status.media?.originalUrl.orEmpty()
        val metadata = status.media?.metadata.orEmpty()
        val duration = UpnpTime.format(status.durationMillis)
        val values = listOf(
            "TransportState" to status.state.name,
            "TransportStatus" to status.transportStatus,
            "TransportPlaySpeed" to "1",
            "CurrentTransportActions" to status.transportActions,
            "CurrentPlayMode" to "NORMAL",
            "NumberOfTracks" to status.trackCount,
            "CurrentTrack" to status.trackCount,
            "CurrentTrackDuration" to duration,
            "CurrentMediaDuration" to duration,
            "AVTransportURI" to url,
            "AVTransportURIMetaData" to metadata,
            "CurrentTrackURI" to url,
            "CurrentTrackMetaData" to metadata,
        )
        return lastChange("AVT") { values.forEach { (name, value) -> appendValue(name, value) } }
    }

    private fun renderingChange(): String = lastChange("RCS") {
        appendValue("Volume", volume.volume.toString(), master = true)
        appendValue("Mute", if (volume.muted) "1" else "0", master = true)
    }

    private inline fun lastChange(schema: String, values: StringBuilder.() -> Unit): String = buildString {
        append("<Event xmlns=\"urn:schemas-upnp-org:metadata-1-0/").append(schema).append("/\"><InstanceID val=\"0\">")
        values()
        append("</InstanceID></Event>")
    }

    private fun StringBuilder.appendValue(name: String, value: String, master: Boolean = false) {
        append('<').append(name)
        if (master) append(" channel=\"Master\"")
        append(" val=\"").append(xmlEscape(value)).append("\"/>")
    }

    private val CastStatus.transportStatus: String get() = if (failed) "ERROR_OCCURRED" else "OK"

    private val CastStatus.trackCount: String get() = if (media == null) "0" else "1"

    private val CastStatus.transportActions: String
        get() = when (state) {
            TransportState.NO_MEDIA_PRESENT -> ""
            TransportState.STOPPED -> "Play,Seek"
            TransportState.TRANSITIONING, TransportState.PLAYING -> if (next == null) {
                "Pause,Stop,Seek"
            } else {
                "Pause,Stop,Seek,Next"
            }
            TransportState.PAUSED_PLAYBACK -> if (next == null) "Play,Stop,Seek" else "Play,Stop,Seek,Next"
        }

    private companion object {
        const val NOT_IMPLEMENTED = "NOT_IMPLEMENTED"
        const val NETWORK_MEDIUM = "NETWORK"
        const val MAX_METADATA_LENGTH = 32 * 1024

        /** 不支持按计数定位，规范规定这时写最大的数。 */
        const val NO_COUNTER = "2147483647"
        val DEFAULT_INSTANCES = setOf("", "0")
        val NORMAL_SPEEDS = setOf("", "1", "1.0", "1/1")

        /** 播放器认得的封装格式。没有 WMV、RMVB 和 DASH。 */
        val SINK_PROTOCOLS = listOf(
            "video/mp4", "video/x-m4v", "video/quicktime", "video/3gpp", "video/x-matroska", "video/x-mkv",
            "video/webm",
            "video/mp2t", "video/vnd.dlna.mpeg-tts", "video/mpeg", "video/x-flv", "video/flv", "video/avi",
            "video/x-msvideo",
            "application/vnd.apple.mpegurl", "application/x-mpegURL",
        ).joinToString(",") { "http-get:*:$it:*" }
    }
}
