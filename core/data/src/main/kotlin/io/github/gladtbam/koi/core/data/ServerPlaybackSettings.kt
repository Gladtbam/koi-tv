package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.data.network.findLocalAddress
import io.github.gladtbam.koi.core.model.HdrVideoMode
import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.hasLocalHost
import io.github.gladtbam.koi.core.model.serverUrl
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 播放某台服务器上的影片时用的设置：连的是外网地址时，默认画质换成 [PlaybackSettings.awayQuality]。
 * 和开始播放时的画质有关的都从这里读，不直接读 [PlaybackSettingsRepository]。
 */
@Singleton
class ServerPlaybackSettings(
    private val settings: PlaybackSettingsRepository,
    private val isAway: suspend (ServerInfo) -> Boolean,
) {
    @Inject
    constructor(settings: PlaybackSettingsRepository, routes: ServerRoutes) :
        this(
            settings,
            RecentAnswer { address: String -> findLocalAddress(address, resolve = routes::lookup) }.let { isLocal ->
                { server -> usesOutsideAddress(server, routes, isLocal::of) }
            },
        )

    /** 和用哪个地址没有关系，不用查。 */
    suspend fun hdrVideo(): HdrVideoMode = settings.settings.first().hdrVideo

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

/**
 * [lookUp] 要查 DNS，慢的时候几秒：刚查过的一分钟内照用。开始播放一次要问好几回，同时问的也只查一次，
 * 几回的答案也不会不一样。没查到（null）的当作不是，只记几秒：多半是网络刚好不通，不能一分钟里都当作外网。
 */
internal class RecentAnswer<K : Any>(
    private val time: TimeSource = TimeSource.Monotonic,
    private val lookUp: suspend (K) -> Boolean?,
) {
    private val lock = Mutex()
    private var last: Triple<K, Boolean, TimeMark>? = null

    suspend fun of(key: K): Boolean = lock.withLock {
        val recent = last?.takeIf { (asked, _, until) -> asked == key && until.hasNotPassedNow() }
        if (recent != null) return recent.second
        val found = lookUp(key)
        val validFor = if (found == null) 10.seconds else 1.minutes
        (found == true).also { last = Triple(key, it, time.markNow() + validFor) }
    }
}
