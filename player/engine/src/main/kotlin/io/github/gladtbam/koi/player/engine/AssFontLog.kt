package io.github.gladtbam.koi.player.engine

import android.util.Log
import io.github.gladtbam.koi.core.fonts.FontFace
import io.github.gladtbam.koi.core.fonts.FontFileInfo
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.peerless2012.ass.Ass
import java.io.File

/**
 * 一个字幕里写的字体用了替代字体：片源和系统里都没有，或者只缺一部分字。
 *
 * [substitutes] 是实际用上的替代字体（PostScript 名），[partial] 为 true 时原字体找到了，只是缺的字由替代字体补上。
 * [missingGlyphs] 是哪个字体都没有、显示不出来的字数。
 */
data class FontSubstitution(
    val requested: String,
    val substitutes: List<String>,
    val partial: Boolean,
    val missingGlyphs: Int,
)

/** libkoiass.so：Koi 直接调用 libass 的部分。 */
internal object KoiAssLibrary {
    private const val TAG = "KoiAssLibrary"

    val loaded: Boolean = try {
        System.loadLibrary("koiass")
        true
    } catch (e: UnsatisfiedLinkError) {
        Log.w(TAG, "libkoiass.so 加载失败，播放信息里没有字体替代情况，裁掉画面时字幕位置不准", e)
        false
    }
}

/** libass 的消息回调换成 libkoiass.so 里的，记下选字体的结果。 */
internal object AssMessages {

    /** 返回这次的编号，取消息时用；装不上时返回 0。 */
    fun install(library: Long): Int = if (KoiAssLibrary.loaded) nativeInstall(library) else 0

    /** 取走新记下的消息；[token] 已经不是最近一次的时返回 null。 */
    fun drain(token: Int): List<String>? =
        if (KoiAssLibrary.loaded) nativeDrain(token)?.map { it.decodeToString() } else null

    @JvmStatic
    private external fun nativeInstall(library: Long): Int

    @JvmStatic
    private external fun nativeDrain(token: Int): Array<ByteArray>?
}

/**
 * 一次播放里 libass 选字体的结果。在创建播放器时装上（这时还没有渲染过字幕），之后在主线程上取。
 *
 * libass 的 `ASS_Library` 指针在 libass-android 的 [Ass] 里是私有字段，用反射取；
 * libass-android 自己的混淆规则保留了 [Ass] 的所有成员，Koi 的规则里也写了一遍。
 */
internal class AssFontLog private constructor(private val token: Int, rules: SubstituteRules) {

    private val selections = FontSelectionLog(chosen = (rules.styles.values + rules.fonts.values).toSet())

    /** 还没有记下的消息先取过来再汇总。 */
    fun substitutions(): List<FontSubstitution> {
        AssMessages.drain(token)?.forEach(selections::add)
        return selections.substitutions()
    }

    companion object {
        private const val TAG = "AssFontLog"

        /** 装不上时返回 null，播放信息里说明看不到字体替代情况。 */
        fun install(ass: Ass, rules: SubstituteRules): AssFontLog? = try {
            val field = Ass::class.java.getDeclaredField("nativeAss").apply { isAccessible = true }
            val token = AssMessages.install(field.getLong(ass))
            if (token != 0) AssFontLog(token, rules) else null
        } catch (e: ReflectiveOperationException) {
            Log.w(TAG, "拿不到 libass 的指针", e)
            null
        }
    }
}

/**
 * 解析 libass 选字体的消息（libass/ass_fontselect.c 里 ass_font_select 写的），按字幕里写的字体名汇总：
 *
 * - `fontselect: (字体名, 粗细, 斜体) -> 文件路径或字体名, 序号, PostScript 名`：选到的字体。
 *   缺字时 libass 会为同一个字体名再选一次能显示那个字的字体，所以一个字体名可能对应几个字体。
 * - `fontselect: failed to find any fallback with glyph 0x码位 for font: (字体名, 粗细, 斜体)`：哪个字体都没有这个字。
 *
 * 选到的是 Android 系统字体（Noto、Roboto 等）或 Koi 内置的 Noto Sans CJK，而字幕要的不是它，就算替代。
 * 这些字体的 PostScript 名都以固定的几个词开头；字幕要的字体名和选到的对得上（比如要的就是 Roboto）时不算。
 * 用户在设置里选来替代的（[chosen]，字体名）是导入的字体，什么名字都有，所以读那个文件看：是选的那个字体，
 * 而它的名字里没有字幕要的，就是替代。
 */
internal class FontSelectionLog(
    private val chosen: Set<String> = emptySet(),
    private val readFaces: (path: String) -> List<FontFace> = { FontFileInfo.read(File(it))?.faces.orEmpty() },
) {

    private class Usage {
        val own = LinkedHashSet<String>()
        val substitutes = LinkedHashSet<String>()
        val missingGlyphs = HashSet<String>()
    }

    private val usages = LinkedHashMap<String, Usage>()

    /** 读过的字体文件。同一个文件会选到很多次。 */
    private val faces = HashMap<String, List<FontFace>>()

    fun add(line: String) {
        SELECTED.matchEntire(line)?.let { match ->
            val requested = match.groupValues[1]
            if (isGeneric(requested)) return
            val resolved = fontName(match.groupValues[4], match.groupValues[6])
            val usage = usages.getOrPut(requested, ::Usage)
            if (isSubstitute(requested, resolved) || isChosenSubstitute(requested, match.groupValues[4])) {
                usage.substitutes += resolved
            } else {
                usage.own += resolved
            }
            return
        }
        MISSING_GLYPH.matchEntire(line)?.let { match ->
            val requested = match.groupValues[2]
            usages.getOrPut(requested, ::Usage).missingGlyphs += match.groupValues[1].uppercase()
        }
    }

    fun substitutions(): List<FontSubstitution> = usages.mapNotNull { (requested, usage) ->
        if (usage.substitutes.isEmpty() && usage.missingGlyphs.isEmpty()) return@mapNotNull null
        FontSubstitution(
            requested = requested,
            substitutes = usage.substitutes.toList(),
            partial = usage.own.isNotEmpty(),
            missingGlyphs = usage.missingGlyphs.size,
        )
    }

    /** 片子里带的字体没有路径，不会是用户选的替代字体。 */
    private fun isChosenSubstitute(requested: String, path: String): Boolean {
        if (chosen.isEmpty() || !path.startsWith("/")) return false
        val found = faces.getOrPut(path) { readFaces(path) }
        if (found.none { face -> chosen.any { it.equals(face.family, ignoreCase = true) } }) return false
        val wanted = normalize(requested)
        return found.none { face -> face.names.any { normalize(it) == wanted } }
    }

    private companion object {
        val SELECTED = Regex("""fontselect: \((.*), (-?\d+), (-?\d+)\) -> (.*), (-?\d+), ([^,]*)""")
        val MISSING_GLYPH =
            Regex(
                """fontselect: failed to find any fallback with glyph 0x([0-9A-Fa-f]+) for font: \((.*), (-?\d+), """ +
                    """(-?\d+)\)""",
            )

        /** Android 系统字体和 Koi 内置字体的 PostScript 名开头（转成小写、去掉符号后）。 */
        val SUBSTITUTE_PREFIXES =
            listOf(
                "noto",
                "roboto",
                "droidsans",
                "cutivemono",
                "sourcesanspro",
                "comingsoon",
                "dancingscript",
                "carroisgothic",
            )

        /** 字幕没写字体或者写的是通用字体族，选到什么都不算替代。 */
        val GENERIC_FAMILIES = setOf("", "sansserif", "serif", "monospace")

        fun normalize(name: String) = name.lowercase().filter { it.isLetterOrDigit() }

        fun isGeneric(requested: String) = normalize(requested) in GENERIC_FAMILIES

        /** 有 PostScript 名用它；没有时用文件名去掉扩展名。片源自带的字体没有路径，直接是字体名。 */
        fun fontName(resolved: String, postscript: String): String =
            postscript.takeIf { it.isNotBlank() && it != "(none)" }
                ?: resolved.substringAfterLast('/').substringBeforeLast('.').ifEmpty { resolved }

        fun isSubstitute(requested: String, resolved: String): Boolean {
            val wanted = normalize(requested)
            val got = normalize(resolved)
            if (wanted.isNotEmpty() && (got.startsWith(wanted) || wanted.startsWith(got))) return false
            return SUBSTITUTE_PREFIXES.any { got.startsWith(it) }
        }
    }
}
