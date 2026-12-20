package io.github.gladtbam.koi.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.gladtbam.koi.core.model.NoTelemetry
import io.github.gladtbam.koi.core.model.Telemetry

/** 无遥测版：安装包里没有发送报告的代码，什么都不收集。 */
@Module
@InstallIn(SingletonComponent::class)
object TelemetryModule {

    @Provides
    fun telemetry(): Telemetry = NoTelemetry
}
