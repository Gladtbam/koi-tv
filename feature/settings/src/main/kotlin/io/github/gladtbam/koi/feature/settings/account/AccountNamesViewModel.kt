package io.github.gladtbam.koi.feature.settings.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.feature.settings.cleanName
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** “账号名称和顺序”里的一个账号。 */
data class NamedAccount(
    val key: String,
    /** 界面上显示的名字。 */
    val name: String,
    /** 服务器上的用户名。 */
    val userName: String,
    val serverName: String,
    val avatar: ItemImage?,
    /** [name] 是用户自己起的。 */
    val renamed: Boolean,
)

/** 对一个账号能做的事，面板里按这个顺序列出。 */
enum class AccountNameAction { RENAME, MOVE_UP, MOVE_DOWN, RESTORE }

/**
 * 一共 [count] 个账号时，能对这一个做的事。到头了也照样列出上移和下移：连着按几次移动时，
 * 焦点所在的那一项不能换成别的。
 */
internal fun NamedAccount.actions(count: Int): List<AccountNameAction> = AccountNameAction.entries.filter {
    when (it) {
        AccountNameAction.RENAME -> true
        AccountNameAction.MOVE_UP, AccountNameAction.MOVE_DOWN -> count > 1
        AccountNameAction.RESTORE -> renamed
    }
}

/** 给账号起名字、调整顺序。只改这台电视上的显示，不改服务器上的用户名。 */
@HiltViewModel
class AccountNamesViewModel @Inject constructor(private val sessions: SessionRepository) : ViewModel() {

    val accounts: StateFlow<List<NamedAccount>> = sessions.sessions
        .map { all ->
            all.map {
                NamedAccount(
                    it.key,
                    it.displayName,
                    it.userName,
                    it.server.name,
                    it.avatar,
                    renamed = it.nickname != null,
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** 空的、和用户名一样的，就是不起名字。 */
    fun rename(key: String, name: String) {
        val nickname = cleanName(name, MAX_LENGTH)
        viewModelScope.launch {
            sessions.update(key) {
                it.copy(nickname = nickname.takeUnless { new -> new.isEmpty() || new == it.userName })
            }
        }
    }

    fun restore(key: String) = rename(key, "")

    fun move(key: String, offset: Int) {
        viewModelScope.launch { sessions.move(key, offset) }
    }

    internal companion object {
        const val MAX_LENGTH = 30
    }
}
