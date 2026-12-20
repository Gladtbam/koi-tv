package io.github.gladtbam.koi.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.gladtbam.koi.BuildConfig
import io.github.gladtbam.koi.core.model.Telemetry
import io.github.gladtbam.koi.core.telemetry.SentryTelemetry
import io.github.gladtbam.koi.core.telemetry.TelemetryConfig
import io.github.gladtbam.koi.core.ui.ApkVariant
import io.github.gladtbam.koi.core.ui.readAppVersion
import javax.inject.Singleton

/** 标准版：错误报告用 Sentry 的 SDK 发往开发者的 GlitchTip，用户同意后才发。 */
@Module
@InstallIn(SingletonComponent::class)
object TelemetryModule {

    @Provides
    @Singleton
    fun telemetryConfig(@ApplicationContext context: Context): TelemetryConfig {
        val version = readAppVersion(context)
        val apk = when (version.variant) {
            ApkVariant.ARM32 -> "armeabi-v7a"
            ApkVariant.ARM64 -> "arm64-v8a"
            ApkVariant.UNIVERSAL -> "universal"
            null -> "unknown"
        }
        return TelemetryConfig(
            dsn = BuildConfig.TELEMETRY_DSN,
            environment = if (BuildConfig.DEBUG) "debug" else "release",
            tags = buildMap {
                put("apk", apk)
                put("process.bits", if (version.running64Bit) "64" else "32")
                version.commit?.let { put("commit", it) }
            },
        )
    }

    @Provides
    @Singleton
    fun telemetry(telemetry: SentryTelemetry): Telemetry = telemetry
}
