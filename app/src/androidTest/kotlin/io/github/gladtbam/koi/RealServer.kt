package io.github.gladtbam.koi

import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

/**
 * 测试用的真的服务器，由 scripts/setup-test-server.py 准备好。这里从 Koi 外面看它、动它：
 * 管理员看 Koi 报告了什么、让它重启，另一个成员做别的。
 */
internal abstract class RealServer(val address: String) {

    /** 接口都在这个地址下面。 */
    protected open val api: String get() = address

    /** 登录的请求头，和 Koi 的写法一样，只是设备不同。 */
    protected abstract fun credentials(device: String, token: String?): Map<String, String>

    /** [member] 看到的影片 [film]。 */
    protected abstract fun itemPath(member: Member, film: String): String

    protected abstract fun userDataPath(member: Member, film: String): String

    /** 登录后的一个人，像另一台设备上的客户端。 */
    inner class Member(private val name: String, password: String) {
        private val signedIn = JSONObject(
            request("POST", "/Users/AuthenticateByName", null, JSONObject().put("Username", name).put("Pw", password)),
        )
        val userId: String = signedIn.getJSONObject("User").getString("Id")
        private val token = signedIn.getString("AccessToken")

        fun get(path: String): String = request("GET", path, token)

        fun post(path: String, body: JSONObject = JSONObject()): String = request("POST", path, token, body)

        private fun request(method: String, path: String, token: String?, body: JSONObject? = null): String {
            val connection = URL(api + path).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = method
                connection.connectTimeout = TIMEOUT_MILLIS
                connection.readTimeout = TIMEOUT_MILLIS
                credentials(name, token).forEach(connection::setRequestProperty)
                if (body != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { it.write(body.toString().toByteArray()) }
                }
                check(connection.responseCode in 200..299) { "$method $path 回了 ${connection.responseCode}" }
                return connection.inputStream.use { it.readBytes().decodeToString() }
            } finally {
                connection.disconnect()
            }
        }
    }

    private val admin by lazy { Member("admin", "admin-password") }
    val koi by lazy { Member(USER, PASSWORD) }
    val guest by lazy { Member(GUEST, "guest-password") }

    /** 叫 [name] 的影片；没有时为 null。 */
    fun film(name: String): String? = JSONObject(admin.get("/Items?Recursive=true&IncludeItemTypes=Movie"))
        .getJSONArray("Items").objects().firstOrNull { it.getString("Name") == name }?.getString("Id")

    /** [film] 在 Koi 登录的账号下看到了哪里，毫秒。 */
    fun watchedMillis(film: String): Long =
        JSONObject(koi.get(itemPath(koi, film))).getJSONObject("UserData").getLong("PlaybackPositionTicks") / TICKS

    fun forgetProgress(film: String) {
        val nothing = JSONObject().put("PlaybackPositionTicks", 0).put("Played", false)
        koi.post(userDataPath(koi, film), nothing)
    }

    /** Koi 报告给服务器的：正在放什么、放到哪里。没有在放时为 null。 */
    fun playing(): Playing? = sessions().firstOrNull { it.has("NowPlayingItem") }?.let { session ->
        val state = session.getJSONObject("PlayState")
        Playing(
            film = session.getJSONObject("NowPlayingItem").getString("Id"),
            millis = state.optLong("PositionTicks") / TICKS,
            paused = state.getBoolean("IsPaused"),
        )
    }

    /** Koi 连着服务器的推送，服务器能遥控它。 */
    fun reachesKoi(): Boolean = sessions().any { it.getBoolean("SupportsRemoteControl") }

    private fun sessions() = JSONArray(admin.get("/Sessions")).objects()
        .filter { it.optString("UserName") == USER && it.optString("Client") == "Koi" }

    fun restart() {
        admin.post("/System/Restart")
    }

    fun isUp(): Boolean = runCatching { admin.get("/System/Info") }.isSuccess

    protected fun JSONArray.objects(): List<JSONObject> = List(length(), ::getJSONObject)

    data class Playing(val film: String, val millis: Long, val paused: Boolean)

    companion object {
        /** 和 scripts/setup-test-server.py 里的一致。 */
        const val USER = "koi"
        const val PASSWORD = "koi-password"
        const val GUEST = "guest"
        const val FILM = "测试影片"
        const val DOOMED = "待删除的影片"

        /** 两种服务器的时间单位都是 100 纳秒。 */
        const val TICKS = 10_000L
        private const val TIMEOUT_MILLIS = 10_000

        internal fun client(device: String) =
            "Client=\"Koi test\", Device=\"$device\", DeviceId=\"koi-test-$device\", Version=\"1\""
    }
}

internal class RealJellyfin(address: String) : RealServer(address) {

    override fun credentials(device: String, token: String?): Map<String, String> {
        val signedIn = token?.let { ", Token=\"$it\"" }.orEmpty()
        return mapOf("Authorization" to "MediaBrowser ${client(device)}$signedIn")
    }

    override fun itemPath(member: Member, film: String) = "/Items/$film"

    override fun userDataPath(member: Member, film: String) = "/UserItems/$film/UserData"

    /** 一起看的组 [name] 里有谁，没有这个组时为空。 */
    fun groupMembers(name: String): Set<String> = JSONArray(guest.get("/SyncPlay/List")).objects()
        .filter { it.getString("GroupName") == name }
        .flatMap { group -> group.getJSONArray("Participants").let { names -> List(names.length(), names::getString) } }
        .toSet()
}

internal class RealEmby(address: String) : RealServer(address) {

    override val api: String get() = "$address/emby"

    override fun credentials(device: String, token: String?): Map<String, String> =
        mapOf("X-Emby-Authorization" to "Emby ${client(device)}") + listOfNotNull(token?.let { "X-Emby-Token" to it })

    override fun itemPath(member: Member, film: String) = "/Users/${member.userId}/Items/$film"

    override fun userDataPath(member: Member, film: String) = "${itemPath(member, film)}/UserData"
}
