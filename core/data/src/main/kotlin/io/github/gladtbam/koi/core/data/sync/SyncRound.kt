package io.github.gladtbam.koi.core.data.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** 一个账号在这台电视上同步到了哪里。 */
@Serializable
internal data class SyncProgress(
    /** 开同步时随机起的编号，服务器上用它记这台电视写过几次。和设备无关，每次重新开都换。 */
    val tv: String,
    val writes: Int = 0,
    /** 上次和服务器一致时的内容，和它不同的就是这台电视上改过、还没写到服务器上的。null 时每一项都要写上去。 */
    val synced: JsonObject? = null,
    /** 第 [writes] 次写上去的内容，还不知道有没有留在服务器上；确认以后就成了 [synced]。 */
    val unconfirmed: JsonObject? = null,
)

/**
 * 一次同步怎么做：读到服务器上的一份之后，电视上换成什么、往服务器上写什么。只算，不读写。
 *
 * 规则：
 * - 逐项比，不是整份。这台电视改过的用电视上的，没改过的用服务器上的，两台电视各改各的都留得下来。
 * - 两台都改了同一项时，后写到服务器上的算数：断网时改的，连上后写上去时仍然算新的。不看电视的时钟，很多盒子的时钟不准。
 * - 服务器是整份替换的，两台电视几乎同时写时，先写的会被后写的盖掉。写的时候在服务器上记下自己写了第几次，
 *   下次读到的次数不对，就知道那次没留下来，当作没写过，再写一次。
 * - 换上服务器来的设置后，电视上的内容就是新的 [SyncProgress.synced]，不算改动，不会再写回去。
 */
internal class SyncRules(private val codec: SyncedSettingsCodec) {

    private val merge = SettingsMerge(codec.defaults)

    fun encode(settings: SyncedSettings): JsonObject = codec.encode(settings)

    /** 电视上改过、还没写上去（或者不知道写上去没有之后又改了）。 */
    fun hasChanges(progress: SyncProgress, settings: SyncedSettings): Boolean {
        val known = progress.unconfirmed ?: progress.synced ?: return true
        return upToDate(known) != codec.encode(settings)
    }

    /** 把记着的内容换成这个版本的写法：升级后多出来的字段，原来的记录里没有，和默认值一样就是没改过。 */
    private fun upToDate(content: JsonObject): JsonObject =
        codec.rewriteRows(merge.complete(codec.fillDerived(content), codec.defaults))

    /** [current] 是电视上现在的设置。[apply] 为 false 时电视上的先不动（正在播放），服务器上变了的留到下一次。 */
    fun plan(progress: SyncProgress, server: ServerSettings, current: SyncedSettings, apply: Boolean = true): SyncPlan {
        val local = codec.encode(current)
        val kept = progress.unconfirmed?.takeIf { server.writesOf(progress.tv) >= progress.writes } ?: progress.synced
        val base = kept?.let(::upToDate)
        val theirs = codec.fillDerived(server.content)
        val merged = merge.merge(theirs, base, local)
        // 别的版本没写的、坏了的字段，用电视上的补齐
        val completed = merge.complete(merged, local)
        val settings = if (apply) codec.decode(completed, current) else current
        val result = codec.encode(settings)

        val changed = merged.filter { (section, value) -> value != theirs[section] }.keys
        if (changed.isEmpty()) {
            return SyncPlan(settings, progress.copy(synced = result, unconfirmed = null), emptyMap(), local, completed)
        }
        val writes = maxOf(progress.writes, server.writesOf(progress.tv)) + 1
        val next = progress.copy(
            writes = writes,
            // 没留下来时要再写一次，所以这几项还记着改之前的
            synced = base?.let { merge.merge(server = result, base = local, local = it) },
            unconfirmed = result,
        )
        val sections = completed.filterKeys { it in changed }.mapValues { (_, value) -> value as JsonObject }
        return SyncPlan(settings, next, server.changes(sections, progress.tv, writes), local, completed)
    }

    /** 算完 [plan] 之后电视上又改了的话，把 [plan] 换到现在的 [current] 上，刚改的留着。 */
    fun settle(plan: SyncPlan, current: SyncedSettings): SyncedSettings {
        val local = codec.encode(current)
        // 按 [current] 解出来：不同步的几项（夜间模式、缓冲大小等）可能也刚改过，不能换回算的时候的
        if (local == plan.local) return codec.decode(plan.completed, current)
        return codec.decode(merge.complete(merge.merge(plan.completed, plan.local, local), local), current)
    }

    /** 整台电视共用的几组，换账号时存起来、换回来。首页布局本来就按账号分，不在里面。 */
    fun shared(settings: SyncedSettings): JsonObject = JsonObject(codec.encode(settings) - SyncedSettingsCodec.HOME)

    /** 把 [shared] 存下的换到 [current] 上；存的时候还没有的字段用默认值。 */
    fun withShared(current: SyncedSettings, shared: JsonObject): SyncedSettings = codec.decode(
        JsonObject(merge.complete(codec.fillDerived(shared), codec.defaults) - SyncedSettingsCodec.HOME),
        current,
    )

    fun isSame(one: SyncedSettings, other: SyncedSettings): Boolean = codec.encode(one) == codec.encode(other)
}

/**
 * [settings] 是电视上要换成的设置，[progress] 是之后记下的进度，[changes] 是要写到服务器上的键，空的就不用写。
 * [local] 和 [completed] 只给 [SyncRules.settle] 用。
 */
internal class SyncPlan(
    val settings: SyncedSettings,
    val progress: SyncProgress,
    val changes: Map<String, String>,
    val local: JsonObject,
    val completed: JsonObject,
)
