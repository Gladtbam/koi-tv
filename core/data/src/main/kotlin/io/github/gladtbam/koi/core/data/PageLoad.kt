package io.github.gladtbam.koi.core.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 一个页面的读取，同时只做一件：整页重新读（[load]）打断正在做的，后台刷新（[refresh]）等正在做的做完。
 * 在主线程上用。
 */
class PageLoad(private val scope: CoroutineScope) {
    private var job: Job? = null

    /** 正在读的时候又有了变化：这次读到的可能是变化之前的，读完再做一次。 */
    private var pending: (suspend CoroutineScope.() -> Unit)? = null

    val isActive: Boolean get() = job?.isActive == true

    fun load(block: suspend CoroutineScope.() -> Unit) {
        job?.cancel()
        pending = null
        start(block)
    }

    /** 正在读时先记下，读完再做；记了几次也只做一次。 */
    fun refresh(block: suspend CoroutineScope.() -> Unit) {
        if (isActive) pending = block else start(block)
    }

    private fun start(block: suspend CoroutineScope.() -> Unit) {
        // 先记下再开始：主线程上会马上执行到第一个挂起的地方，这中间也算正在读
        val started = scope.launch(start = CoroutineStart.LAZY, block = block)
        job = started
        started.invokeOnCompletion { cause ->
            // 被打断时由打断它的那一次接着做
            if (cause != null) return@invokeOnCompletion
            pending?.let {
                pending = null
                start(it)
            }
        }
        started.start()
    }
}
