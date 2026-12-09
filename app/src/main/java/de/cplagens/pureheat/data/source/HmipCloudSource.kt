/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.data.source

import android.content.Context
import android.util.Log
import de.cplagens.pureheat.BuildConfig
import de.cplagens.pureheat.data.Credentials
import de.cplagens.pureheat.data.demo.DemoHome
import de.cplagens.pureheat.hmip.ControlMode
import de.cplagens.pureheat.hmip.HeatingCloud
import de.cplagens.pureheat.hmip.HeatingProfile
import de.cplagens.pureheat.hmip.HeatingProfileCodec
import de.cplagens.pureheat.hmip.HeatingState
import de.cplagens.pureheat.hmip.HeatingStateParser
import de.cplagens.pureheat.hmip.HmipClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

/**
 * Homematic IP cloud (or the offline [de.cplagens.pureheat.data.demo.DemoCloud] when [cloud] is the
 * demo): JSON calls via [HeatingCloud], parsing via [HeatingStateParser] / [HeatingProfileCodec].
 */
class HmipCloudSource(
    private val context: Context,
    private val creds: Credentials,
    private val cloud: HeatingCloud,
    /** Server lookup; not used in the demo. */
    private val client: HmipClient,
    private val server: RestServerCache,
) : HeatingSource {
    private val isDemo = DemoHome.isDemo(creds.sgtin)

    override val capabilities = SourceCapabilities.ALL

    override suspend fun fetchState(): HeatingState = api { rest ->
        val raw = cloud.getCurrentState(creds.sgtin, creds.authToken, rest)
        // Raw state for checking field names on real hardware: adb logcat -s PureHeat
        if (BuildConfig.DEBUG) Log.d(TAG, raw.toString())
        // Logcat truncates long lines; the full dump is readable with
        // adb exec-out run-as de.cplagens.pureheat cat files/last_state.json
        debugDump(DEBUG_DUMPS[0], raw)
        HeatingStateParser.parse(raw)
    }

    override suspend fun loadProfile(roomId: String, index: String, profileId: String): HeatingProfile = api { rest ->
        val raw = cloud.getProfile(creds.sgtin, creds.authToken, rest, roomId, index, profileId)
        debugDump(DEBUG_DUMPS[1], raw)
        HeatingProfileCodec.parse(raw, roomId, index)
    }

    override suspend fun saveProfile(profile: HeatingProfile) = api { rest ->
        cloud.updateProfile(
            creds.sgtin, creds.authToken, rest, profile.groupId, profile.index, HeatingProfileCodec.encode(profile),
        )
    }

    /**
     * There is no documented rename endpoint; the name travels in the profile object of
     * `updateProfile` (days unchanged).
     */
    override suspend fun renameProfile(current: HeatingProfile, name: String) = api { rest ->
        cloud.updateProfile(
            creds.sgtin, creds.authToken, rest, current.groupId, current.index,
            JsonObject(current.raw + ("name" to JsonPrimitive(name))),
        )
    }

    override suspend fun activateProfile(roomId: String, index: String) = api { rest ->
        cloud.setActiveProfile(creds.sgtin, creds.authToken, rest, roomId, index)
    }

    /** Mode first, then the setpoint (in automatic mode a setpoint only lasts until the next switch). */
    override suspend fun setManual(roomId: String, temperature: Double) = api { rest ->
        cloud.setControlMode(creds.sgtin, creds.authToken, rest, roomId, ControlMode.MANUAL)
        cloud.setSetPointTemperature(creds.sgtin, creds.authToken, rest, roomId, temperature)
    }

    override suspend fun setAutomatic(roomId: String) = api { rest ->
        cloud.setControlMode(creds.sgtin, creds.authToken, rest, roomId, ControlMode.AUTOMATIC)
    }

    private suspend fun <T> api(block: suspend (rest: String) -> T): T {
        if (isDemo) return block("demo")
        try {
            val rest = server.url ?: client.lookup(creds.sgtin).rest.also { server.url = it }
            return block(rest)
        } catch (e: Exception) {
            // Look up the server again next time, in case the access point moved or DNS was stale.
            server.url = null
            throw e
        }
    }

    private suspend fun debugDump(name: String, raw: JsonObject) {
        if (!BuildConfig.DEBUG) return
        withContext(Dispatchers.IO) { runCatching { File(context.filesDir, name).writeText(raw.toString()) } }
    }

    companion object {
        private const val TAG = "PureHeat"
        /** Raw dumps in debug builds; deleted on logout. */
        val DEBUG_DUMPS = listOf("last_state.json", "last_profile.json")
    }
}

/**
 * REST server from the lookup, kept across processes: every app start and every background job
 * used to do a lookup, and the lookup service answered 418 when asked too often.
 */
class RestServerCache(context: Context) {
    private val prefs = context.getSharedPreferences("hmip_server", Context.MODE_PRIVATE)

    @Volatile var url: String? = prefs.getString(KEY_REST_URL, null)
        set(value) {
            field = value
            prefs.edit().putString(KEY_REST_URL, value).apply()
        }

    private companion object {
        const val KEY_REST_URL = "rest_url"
    }
}
