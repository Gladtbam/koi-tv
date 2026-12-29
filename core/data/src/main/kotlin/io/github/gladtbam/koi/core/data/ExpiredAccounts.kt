package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.ServerInfo
import io.github.gladtbam.koi.core.model.Session

/** 保存着的服务器：有账号的，以及令牌失效后还没重新登录的。同一台服务器可能有几份，每个账号一份。 */
internal fun StoredSessions.knownServers(): List<ServerInfo> = sessions.map { it.server } + expiredServers.values

/**
 * 服务器不认 [session] 的令牌了，删掉这个账号；令牌已经换过的不删，见 [SessionRepository.expire]。
 *
 * 多半会马上重新登录，所以给它起的名字、服务器的请求头和代理都留着；它是这台服务器上最后一个账号时，
 * 服务器的几个地址、MAC 地址和多连接加载等设置也留着，见 [withKnownSettings]。设置锁不解开。
 */
internal fun StoredSessions.expire(session: Session): StoredSessions {
    val saved = sessions.firstOrNull { it.key == session.key }
    if (saved == null || saved.accessToken != session.accessToken) return this
    val remaining = sessions - saved
    val name = saved.nickname
    return copy(
        sessions = remaining,
        activeKey = activeKey.takeIf { it != saved.key },
        pins = pins - saved.key,
        expiredNames = if (name == null) expiredNames else expiredNames + (saved.key to name),
        expiredServers = if (remaining.any { it.server.id == saved.server.id }) {
            expiredServers
        } else {
            expiredServers + (saved.server.id to saved.server)
        },
        addressSpeeds = addressSpeeds.forServers(remaining),
    )
}
