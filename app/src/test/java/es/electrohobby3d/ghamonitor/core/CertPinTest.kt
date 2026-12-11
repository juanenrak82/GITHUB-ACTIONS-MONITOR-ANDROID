package es.electrohobby3d.ghamonitor.core

import java.io.ByteArrayInputStream
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.X509TrustManager
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CertPinTest {
    // A throwaway certificate made only for these tests (its key was never kept); the pin below is its SPKI hash as openssl prints it.
    private val pem = """
        -----BEGIN CERTIFICATE-----
        MIIBWjCCAQGgAwIBAgIUA/iy7K1Ipoi2bxY/OnH5PewsyycwCgYIKoZIzj0EAwIw
        GzEZMBcGA1UEAwwQcGluLXRlc3QuaW52YWxpZDAgFw0yNjEyMDIxNTU5NDNaGA8y
        MTI2MTEwODE1NTk0M1owGzEZMBcGA1UEAwwQcGluLXRlc3QuaW52YWxpZDBZMBMG
        ByqGSM49AgEGCCqGSM49AwEHA0IABAVRAS7MOVrM4UGE6i+axLPnOXg/IvGB45Pw
        qpOGO3d7ODfUPGnhBqTF5WTfrMyv714VVq3km//YpzhgXw9iSCijITAfMB0GA1Ud
        DgQWBBSFyb5mk2CQkrzBAqrynq2JiJtqGjAKBggqhkjOPQQDAgNHADBEAiAudq7k
        70waw1m51S9Z6nW2jKF7qjgh4mvl8ekavYJuxgIgCfIBAyi7pryumIGNfE+0ymby
        joPHV5v9QOg/cU96Brs=
        -----END CERTIFICATE-----
    """.trimIndent()
    private val pinBase64 = "sha256/brboMx+9aihm9beLeDh9IhG911HOraVT0WSGgtfHveU="
    private val pinHex = "6eb6e8331fbd6a2866f5b78b78387d2211bdd751ceada553d1648682d7c7bde5"

    private fun cert(): X509Certificate = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(pem.toByteArray())) as X509Certificate

    private class FakeTrust(private val fail: Boolean) : X509TrustManager {
        var calls = 0
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            calls++
            if (fail) throw CertificateException("untrusted")
        }
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    @Test fun aPinCanBeTypedAsBase64OrAsHexWithColonsAndSpaces() {
        val fromBase64 = CertPin.parse("  $pinBase64 ")
        assertNotNull(fromBase64)
        assertArrayEquals(fromBase64, CertPin.parse(pinHex))
        assertArrayEquals(fromBase64, CertPin.parse(pinHex.uppercase().chunked(2).joinToString(":")))
        assertArrayEquals(fromBase64, CertPin.parse(pinHex.chunked(8).joinToString(" ")))
        assertEquals(pinBase64, CertPin.toText(fromBase64!!))
    }

    @Test fun somethingThatIsNotAPinIsRefused() {
        for (bad in listOf("", "sha256/", "sha256/abc", "sha1/$pinHex", pinHex.dropLast(1), pinHex.replaceRange(0, 1, "z"), "not a pin", "sha256/" + "A".repeat(100))) {
            assertNull(bad, CertPin.parse(bad))
        }
    }

    @Test fun theHashOfTheKeyIsTheOneOpensslPrints() {
        assertEquals(pinBase64, CertPin.toText(CertPin.spkiSha256(cert())))
    }

    @Test fun aChainMatchesWhenAnyCertificateHasAPinnedKeyAndNoPinMeansNothingToKeep() {
        val pin = CertPin.parse(pinHex)!!
        assertTrue(CertPin.matches(listOf(cert()), listOf(pin)))
        assertTrue(CertPin.matches(listOf(cert()), listOf(ByteArray(32), pin)))
        assertFalse(CertPin.matches(listOf(cert()), listOf(ByteArray(32))))
        assertTrue(CertPin.matches(listOf(cert()), emptyList()))
    }

    @Test fun theTrustManagerChecksTheChainFirstAndThenThePin() {
        val chain = arrayOf(cert())
        val trusted = FakeTrust(fail = false)
        PinningTrustManager(trusted, listOf(CertPin.parse(pinHex)!!)).checkServerTrusted(chain, "ECDHE_ECDSA")
        assertEquals(1, trusted.calls)
        assertThrows(PinMismatchException::class.java) { PinningTrustManager(FakeTrust(false), listOf(ByteArray(32))).checkServerTrusted(chain, "ECDHE_ECDSA") }
        // a chain the system does not trust is refused with the system's reason, even when the pin would match
        val untrusted = assertThrows(CertificateException::class.java) { PinningTrustManager(FakeTrust(true), listOf(CertPin.parse(pinHex)!!)).checkServerTrusted(chain, "ECDHE_ECDSA") }
        assertFalse(untrusted is PinMismatchException)
    }

    @Test fun aPinMismatchHiddenInTheCauseOfAHandshakeErrorIsRecognised() {
        val handshake = SSLHandshakeException("handshake failed").apply { initCause(PinMismatchException()) }
        assertTrue(HttpUrlTransport.causedByPin(handshake))
        assertFalse(HttpUrlTransport.causedByPin(SSLHandshakeException("PKIX path building failed")))
    }

    @Test fun theTlsErrorsCarryNoAddressAndNoToken() {
        for (pin in listOf(true, false)) {
            val text = TlsException(pin).message.orEmpty()
            assertFalse(text.contains("http") || text.contains("token") || text.any { it.isDigit() })
        }
    }
}
