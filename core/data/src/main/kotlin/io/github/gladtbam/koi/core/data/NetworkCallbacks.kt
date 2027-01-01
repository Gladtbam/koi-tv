package io.github.gladtbam.koi.core.data

import android.util.Log

/**
 * 向系统登记网络通知。个别电视的系统不让登记（SecurityException、IllegalArgumentException），
 * 这时返回 false，当作没有通知，不能让 Koi 因此退出。
 */
internal fun registeredWith(register: () -> Unit): Boolean = try {
    register()
    true
} catch (e: RuntimeException) {
    Log.w("NetworkCallbacks", "系统不让登记网络通知：${e.javaClass.simpleName}")
    false
}
