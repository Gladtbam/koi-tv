package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.MediaVersion
import java.util.Locale
import java.util.MissingResourceException

/** 播放器里的一条音轨或字幕轨。[groupIndex] 是它在 Media3 `Tracks.groups` 里的位置。 */
data class PlayerTrack(
    val groupIndex: Int,
    val type: Type,
    val formatId: String?,
    val language: String?,
    /** 设备能不能解码。不能解码的音轨选了也没有声音。 */
    val supported: Boolean,
    val selected: Boolean,
    /** 服务器式的编码名（aac、ass、pgssub 等），服务器没列出这条轨道时用来显示。 */
    val codec: String? = null,
    /** 文件里写的轨道名。 */
    val label: String? = null,
    val channels: Int? = null,
    val forced: Boolean = false,
) {
    enum class Type { AUDIO, TEXT }
}

/** 服务器的轨道序号（[io.github.gladtbam.koi.core.model.AudioTrack.index] 等）对应到播放器里的哪条轨道。 */
data class TrackMatch(val audio: Map<Int, PlayerTrack>, val subtitles: Map<Int, PlayerTrack>)

/** 服务器没列出、只有播放器读到的轨道，序号是 [TrackMatcher.playerOnlyIndex] 给的。 */
fun TrackMatch.playerOnlyAudio(): Map<Int, PlayerTrack> = audio.filterKeys(TrackMatcher::isPlayerOnly)

fun TrackMatch.playerOnlySubtitles(): Map<Int, PlayerTrack> = subtitles.filterKeys(TrackMatcher::isPlayerOnly)

/** 播放器里的轨道从哪来。 */
sealed interface TrackLayout {
    /** 原文件：音轨和片子里的字幕都在文件里，外挂字幕另外加。 */
    data object OriginalFile : TrackLayout

    /** 服务器转出来的流：只有 [audioIndex] 这一条音轨，所有字幕都是单独加的。 */
    data class ServerStream(val audioIndex: Int?) : TrackLayout
}

/**
 * 把服务器列出的轨道和播放器读出的轨道对上。
 *
 * 外挂字幕是我们自己加进播放器的，用 [externalSubtitleId] 做标记，按标记对应。
 * 文件里的轨道没有共同的编号，按同类轨道在文件里的先后顺序对应：服务器按文件顺序列出，
 * 播放器的轨道先按 [inFileOrder] 排好。
 * 播放器会跳过它不认识的轨道，所以两边数量不同时，再用语言确认，跳过对不上的。
 */
object TrackMatcher {

    private const val EXTERNAL_SUBTITLE_PREFIX = "koi-external-subtitle-"

    /** 加进播放器的外挂字幕用这个 ID，[index] 是服务器的字幕序号。 */
    fun externalSubtitleId(index: Int): String = "$EXTERNAL_SUBTITLE_PREFIX$index"

    /** 播放器里 ID 为 [formatId] 的字幕是我们加进去的外挂字幕，不是片子里的。 */
    internal fun isExternal(formatId: String?): Boolean = externalIndex(formatId) != null

    /** 只有播放器读到的轨道的序号。服务器的序号不会是负数，这些序号不能发给服务器。 */
    fun playerOnlyIndex(groupIndex: Int): Int = PLAYER_ONLY_INDEX_BASE - groupIndex

    fun isPlayerOnly(index: Int): Boolean = index <= PLAYER_ONLY_INDEX_BASE

    private const val PLAYER_ONLY_INDEX_BASE = -1000

    fun match(
        version: MediaVersion,
        tracks: List<PlayerTrack>,
        layout: TrackLayout = TrackLayout.OriginalFile,
    ): TrackMatch {
        val playerAudio = inFileOrder(tracks.filter { it.type == PlayerTrack.Type.AUDIO })
        val (playerExternal, playerEmbedded) = tracks
            .filter { it.type == PlayerTrack.Type.TEXT }
            .partition { externalIndex(it.formatId) != null }
        if (layout is TrackLayout.ServerStream) {
            val audioIndex = layout.audioIndex
            val audio = if (audioIndex != null && playerAudio.isNotEmpty()) {
                mapOf(audioIndex to playerAudio.first())
            } else {
                emptyMap()
            }
            val indices = version.subtitleTracks.map { it.index }.toSet()
            val subtitles = playerExternal.associateBy { externalIndex(it.formatId)!! }.filterKeys { it in indices }
            return TrackMatch(audio = audio, subtitles = subtitles)
        }

        val serverAudio = version.audioTracks.map { it.index to it.language }
        val audio = align(serverAudio, playerAudio)
        val serverEmbedded = version.subtitleTracks.filterNot { it.isExternal }.map { it.index to it.language }
        val playerEmbeddedInOrder = inFileOrder(playerEmbedded)
        val embedded = align(serverEmbedded, playerEmbeddedInOrder)
        val externalIndices = version.subtitleTracks.filter { it.isExternal }.map { it.index }.toSet()
        val external = playerExternal
            .associateBy { externalIndex(it.formatId)!! }
            .filterKeys { it in externalIndices }
        return TrackMatch(
            audio = audio + playerOnly(serverAudio.size, playerAudio, audio),
            subtitles = embedded + external + playerOnly(serverEmbedded.size, playerEmbeddedInOrder, embedded),
        )
    }

    /**
     * 服务器的轨道信息缺了（还没扫描完，或者它读漏了）：播放器读到的比服务器列出的多时，
     * 多出来、没对上的那些也列出来。数量不多于服务器时不加，免得同一条轨道列两次。
     */
    private fun playerOnly(
        serverCount: Int,
        player: List<PlayerTrack>,
        matched: Map<Int, PlayerTrack>,
    ): Map<Int, PlayerTrack> {
        if (player.size <= serverCount) return emptyMap()
        val matchedGroups = matched.values.map { it.groupIndex }.toSet()
        return player.filterNot { it.groupIndex in matchedGroups }.associateBy { playerOnlyIndex(it.groupIndex) }
    }

    /**
     * Media3 列出轨道的顺序不一定和文件一致，比如一个 MKV 的轨道号是 2、3、4、5，
     * 播放器列成了 2、5、3、4。MKV 的轨道号、MP4 的轨道 ID 都按文件顺序递增，
     * 全部能读出来时按它排；读不出来（比如 TS 的 ID 带节目号）时保持原样。
     */
    internal fun inFileOrder(tracks: List<PlayerTrack>): List<PlayerTrack> {
        val numbers = tracks.map { trackNumber(it.formatId) ?: return tracks }
        return tracks.zip(numbers).sortedBy { it.second }.map { it.first }
    }

    /** Media3 合并多个来源时会在 ID 前面加上来源序号（如 `0:3`），取最后一段。 */
    private fun trackNumber(formatId: String?): Int? = formatId?.substringAfterLast(':')?.toIntOrNull()

    /** [server] 是按文件顺序排列的（序号, 语言）。 */
    internal fun align(server: List<Pair<Int, String?>>, player: List<PlayerTrack>): Map<Int, PlayerTrack> {
        if (server.size == player.size) {
            return server.map { it.first }.zip(player).toMap()
        }
        val result = mutableMapOf<Int, PlayerTrack>()
        var next = 0
        for ((index, language) in server) {
            val found = (next until player.size).firstOrNull { sameLanguage(language, player[it].language) }
                ?: continue
            result[index] = player[found]
            next = found + 1
        }
        return result
    }

    /** Media3 合并多个来源时会在 ID 前面加上来源序号（如 `1:`），所以从后面找。 */
    private fun externalIndex(formatId: String?): Int? {
        val id = formatId ?: return null
        val start = id.lastIndexOf(EXTERNAL_SUBTITLE_PREFIX)
        if (start < 0) return null
        return id.substring(start + EXTERNAL_SUBTITLE_PREFIX.length).toIntOrNull()
    }

    /** 有一边不知道语言时当作一致，宁可对上，也不要漏掉。 */
    internal fun sameLanguage(a: String?, b: String?): Boolean {
        val left = normalizeLanguage(a) ?: return true
        val right = normalizeLanguage(b) ?: return true
        return left == right
    }

    /**
     * 统一成 ISO 639-2/T 三字母代码。Jellyfin 给的是三字母代码，常用 B 代码（chi、ger），
     * Media3 会把它转成两字母代码（zh、de），还可能带地区（zh-Hans）。
     */
    internal fun normalizeLanguage(code: String?): String? {
        val primary = code?.substringBefore('-')?.substringBefore('_')?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotBlank() && it != "und" }
            ?: return null
        return when (primary.length) {
            2 -> try {
                Locale.forLanguageTag(primary).isO3Language.takeIf { it.isNotEmpty() } ?: primary
            } catch (_: MissingResourceException) {
                primary
            }
            else -> BIBLIOGRAPHIC_TO_TERMINOLOGY[primary] ?: primary
        }
    }

    private val BIBLIOGRAPHIC_TO_TERMINOLOGY = mapOf(
        "alb" to "sqi", "arm" to "hye", "baq" to "eus", "bur" to "mya", "chi" to "zho",
        "cze" to "ces", "dut" to "nld", "fre" to "fra", "geo" to "kat", "ger" to "deu",
        "gre" to "ell", "ice" to "isl", "mac" to "mkd", "mao" to "mri", "may" to "msa",
        "per" to "fas", "rum" to "ron", "slo" to "slk", "tib" to "bod", "wel" to "cym",
    )
}
