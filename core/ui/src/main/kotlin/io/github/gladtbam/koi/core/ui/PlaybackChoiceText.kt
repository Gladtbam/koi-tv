package io.github.gladtbam.koi.core.ui

import io.github.gladtbam.koi.core.model.PictureSize
import io.github.gladtbam.koi.core.model.StereoSide
import io.github.gladtbam.koi.core.model.VideoDecoding

/*
 * 按剧记住的选择叫什么：播放页的面板和详情页的“记住的选择”写得一样。
 */

fun pictureSizeText(size: PictureSize): Int = when (size) {
    PictureSize.ORIGINAL -> R.string.ui_picture_size_original
    PictureSize.TRIM -> R.string.ui_picture_size_trim
    PictureSize.FILL -> R.string.ui_picture_size_fill
    PictureSize.ZOOM -> R.string.ui_picture_size_zoom
    PictureSize.STRETCH -> R.string.ui_picture_size_stretch
}

fun videoDecodingText(decoding: VideoDecoding): Int = when (decoding) {
    VideoDecoding.AUTO -> R.string.ui_video_decoding_auto
    VideoDecoding.SOFTWARE -> R.string.ui_video_decoding_software
    VideoDecoding.SERVER -> R.string.ui_video_decoding_server
}

fun stereoSideText(side: StereoSide): Int = when (side) {
    StereoSide.BOTH -> R.string.ui_stereo_side_both
    StereoSide.LEFT -> R.string.ui_stereo_side_left
    StereoSide.RIGHT -> R.string.ui_stereo_side_right
}
