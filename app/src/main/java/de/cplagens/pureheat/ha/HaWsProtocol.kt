/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/**
 * The few messages of the Home Assistant WebSocket API the app uses: authenticate with the token,
 * then `subscribe_entities` for the mapped entities only. Read-only – no other commands are sent.
 */
object HaWsProtocol {
    sealed interface Message {
        data object AuthRequired : Message
        data object AuthOk : Message
        data object AuthInvalid : Message
        data class Result(val id: Int?, val success: Boolean) : Message
        /** [changed]: an entity changed or went away (not the initial snapshot of all entities). */
        data class Event(val id: Int?, val changed: Boolean) : Message
        data object Other : Message
    }

    const val SUBSCRIBE_ID = 1

    private val json = Json { ignoreUnknownKeys = true }

    fun auth(token: String): String = buildJsonObject {
        put("type", "auth")
        put("access_token", token)
    }.toString()

    fun subscribe(entityIds: Collection<String>, id: Int = SUBSCRIBE_ID): String = buildJsonObject {
        put("id", id)
        put("type", "subscribe_entities")
        put("entity_ids", JsonArray(entityIds.sorted().map(::JsonPrimitive)))
    }.toString()

    fun parse(text: String): Message {
        val o = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return Message.Other
        val id = (o["id"] as? JsonPrimitive)?.intOrNull
        return when ((o["type"] as? JsonPrimitive)?.content) {
            "auth_required" -> Message.AuthRequired
            "auth_ok" -> Message.AuthOk
            "auth_invalid" -> Message.AuthInvalid
            "result" -> Message.Result(id, (o["success"] as? JsonPrimitive)?.booleanOrNull == true)
            // Compressed state diffs: "a" = added (the first event: all subscribed entities),
            // "c" = changed, "r" = removed.
            "event" -> {
                val e = o["event"] as? JsonObject
                Message.Event(id, e != null && ("c" in e || "r" in e))
            }
            else -> Message.Other
        }
    }
}
