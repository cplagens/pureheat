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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Minimal Home Assistant REST client: reads `/api/states` and calls a fixed set of services.
 *
 * The HA token can do far more than the HmIP token (unlock doors, run scripts, …), so
 * [callService] only accepts the services in [ALLOWED_SERVICES]; anything else is a programming
 * error and throws before a request is made. https only (user decision 2026-12-09).
 */
class HaClient(
    private val baseUrl: HttpUrl,
    private val token: String,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
) {
    init {
        require(baseUrl.isHttps) { "Home Assistant only via https" }
    }

    private val json = Json { ignoreUnknownKeys = true }

    /** All entity states. Filtering happens on the client (`/api/states` has no server filter). */
    suspend fun states(): JsonArray =
        json.parseToJsonElement(request(get("api/states"), R.string.ctx_state)).jsonArray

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

        /** Only these may be called – see the class doc. Phase 5/6 writes are listed already. */
        val ALLOWED_SERVICES = setOf(
            "climate.set_hvac_mode",
            "climate.set_temperature",
            "homematicip_local.get_schedule_profile",
            "homematicip_local.set_schedule_profile",
        )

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
