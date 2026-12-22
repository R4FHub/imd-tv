package org.imdtv.iptvtv.data.net

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.net.ssl.SSLHandshakeException

class LenientTlsTest {
    private val server = MockWebServer().apply {
        val cert = HeldCertificate.Builder().commonName("panel.invalid").build() // self-signed, wrong host
        useHttps(HandshakeCertificates.Builder().heldCertificate(cert).build().sslSocketFactory(), false)
        start()
    }
    @After fun tearDown() = server.shutdown()

    private fun get(client: OkHttpClient) = client.newCall(Request.Builder().url(server.url("/x")).build()).execute().use { it.body!!.string() }

    @Test fun strictClientRefusesASelfSignedPanel() {
        server.enqueue(MockResponse().setBody("ok"))
        try { get(OkHttpClient()); throw AssertionError("expected a handshake failure") } catch (_: SSLHandshakeException) { }
    }

    @Test fun iptvClientAcceptsIt() {
        server.enqueue(MockResponse().setBody("ok"))
        val c = OkHttpClient.Builder().sslSocketFactory(LenientTls.socketFactory, LenientTls.trustManager).hostnameVerifier(LenientTls.hostnames).build()
        assertEquals("ok", get(c))
        assertTrue(server.hostName in LenientTls.untrusted) // the add form warns about this host
    }
}
