package io.github.gladtbam.koi.core.model

/** 用户自己排的顺序，用键表示。只存排过的：没提到的（比如后来新加的）按默认顺序接在后面。 */
object SavedOrder {

    /** 把默认顺序的 [defaults] 按 [saved] 排好。去重：界面用这些键区分各行，重复的会崩溃。 */
    fun arrange(saved: List<String>, defaults: List<String>): List<String> {
        val present = defaults.toSet()
        return (saved.filter { it in present } + defaults).distinct()
    }

    /** 把 [key] 移到 [target]（排好以后的位置，超出范围的按两头算），返回要存的完整顺序。 */
    fun move(saved: List<String>, defaults: List<String>, key: String, target: Int): List<String> {
        val current = arrange(saved, defaults).toMutableList()
        if (!current.remove(key)) return saved
        current.add(target.coerceIn(0, current.size), key)
        // 存过、但现在没有的（别的版本加的，或者暂时看不到）还跟在它前面那个后面，不丢掉
        saved.forEachIndexed { index, absent ->
            if (absent !in current) current.add(if (index == 0) 0 else current.indexOf(saved[index - 1]) + 1, absent)
        }
        return current
    }
}
