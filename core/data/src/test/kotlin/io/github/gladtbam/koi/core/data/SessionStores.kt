package io.github.gladtbam.koi.core.data

import androidx.datastore.core.DataStore
import io.github.gladtbam.koi.core.model.Connections

/** 一个会话文件和用它的几个仓库，合在一起当一个用。 */
internal class SessionStores private constructor(file: SessionFile) :
    SessionRepository by DataStoreSessionRepository(file),
    AccountStore by DataStoreAccountStore(file),
    SettingsPinStore by DataStoreSettingsPinStore(file),
    ServerAddressStore by DataStoreServerAddressStore(file),
    CustomHeaders by DataStoreRouteSettings(file),
    ServerProxies by DataStoreRouteSettings(file) {

    constructor(
        store: DataStore<StoredSessions>,
        routes: ServerRouteTable = ServerRouteTable(Connections.System),
    ) : this(SessionFile(store, routes))
}
