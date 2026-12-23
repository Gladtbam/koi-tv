package io.github.gladtbam.koi.feature.login

import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import java.io.IOException

/** 存下会话并进入；电视上存不下时返回 [ServerError.NOT_SAVED]。 */
internal suspend fun AccountGate.trySignIn(session: Session): ServerResult<Unit> = try {
    signIn(session)
    ServerResult.Success(Unit)
} catch (_: IOException) {
    ServerResult.Failure(ServerError.NOT_SAVED)
}
