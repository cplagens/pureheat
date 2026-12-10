/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import de.cplagens.pureheat.BuildConfig
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * mDNS search for Home Assistant in the local network. Only runs while the flow is collected
 * (the setup screen limits that to a short window); emits the growing list of instances found.
 * Read-only: nothing is sent to HA, the user still confirms the address and logs in.
 */
class HaDiscoveryScanner(context: Context) {
    private val nsd = context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager

    fun scan(): Flow<List<HaDiscovered>> = callbackFlow {
        var found = emptyList<HaDiscovered>()
        trySend(found)
        // Resolves one after another: before API 34 parallel resolveService calls fail.
        val toResolve = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        launch {
            for (service in toResolve) {
                val resolved = resolve(service) ?: continue
                @Suppress("DEPRECATION") // host: hostAddresses needs API 34
                val host = resolved.host?.hostAddress
                val txt = HaDiscovery.decodeTxt(resolved.attributes)
                HaDiscovery.fromService(resolved.serviceName, host, resolved.port, txt)?.let {
                    found = HaDiscovery.merge(found, it)
                    trySend(found)
                }
            }
        }
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) { toResolve.trySend(info) }
            override fun onServiceLost(info: NsdServiceInfo) = Unit
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                if (BuildConfig.DEBUG) Log.d(TAG, "mDNS discovery failed: $errorCode")
                close()
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }
        nsd.discoverServices(HaDiscovery.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        awaitClose {
            toResolve.close()
            runCatching { nsd.stopServiceDiscovery(listener) }
        }
    }

    @Suppress("DEPRECATION") // resolveService: registerServiceInfoCallback needs API 34
    private suspend fun resolve(info: NsdServiceInfo): NsdServiceInfo? = suspendCancellableCoroutine { cont ->
        nsd.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                if (cont.isActive) cont.resume(null)
            }
            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                if (cont.isActive) cont.resume(serviceInfo)
            }
        })
    }

    private companion object { const val TAG = "PureHeat" }
}
