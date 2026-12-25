package io.github.gladtbam.koi.feature.settings.storage

import android.content.Context
import android.os.StatFs
import coil3.SingletonImageLoader
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ViewModelComponent
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.data.fonts.FallbackFonts
import io.github.gladtbam.koi.core.data.fonts.FontPacks
import io.github.gladtbam.koi.core.data.fonts.ImportedFonts
import io.github.gladtbam.koi.core.data.screenshots.Screenshots
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitles
import io.github.gladtbam.koi.core.fonts.FontDirs
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 可以分别清除的几类文件，存储占用页按这个顺序列出。 */
enum class StorageKind { IMAGES, IMPORTED_FONTS, FONT_PACKS, SERVER_FONTS, SUBTITLES, SCREENSHOTS }

/** 各占多少字节。 */
data class StorageUsage(
    /** Koi 存下的所有文件，不含应用本身。 */
    val totalBytes: Long,
    /** 设备上还能用的空间。 */
    val freeBytes: Long,
    val clearable: Map<StorageKind, Long>,
) {
    /** 不能清除的：从安装包里解出来的内置字体、设置和账号。 */
    val otherBytes: Long get() = (totalBytes - clearable.values.sum()).coerceAtLeast(0)
}

/** Koi 在这台设备上存的文件。 */
interface KoiStorage {
    suspend fun usage(): StorageUsage

    suspend fun clear(kind: StorageKind)
}

class DeviceStorage @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val importedFonts: ImportedFonts,
    private val fontPacks: FontPacks,
    private val fallbackFonts: FallbackFonts,
    private val localSubtitles: LocalSubtitles,
    private val screenshots: Screenshots,
) : KoiStorage {

    private val images get() = SingletonImageLoader.get(context)

    override suspend fun usage(): StorageUsage = withContext(Dispatchers.IO) {
        StorageUsage(
            totalBytes = sizeOf(context.filesDir) + sizeOf(context.cacheDir),
            freeBytes = StatFs(context.filesDir.path).availableBytes,
            clearable = mapOf(
                StorageKind.IMAGES to (images.diskCache?.size ?: 0),
                StorageKind.IMPORTED_FONTS to sizeOf(FontDirs.imported(context)),
                StorageKind.FONT_PACKS to sizeOf(FontDirs.packs(context)),
                // 每台服务器一个文件夹；旁边的同步记录不算
                StorageKind.SERVER_FONTS to
                    FontDirs.fallbackRoot(context).listFiles().orEmpty().filter { it.isDirectory }.sumOf(::sizeOf),
                StorageKind.SUBTITLES to localSubtitles.sizeBytes(),
                StorageKind.SCREENSHOTS to screenshots.sizeBytes(),
            ),
        )
    }

    override suspend fun clear(kind: StorageKind): Unit = withContext(Dispatchers.IO) {
        when (kind) {
            StorageKind.IMAGES -> {
                images.memoryCache?.clear()
                images.diskCache?.clear()
            }
            StorageKind.IMPORTED_FONTS -> importedFonts.clear()
            StorageKind.FONT_PACKS -> fontPacks.clear()
            StorageKind.SERVER_FONTS -> fallbackFonts.clear()
            StorageKind.SUBTITLES -> localSubtitles.clear()
            StorageKind.SCREENSHOTS -> screenshots.clear()
        }
    }

    private fun sizeOf(dir: File): Long = dir.walk().filter { it.isFile }.sumOf { it.length() }
}

@Module
@InstallIn(ViewModelComponent::class)
internal abstract class StorageModule {
    @Binds
    abstract fun storage(storage: DeviceStorage): KoiStorage
}
