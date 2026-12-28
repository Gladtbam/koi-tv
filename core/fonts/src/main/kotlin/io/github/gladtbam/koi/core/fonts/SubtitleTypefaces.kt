package io.github.gladtbam.koi.core.fonts

import android.content.Context
import android.graphics.Typeface
import java.io.File

/** 文字字幕用的字体：设置里选的字体名，对应到内置的、字体包里的、系统自带的或者导入的字体文件。 */
object SubtitleTypefaces {

    /**
     * 读出 [family]（[SubstituteRules.NOTO_SANS_CJK] 等，或者导入的字体名；null 同内置的）。要粗体时，
     * 有真的粗体就用，没有时由系统加粗。找不到、读不了时用内置的。要读文件，在后台线程调用。
     */
    fun load(context: Context, family: String?, bold: Boolean, variant: CjkVariant): Typeface {
        val places = Places(FontDirs.imported(context), FontDirs.packs(context), FontDirs.SYSTEM_DIRS.map(::File))
        val source = places.find(family, bold, variant)
        val opened = source?.let { Typeface.Builder(it.file).setTtcIndex(it.index).build() }
        val typeface = opened ?: BundledFonts.notoSansCjk(context, variant)
        val isBold = opened != null && source.bold
        return if (bold && !isBold) Typeface.create(typeface, Typeface.BOLD) else typeface
    }

    /** 字体文件里的第 [index] 个字形，[bold] 是它本身就是粗体。 */
    internal data class Source(val file: File, val index: Int, val bold: Boolean)

    internal class Places(private val imported: File, private val packs: File, private val system: List<File>) {

        /** 用内置字体时返回 null。 */
        fun find(family: String?, bold: Boolean, variant: CjkVariant): Source? = when (family) {
            null, SubstituteRules.NOTO_SANS_CJK -> if (bold) pack(FontPack.SANS_BOLD)?.let { cjk(it, variant, bold = true) } else null
            SubstituteRules.NOTO_SERIF_CJK -> (pack(FontPack.SERIF) ?: systemSerif())?.let { cjk(it, variant, bold = false) }
            else -> imported(family, bold)
        }

        private fun pack(pack: FontPack): File? = File(packs, pack.fileName).takeIf { it.isFile }

        private fun systemSerif(): File? = system.flatMap { it.listFiles().orEmpty().asList() }
            .filter { it.name.startsWith("NotoSerifCJK", ignoreCase = true) }
            .minByOrNull { !it.name.contains("Regular", ignoreCase = true) }

        /** Noto CJK 的字体集里各地区字形的次序都一样，旧版本没有最后的香港字形。 */
        private fun cjk(file: File, variant: CjkVariant, bold: Boolean): Source? {
            val faces = FontFileInfo.read(file)?.faces ?: return null
            val index = if (variant.faceIndex < faces.size) variant.faceIndex else CjkVariant.TC.faceIndex
            return Source(file, index.coerceAtMost(faces.lastIndex), bold)
        }

        /** 同一个字体名可能有好几个字形、好几个文件：先看粗细对不对，再挑不是斜体的、常规的。 */
        private fun imported(family: String, bold: Boolean): Source? = imported.listFiles().orEmpty().sortedBy { it.name }
            .flatMap { file -> FontFileInfo.read(file)?.faces.orEmpty().mapIndexed { index, face -> Triple(file, index, face) } }
            .filter { (_, _, face) -> face.family.equals(family, ignoreCase = true) }
            .minWithOrNull(compareBy({ it.third.isBold != bold }, { it.third.isItalic }, { !it.third.isRegular }))
            ?.let { (file, index, face) -> Source(file, index, face.isBold) }

        private val FontFace.isBold: Boolean get() = named(BOLD)
        private val FontFace.isItalic: Boolean get() = named(ITALIC)
        private val FontFace.isRegular: Boolean get() = style == null || named(REGULAR)

        private fun FontFace.named(words: List<String>): Boolean = words.any { style.orEmpty().contains(it, ignoreCase = true) }
    }

    private val BOLD = listOf("Bold", "Heavy", "Black", "粗", "ボールド")
    private val ITALIC = listOf("Italic", "Oblique", "斜")
    private val REGULAR = listOf("Regular", "Normal", "常规", "標準", "标准")
}
