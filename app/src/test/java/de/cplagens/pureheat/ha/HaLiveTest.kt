/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Opt-in check against the local test HA (`scripts/ha-test/`, Docker): skipped unless `HA_LIVE=1`.
 * `HA_LIVE=1 ./gradlew :app:testDebugUnitTest --tests '*HaLiveTest*'`. Read-only calls only.
 */
class HaLiveTest {
    private val live = System.getenv("HA_LIVE") == "1"
    private val url = HaClient.normalizeUrl(System.getenv("HA_URL") ?: "https://localhost:8443")!!
    private val tokenFile = File(System.getenv("HA_TOKEN_FILE") ?: "../scripts/ha-test/data/token")

    @Test
    fun `tofu pinning, states and mapping against the test HA`() = runBlocking {
        assumeTrue(live)
        val token = tokenFile.readText().trim()

        // 1. Unknown CA (Caddy internal) → refused, fingerprint offered for confirmation.
        val refused = runCatching { HaClient(url, token, HaHttp.client(pin = null)).states() }.exceptionOrNull()
        val fingerprint = CertFingerprint.untrusted(refused)
        println("HA live: without pin → ${refused?.javaClass?.simpleName}, fingerprint $fingerprint")
        assertNotNull("expected an untrusted-certificate error, got $refused", fingerprint)

        // 2. Wrong pin → still refused.
        val wrong = runCatching { HaClient(url, token, HaHttp.client("00".repeat(32))).states() }.exceptionOrNull()
        assertEquals(fingerprint, CertFingerprint.untrusted(wrong))

        // 3. Confirmed pin → states load and map.
        val client = HaClient(url, token, HaHttp.client(fingerprint))
        val states = client.states()
        val areas = client.areas()
        val mapping = HaAutoMapping.propose(states, areas)
        val state = HaStateMapper.map(states, mapping)
        println("HA live: ${states.size} states, ${areas.size} entities with area, ${mapping.rooms.size} rooms proposed, outside=${mapping.outsideTemperature}")
        state.rooms.forEach { r ->
            println("HA live: room ${r.id} T=${r.actualTemperature} set=${r.setPointTemperature} rh=${r.humidity} valve=${r.valvePosition} circuits=${r.circuits.size}")
        }
        println("HA live: unassigned circuits ${state.unassignedCircuits.size}, faults ${state.faults.size}")
        assertTrue(states.isNotEmpty())

        // 4. Bad token → 401, not a certificate problem.
        val unauthorized = runCatching { HaClient(url, "invalid", HaHttp.client(fingerprint)).states() }.exceptionOrNull()
        println("HA live: bad token → ${(unauthorized as? de.cplagens.pureheat.hmip.HmipClient.HmipException)?.code}")

        // 5. Read-only service with response: week profile of the first thermostat.
        val address = mapping.rooms.firstOrNull()?.climate?.substringBefore(':') ?: return@runBlocking
        val profile = runCatching {
            client.callService(
                "homematicip_local", "get_schedule_profile",
                JsonObject(mapOf("device_address" to JsonPrimitive(address), "profile" to JsonPrimitive("P1"))),
                returnResponse = true,
            )
        }
        println("HA live: get_schedule_profile → " + profile.fold(
            { (it as? JsonObject)?.get("service_response")?.jsonObject?.keys?.take(3) ?: it.toString().take(200) },
            { "failed: $it" },
        ))
    }

    @Test
    fun `websocket subscription to the mapped entities`() = runBlocking {
        assumeTrue(live)
        val token = tokenFile.readText().trim()
        val fingerprint = CertFingerprint.untrusted(
            runCatching { HaClient(url, token, HaHttp.client(pin = null)).states() }.exceptionOrNull(),
        )
        val client = HaClient(url, token, HaHttp.client(fingerprint))
        val states = client.states()
        val selection = HaHistory.select(states, HaAutoMapping.propose(states, client.areas()))
        // Without Homematic devices (empty device cache in the test HA) any few entities will do.
        val ids = (selection.withAttributes + selection.stateOnly).ifEmpty {
            states.mapNotNull { (it as? JsonObject)?.get("entity_id")?.let { id -> (id as JsonPrimitive).content } }
                .filter { it.startsWith("sensor.") || it == "sun.sun" }.take(5)
        }
        // Auth + subscribe succeed → the flow stays open (no exception) until the timeout.
        var changes = 0
        val open = withTimeoutOrNull(8_000) { client.entityChanges(ids).collect { changes++ } }
        println("HA live: websocket ${ids.size} entities, $changes changes in 8 s")
        assertNull(open)
        // Bad token → the flow fails instead of hanging.
        val bad = runCatching {
            withTimeout(8_000) { HaClient(url, "invalid", HaHttp.client(fingerprint)).entityChanges(ids).collect {} }
        }.exceptionOrNull()
        println("HA live: websocket bad token → $bad")
        // (a timeout is a CancellationException, which on the JVM is an IllegalStateException too)
        assertTrue(bad is IllegalStateException && bad !is kotlinx.coroutines.CancellationException)
    }
}
