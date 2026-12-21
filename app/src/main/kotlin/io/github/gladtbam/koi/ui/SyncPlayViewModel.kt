package io.github.gladtbam.koi.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.data.syncplay.SyncPlay
import io.github.gladtbam.koi.core.data.syncplay.SyncPlayState
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.SyncPlayAccess
import io.github.gladtbam.koi.core.model.SyncPlayGroup
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 一起看面板里的组列表。 */
sealed interface GroupList {
    data object Loading : GroupList

    data class Loaded(val groups: List<SyncPlayGroup>) : GroupList

    data class Failed(val error: ServerError) : GroupList
}

/**
 * 左侧导航的“一起看”和它的面板：列出服务器上的组，新建、加入、离开。
 * 加入、新建的结果从服务器的消息回来（[SyncPlay.state]），这里只发请求。
 */
@HiltViewModel
class SyncPlayViewModel @Inject constructor(
    sessionRepository: SessionRepository,
    private val syncPlay: SyncPlay,
) : ViewModel() {

    val access: StateFlow<SyncPlayAccess> = syncPlay.access

    val state: StateFlow<SyncPlayState> = syncPlay.state

    /** 当前账号的用户名，新建组时用来起名字。 */
    val userName: StateFlow<String?> = sessionRepository.activeSession
        .map { it?.userName }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _groups = MutableStateFlow<GroupList>(GroupList.Loading)
    val groups: StateFlow<GroupList> = _groups.asStateFlow()

    private val _requestFailed = MutableStateFlow(false)

    /** 刚才的新建、加入或离开没有发出去。 */
    val requestFailed: StateFlow<Boolean> = _requestFailed.asStateFlow()

    private var loadJob: Job? = null

    /** 打开面板时读一次服务器上的组。 */
    fun refresh() {
        _requestFailed.value = false
        loadGroups()
    }

    private fun loadGroups() {
        loadJob?.cancel()
        _groups.value = GroupList.Loading
        loadJob = viewModelScope.launch {
            _groups.value = when (val result = syncPlay.groups()) {
                is ServerResult.Success -> GroupList.Loaded(result.value)
                is ServerResult.Failure -> GroupList.Failed(result.error)
            }
        }
    }

    fun create(name: String) = request { syncPlay.create(name) }

    fun join(groupId: String) = request { syncPlay.join(groupId) }

    /** 离开后重新读一次组列表，可以接着加入别的组。 */
    fun leave() {
        _requestFailed.value = false
        viewModelScope.launch {
            val failed = syncPlay.leave() is ServerResult.Failure
            loadGroups()
            // 重新读组列表不能把“没有发出去”的提示清掉
            _requestFailed.value = failed
        }
    }

    /** 在组里时让整个组从 [request] 开始播，返回 true；不在组里返回 false，由调用方自己打开播放页。 */
    fun playInGroup(request: PlaybackRequest): Boolean = syncPlay.playInGroup(request)

    private fun request(block: suspend () -> ServerResult<Unit>) {
        _requestFailed.value = false
        viewModelScope.launch {
            _requestFailed.value = block() is ServerResult.Failure
        }
    }
}
