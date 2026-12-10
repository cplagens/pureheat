/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

/**
 * A Home Assistant instance found via mDNS (`_home-assistant._tcp`). [url] is only a suggestion for
 * the address field: the app talks https only, but HA usually announces its plain-http default.
 */
data class HaDiscovered(
    /** `location_name` from the TXT record, else the service name. */
    val name: String,
    val url: String,
    /** true when [url] came from an https URL HA announced itself; false = guessed from host/port. */
    val announcedHttps: Boolean,
)

object HaDiscovery {
    const val SERVICE_TYPE = "_home-assistant._tcp"

    /**
     * Builds the suggestion from a resolved service. Order: the https URLs HA announces
     * (`internal_url`, `base_url`, `external_url`), else `https://<host>:<port>`. Returns null
     * without a usable host.
     */
    fun fromService(serviceName: String, host: String?, port: Int, txt: Map<String, String>): HaDiscovered? {
        val name = txt["location_name"]?.trim()?.takeIf { it.isNotEmpty() } ?: serviceName.trim()
        listOf("internal_url", "base_url", "external_url").forEach { key ->
            httpsUrl(txt[key])?.let { return HaDiscovered(name, it, announcedHttps = true) }
        }
        val h = host?.trim()?.removeSuffix(".")?.takeIf { it.isNotEmpty() } ?: return null
        val hostPart = if (':' in h) "[${h.substringBefore('%')}]" else h // IPv6 literal, no scope id
        val portPart = if (port in 1..65535 && port != 443) ":$port" else ""
        return HaDiscovered(name, "https://$hostPart$portPart", announcedHttps = false)
    }

    /** Decodes the raw TXT attributes (values may be missing). */
    fun decodeTxt(raw: Map<String, ByteArray?>): Map<String, String> =
        raw.mapNotNull { (k, v) -> v?.let { k to it.toString(Charsets.UTF_8) } }.toMap()

    /** Same instance announced twice (IPv4 + IPv6, re-announce) → keep the first per URL. */
    fun merge(found: List<HaDiscovered>, next: HaDiscovered): List<HaDiscovered> =
        if (found.any { it.url == next.url }) found else found + next

    private fun httpsUrl(raw: String?): String? {
        val v = raw?.trim()?.trimEnd('/') ?: return null
        return v.takeIf { it.startsWith("https://", ignoreCase = true) && v.length > "https://".length }
    }
}
