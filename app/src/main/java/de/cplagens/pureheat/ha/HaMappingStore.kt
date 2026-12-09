/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import android.content.Context
import androidx.core.content.edit
import kotlinx.serialization.json.Json

/** JSON form of the user-confirmed [HaMapping] (pure Kotlin, lenient: unknown keys ignored). */
object HaMappingCodec {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    fun encode(mapping: HaMapping): String = json.encodeToString(HaMapping.serializer(), mapping)

    /** Null for missing, broken or empty mappings – the setup then asks again. */
    fun decode(raw: String?): HaMapping? = raw?.let {
        runCatching { json.decodeFromString(HaMapping.serializer(), it) }.getOrNull()
    }?.takeIf { it.rooms.isNotEmpty() }
}

/** Stores the [HaMapping] in app-private prefs; cleared on logout. Contains room labels, no secrets. */
class HaMappingStore(context: Context) {
    private val prefs = context.getSharedPreferences("ha_mapping", Context.MODE_PRIVATE)

    fun load(): HaMapping? = HaMappingCodec.decode(prefs.getString(KEY, null))

    fun save(mapping: HaMapping) = prefs.edit { putString(KEY, HaMappingCodec.encode(mapping)) }

    fun clear() = prefs.edit { clear() }

    private companion object {
        const val KEY = "mapping"
    }
}
