package io.github.gladtbam.koi.core.data

/** [file] 里保存的每台服务器的地址，以及怎么用这些地址。 */
internal class DataStoreServerAddressStore(private val file: SessionFile) : ServerAddressStore {

    override suspend fun updateAddresses(serverId: String, transform: (List<String>) -> List<String>) {
        file.update { stored ->
            val known =
                stored.sessions.filter { it.server.id == serverId }.flatMap { it.server.allAddresses }.distinct()
            if (known.isEmpty()) return@update stored
            val addresses = transform(known).distinct()
            require(addresses.isNotEmpty())
            stored.withServer(serverId) { server ->
                server.copy(
                    baseUrl = server.baseUrl.takeIf { it in addresses } ?: addresses.first(),
                    addresses = addresses.takeIf { it.size > 1 }.orEmpty(),
                )
            }
        }
    }

    override suspend fun useAddress(serverId: String, stored: String, address: String) {
        file.update { sessions ->
            sessions.withServer(serverId) { server ->
                if (stored !in server.allAddresses) return@withServer server
                val addresses = server.allAddresses.map { if (it == stored) address else it }.distinct()
                server.copy(baseUrl = address, addresses = addresses.takeIf { it.size > 1 }.orEmpty())
            }
        }
    }

    override suspend fun setMacAddress(serverId: String, macAddress: String?) {
        file.update { stored -> stored.withServer(serverId) { it.copy(macAddress = macAddress) } }
    }

    override suspend fun setParallelLoading(serverId: String, enabled: Boolean) {
        file.update { stored -> stored.withServer(serverId) { it.copy(parallelLoading = enabled) } }
    }

    override suspend fun setFastestAddress(serverId: String, enabled: Boolean) {
        file.update { stored -> stored.withServer(serverId) { it.copy(fastestAddress = enabled) } }
    }

    override suspend fun addressSpeeds(serverId: String): MeasuredAddresses? = file.read().addressSpeeds[serverId]

    override suspend fun saveAddressSpeeds(serverId: String, speeds: MeasuredAddresses) {
        file.update { stored ->
            if (stored.sessions.none {
                    it.server.id == serverId
                }
            ) {
                stored
            } else {
                stored.copy(addressSpeeds = stored.addressSpeeds + (serverId to speeds))
            }
        }
    }

    override suspend fun isLanDeclined(serverId: String): Boolean = serverId in file.read().lanDeclined

    override suspend fun declineLan(serverId: String) = file.update { it.copy(lanDeclined = it.lanDeclined + serverId) }

    override suspend fun lanAsked(serverId: String): LanQuestionAsked? = file.read().lanAsked[serverId]

    override suspend fun rememberLanAsked(serverId: String, asked: LanQuestionAsked) =
        file.update { it.copy(lanAsked = it.lanAsked + (serverId to asked)) }
}
