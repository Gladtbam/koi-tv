package io.github.gladtbam.koi.core.data

import android.util.Log
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * 跟应用同生命周期的协程作用域。页面关闭后还要做完的事放在这里，
 * 比如退出播放时向服务器报告播放结束。
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

@Module
@InstallIn(SingletonComponent::class)
internal object ApplicationScopeModule {

    @Provides
    @Singleton
    @ApplicationScope
    fun applicationScope(): CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Log.e(TAG, "后台任务出错", e) },
    )

    /**
     * 这里的任务大多是保存设置、报告进度这类收尾的事，出错（比如存储空间满了写不进去）只记下来，
     * 不让整个应用跟着退出。
     */
    private const val TAG = "ApplicationScope"
}
