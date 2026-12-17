package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.flow.Flow

/** 保存登录会话，应用重启后不用重新登录。 */
interface SessionRepository {

    /** 当前使用的会话；没有登录时为 null。 */
    val activeSession: Flow<Session?>

    /** 保存会话并设为当前会话。同一服务器上同一用户的旧会话会被替换。 */
    suspend fun setActive(session: Session)

    /** 删除当前会话（退出登录）。 */
    suspend fun clearActive()
}
