package io.github.gladtbam.koi.feature.settings.update

import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.DownloadMirror
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.data.normalizeMirrorAddress
import io.github.gladtbam.koi.feature.settings.TestedAddressViewModel
import javax.inject.Inject

/** 设置里的“下载镜像”。 */
@HiltViewModel
class MirrorViewModel @Inject constructor(private val mirror: DownloadMirror, localNetwork: LocalNetworkAccess) :
    TestedAddressViewModel(mirror.address, localNetwork) {
    override fun normalize(text: String): String? = normalizeMirrorAddress(text)

    override fun store(address: String?) = mirror.set(address)

    override suspend fun works(address: String): Boolean = mirror.works(address)
}
