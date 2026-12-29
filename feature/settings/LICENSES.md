# 许可证原文的来源

“设置 → 开源许可”里显示的许可证原文。条目列表在
[LicenseEntries.kt](src/main/kotlin/io/github/gladtbam/koi/feature/settings/licenses/LicenseEntries.kt)，
原文在 [src/main/assets/licenses](src/main/assets/licenses)，都原样保存，没有改动。

| 文件 | 用于 | 来源 |
|---|---|---|
| `gpl-3.0.txt` | Koi | 不在仓库里，构建时从根目录的 [LICENSE](../../LICENSE) 复制（`copyKoiLicense` 任务） |
| `libass.txt` | libass | libass/libass `COPYING`，提交 `4a05d81` |
| `libass-android.txt` | libass-android | peerless2012/libass-android `LICENSE`，`v0.6.0-rc01` |
| `freetype.txt` | FreeType 2.14.3 | freetype/freetype `docs/FTL.TXT`，提交 `0a0221a` |
| `harfbuzz.txt` | HarfBuzz | harfbuzz/harfbuzz `COPYING`，提交 `36cb489` |
| `lgpl-2.1.txt` | GNU FriBidi、FFmpeg | fribidi/fribidi `COPYING`，提交 `68162ba`。和 FFmpeg 9.1 的 `COPYING.LGPLv2.1` 逐词相同，只是换行不同 |
| `dav1d.txt` | dav1d（FFmpeg 的胶片颗粒代码来自它，编译在 `libffmpegJNI.so` 里） | FFmpeg 9.1 的 `libavcodec/aom_film_grain_template.c` 开头的许可声明，只去掉了注释符号 |
| `mips-dsp.txt` | MIPS Technologies 的定点运算代码（FFmpeg 自带，编译在 `libffmpegJNI.so` 里） | FFmpeg 9.1 的 `libavutil/fixed_dsp.c` 开头的许可声明，只去掉了注释符号 |
| `fontconfig.txt` | Fontconfig | gitlab.freedesktop.org fontconfig/fontconfig `COPYING`，提交 `0f23672` |
| `expat.txt` | Expat | libexpat/libexpat `expat/COPYING`，提交 `12cf0b1` |
| `libunibreak.txt` | libunibreak | adah1972/libunibreak `LICENCE`，提交 `3ce4bfa` |
| `llvm.txt` | LLVM libc++（`libc++_shared.so`）和 libunwind | llvm/llvm-project `libcxx/LICENSE.TXT`，`llvmorg-19.1.0` |
| `lgpl-3.0.txt` | Jellyfin Kotlin SDK | jellyfin/jellyfin-sdk-kotlin `LICENSE`，`v1.9.4` |
| `mpl-2.0.txt` | OkHttp 附带的公共后缀列表 | mozilla.org/media/MPL/2.0/index.txt |
| `apache-2.0.txt` | Apache-2.0 的各个库、Material Symbols | Guava 33.4.0 jar 里的 `META-INF/LICENSE`，即 apache.org 的 LICENSE-2.0.txt |
| `checker-qual.txt` | Checker Framework qualifiers | checker-qual 3.43.0 jar 里的 `META-INF/LICENSE.txt` |
| `sentry-java.txt` | Sentry Java SDK（只在标准版中） | getsentry/sentry-java `LICENSE`，`8.69.1` |
| `epitaph.txt` | Epitaph（读系统留下的崩溃记录，`sentry-android-core` 用它，只在标准版中） | abovevacant/epitaph `LICENSE`，`v0.2.0` |
| `sentry-native.txt` | Sentry Native SDK（只在标准版中，`libsentry.so`） | getsentry/sentry-native `LICENSE`，`0.17.8` |
| `mpack.txt` | MPack（编译在 `libsentry.so` 里） | getsentry/sentry-native `0.17.8` 的 `vendor/mpack.h` 开头的许可声明，只去掉了注释符号 |

Noto Sans CJK 的 OFL 原文在 core:fonts 的 `assets/fonts/NotoSansCJK-LICENSE.txt`，这里直接引用。

原生库的提交是 libass-android `v0.6.0-rc01` 引用的 peerless2012/libass-cmake（`bb90da1`）里各子模块的版本。
FreeType 许可要求在文档里注明使用了 FreeType，这句话放在 FreeType 一项的说明里，年份按所用版本发布的年份写。

FFmpeg 里 `libavcodec/jfdctfst.c`、`jfdctint_template.c`、`jrevdct.c` 来自 libjpeg，用到它们就要在文档里注明 IJG，
改动过的还要写明改了什么（Koi 不改 FFmpeg 的源码）。加入 VC-1、MPEG-2、MPEG-4 解码器后，`jrevdct.c`
（`ff_j_rev_dct`）链接进了 `libffmpegJNI.so`，所以 FFmpeg 一项的说明里写了 IJG 的署名；两个 `jfdct` 文件是编码用的，
没有链接进去（两个架构的调试版、正式版都查过）。以后增减解码器，用 NDK 的 `llvm-nm` 查一遍
`player/ffmpeg/build/intermediates/cxx/*/*/obj/*/libffmpegJNI.so` 里有没有 `ff_j_rev_dct`、`ff_jpeg_fdct_islow`、`ff_fdct_ifast`，
按结果加上或去掉这句署名。同样查一遍 `ff_aom_apply_film_grain`（dav1d）和 `avpriv_alloc_fixed_dsp`（MIPS），
没有链接进去时去掉对应的条目。

## 依赖变了以后

升级或增减依赖后，对照一遍这两处，补上新组件、删掉不再分发的：

- `./gradlew :app:dependencies --configuration releaseRuntimeClasspath` 列出的 Java/Kotlin 库，
  许可证看各自 POM 里的 `<licenses>`；
- 正式版 APK 里 `lib/` 下的原生库。libass-android 升级时，要按它新引用的 libass-cmake 版本更新上表的提交和原文；
  FFmpeg 升级时，改 `player/ffmpeg/build-ffmpeg.sh` 里的版本，同时改 FFmpeg 一项说明里的版本号。
