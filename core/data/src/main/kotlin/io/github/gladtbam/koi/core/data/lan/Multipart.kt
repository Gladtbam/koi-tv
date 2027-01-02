package io.github.gladtbam.koi.core.data.lan

// 浏览器上传文件用的 multipart/form-data 里，OkHttp 的 MultipartReader 不管的两个头

/** Content-Type 里的分隔符，比如 `multipart/form-data; boundary=----abc`。 */
internal fun multipartBoundary(contentType: String): String? {
    if (!contentType.trim().startsWith("multipart/form-data", ignoreCase = true)) return null
    return contentType.split(';').map { it.trim() }
        .firstOrNull { it.startsWith("boundary=", ignoreCase = true) }
        ?.substringAfter('=')?.trim()?.removeSurrounding("\"")
        ?.takeIf { it.isNotEmpty() && it.length <= MAX_BOUNDARY_CHARS }
}

/**
 * Content-Disposition 里的文件名。浏览器直接写 UTF-8 文件名，引号和换行写成 %22、%0D、%0A；
 * 没有文件名（普通的表单字段）时返回 null。
 */
internal fun uploadedFileName(disposition: String): String? {
    val name =
        quotedFileName(disposition) ?: UNQUOTED_FILE_NAME.find(disposition)?.groupValues?.get(1) ?: return null
    return name.trim()
        .replace("%22", "\"").replace("%0D", "").replace("%0A", "").replace("\\\"", "\"")
        .takeIf { it.isNotEmpty() }
}

/** 引号里的文件名，里面的引号前面有反斜杠。用一个正则写完的话，名字很长时电脑上的 Java（单元测试）会栈溢出。 */
private fun quotedFileName(disposition: String): String? {
    val start = (QUOTED_FILE_NAME.find(disposition) ?: return null).range.last + 1
    var end = start
    while (end < disposition.length && disposition[end] != '"') end += if (disposition[end] == '\\') 2 else 1
    return if (end < disposition.length) disposition.substring(start, end) else null
}

private val QUOTED_FILE_NAME = Regex("""(?:^|;)\s*filename="""", RegexOption.IGNORE_CASE)
private val UNQUOTED_FILE_NAME = Regex("""(?:^|;)\s*filename=([^;]+)""", RegexOption.IGNORE_CASE)

private const val MAX_BOUNDARY_CHARS = 200
