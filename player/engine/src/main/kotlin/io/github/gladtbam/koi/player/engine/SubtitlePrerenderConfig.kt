package io.github.gladtbam.koi.player.engine

/**
 * 字幕预渲染的上限：最多提前多久，排好的帧最多占多少纹理内存。
 * 内容不变的帧共用一份，静态对白几乎不占；这个上限管的是逐帧变化的特效。
 */
internal data class SubtitlePrerenderConfig(
    val lookaheadUs: Long,
    val maxQueueBytes: Long,
) {
    companion object {
        private const val MIB = 1024L * 1024

        fun forTier(tier: DeviceTier): SubtitlePrerenderConfig = when (tier) {
            DeviceTier.HIGH -> SubtitlePrerenderConfig(lookaheadUs = 500_000, maxQueueBytes = 24 * MIB)
            DeviceTier.MID -> SubtitlePrerenderConfig(lookaheadUs = 400_000, maxQueueBytes = 16 * MIB)
            DeviceTier.LOW -> SubtitlePrerenderConfig(lookaheadUs = 300_000, maxQueueBytes = 8 * MIB)
        }
    }
}
