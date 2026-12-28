package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.SubtitleAligner
import io.github.gladtbam.koi.core.model.SubtitleTiming

/**
 * 拿片子里的内封字幕作参照，看外挂字幕错开了多少，见 [SubtitleAligner]。
 * [starts] 给出一条字幕已经读到的每句开始的时间：外挂的是整个文件，内封的只有读过的部分。
 */
internal class SubtitleComparison(private val starts: (formatId: String) -> LongArray?) {

    /** 外挂字幕的，读完以后不再变。从 libass 里取要占着它的锁，不每次都取。 */
    private var external: Known? = null

    /** [from] 是读到它时参照的那段从哪里开始。 */
    private class Known(val id: String, val starts: LongArray, val complete: Boolean, val from: Long)

    /** 外挂字幕 [shown] 要怎么错开；[embedded] 是片子里的各条字幕，只看 [window] 这段里的句子。看不准时为 null。 */
    fun fit(shown: String, embedded: List<String>, window: LongRange): SubtitleTiming? {
        val subtitle = external(shown, window) ?: return null
        return embedded.take(MAX_REFERENCES).firstNotNullOfOrNull { id ->
            val reference = starts(id)?.filter { it in window }?.toLongArray()
            reference?.let { SubtitleAligner.fit(subtitle, it) }
        }
    }

    private fun external(id: String, window: LongRange): LongArray? {
        // SUP、MKS 边播边读，从中间开始播时没有前面的：往回跳以后重新看
        val known = external?.takeIf { it.id == id && it.from <= window.first }
        // 隔得远的两句之间两次看都一样多，不等于读完了，要比参照的那段还靠后才算
        if (known != null && known.complete && known.starts.last() > window.last) return known.starts
        val now = starts(id) ?: return null
        // 和上次一样多就是读完了
        external = Known(
            id = id,
            starts = now,
            complete = known != null && now.isNotEmpty() && known.starts.size == now.size,
            from = known?.from ?: window.first,
        )
        return now
    }

    companion object {
        /** 只看播到的地方以前这么久的：片子和字幕的剪辑不同时，前面和后面差的不一样多。 */
        const val WINDOW_MS = 8 * 60_000L

        /** 有的片子带十几种语言的字幕，时间都一样，比前几条就够了。 */
        private const val MAX_REFERENCES = 4
    }
}
