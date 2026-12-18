# player:ffmpeg 的来源

## FFmpeg

不在仓库里。构建时 [build-ffmpeg.sh](build-ffmpeg.sh) 从 ffmpeg.org 下载 `ffmpeg-9.1.tar.xz`，
核对 SHA-256（`1a4d394a…8fde2433`）后编译成 armeabi-v7a、arm64-v8a 的静态库，
再和下面的 JNI 代码一起链接成 `libffmpegJNI.so`。

- 这个源码包的 GPG 签名用 FFmpeg 的发布密钥（`FCF9 86EA 15E6 E293 A564 4F10 B432 2F04 D676 58D8`）核对过。
  脚本里写的 SHA-256 就是核对过的这个包的。
- 只编 libavcodec、libavutil、libswresample，只开启脚本里列出的解码器，不加 `--enable-gpl`，
  所以是 LGPL-2.1-or-later。
- 升级 FFmpeg：下载新的源码包，用发布密钥核对签名，再改脚本里的版本和 SHA-256。
  许可证页 FFmpeg 一项的说明里也写着版本号，要一起改（见 [LICENSES.md](../../feature/settings/LICENSES.md)）。

## Media3 的 FFmpeg 音频解码器

取自 [androidx/media](https://github.com/androidx/media) 的 `1.11.1` 标签（提交 `915b73c`），
目录 `libraries/decoder_ffmpeg`，Apache-2.0。下面这些文件原样复制，和 git 里的哈希一致，没有改动：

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
并且不导出 FFmpeg 的符号。

Media3 不在 Maven 上发布这个模块，只给源码，要自己编 FFmpeg，所以收进了 Koi。
包名保持 `androidx.media3.decoder.ffmpeg` 不变，因为 `ffmpeg_jni.cc` 按这个类名注册原生方法。
`FfmpegLibrary.java` 的注释里提到的 `ExperimentalFfmpegVideoRenderer` 没有收进来：
Media3 1.11.1 里它还只是个空壳，不能解码。

升级 Media3 时，按新版本的标签重新复制这些文件，核对和 git 里的一致，再更新上面的版本和提交。
