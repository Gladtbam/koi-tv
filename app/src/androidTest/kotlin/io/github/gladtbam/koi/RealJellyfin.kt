package io.github.gladtbam.koi

import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

/**
 * 测试用的真的 Jellyfin，由 scripts/setup-test-jellyfin.py 准备好。这里从 Koi 外面看它、动它：
 * 管理员看 Koi 报告了什么、让它重启，另一个成员开组。
 */
internal class RealJellyfin(val address: String) {

    /** 登录后的一个人，像另一台设备上的客户端。 */
    inner class Member(private val name: String, password: String) {
        private val signedIn = JSONObject(
            request("POST", "/Users/AuthenticateByName", null, JSONObject().put("Username", name).put("Pw", password)),
        )
        val userId: String = signedIn.getJSONObject("User").getString("Id")
        private val token = signedIn.getString("AccessToken")

        fun get(path: String): String = request("GET", path, token)

        fun post(path: String, body: JSONObject = JSONObject()): String = request("POST", path, token, body)

        /** 登录的请求头和 Koi 的写法一样，只是设备不同。 */
        private fun request(method: String, path: String, token: String?, body: JSONObject? = null): String {
            val connection = URL(address + path).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = method
                connection.connectTimeout = TIMEOUT_MILLIS
                connection.readTimeout = TIMEOUT_MILLIS
                val credentials = listOfNotNull(
                    "Client=\"Koi test\"",
                    "Device=\"$name\"",
                    "DeviceId=\"koi-test-$name\"",
                    "Version=\"1\"",
                    token?.let { "Token=\"$it\"" },
                )
                connection.setRequestProperty("Authorization", "MediaBrowser " + credentials.joinToString())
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

    private val admin = Member("admin", "admin-password")
    val koi = Member(USER, PASSWORD)
    val guest by lazy { Member(GUEST, "guest-password") }

    /** 叫 [name] 的影片；没有时为 null。 */
    fun film(name: String): String? = JSONObject(admin.get("/Items?recursive=true&includeItemTypes=Movie"))
        .getJSONArray("Items").objects().firstOrNull { it.getString("Name") == name }?.getString("Id")

    /** [film] 在 Koi 登录的账号下看到了哪里，毫秒。 */
    fun watchedMillis(film: String): Long =
        JSONObject(koi.get("/Items/$film")).getJSONObject("UserData").getLong("PlaybackPositionTicks") / TICKS

    fun forgetProgress(film: String) {
        val nothing = JSONObject().put("PlaybackPositionTicks", 0).put("Played", false)
        koi.post("/UserItems/$film/UserData", nothing)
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

    /** 一起看的组 [name] 里有谁，没有这个组时为空。 */
    fun groupMembers(name: String): Set<String> = JSONArray(guest.get("/SyncPlay/List")).objects()
        .filter { it.getString("GroupName") == name }
        .flatMap { group -> group.getJSONArray("Participants").let { names -> List(names.length(), names::getString) } }
        .toSet()

    fun restart() {
        admin.post("/System/Restart")
    }

    fun isUp(): Boolean = runCatching { admin.get("/System/Info") }.isSuccess

    private fun JSONArray.objects(): List<JSONObject> = List(length(), ::getJSONObject)

    data class Playing(val film: String, val millis: Long, val paused: Boolean)

    companion object {
        /** 和 scripts/setup-test-jellyfin.py 里的一致。 */
        const val USER = "koi"
        const val PASSWORD = "koi-password"
        const val GUEST = "guest"
        const val FILM = "测试影片"
        const val DOOMED = "待删除的影片"

        /** Jellyfin 的时间单位是 100 纳秒。 */
        const val TICKS = 10_000L
        private const val TIMEOUT_MILLIS = 10_000
    }
}
