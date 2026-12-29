package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.flow.Flow

/** 保存登录会话，应用重启后不用重新登录。可以保存多个账号，同一时间只用其中一个。 */
interface SessionRepository {

    /** 当前使用的会话；没有登录时为 null。 */
    val activeSession: Flow<Session?>

    /** 保存的所有会话，按用户排的顺序（[move]），新登录的在最后。 */
    val sessions: Flow<List<Session>>

    /**
     * 保存会话并设为当前会话。同一服务器上同一用户的旧会话会被替换；
     * 新会话还不知道转码权限和头像时沿用旧会话记下的，用户起的名字和排的位置也不变。
     */
    suspend fun setActive(session: Session)

    /** 修改会话 [key] 里记下的账号信息，不改当前会话；没有这个会话时什么也不做。 */
    suspend fun update(key: String, transform: (Session) -> Session)

    /** 把会话 [key] 往前（[offset] 是负数）或者往后移几位，到头为止；没有这个会话时什么也不做。 */
    suspend fun move(key: String, offset: Int)

    /** 改用已保存的会话 [key]；没有这个会话时什么也不做。 */
    suspend fun switchTo(key: String)

    /**
     * 服务器不认 [session] 的令牌了，删掉它；是当前会话时回到未登录状态。
     *
     * 只删这一个：请求发出后用户可能已经换了账号，不能把换上的账号也登出。这个账号已经重新登录、换了令牌的也不删，
     * 旧令牌的请求可能很晚才有回应。
     */
    suspend fun expire(session: Session)

    /**
     * 删除会话 [key]。删的是当前会话时改用 [next]，[next] 为 null 或不存在时回到未登录状态。
     * 删除和切换一次写完，中间不会出现短暂的未登录状态。
     */
    suspend fun remove(key: String, next: String? = null)
}
