package io.github.gladtbam.koi.core.data.certificates

import android.content.Context
import androidx.core.content.edit
import io.github.gladtbam.koi.core.data.SessionRepository
import javax.inject.Inject
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 证书的指纹不是秘密，和其他数据一样不参与备份。 */
internal class PreferencesPinStore(context: Context) : PinStore {
    private val prefs = context.getSharedPreferences("koi_certificates", Context.MODE_PRIVATE)

    override fun get(endpoint: String): String? = prefs.getString(endpoint, null)

    override fun set(endpoint: String, sha256: String) = prefs.edit { putString(endpoint, sha256) }

    override fun remove(endpoint: String) = prefs.edit { remove(endpoint) }

    override fun endpoints(): Set<String> = prefs.all.keys.toSet()
}

/** 应用启动时装上证书验证，在第一次联网之前。 */
class CertificateSetup @Inject internal constructor(
    private val certificates: PinnedCertificates,
    private val sessions: SessionRepository,
) {
    fun start(scope: CoroutineScope) {
        // 播放器、测网速和字体下载用的是系统自带的 HttpURLConnection
        HttpsURLConnection.setDefaultSSLSocketFactory(certificates.socketFactory)
        HttpsURLConnection.setDefaultHostnameVerifier(certificates.hostnameVerifier)
        scope.launch { certificates.keepOnly(sessions.sessions.first()) }
    }
}
