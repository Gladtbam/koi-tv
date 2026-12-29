package io.github.gladtbam.koi.core.fonts

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import android.os.Build
import java.io.File
import java.io.IOException
import kotlin.math.abs

/** 文字字幕用的字体：设置里选的字体名，对应到内置的、字体包里的、系统自带的或者导入的字体文件。 */
object SubtitleTypefaces {

    /**
     * 读出 [family]（[SubstituteRules.NOTO_SANS_CJK] 等，或者导入的字体名；null 同内置的）。要粗体时，
     * 有真的粗体就用，没有时由系统加粗。找不到、读不了时用内置的。要读文件，在后台线程调用。
     */
    fun load(context: Context, family: String?, bold: Boolean, variant: CjkVariant): Typeface {
        val places = Places(FontDirs.imported(context), FontDirs.packs(context), FontDirs.SYSTEM_DIRS.map(::File))
        val source = places.find(family, bold, variant)
        val opened = source?.let { open(context, it, variant) }
        val typeface = opened ?: BundledFonts.notoSansCjk(context, variant)
        val isBold = opened != null && source.bold
        return if (bold && !isBold) Typeface.create(typeface, Typeface.BOLD) else typeface
    }

    /**
     * 打开 [source]，它没有的字用内置的 Noto Sans CJK，按 [variant] 的字形。读不了时返回 null。
     * Android 8 和 9 只能让系统去找别的字体补，字形按系统语言，有的盒子上没有中日韩的字。
     */
    private fun open(context: Context, source: Source, variant: CjkVariant): Typeface? {
        val variation = source.weight?.let { "'wght' $it" }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return Typeface.Builder(source.file).setTtcIndex(source.index).setFontVariationSettings(variation).build()
        }
        return try {
            val weight = if (source.bold) FontStyle.FONT_WEIGHT_BOLD else FontStyle.FONT_WEIGHT_NORMAL
            // 写明粗细，免得系统按文件里写的又加粗一次
            val font =
                Font.Builder(source.file)
                    .setTtcIndex(source.index)
                    .setFontVariationSettings(variation)
                    .setWeight(weight)
                    .build()
            val bundled =
                Font.Builder(context.assets, BundledFonts.NOTO_SANS_CJK_ASSET).setTtcIndex(variant.faceIndex).build()
            Typeface.CustomFallbackBuilder(FontFamily.Builder(font).build())
                .addCustomFallback(FontFamily.Builder(bundled).build())
                .setSystemFallback("sans-serif")
                .setStyle(FontStyle(weight, FontStyle.FONT_SLANT_UPRIGHT))
                .build()
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            // 系统不认这个字体文件
            null
        }
    }

    /** 字体文件里的第 [index] 个字形，[bold] 是它本身就是粗体。可变字体要调到 [weight] 这么粗。 */
    internal data class Source(val file: File, val index: Int, val bold: Boolean, val weight: Int? = null)

    internal class Places(private val imported: File, private val packs: File, private val system: List<File>) {

        /** 用内置字体时返回 null。 */
        fun find(family: String?, bold: Boolean, variant: CjkVariant): Source? = when (family) {
            null, SubstituteRules.NOTO_SANS_CJK -> if (bold) {
                pack(FontPack.SANS_BOLD)?.let { cjk(it, variant, bold = true) }
            } else {
                null
            }
            SubstituteRules.NOTO_SERIF_CJK -> (pack(FontPack.SERIF) ?: systemSerif())
                ?.let { cjk(it, variant, bold = false) }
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

        /** 同一个字体名可能有好几个字形、好几个文件：先看是不是粗体，再挑不是斜体的、粗细最接近的，一样近时要粗一点的。 */
        private fun imported(family: String, bold: Boolean): Source? {
            val wanted = if (bold) BOLD_WEIGHT else REGULAR_WEIGHT
            return imported.listFiles().orEmpty().sortedBy { it.name }
                .flatMap { file ->
                    FontFileInfo.read(file)?.faces.orEmpty().mapIndexed { index, face -> Triple(file, index, face) }
                }
                .filter { (_, _, face) -> face.family.equals(family, ignoreCase = true) }
                .map { (file, index, face) ->
                    face to Source(
                        file,
                        index,
                        face.weight(wanted) >= MIN_BOLD_WEIGHT,
                        face.weights?.let { face.weight(wanted) },
                    )
                }
                .minWithOrNull(
                    compareBy(
                        { it.second.bold != bold },
                        { it.first.isItalic },
                        { abs(it.first.weight(wanted) - wanted) },
                        { -it.first.weight(wanted) },
                    ),
                )?.second
        }

        /** 有多粗。可变字体调到最接近 [wanted] 的；别的先看名字，名字里看不出来（比如 W6）时看文件里写的。 */
        private fun FontFace.weight(wanted: Int): Int = weights?.let {
            wanted.coerceIn(it)
        } ?: WEIGHTS.firstOrNull { (words) -> named(words) }?.second ?: weight ?: REGULAR_WEIGHT

        private val FontFace.isItalic: Boolean get() = named(ITALIC)

        private fun FontFace.named(words: List<String>): Boolean =
            words.any { style.orEmpty().contains(it, ignoreCase = true) }
    }

    private const val REGULAR_WEIGHT = 400
    private const val BOLD_WEIGHT = 700

    /** 这么粗就算粗体，不用再加粗。 */
    private const val MIN_BOLD_WEIGHT = 600

    /** 名字里有这些词的有多粗。ExtraBold 里也有 Bold，所以长的在前面。 */
    private val WEIGHTS = listOf(
        listOf("ExtraLight", "Extra Light", "UltraLight", "Ultra Light") to 200,
        listOf("SemiLight", "Semi Light", "DemiLight", "Demi Light") to 350,
        listOf("Thin", "Hairline") to 100,
        listOf("Light", "细", "細", "ライト") to 300,
        listOf("ExtraBold", "Extra Bold", "UltraBold", "Ultra Bold") to 800,
        listOf("SemiBold", "Semi Bold", "DemiBold", "Demi Bold") to MIN_BOLD_WEIGHT,
        listOf("Black", "Heavy") to 900,
        listOf("Bold", "粗", "ボールド") to BOLD_WEIGHT,
        listOf("Medium") to 500,
        // 思源黑体里 Normal 比 Regular 细一点
        listOf("Normal") to 390,
        listOf("Regular", "常规", "標準", "标准") to REGULAR_WEIGHT,
    )
    private val ITALIC = listOf("Italic", "Oblique", "斜")
}
