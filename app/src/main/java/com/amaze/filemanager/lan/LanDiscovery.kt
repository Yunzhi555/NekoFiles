/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.lan

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.util.Locale

/**
 * Discovers other NekoFiles devices on the same Wi-Fi network through Android NSD (mDNS).
 * Every running LAN transfer registers `_nekofiles._tcp.` so peers appear automatically.
 */
class LanDiscovery(
    context: Context,
    private val onDevices: (List<Device>) -> Unit,
    private val onStateChanged: (Boolean) -> Unit = {},
) {
    data class Device(val name: String, val host: String, val port: Int) {
        val url: String
            get() {
                val formattedHost = if (host.contains(':')) "[$host]" else host
                return "http://$formattedHost:$port/"
            }

            val addressLabel: String
            get() = "${if (host.contains(':')) "[$host]" else host}:$port"
    }

    private val nsdManager: NsdManager? =
        try {
            context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
        } catch (_: Exception) {
            null
        }

    private val devices = LinkedHashMap<String, Device>()
    private var discovering = false
    private var stopped = false

    private val discoveryListener =
        object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                stopped = false
                discovering = true
                onStateChanged(true)
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                resolve(service)
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                devices.remove(service.serviceName)
                emit()
            }

            override fun onDiscoveryStopped(serviceType: String) {
                discovering = false
                onStateChanged(false)
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                discovering = false
                try {
                    nsdManager?.stopServiceDiscovery(this)
                } catch (_: Exception) {
                }
                onStateChanged(false)
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                discovering = false
                onStateChanged(false)
            }
        }

    fun start() {
        val manager = nsdManager ?: return
        if (discovering || stopped) return
        devices.clear()
        emit()
        try {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
            discovering = true
        } catch (_: Exception) {
            discovering = false
            onStateChanged(false)
        }
    }

    fun stop() {
        stopped = true
        val manager = nsdManager
        if (manager != null && discovering) {
            try {
                manager.stopServiceDiscovery(discoveryListener)
            } catch (_: Exception) {
            }
        }
        discovering = false
    }

    private fun resolve(service: NsdServiceInfo) {
        val manager = nsdManager ?: return
        if (stopped) return
        try {
            manager.resolveService(
                service,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}

                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        if (stopped) return
                        val host = serviceInfo.host?.hostAddress ?: return
                        val device =
                            Device(
                                name = serviceInfo.serviceName ?: host,
                                host = host,
                                port = serviceInfo.port,
                            )
                        devices[device.name] = device
                        emit()
                    }
                },
            )
        } catch (_: Exception) {
        }
    }

    private fun emit() {
        val sorted =
            devices.values.sortedWith(
                compareBy<Device> { it.name.lowercase(Locale.getDefault()) },
            )
        onDevices(sorted)
    }

    companion object {
        const val SERVICE_TYPE = "_nekofiles._tcp."
    }
}
