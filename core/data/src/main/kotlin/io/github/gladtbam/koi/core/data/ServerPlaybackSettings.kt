package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.data.network.isLocalAddress
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.hasLocalHost
import io.github.gladtbam.koi.core.model.serverUrl
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/**
 * 播放某台服务器上的影片时用的设置：连的是外网地址时，默认画质换成 [PlaybackSettings.awayQuality]。
 * 和开始播放时的画质有关的都从这里读，不直接读 [PlaybackSettingsRepository]。
 */
class ServerPlaybackSettings(
    private val settings: PlaybackSettingsRepository,
    private val isAway: suspend (ServerInfo) -> Boolean,
) {
    @Inject
    constructor(settings: PlaybackSettingsRepository, routes: ServerRoutes) :
        this(settings, { server -> usesOutsideAddress(server, routes) { isLocalAddress(it) } })

    suspend fun of(session: Session): PlaybackSettings {
        val settings = settings.settings.first()
        val away = settings.awayQuality ?: return settings
        return if (isAway(session.server)) settings.copy(defaultQuality = away) else settings
    }

    internal companion object {
        /**
         * 现在用的是 [server] 的外网地址。走代理的都算；域名要看指到哪里：家里的路由器可能把它指到局域网地址，
         * 查不到时当作外网。
         */
        suspend fun usesOutsideAddress(
            server: ServerInfo,
            routes: ServerRoutes,
            isLocalAddress: suspend (String) -> Boolean,
        ): Boolean {
            val address = server.baseUrl
            if (serverUrl(address)?.let(routes::proxyFor) != null) return true
            return !hasLocalHost(address) && !isLocalAddress(address)
        }
    }
}
