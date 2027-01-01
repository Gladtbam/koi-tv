package io.github.gladtbam.koi.core.data.boot

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.SystemClock
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.data.registeredWith
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 电视刚开机时 Wi-Fi 常常还没连上：等到有网络再去连服务器，免得一打开就停在“连不上服务器”。
 *
 * 只在开机后的几分钟里等，而且最多等 [MAX_WAIT]：有的盒子不向应用报告网络，不能每次打开都等。
 */
@Singleton
class NetworkAfterBoot internal constructor(private val available: Flow<Unit>, private val elapsedMillis: () -> Long) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(networkAvailable(context), SystemClock::elapsedRealtime)

    suspend fun await() {
        if (elapsedMillis() >= JUST_BOOTED.inWholeMilliseconds) return
        withTimeoutOrNull(MAX_WAIT) { available.first() }
    }

    internal companion object {
        val JUST_BOOTED = 3.minutes
        val MAX_WAIT = 20.seconds
    }
}

/** 有默认网络时发出，已经有的马上发出。系统不让登记时也马上发出，不白等。 */
private fun networkAvailable(context: Context): Flow<Unit> = callbackFlow {
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            trySend(Unit)
        }
    }
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val registered = registeredWith { connectivity.registerDefaultNetworkCallback(callback) }
    if (!registered) trySend(Unit)
    awaitClose { if (registered) connectivity.unregisterNetworkCallback(callback) }
}
