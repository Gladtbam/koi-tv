package io.github.gladtbam.koi.core.data

import android.os.SystemClock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier

/** 电视开机后过了多少毫秒，休眠时也走。用来算过了多久，改时间不影响它。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ElapsedRealtime

/** 现在的时间，1970 年以来的毫秒数。没对过时的盒子上可能差很多年。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class WallClock

@Module
@InstallIn(SingletonComponent::class)
internal object ClocksModule {

    @Provides
    @ElapsedRealtime
    fun elapsedRealtime(): () -> Long = SystemClock::elapsedRealtime

    @Provides
    @WallClock
    fun wallClock(): () -> Long = System::currentTimeMillis
}
