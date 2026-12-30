package io.github.gladtbam.koi.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerErrorTest {

    @Test
    fun `没连上的几种原因，都是一时的问题`() {
        val unreachable = ServerError.entries.filter { it.isUnreachable }
        assertEquals(
            listOf(
                ServerError.UNREACHABLE,
                ServerError.HOST_NOT_FOUND,
                ServerError.CONNECTION_REFUSED,
                ServerError.NO_RESPONSE,
                ServerError.PROXY_FAILED,
                ServerError.SERVER_DOWN,
            ),
            unreachable,
        )
        assertTrue(unreachable.all { it.isTemporary })
        assertEquals(
            listOf(ServerError.NOT_A_SERVER, ServerError.UNKNOWN),
            ServerError.entries.filter { it.isTemporary && !it.isUnreachable },
        )
    }

    @Test
    fun `几个地址都不行时，挑最能说明问题的`() {
        fun best(vararg errors: ServerError) = ServerError.mostUseful(errors.toList())
        assertEquals(
            ServerError.UNSUPPORTED_VERSION,
            best(ServerError.NO_RESPONSE, ServerError.NOT_A_SERVER, ServerError.UNSUPPORTED_VERSION),
        )
        assertEquals(ServerError.CONNECTION_REFUSED, best(ServerError.NO_RESPONSE, ServerError.CONNECTION_REFUSED))
        assertEquals(ServerError.SERVER_DOWN, best(ServerError.CONNECTION_REFUSED, ServerError.SERVER_DOWN))
        assertEquals(ServerError.SERVER_DOWN, best(ServerError.SECURE_CONNECTION_FAILED, ServerError.SERVER_DOWN))
        assertEquals(ServerError.UNREACHABLE, best())
        // 每种连不上的原因都排进去了，不会被忘掉
        for (error in ServerError.entries.filter { it.isUnreachable }) assertEquals(error, best(error))
    }
}
