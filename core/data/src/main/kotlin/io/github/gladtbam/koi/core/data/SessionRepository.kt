package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.PlaybackPermissions
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.flow.Flow

/** 保存登录会话，应用重启后不用重新登录。可以保存多个账号，同一时间只用其中一个。 */
interface SessionRepository {

    /** 当前使用的会话；没有登录时为 null。 */
    val activeSession: Flow<Session?>

    /** 保存的所有会话，按登录的先后。 */
    val sessions: Flow<List<Session>>

    /**
     * 保存会话并设为当前会话。同一服务器上同一用户的旧会话会被替换；
     * 新会话还不知道转码权限时沿用旧会话记下的。
     */
    suspend fun setActive(session: Session)

    /** 记下会话 [key] 的账号的转封装、转码权限，不改当前会话；没有这个会话时什么也不做。 */
    suspend fun setPermissions(key: String, permissions: PlaybackPermissions)

    /** 改用已保存的会话 [key]；没有这个会话时什么也不做。 */
    suspend fun switchTo(key: String)

    /**
     * 删除会话 [key]（令牌失效或退出登录时用）；是当前会话时回到未登录状态。
     * 只删这一个：请求发出后用户可能已经换了账号，不能把换上的账号也登出。
     */
    suspend fun expire(key: String)

    /**
     * 删除会话 [key]。删的是当前会话时改用 [next]，[next] 为 null 或不存在时回到未登录状态。
     * 删除和切换一次写完，中间不会出现短暂的未登录状态。
     */
    suspend fun remove(key: String, next: String? = null)
}
