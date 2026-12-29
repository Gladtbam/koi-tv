package io.github.gladtbam.koi.feature.settings.licenses

import androidx.annotation.StringRes
import io.github.gladtbam.koi.feature.settings.R

/**
 * 许可证页的一项：随应用分发的一个组件，或者同一许可证下的一组库。
 *
 * [name]、[includes] 和 [license] 是产品名和许可证标识，不翻译。[source] 是源代码所在，
 * 一组来自不同项目的库没有单一的地址，为空。
 * [asset] 是许可证原文在 assets 里的路径：大多在本模块的 assets/licenses 下，
 * GPL-3.0 是构建时从仓库根目录的 LICENSE 复制的，Noto 的 OFL 在 core:fonts 里。
 */
internal data class LicenseEntry(
    val id: String,
    val name: String,
    val license: String,
    val asset: String,
    val source: String?,
    val includes: List<String> = emptyList(),
    @param:StringRes val note: Int? = null,
)

private const val APACHE_2 = "licenses/apache-2.0.txt"

/** 按重要程度排：Koi 自己，字幕渲染和音视频解码用的原生库，服务器 SDK，其余的库，最后是字体和图标。 */
internal val LicenseEntries: List<LicenseEntry> = listOf(
    LicenseEntry(
        id = "koi",
        name = "Koi",
        license = "GPL-3.0-or-later",
        asset = "licenses/gpl-3.0.txt",
        source = "github.com/Gladtbam/koi-tv",
    ),
    LicenseEntry(
        id = "libass",
        name = "libass",
        license = "ISC",
        asset = "licenses/libass.txt",
        source = "github.com/libass/libass",
    ),
    LicenseEntry(
        id = "libass-android",
        name = "libass-android",
        license = "MIT",
        asset = "licenses/libass-android.txt",
        source = "github.com/peerless2012/libass-android",
        includes = listOf("ass-kt", "ass-media"),
        note = R.string.licenses_note_libass_android,
    ),
    LicenseEntry(
        id = "freetype",
        name = "FreeType",
        license = "FTL",
        asset = "licenses/freetype.txt",
        source = "freetype.org",
        note = R.string.licenses_note_freetype,
    ),
    LicenseEntry(
        id = "harfbuzz",
        name = "HarfBuzz",
        license = "Old MIT",
        asset = "licenses/harfbuzz.txt",
        source = "github.com/harfbuzz/harfbuzz",
    ),
    LicenseEntry(
        id = "fribidi",
        name = "GNU FriBidi",
        license = "LGPL-2.1-or-later",
        asset = "licenses/lgpl-2.1.txt",
        source = "github.com/fribidi/fribidi",
    ),
    LicenseEntry(
        id = "fontconfig",
        name = "Fontconfig",
        license = "HPND-sell-variant",
        asset = "licenses/fontconfig.txt",
        source = "gitlab.freedesktop.org/fontconfig/fontconfig",
    ),
    LicenseEntry(
        id = "expat",
        name = "Expat",
        license = "MIT",
        asset = "licenses/expat.txt",
        source = "github.com/libexpat/libexpat",
    ),
    LicenseEntry(
        id = "libunibreak",
        name = "libunibreak",
        license = "Zlib",
        asset = "licenses/libunibreak.txt",
        source = "github.com/adah1972/libunibreak",
    ),
    LicenseEntry(
        id = "ffmpeg",
        name = "FFmpeg",
        license = "LGPL-2.1-or-later",
        asset = "licenses/lgpl-2.1.txt",
        source = "ffmpeg.org",
        includes = listOf("libavcodec", "libavutil", "libswresample"),
        note = R.string.licenses_note_ffmpeg,
    ),
    LicenseEntry(
        id = "dav1d",
        name = "dav1d",
        license = "BSD-2-Clause",
        asset = "licenses/dav1d.txt",
        source = "code.videolan.org/videolan/dav1d",
        note = R.string.licenses_note_dav1d,
    ),
    LicenseEntry(
        id = "mips-dsp",
        name = "MIPS fixed-point DSP",
        license = "BSD-3-Clause",
        asset = "licenses/mips-dsp.txt",
        source = "ffmpeg.org",
        note = R.string.licenses_note_mips_dsp,
    ),
    LicenseEntry(
        id = "libcxx",
        name = "LLVM libc++",
        license = "Apache-2.0 WITH LLVM-exception",
        asset = "licenses/llvm.txt",
        source = "github.com/llvm/llvm-project",
        includes = listOf("libunwind"),
    ),
    LicenseEntry(
        id = "sentry-native",
        name = "Sentry Native SDK",
        license = "MIT",
        asset = "licenses/sentry-native.txt",
        source = "github.com/getsentry/sentry-native",
        note = R.string.licenses_note_standard_build,
    ),
    LicenseEntry(
        id = "mpack",
        name = "MPack",
        license = "MIT",
        asset = "licenses/mpack.txt",
        source = "github.com/ludocode/mpack",
        note = R.string.licenses_note_standard_build,
    ),
    LicenseEntry(
        id = "libunwindstack",
        name = "libunwindstack",
        license = "Apache-2.0",
        asset = APACHE_2,
        source = "android.googlesource.com/platform/system/unwinding",
        note = R.string.licenses_note_standard_build,
    ),
    LicenseEntry(
        id = "jellyfin-sdk",
        name = "Jellyfin Kotlin SDK",
        license = "LGPL-3.0",
        asset = "licenses/lgpl-3.0.txt",
        source = "github.com/jellyfin/jellyfin-sdk-kotlin",
        note = R.string.licenses_note_lgpl3,
    ),
    LicenseEntry(
        id = "sentry-java",
        name = "Sentry Java SDK",
        license = "MIT",
        asset = "licenses/sentry-java.txt",
        source = "github.com/getsentry/sentry-java",
        includes = listOf("sentry", "sentry-android-core", "sentry-android-ndk"),
        note = R.string.licenses_note_standard_build,
    ),
    LicenseEntry(
        id = "epitaph",
        name = "Epitaph",
        license = "MIT",
        asset = "licenses/epitaph.txt",
        source = "github.com/abovevacant/epitaph",
        note = R.string.licenses_note_standard_build,
    ),
    LicenseEntry(
        id = "androidx",
        name = "AndroidX",
        license = "Apache-2.0",
        asset = APACHE_2,
        source = "github.com/androidx/androidx",
        includes = listOf(
            "Jetpack Compose", "Compose for TV", "Media3", "Navigation 3", "Lifecycle",
            "DataStore", "Activity", "Core", "Window",
        ),
    ),
    LicenseEntry(
        id = "kotlin",
        name = "Kotlin",
        license = "Apache-2.0",
        asset = APACHE_2,
        source = "github.com/JetBrains/kotlin",
        includes = listOf(
            "Kotlin Standard Library",
            "kotlinx.coroutines",
            "kotlinx.serialization",
            "Compose Multiplatform",
            "JetBrains Annotations",
        ),
    ),
    LicenseEntry(
        id = "dagger",
        name = "Dagger",
        license = "Apache-2.0",
        asset = APACHE_2,
        source = "github.com/google/dagger",
        includes = listOf("Dagger", "Hilt"),
    ),
    LicenseEntry(
        id = "coil",
        name = "Coil",
        license = "Apache-2.0",
        asset = APACHE_2,
        source = "github.com/coil-kt/coil",
        includes = listOf("Coil", "Accompanist Drawable Painter"),
    ),
    LicenseEntry(
        id = "okhttp",
        name = "OkHttp",
        license = "Apache-2.0",
        asset = APACHE_2,
        source = "github.com/square/okhttp",
        includes = listOf("OkHttp", "Okio"),
    ),
    LicenseEntry(
        id = "public-suffix-list",
        name = "Public Suffix List",
        license = "MPL-2.0",
        asset = "licenses/mpl-2.0.txt",
        source = "publicsuffix.org",
        note = R.string.licenses_note_public_suffix,
    ),
    LicenseEntry(
        id = "guava",
        name = "Guava",
        license = "Apache-2.0",
        asset = APACHE_2,
        source = "github.com/google/guava",
    ),
    LicenseEntry(
        id = "kotlin-logging",
        name = "kotlin-logging",
        license = "Apache-2.0",
        asset = APACHE_2,
        source = "github.com/oshai/kotlin-logging",
    ),
    LicenseEntry(
        id = "annotations",
        name = "Java Annotations",
        license = "Apache-2.0",
        asset = APACHE_2,
        source = null,
        includes = listOf(
            "JSpecify",
            "Error Prone Annotations",
            "J2ObjC Annotations",
            "JSR 305",
            "javax.inject",
            "Jakarta Inject",
        ),
    ),
    LicenseEntry(
        id = "checker-qual",
        name = "Checker Framework qualifiers",
        license = "MIT",
        asset = "licenses/checker-qual.txt",
        source = "github.com/typetools/checker-framework",
    ),
    LicenseEntry(
        id = "noto-cjk",
        name = "Noto Sans CJK",
        license = "OFL-1.1",
        asset = "fonts/NotoSansCJK-LICENSE.txt",
        source = "github.com/notofonts/noto-cjk",
    ),
    LicenseEntry(
        id = "material-symbols",
        name = "Material Symbols",
        license = "Apache-2.0",
        asset = APACHE_2,
        source = "github.com/google/material-design-icons",
    ),
)

internal fun licenseEntry(id: String): LicenseEntry? = LicenseEntries.firstOrNull { it.id == id }
