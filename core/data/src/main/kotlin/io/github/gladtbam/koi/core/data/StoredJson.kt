package io.github.gladtbam.koi.core.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

/**
 * 读写本机设置文件用的 JSON。
 *
 * 新版本加的字段旧版本不认识，忽略；某个值读不懂（比如以后删掉或改名了某个选项）时用这个字段的默认值。
 * 不能让整个文件读失败：读失败时整个文件会被换成默认值，等于丢掉所有设置、登出所有账号。
 */
internal val StoredJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

/**
 * 用 [StoredJson] 读写一个设置文件。读不懂时抛 [CorruptionException]，由 DataStore 换成默认值。
 *
 * @param what 这个文件存的是什么，用在出错信息里。
 */
internal class StoredJsonSerializer<T>(
    private val serializer: KSerializer<T>,
    override val defaultValue: T,
    private val what: String,
) : Serializer<T> {

    override suspend fun readFrom(input: InputStream): T = try {
        StoredJson.decodeFromString(serializer, input.readBytes().decodeToString())
    } catch (e: SerializationException) {
        throw CorruptionException("无法解析保存的$what", e)
    } catch (e: IllegalArgumentException) {
        throw CorruptionException("无法解析保存的$what", e)
    }

    override suspend fun writeTo(t: T, output: OutputStream) {
        output.write(StoredJson.encodeToString(serializer, t).encodeToByteArray())
    }
}
