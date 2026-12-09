/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Home Assistant login: base URL, access token, optional pinned certificate fingerprint. */
data class HaCredentials(val baseUrl: HttpUrl, val token: String, val pin: String? = null) {
    override fun toString() = "HaCredentials($baseUrl, token=***, pin=$pin)"
}

/**
 * Stores the HA login in app-private prefs. The token can do far more than read the heating, so it
 * is encrypted with an AES-GCM key from the Android Keystore (never leaves the device; backups are
 * off anyway). If the key is gone (e.g. device reset), [load] returns null → log in again.
 */
class HaCredentialStore(context: Context) {
    private val prefs = context.getSharedPreferences("ha_credentials", Context.MODE_PRIVATE)

    fun load(): HaCredentials? {
        val url = prefs.getString(KEY_URL, null)?.toHttpUrlOrNull()?.takeIf { it.isHttps } ?: return null
        val token = prefs.getString(KEY_TOKEN, null)?.let(::decrypt) ?: return null
        val pin = prefs.getString(KEY_PIN, null)?.let(CertFingerprint::normalize)
        return HaCredentials(url, token, pin)
    }

    fun save(credentials: HaCredentials) {
        require(credentials.baseUrl.isHttps) { "Home Assistant only via https" }
        prefs.edit {
            putString(KEY_URL, credentials.baseUrl.toString())
            putString(KEY_TOKEN, encrypt(credentials.token))
            putString(KEY_PIN, credentials.pin?.let(CertFingerprint::normalize))
        }
    }

    /** Logout: drops URL, token and pin and deletes the Keystore key. */
    fun clear() {
        prefs.edit { clear() }
        runCatching { keyStore().deleteEntry(KEY_ALIAS) }
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(sealed, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String? = runCatching {
        val sealed = Base64.decode(stored, Base64.NO_WRAP)
        val key = keyStore().getKey(KEY_ALIAS, null) as? SecretKey ?: return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, sealed, 0, IV_BYTES))
        String(cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES), Charsets.UTF_8)
    }.getOrNull()

    private fun keyStore() = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun key(): SecretKey {
        (keyStore().getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).run {
            init(spec)
            generateKey()
        }
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "pureheat_ha_token"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val KEY_URL = "base_url"
        const val KEY_TOKEN = "token"
        const val KEY_PIN = "cert_pin"
    }
}
