package androidx.media3.exoplayer.source

import androidx.media3.common.Format

/**
 * 外挂字幕选中后才下载，靠 [ProgressiveMediaSource.Factory] 的 enableLazyLoadingWithSingleTrack，
 * 但它只对 Media3 自己的包开放。Koi 自己建外挂字幕的媒体源（见 KoiMediaSourceFactory），只好放在同一个包里调用。
 * 升级 Media3 时留意这个方法的变化。
 */
internal fun ProgressiveMediaSource.Factory.loadSingleTrackWhenSelected(
    trackId: Int,
    format: Format,
): ProgressiveMediaSource.Factory = enableLazyLoadingWithSingleTrack(trackId, format)
