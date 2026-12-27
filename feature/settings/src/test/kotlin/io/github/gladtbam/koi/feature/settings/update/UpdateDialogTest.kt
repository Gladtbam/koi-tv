package io.github.gladtbam.koi.feature.settings.update

import io.github.gladtbam.koi.core.data.update.UpdateDownload
import io.github.gladtbam.koi.core.data.update.UpdateError
import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateDialogTest {

    @Test
    fun `进度条跟着下载走，核对时是满的`() {
        assertEquals(0f, downloadedFraction(UpdateDownload.Downloading(0, 200)), 0f)
        assertEquals(0.25f, downloadedFraction(UpdateDownload.Downloading(50, 200)), 0f)
        assertEquals(1f, downloadedFraction(UpdateDownload.Verifying), 0f)
        assertEquals(0f, downloadedFraction(UpdateDownload.Failed(UpdateError.NETWORK)), 0f)
    }

    @Test
    fun `发布里的大小不对时进度条不会超出`() {
        assertEquals(1f, downloadedFraction(UpdateDownload.Downloading(300, 200)), 0f)
        assertEquals(1f, downloadedFraction(UpdateDownload.Downloading(300, 0)), 0f)
    }
}
