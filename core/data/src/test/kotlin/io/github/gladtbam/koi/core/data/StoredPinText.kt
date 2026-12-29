package io.github.gladtbam.koi.core.data

/** 去掉 [text] 里 PIN 的盐和哈希：它们是随机的十六进制，偶尔正好含有要找的那几个数字。 */
internal fun withoutHashes(text: String): String = text.replace(Regex("[0-9a-f]{32,}"), "")
