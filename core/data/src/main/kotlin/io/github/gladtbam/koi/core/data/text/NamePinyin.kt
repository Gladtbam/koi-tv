package io.github.gladtbam.koi.core.data.text

import android.icu.text.Transliterator
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import java.text.Normalizer

/**
 * 名称的拼音，给全拼搜索用，比如“冰海战记”是“bing hai zhan ji”。
 *
 * 汉字的读音来自系统自带的 ICU，一个字只有一个读音，多音字可能不是名称里的那个（“长歌行”得到 zhang ge xing）。
 * 系统从 Android 10 起才有这份数据，更旧的系统上只剩拉丁字母和数字，见 [isAvailable]。
 *
 * 读这份数据要一两百毫秒，在后台线程上用。查过的字记在这个对象里：几千个名称里不同的字只有一两千个。
 */
class NamePinyin {

    private val readings = HashMap<Int, String>()

    /** 有的系统可能去掉了这份数据，这时和旧系统一样。 */
    private val reader: ((String) -> String)? by lazy {
        if (isAvailable) runCatching { hanReader() }.getOrNull() else null
    }

    /**
     * 小写的拼音和词：一个汉字一段，一个拉丁单词或数字一段，其他文字和符号去掉。用空格隔开；两个拉丁单词之间
     * 是竖线，搜索词不能跨过它：不然“them”会对上“The Matrix”。
     */
    fun of(name: String): String {
        val words = StringBuilder()
        val word = StringBuilder()
        var afterLatin = false
        fun add(text: String, latin: Boolean) {
            if (text.isEmpty()) return
            if (words.isNotEmpty()) words.append(if (latin && afterLatin) PinyinMatch.WORD_BREAK else ' ')
            words.append(text)
            afterLatin = latin
        }
        fun endWord() {
            add(word.toString(), latin = true)
            word.clear()
        }
        var i = 0
        while (i < name.length) {
            val codePoint = name.codePointAt(i)
            i += Character.charCount(codePoint)
            if (Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN) {
                endWord()
                add(readings.getOrPut(codePoint) { read(codePoint) }, latin = false)
                continue
            }
            val plain = String(Character.toChars(codePoint)).plainLetters()
            if (plain.isEmpty()) endWord() else word.append(plain)
        }
        endWord()
        return words.toString()
    }

    private fun read(codePoint: Int): String =
        reader?.invoke(String(Character.toChars(codePoint)))?.plainLetters().orEmpty()

    companion object {
        /** 这个系统能不能查汉字的拼音。 */
        @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.Q)
        val isAvailable: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

        @RequiresApi(Build.VERSION_CODES.Q)
        private fun hanReader(): (String) -> String = Transliterator.getInstance("Han-Latin")::transliterate

        /** 去掉声调和重音、换成小写，只留 a–z 和数字：“zhàn”是 zhan，“é”是 e。 */
        private fun String.plainLetters(): String =
            Normalizer.normalize(this, Normalizer.Form.NFD).lowercase().filter { it in 'a'..'z' || it in '0'..'9' }
    }
}

/** 搜索词在一个名称的拼音里对上了哪里。 */
enum class PinyinMatch {
    /** 从第一个字开始。 */
    START,

    /** 从后面的某个字开始。 */
    INSIDE,
    ;

    companion object {
        /** 隔开两个拉丁单词，见 [NamePinyin.of]。 */
        internal const val WORD_BREAK = '|'

        /**
         * [query]（小写，不含空格）是不是 [pinyin]（见 [NamePinyin.of]）里从某个字开始的一段，最后一个字可以没打完。
         * 输入法里 ü 打作 v，“nv”和“lv”也对得上。
         */
        fun find(pinyin: String, query: String): PinyinMatch? {
            if (query.isEmpty()) return null
            val spelled = query.replace("nv", "nu").replace("lv", "lu")
            fun at(start: Int) = pinyin.hasAt(start, query) || (spelled != query && pinyin.hasAt(start, spelled))
            return when {
                at(0) -> START
                pinyin.indices.any { (pinyin[it] == ' ' || pinyin[it] == WORD_BREAK) && at(it + 1) } -> INSIDE
                else -> null
            }
        }

        /** 从 [start] 开始、不看空格，接着的是不是 [query]。 */
        private fun String.hasAt(start: Int, query: String): Boolean {
            var matched = 0
            var i = start
            while (matched < query.length) {
                if (i >= length) return false
                val letter = this[i++]
                if (letter == ' ') continue
                if (letter != query[matched]) return false
                matched++
            }
            return true
        }
    }
}
