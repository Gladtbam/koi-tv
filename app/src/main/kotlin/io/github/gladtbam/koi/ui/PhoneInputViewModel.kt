package io.github.gladtbam.koi.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.lan.LanPageController
import io.github.gladtbam.koi.core.data.lan.LanPageState
import io.github.gladtbam.koi.core.data.lan.PhoneInputServer
import io.github.gladtbam.koi.core.data.network.LocalNetworkAccess
import io.github.gladtbam.koi.core.model.PhoneField
import io.github.gladtbam.koi.core.ui.PhoneInput
import io.github.gladtbam.koi.core.ui.PhoneInputPage
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** 各个页面上“用手机输入”的网页，同时只开一个。 */
@HiltViewModel
class PhoneInputViewModel @Inject constructor(private val server: PhoneInputServer, localNetwork: LocalNetworkAccess) :
    ViewModel(),
    PhoneInput {

    private val lanPage = LanPageController(server, localNetwork, viewModelScope)

    override val page: StateFlow<PhoneInputPage> = lanPage.state.map(::pageOf)
        .stateIn(viewModelScope, SharingStarted.Eagerly, PhoneInputPage())

    override val answers: Flow<Map<PhoneField, String>> = server.answers

    override fun open(form: Map<PhoneField, String>) {
        server.form = form
        lanPage.start()
    }

    override fun close() {
        lanPage.stop()
        server.form = emptyMap()
    }

    override fun onCleared() = close()

    private fun pageOf(state: LanPageState) = PhoneInputPage(
        urls = state.addresses,
        failed = state == LanPageState.Failed,
        notAllowed = state == LanPageState.NotAllowed,
    )
}
