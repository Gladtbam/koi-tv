package io.github.gladtbam.koi.player.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.io.File

/** 视频缓冲放在 U 盘、存储卡上的几次播放开着盘上的文件时，拔盘不让系统马上结束 Koi，见 koi_storage_signal.c。 */
internal object EjectSignal {
    private var users = 0

    private val loaded = try {
        System.loadLibrary("koiass")
        true
    } catch (e: UnsatisfiedLinkError) {
        Log.w("EjectSignal", "cannot load koiass", e)
        false
    }

    /** 打开盘上的文件之前调用，关掉以后要 [release]。挡不住时返回 false：这时不要用这个盘。 */
    @Synchronized
    fun hold(): Boolean {
        if (!loaded) return false
        if (users++ == 0) nativeIgnore(true)
        return true
    }

    @Synchronized
    fun release() {
        if (--users == 0) nativeIgnore(false)
    }

    private external fun nativeIgnore(ignore: Boolean)
}

/**
 * 开着 [directory] 所在的 U 盘、存储卡上的文件时用：拔盘时叫 [onEject] 马上关掉文件，在关好之前不让系统结束 Koi。
 * 用完先 [stop]，文件都关好以后再 [filesClosed]。
 */
internal class EjectWatch private constructor(
    private val context: Context,
    private val directory: File,
    /** 在主线程上调用。 */
    private val onEject: () -> Unit,
) {
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.data?.path?.let(directory::startsWith) == true) onEject()
        }
    }

    fun stop() = context.unregisterReceiver(receiver)

    fun filesClosed() = EjectSignal.release()

    companion object {
        /** 打开文件之前调用，正好在中间拔掉时也要知道。挡不住系统的信号时返回 null：这时不要用这个盘。 */
        fun start(context: Context, directory: File, onEject: () -> Unit): EjectWatch? {
            if (!EjectSignal.hold()) return null
            return EjectWatch(context, directory, onEject).also {
                context.listen(it.receiver, Intent.ACTION_MEDIA_EJECT, Intent.ACTION_MEDIA_BAD_REMOVAL)
            }
        }
    }
}
