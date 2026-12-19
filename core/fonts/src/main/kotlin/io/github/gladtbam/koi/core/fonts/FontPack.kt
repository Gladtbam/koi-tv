package io.github.gladtbam.koi.core.fonts

/**
 * 可以下载的字幕字体包：每个是 Noto CJK 官方仓库里一个固定版本的字体文件，原样下载，按 [sha256] 核对。
 * 下载后放在 [FontDirs.packs]，字幕缺字体时 libass 就能用上。
 *
 * 都是 SIL Open Font License 1.1 的字体，许可证见 https://github.com/notofonts/noto-cjk/blob/main/LICENSE 。
 */
enum class FontPack(
    val fileName: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
) {
    /**
     * 黑体粗体。和内置的常规字重是同一个字体名，字幕要粗体时就用它，不用把常规字重加粗来模拟。
     * 来自 notofonts/noto-cjk 的 Sans2.004 版本。
     */
    SANS_BOLD(
        fileName = "NotoSansCJK-Bold.ttc",
        url = "https://raw.githubusercontent.com/notofonts/noto-cjk/Sans2.004/Sans/OTC/NotoSansCJK-Bold.ttc",
        sizeBytes = 20_050_760,
        sha256 = "faa5f3656a78b2e2d450d27fe8382c778bc2b6bb5ea29c986664a6a435056ceb",
    ),

    /** 宋体、明朝体（Noto Serif CJK 常规字重），来自 notofonts/noto-cjk 的 Serif2.003 版本。 */
    SERIF(
        fileName = "NotoSerifCJK-Regular.ttc",
        url = "https://raw.githubusercontent.com/notofonts/noto-cjk/Serif2.003/Serif/OTC/NotoSerifCJK-Regular.ttc",
        sizeBytes = 26_411_360,
        sha256 = "5d9c31a059600193c9d7968a998bde886ccdc77e934006ad243b41794c496a7d",
    ),
}
