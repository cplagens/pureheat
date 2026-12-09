/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import android.annotation.SuppressLint
import okhttp3.OkHttpClient
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * The server presented a certificate the system does not trust and that is not the pinned one.
 * [fingerprint] (SHA-256 of the leaf) is shown to the user; if they confirm it, it becomes the pin
 * (trust on first use, user decision 2026-12-09).
 */
class UntrustedCertificateException(val fingerprint: String, cause: Throwable? = null) :
    CertificateException("Untrusted certificate $fingerprint", cause)

object CertFingerprint {
    /** SHA-256 of the DER encoding, upper-case hex pairs joined by ':' (as browsers show it). */
    fun sha256(cert: X509Certificate): String = format(MessageDigest.getInstance("SHA-256").digest(cert.encoded))

    fun format(digest: ByteArray): String = digest.joinToString(":") { "%02X".format(it) }

    /** User/stored input → canonical form, or null if it is not a SHA-256 fingerprint. */
    fun normalize(raw: String): String? {
        val hex = raw.filter { it.isLetterOrDigit() }.uppercase()
        if (hex.length != 64 || hex.any { it !in "0123456789ABCDEF" }) return null
        return hex.chunked(2).joinToString(":")
    }

    /** Fingerprint of an [UntrustedCertificateException] anywhere in the cause chain of [t]. */
    fun untrusted(t: Throwable?): String? {
        var e = t
        var depth = 0
        while (e != null && depth++ < 10) {
            if (e is UntrustedCertificateException) return e.fingerprint
            e = e.cause
        }
        return null
    }
}

/**
 * Accepts what [system] trusts, plus exactly the leaf certificate with fingerprint [pin]
 * (self-signed HA certificates). Anything else fails with [UntrustedCertificateException].
 * Lint's CustomX509TrustManager is suppressed on purpose: every non-pinned chain goes through
 * Android's default trust manager.
 */
@SuppressLint("CustomX509TrustManager")
class PinnedTrustManager(private val system: X509TrustManager, private val pin: String?) : X509TrustManager {
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val leaf = chain?.firstOrNull() ?: throw CertificateException("Empty certificate chain")
        val fingerprint = CertFingerprint.sha256(leaf)
        if (pin != null && fingerprint == pin) return
        try {
            system.checkServerTrusted(chain, authType)
        } catch (e: CertificateException) {
            throw UntrustedCertificateException(fingerprint, e)
        }
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) =
        throw CertificateException("Client certificates are not used")

    override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers

    /** Host check: the pinned certificate is accepted for any host name (often an IP or `.local`). */
    fun hostnameVerifier(default: HostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier()) =
        HostnameVerifier { host, session ->
            val leaf = runCatching { session.peerCertificates.firstOrNull() as? X509Certificate }.getOrNull()
            (pin != null && leaf != null && CertFingerprint.sha256(leaf) == pin) || default.verify(host, session)
        }
}

object HaHttp {
    /** OkHttp client for Home Assistant: system trust + optional pinned certificate. */
    fun client(pin: String?): OkHttpClient {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(null as KeyStore?)
        val system = tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
        val trust = PinnedTrustManager(system, pin?.let(CertFingerprint::normalize))
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
        return OkHttpClient.Builder()
            .sslSocketFactory(ssl.socketFactory, trust)
            .hostnameVerifier(trust.hostnameVerifier())
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
