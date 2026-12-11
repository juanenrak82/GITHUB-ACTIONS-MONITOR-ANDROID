// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - the real network: one HttpURLConnection per request, no redirects, a limit on the size of the answer.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
package es.electrohobby3d.ghamonitor.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.security.KeyStore
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

class HttpUrlTransport(private val api: ApiConfig, private val pins: List<ByteArray> = emptyList()) : Transport {
    private val pinnedFactory: SSLSocketFactory? by lazy { if (pins.isEmpty()) null else pinnedSocketFactory(pins) }

    @Throws(IOException::class)
    override fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpResult {
        val target = URL(url)
        val connection = (if (goesDirect(url)) target.openConnection(Proxy.NO_PROXY) else target.openConnection()) as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = api.connectTimeoutMs
            connection.readTimeout = api.readTimeoutMs
            connection.instanceFollowRedirects = false      // the token must never follow a redirect to another host
            connection.useCaches = false
            // With a pin the certificate is checked the normal way first and then against the pin; the check of the name stays the default one. Without a pin nothing is changed.
            if (connection is HttpsURLConnection) pinnedFactory?.let { connection.sslSocketFactory = it }
            for ((name, value) in headers) connection.setRequestProperty(name, value)
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status >= 400) connection.errorStream else connection.inputStream
            val text = if (stream == null) "" else String(readLimited(stream, api.maxResponseBytes), Charsets.UTF_8)
            return HttpResult(status, text)
        } catch (e: SSLException) {
            throw TlsException(causedByPin(e))     // no address and no token in what is thrown
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        /** A socket factory whose trust manager checks the chain with the system authorities and then the pins. */
        fun pinnedSocketFactory(pins: List<ByteArray>): SSLSocketFactory {
            val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            factory.init(null as KeyStore?)
            val system = factory.trustManagers.filterIsInstance<X509TrustManager>().first()
            val context = SSLContext.getInstance("TLS")
            context.init(null, arrayOf<TrustManager>(PinningTrustManager(system, pins)), null)
            return context.socketFactory
        }

        /** True when the pin check, and not the normal check of the certificate, ended the handshake. */
        fun causedByPin(error: Throwable): Boolean {
            var current: Throwable? = error
            var depth = 0
            while (current != null && depth < 8) {
                if (current is PinMismatchException) return true
                current = current.cause
                depth++
            }
            return false
        }

        /** Plain http is only used on the home network: it never goes through the proxy of the phone, which would read the token. https may use it (it only sees the tunnel). */
        fun goesDirect(url: String): Boolean = url.startsWith("http://", ignoreCase = true)

        /** Reads at most [limit] bytes; one more byte than that is an error (an answer that large is not from a monitor). */
        @Throws(IOException::class)
        fun readLimited(stream: InputStream, limit: Int): ByteArray {
            stream.use {
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = it.read(buffer)
                    if (n < 0) break
                    if (out.size() + n > limit) throw IOException("answer too large")
                    out.write(buffer, 0, n)
                }
                return out.toByteArray()
            }
        }
    }
}
