/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import de.cplagens.pureheat.R
import de.cplagens.pureheat.hmip.HmipClient
import de.cplagens.pureheat.hmip.httpError
import de.cplagens.pureheat.ui.UiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * Minimal Home Assistant REST client: reads `/api/states` and calls a fixed set of services; plus
 * a read-only WebSocket subscription to the mapped entities ([entityChanges]).
 *
 * The HA token can do far more than the HmIP token (unlock doors, run scripts, …), so
 * [callService] only accepts the services in [ALLOWED_SERVICES]; anything else is a programming
 * error and throws before a request is made. https only (user decision 2026-12-09).
 */
class HaClient(
    private val baseUrl: HttpUrl,
    private val token: String,
    /** Use [HaHttp.client] with the stored pin; a pin-less default only trusts system CAs. */
    private val http: OkHttpClient = HaHttp.client(pin = null),
) {
    init {
        require(baseUrl.isHttps) { "Home Assistant only via https" }
    }

    private val json = Json { ignoreUnknownKeys = true }

    /** All entity states. Filtering happens on the client (`/api/states` has no server filter). */
    suspend fun states(): JsonArray =
        json.parseToJsonElement(request(get("api/states"), R.string.ctx_state)).jsonArray

    /**
     * Recorder history of [entityIds] between [start] and [end] (read-only): one list per entity,
     * starting with its state at [start]. Without [attributes] the minimal response (state +
     * time only) keeps sensor histories small; climates need the attributes (temperatures).
     */
    suspend fun history(start: Instant, end: Instant, entityIds: Collection<String>, attributes: Boolean): JsonArray {
        if (entityIds.isEmpty()) return JsonArray(emptyList())
        val url = baseUrl.newBuilder().addPathSegments("api/history/period").addPathSegment(start.toString())
            .addQueryParameter("filter_entity_id", entityIds.joinToString(","))
            .addQueryParameter("end_time", end.toString())
            // Attribute-only changes (a climate's current temperature) are "insignificant" otherwise.
            .addQueryParameter("significant_changes_only", "0")
            .apply {
                if (!attributes) {
                    addQueryParameter("minimal_response", null)
                    addQueryParameter("no_attributes", null)
                }
            }
            .build()
        return json.parseToJsonElement(request(Request.Builder().url(url).get(), R.string.ctx_state)).jsonArray
    }

    /**
     * Calls `<domain>.<service>` with [data]. [returnResponse] for services that answer (e.g.
     * `get_schedule_profile`); then the result is `{"service_response": …}`.
     */
    suspend fun callService(domain: String, service: String, data: JsonObject, returnResponse: Boolean = false): JsonElement {
        checkAllowed(domain, service)
        val url = baseUrl.newBuilder().addPathSegments("api/services/$domain/$service")
            .apply { if (returnResponse) addQueryParameter("return_response", null) }
            .build()
        val req = Request.Builder().url(url).post(data.toString().toRequestBody(JSON_TYPE))
        return json.parseToJsonElement(request(req, R.string.ctx_state))
    }

    /**
     * Entity → area name, rendered by HA (`POST /api/template`, read-only: `area_name` falls back to
     * the device's area). Only for the mapping proposal, so it never fails: newer HA versions allow
     * the template API for admins only, and some users have no areas → empty map.
     */
    suspend fun areas(): Map<String, String> = try {
        val body = JsonObject(mapOf("template" to JsonPrimitive(AREA_TEMPLATE))).toString()
        val req = Request.Builder().url(baseUrl.newBuilder().addPathSegments("api/template").build())
            .post(body.toRequestBody(JSON_TYPE))
        parseAreas(request(req, R.string.ctx_state))
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyMap()
    }

    /**
     * Emits whenever one of [entityIds] changes, via the WebSocket API (`subscribe_entities`, so
     * HA only sends these entities). Only meant to be collected while the app is visible; ends with
     * an exception on auth/subscribe errors or a lost connection – the caller reconnects.
     */
    fun entityChanges(entityIds: Collection<String>): Flow<Unit> = callbackFlow {
        // An empty list would make HA send every entity of the instance.
        require(entityIds.isNotEmpty()) { "no entities to subscribe" }
        val url = baseUrl.newBuilder().addPathSegments("api/websocket").build()
        val ws = http.newBuilder().pingInterval(WS_PING_S, TimeUnit.SECONDS).build()
            .newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    when (val m = HaWsProtocol.parse(text)) {
                        HaWsProtocol.Message.AuthRequired -> webSocket.send(HaWsProtocol.auth(token))
                        HaWsProtocol.Message.AuthOk -> webSocket.send(HaWsProtocol.subscribe(entityIds))
                        HaWsProtocol.Message.AuthInvalid -> close(IllegalStateException("HA WebSocket: auth invalid"))
                        is HaWsProtocol.Message.Result ->
                            if (!m.success) close(IllegalStateException("HA WebSocket: subscribe failed"))
                        is HaWsProtocol.Message.Event -> if (m.changed) trySend(Unit)
                        HaWsProtocol.Message.Other -> Unit
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    close(IllegalStateException("HA WebSocket closed: $code"))
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    close(t)
                }
            })
        awaitClose { ws.close(1000, null) }
    }

    private fun get(path: String) = Request.Builder().url(baseUrl.newBuilder().addPathSegments(path).build()).get()

    private suspend fun request(builder: Request.Builder, context: Int): String = withContext(Dispatchers.IO) {
        val req = builder.header("Authorization", "Bearer $token").header("accept", "application/json").build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (resp.code !in 200..299) {
                throw HmipClient.HmipException(httpError(UiText.Res(context), resp.code, null), resp.code)
            }
            text
        }
    }

    companion object {
        private val JSON_TYPE = "application/json".toMediaType()
        /** Detects a dead WebSocket (Wi-Fi gone) within about a minute. */
        private const val WS_PING_S = 30L

        /** Only these may be called – see the class doc. Phase 5/6 writes are listed already. */
        val ALLOWED_SERVICES = setOf(
            "climate.set_hvac_mode",
            "climate.set_temperature",
            "climate.set_preset_mode",
            "homematicip_local.get_schedule_profile",
            "homematicip_local.set_schedule_profile",
        )

        /** One `entity_id|area` line per entity that has an area. */
        private const val AREA_TEMPLATE =
            "{% for s in states %}{% set a = area_name(s.entity_id) %}{% if a %}{{ s.entity_id }}|{{ a }}\n{% endif %}{% endfor %}"

        /** Lines of [AREA_TEMPLATE] → map; anything malformed is skipped. */
        fun parseAreas(text: String): Map<String, String> = text.lineSequence().mapNotNull { line ->
            val id = line.substringBefore('|', "").trim()
            val area = line.substringAfter('|', "").trim()
            if ('.' in id && area.isNotEmpty()) id to area else null
        }.toMap()

        fun checkAllowed(domain: String, service: String) {
            require("$domain.$service" in ALLOWED_SERVICES) { "Service $domain.$service is not allowed" }
        }

        /**
         * User input → base URL: trims, adds `https://` if no scheme, drops a trailing path. Returns
         * null for anything that is not https (plain http is not supported) or not a valid URL.
         */
        fun normalizeUrl(raw: String): HttpUrl? {
            val s = raw.trim().ifEmpty { return null }
            val withScheme = if ("://" in s) s else "https://$s"
            val url = withScheme.toHttpUrlOrNull() ?: return null
            if (!url.isHttps) return null
            return url.newBuilder().encodedPath("/").query(null).fragment(null).build()
        }
    }
}
