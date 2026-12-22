package org.imdtv.iptvtv.data.net

import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import java.net.Socket

/**
 * IPTV panels often serve HTTPS with a self-signed or half-chained certificate (Reddit, 22 Dec: "Trust anchor for
 * certification path not found" on a playlist TiviMate accepts). The system's check runs first; when it fails the
 * certificate is accepted anyway, as other IPTV players do. Only for IPTV traffic: media servers, TMDB, Stremio and
 * the updater keep the strict client.
 */
object LenientTls {
    private val system: X509TrustManager = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        .apply { init(null as KeyStore?) }.trustManagers.filterIsInstance<X509TrustManager>().first()

    /** Hosts whose certificate the system refused and this accepted: adding such a playlist shows a warning. */
    val untrusted: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    // Extended, so the platform hands over the connection: its host is what [untrusted] records.
    val trustManager: X509TrustManager = object : X509ExtendedTrustManager() {
        private fun check(host: String?, strict: () -> Unit) {
            try { strict() } catch (_: CertificateException) { host?.let(untrusted::add) }
        }
        private val ext = system as? X509ExtendedTrustManager
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = check(null) { system.checkServerTrusted(chain, authType) }
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket?) =
            check((socket as? SSLSocket)?.handshakeSession?.peerHost) { ext?.checkServerTrusted(chain, authType, socket) ?: system.checkServerTrusted(chain, authType) }
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine?) =
            check(engine?.peerHost) { ext?.checkServerTrusted(chain, authType, engine) ?: system.checkServerTrusted(chain, authType) }
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = system.checkClientTrusted(chain, authType)
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket?) = system.checkClientTrusted(chain, authType)
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine?) = system.checkClientTrusted(chain, authType)
        override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers
    }

    val socketFactory: SSLSocketFactory = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustManager), null) }.socketFactory

    /** A self-signed panel certificate rarely names the host it is served on. */
    val hostnames = HostnameVerifier { _, _ -> true }

    /**
     * The player's HTTP (Media3's DefaultHttpDataSource) opens HttpsURLConnection, which has no per-request TLS setting.
     * Nothing else in the app uses HttpsURLConnection (OkHttp everywhere else), so this reaches the player only.
     * shortcut: media server streams in the player get the fallback too, move the player to OkHttpDataSource if that matters.
     */
    fun forPlayer() {
        HttpsURLConnection.setDefaultSSLSocketFactory(socketFactory)
        HttpsURLConnection.setDefaultHostnameVerifier(hostnames)
    }
}
