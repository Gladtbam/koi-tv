package io.github.gladtbam.koi.core.data

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.model.EpisodePrint
import io.github.gladtbam.koi.core.model.RepeatedSound
import io.github.gladtbam.koi.core.model.SeriesSounds
import io.github.gladtbam.koi.core.model.Session
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 每部剧里反复出现的声音（片头、片尾）的指纹，见 [SeriesSounds]。播放时自动记下，只存在这台电视上，
 * 退出账号时删掉；丢了也不要紧，再看两集又认得出，所以放在缓存里，系统空间不够时会清掉。
 */
interface SeriesSoundsRepository {
    /** [group] 是记音轨、字幕偏好用的分组，一般一部剧一个。没记过时返回空的；正在 [update] 时等它写完。 */
    suspend fun load(session: Session, group: String): SeriesSounds

    /** 按以前记的算出新的存下。 */
    suspend fun update(session: Session, group: String, transform: suspend (SeriesSounds) -> SeriesSounds)

    /** 退出账号 [accountKey] 时删掉它的。 */
    suspend fun clear(accountKey: String)
}

/** 一部剧一个文件，几十 KB；最多留 [maxFiles] 部，最久没看的先删。文件名是散列，看不出是哪部剧。 */
@Singleton
internal class FileSeriesSoundsRepository(
    private val directory: File,
    private val maxFiles: Int = MAX_FILES,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) : SeriesSoundsRepository {

    @Inject
    constructor(@ApplicationContext context: Context) : this(File(context.cacheDir, "series-sounds"))

    /** 一次只读写一个：上一集播完还在比的时候，下一集要等到结果。 */
    private val lock = Mutex()

    override suspend fun load(session: Session, group: String): SeriesSounds = lock.withLock {
        withContext(dispatcher) { read(file(session, group)) }
    }

    override suspend fun update(session: Session, group: String, transform: suspend (SeriesSounds) -> SeriesSounds) =
        lock.withLock {
            val file = file(session, group)
            val sounds = transform(withContext(dispatcher) { read(file) })
            withContext(dispatcher) { write(file, sounds) }
        }

    override suspend fun clear(accountKey: String) = lock.withLock {
        withContext(dispatcher) { File(directory, hash(accountKey)).deleteRecursively() }
        Unit
    }

    private fun read(file: File): SeriesSounds {
        if (!file.exists()) return SeriesSounds()
        return try {
            DataInputStream(file.inputStream().buffered()).use(::read)
        } catch (e: IOException) {
            Log.w(TAG, "series sounds unreadable", e)
            SeriesSounds()
        }
    }

    private fun write(file: File, sounds: SeriesSounds) {
        val temporary = File(directory, "${file.name}.tmp")
        try {
            file.parentFile?.mkdirs()
            DataOutputStream(temporary.outputStream().buffered()).use { write(it, sounds) }
            if (!temporary.renameTo(file)) throw IOException("rename failed")
            file.setLastModified(now())
            prune()
        } catch (e: IOException) {
            Log.w(TAG, "series sounds not saved", e)
            temporary.delete()
        }
    }

    private fun prune() {
        directory.walk().filter { it.isFile }.sortedByDescending { it.lastModified() }.drop(maxFiles)
            .forEach { it.delete() }
    }

    private fun file(session: Session, group: String) = File(File(directory, hash(session.key)), hash(group))

    private fun write(output: DataOutputStream, sounds: SeriesSounds) {
        output.writeInt(VERSION)
        output.writeInt(sounds.repeated.size)
        for (sound in sounds.repeated) {
            output.writeBoolean(sound.confirmed)
            output.writeFrames(sound.frames)
        }
        for (print in listOf(sounds.opening, sounds.ending)) {
            output.writeUTF(print?.itemId.orEmpty())
            if (print != null) output.writeFrames(print.frames)
        }
    }

    private fun read(input: DataInputStream): SeriesSounds {
        if (input.readInt() != VERSION) return SeriesSounds()
        val count = input.readInt()
        if (count !in 0..MAX_SOUNDS) throw IOException("too many sounds: $count")
        val repeated = List(count) {
            val confirmed = input.readBoolean()
            RepeatedSound(input.readFrames(), confirmed)
        }
        fun print() = input.readUTF().takeIf { it.isNotEmpty() }?.let { EpisodePrint(it, input.readFrames()) }
        return SeriesSounds(repeated, opening = print(), ending = print())
    }

    private fun DataOutputStream.writeFrames(frames: IntArray) {
        writeInt(frames.size)
        frames.forEach(::writeInt)
    }

    private fun DataInputStream.readFrames(): IntArray {
        val size = readInt()
        if (size !in 0..MAX_FRAMES) throw IOException("too many frames: $size")
        return IntArray(size) { readInt() }
    }

    private companion object {
        const val TAG = "SeriesSounds"
        const val VERSION = 1
        const val MAX_FILES = 60

        // 文件坏了时不能照着里面的长度去要内存
        const val MAX_SOUNDS = 64
        const val MAX_FRAMES = 100_000

        fun hash(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(16).joinToString("") {
                "%02x".format(it)
            }
    }
}
