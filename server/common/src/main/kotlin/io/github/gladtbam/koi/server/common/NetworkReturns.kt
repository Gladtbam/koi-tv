package io.github.gladtbam.koi.server.common

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.util.Log
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** 电视的网络什么时候恢复。 */
fun interface NetworkReturns {
    /** 断开后又连上，或者换了一个网络（比如拔掉网线改用 Wi-Fi）时发一个。开始收集时已经有的不算。 */
    fun returns(): Flow<Unit>
}

/** 按系统报告的默认网络。有的盒子不向应用报告，或者不让登记，这时一个也不发。 */
class SystemNetworkReturns(private val context: Context) : NetworkReturns {
    override fun returns(): Flow<Unit> = callbackFlow {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        var current = connectivity.activeNetwork
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // 登记时已经有网络的，系统也会马上报一次
                if (network != current) trySend(Unit)
                current = network
            }

            override fun onLost(network: Network) {
                current = null
            }
        }
        val registered = try {
            connectivity.registerDefaultNetworkCallback(callback)
            true
        } catch (e: RuntimeException) {
            // 个别电视的系统会抛 SecurityException 或 IllegalArgumentException
            Log.w(TAG, "系统不让登记网络通知：${e.javaClass.simpleName}")
            false
        }
        awaitClose { if (registered) connectivity.unregisterNetworkCallback(callback) }
    }

    private companion object {
        const val TAG = "NetworkReturns"
    }
}
