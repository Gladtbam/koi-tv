# player:ffmpeg 的来源

## FFmpeg

不在仓库里。构建时 [build-ffmpeg.sh](build-ffmpeg.sh) 从 ffmpeg.org 下载 `ffmpeg-9.1.tar.xz`，
核对 SHA-256（`1a4d394a…8fde2433`）后编译成 armeabi-v7a、arm64-v8a 的静态库，
再和下面的 JNI 代码一起链接成 `libffmpegJNI.so`。

- 这个源码包的 GPG 签名用 FFmpeg 的发布密钥（`FCF9 86EA 15E6 E293 A564 4F10 B432 2F04 D676 58D8`）核对过。
  脚本里写的 SHA-256 就是核对过的这个包的。
- 只编 libavcodec、libavutil、libswresample，只开启脚本里列出的解码器和编码器（AC-3），不加 `--enable-gpl`，
  所以是 LGPL-2.1-or-later。
- 升级 FFmpeg：下载新的源码包，用发布密钥核对签名，再改脚本里的版本和 SHA-256。
  许可证页 FFmpeg 一项的说明里也写着版本号，要一起改（见 [LICENSES.md](../../feature/settings/LICENSES.md)）。

## Media3 的 FFmpeg 音频解码器

取自 [androidx/media](https://github.com/androidx/media) 的 `1.11.1` 标签（提交 `915b73c`），
目录 `libraries/decoder_ffmpeg`，Apache-2.0。除了 `ffmpeg_jni.cc`，下面这些文件都原样复制，和 git 里的哈希一致，没有改动：

| 本模块里的文件 | 原文件 |
|---|---|
| `src/main/java/androidx/media3/decoder/ffmpeg/FfmpegAudioDecoder.java` | `src/main/java/…/FfmpegAudioDecoder.java` |
| `src/main/java/androidx/media3/decoder/ffmpeg/FfmpegAudioRenderer.java` | `src/main/java/…/FfmpegAudioRenderer.java` |
| `src/main/java/androidx/media3/decoder/ffmpeg/FfmpegDecoderException.java` | `src/main/java/…/FfmpegDecoderException.java` |
| `src/main/java/androidx/media3/decoder/ffmpeg/FfmpegLibrary.java` | `src/main/java/…/FfmpegLibrary.java` |
| `src/main/java/androidx/media3/decoder/ffmpeg/package-info.java` | `src/main/java/…/package-info.java` |
| `src/main/cpp/ffmpeg_jni.cc` | `src/main/jni/ffmpeg_jni.cc` |
| `consumer-rules.pro` | `proguard-rules.txt` |

`src/main/cpp/CMakeLists.txt` 是照着原来的 `src/main/jni/CMakeLists.txt` 改写的：FFmpeg 的位置由 Gradle 传入，
不导出 FFmpeg 的符号，并且把下面 Koi 自己的视频和 AC-3 编码代码一起编进 `libffmpegJNI.so`。

`ffmpeg_jni.cc` 改了重采样的部分，改过的地方有 `Koi:` 开头的注释。原来的重采样器按第一帧建好后不再变，
中途换声道数（比如 AC-3 从 5.1 变成立体声）时会读空指针或写到缓冲区外面，应用直接崩溃。现在每帧都核对声道布局、
采样格式和采样率，变了就重建，输出始终保持第一帧的声道数和采样率。同一个包里有几帧、缓冲区要变大时，
后面的帧也不再盖掉前面的。

Media3 不在 Maven 上发布这个模块，只给源码，要自己编 FFmpeg，所以收进了 Koi。
包名保持 `androidx.media3.decoder.ffmpeg` 不变，因为 `ffmpeg_jni.cc` 按这个类名注册原生方法。
`FfmpegLibrary.java` 的注释里提到的 `ExperimentalFfmpegVideoRenderer` 没有收进来：
Media3 1.11.1 里它还只是个空壳，不能解码，所以视频软解是 Koi 自己写的（见下一节）。

升级 Media3 时，按新版本的标签重新复制这些文件，核对和 git 里的一致，再更新上面的版本和提交；
`ffmpeg_jni.cc` 要把上面的改动重新加上，上游已经修好的话就不用了。

## Koi 自己的视频软解

下面这些是 Koi 的代码，和 Koi 一样是 GPL-3.0-or-later，不是从别处复制的：

- `src/main/cpp/koi_ffmpeg_video.cc`：调用 FFmpeg 的送包、取帧接口，把解出的画面转成 8 位 YUV（高位深加有序抖动）；
- `src/main/kotlin/…/FfmpegVideoDecoder.kt`、`FfmpegVideoRenderer.kt`、`VideoGlPresenter.kt`、`YuvColor.kt`：
  解码线程、渲染器和 OpenGL 显示；
- `src/main/kotlin/…/FrameTimestamps.kt`：给解出的帧定显示时间。MKV 的 VfW 兼容模式（MKV 里的 VC-1）和 AVI
  给的是解码顺序的时间，按 FFmpeg 读 MKV 的做法当成解码时间送进去，再减掉解码器压着的帧数。

软解的格式是 H.264、HEVC、VC-1、MPEG-2、MPEG-4 Part 2（`build-ffmpeg.sh` 的 `VIDEO_DECODERS`），设备的解码器解不了时才用。
HDR 视频不软解：画面按 8 位 SDR 输出，颜色会不对。

它们用到 Media3 的 `DecoderVideoRenderer`、`VideoFrameReleaseHelper` 等接口，升级 Media3 时要对照这些类的变化，
尤其是 `DecoderVideoRenderer` 交出帧的时机（1.11.1 是离上屏 30 毫秒，`FfmpegVideoRenderer` 按这个数提前交帧）。

## Koi 自己的 AC-3 编码

也是 Koi 的代码（GPL-3.0-or-later）：`src/main/cpp/koi_ac3_encoder.cc` 和 `src/main/kotlin/…/Ac3Encoder.kt`，
调用 FFmpeg 的 AC-3 编码器，把多声道 PCM 编成 48 kHz、640 kbps 的 5.1，给只支持杜比数字的功放用。
什么时候编、怎样接到音频输出上，见 player:engine 的 `DolbyDigitalOutput.kt`。
