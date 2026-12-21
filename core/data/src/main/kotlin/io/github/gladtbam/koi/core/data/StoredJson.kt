package io.github.gladtbam.koi.core.data

import kotlinx.serialization.json.Json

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
