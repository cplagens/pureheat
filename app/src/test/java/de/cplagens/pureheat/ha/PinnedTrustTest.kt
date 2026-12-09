/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.X509TrustManager

class PinnedTrustTest {
    /** Throw-away self-signed test certificate (CN=ha.test), no secret. */
    private val cert = CertificateFactory.getInstance("X.509").generateCertificate(
        """
        -----BEGIN CERTIFICATE-----
        MIIBezCCASGgAwIBAgIUZbjNd0cxI/UEsrzWFhHpBRfkRY8wCgYIKoZIzj0EAwIw
        EjEQMA4GA1UEAwwHaGEudGVzdDAgFw0yNjEyMDkxOTUxMjZaGA8yMTI2MTExNTE5
        NTEyNlowEjEQMA4GA1UEAwwHaGEudGVzdDBZMBMGByqGSM49AgEGCCqGSM49AwEH
        A0IABO/OdCZlneKZsX721OK0PjVS1BiKowLOZxUO9oklxxYU3ishCIaZIBi50yEV
        86iVIrm5mgTJukXUK74lDMuzEmajUzBRMB0GA1UdDgQWBBSbXHLFqJshMxBwRDLz
        wq+9sitoCzAfBgNVHSMEGDAWgBSbXHLFqJshMxBwRDLzwq+9sitoCzAPBgNVHRMB
        Af8EBTADAQH/MAoGCCqGSM49BAMCA0gAMEUCIHGvezMU9kPwtVrLoqosQNt7J92Q
        EpZqEGdChW5beYxGAiEA2l0GdeKNGYAM3iChWxL7KqYcvSlF8qHmqX5nbD6zSJo=
        -----END CERTIFICATE-----
        """.trimIndent().byteInputStream(),
    ) as X509Certificate

    /** Value from `openssl x509 -fingerprint -sha256`. */
    private val fingerprint =
        "33:44:2B:51:77:C4:BA:3C:18:14:06:33:2C:66:96:AE:74:BA:D0:35:E8:07:FA:15:E0:10:D4:4A:29:3C:03:1D"

    private class FakeSystem(val trusts: Boolean) : X509TrustManager {
        var calls = 0
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            calls++
            if (!trusts) throw CertificateException("not trusted")
        }
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    @Test
    fun `fingerprint matches openssl`() {
        assertEquals(fingerprint, CertFingerprint.sha256(cert))
    }

    @Test
    fun `fingerprint input is normalised`() {
        assertEquals(fingerprint, CertFingerprint.normalize(fingerprint.lowercase().replace(":", " ")))
        assertEquals(fingerprint, CertFingerprint.normalize(fingerprint.replace(":", "")))
        assertNull(CertFingerprint.normalize("33:44:2B"))
        assertNull(CertFingerprint.normalize("ZZ" + fingerprint.drop(2)))
    }

    @Test
    fun `pinned certificate passes without the system`() {
        val system = FakeSystem(trusts = false)
        PinnedTrustManager(system, fingerprint).checkServerTrusted(arrayOf(cert), "ECDHE_ECDSA")
        assertEquals(0, system.calls)
    }

    @Test
    fun `system trusted certificate passes without a pin`() {
        val system = FakeSystem(trusts = true)
        PinnedTrustManager(system, null).checkServerTrusted(arrayOf(cert), "ECDHE_ECDSA")
        assertEquals(1, system.calls)
    }

    @Test
    fun `unknown certificate reports its fingerprint`() {
        val otherPin = CertFingerprint.normalize("00".repeat(32))
        for (pin in listOf(null, otherPin)) {
            val e = runCatching {
                PinnedTrustManager(FakeSystem(trusts = false), pin).checkServerTrusted(arrayOf(cert), "ECDHE_ECDSA")
            }.exceptionOrNull()
            assertTrue(e is UntrustedCertificateException)
            assertEquals(fingerprint, (e as UntrustedCertificateException).fingerprint)
        }
    }

    @Test
    fun `fingerprint is found in a wrapped handshake error`() {
        val wrapped = SSLHandshakeException("handshake").apply { initCause(UntrustedCertificateException(fingerprint)) }
        assertEquals(fingerprint, CertFingerprint.untrusted(wrapped))
        assertNull(CertFingerprint.untrusted(SSLHandshakeException("other")))
        assertNull(CertFingerprint.untrusted(null))
    }

    @Test
    fun `empty chain is rejected`() {
        val e = runCatching { PinnedTrustManager(FakeSystem(trusts = true), fingerprint).checkServerTrusted(emptyArray(), "RSA") }
        assertTrue(e.exceptionOrNull() is CertificateException)
    }

    @Test
    fun `credentials never print the token`() {
        val c = HaCredentials(HaClient.normalizeUrl("ha.example.org")!!, "secret-token", fingerprint)
        assertTrue("secret-token" !in c.toString())
    }
}
