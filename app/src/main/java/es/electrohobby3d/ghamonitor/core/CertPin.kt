// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - the certificate pin of a remote server: the SHA-256 of the public key of a certificate of the chain.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
//
// A pin is optional and adds to the normal check, never replaces it: the chain must first be trusted by the system and the name must match; only then is the pin compared. A pin of the
// public key of the server certificate changes whenever the key is renewed; a pin of the issuing certificate (an intermediate) survives renewals. Any certificate of the chain may match.
package es.electrohobby3d.ghamonitor.core

import java.io.IOException
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.X509TrustManager

object CertPin {
    private val HEX = Regex("^[0-9a-fA-F]{64}\$")

    /** `sha256/<base64>` (the form of the HPKP and curl) or 64 hexadecimal digits (colons and spaces allowed); null when it is neither. */
    fun parse(text: String): ByteArray? {
        val typed = text.trim()
        if (typed.startsWith("sha256/", ignoreCase = true)) {
            val bytes = try {
                Base64.getDecoder().decode(typed.substring(7).trim())
            } catch (e: IllegalArgumentException) {
                return null
            }
            return if (bytes.size == 32) bytes else null
        }
        val hex = typed.replace(":", "").replace(" ", "")
        if (!HEX.matches(hex)) return null
        return ByteArray(32) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    fun toText(pin: ByteArray): String = "sha256/" + Base64.getEncoder().encodeToString(pin)

    /** The SHA-256 of the SubjectPublicKeyInfo of a certificate. */
    fun spkiSha256(cert: X509Certificate): ByteArray = MessageDigest.getInstance("SHA-256").digest(cert.publicKey.encoded)

    /** True when there is no pin to keep, or when some certificate of the chain has one of the pinned keys. */
    fun matches(chain: List<X509Certificate>, pins: List<ByteArray>): Boolean =
        pins.isEmpty() || chain.any { cert -> val hash = spkiSha256(cert); pins.any { it.contentEquals(hash) } }
}

/** The chain is trusted but none of its keys is the pinned one. */
class PinMismatchException : CertificateException("the certificate does not match the pin")

/** The secure connection failed. It carries no address and no token: [pinMismatch] says whether it was the pin or the normal check of the certificate. */
class TlsException(val pinMismatch: Boolean) : IOException(if (pinMismatch) "pin mismatch" else "certificate not trusted")

/** Checks the chain the normal way first (the system authorities), and only then the pin. A name that does not match is refused by the connection itself. */
class PinningTrustManager(private val delegate: X509TrustManager, private val pins: List<ByteArray>) : X509TrustManager {
    @Throws(CertificateException::class)
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = delegate.checkClientTrusted(chain, authType)

    @Throws(CertificateException::class)
    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
        delegate.checkServerTrusted(chain, authType)
        if (!CertPin.matches(chain.toList(), pins)) throw PinMismatchException()
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = delegate.acceptedIssuers
}
