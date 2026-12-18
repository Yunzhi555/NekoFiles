/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.lan

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import com.amaze.filemanager.R
import com.amaze.filemanager.logging.LogTag
import com.amaze.filemanager.logging.NekoLog
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

/**
 * Process-wide controller for the LAN HTTP transfer server: owns the running [HttpTransferServer],
 * publishes its address, and registers/unregisters the NSD service used for peer discovery.
 */
object HttpTransferManager {
    data class State(
        val running: Boolean,
        val port: Int,
        val url: String?,
        val rootPath: String?,
        val error: String? = null,
    )

    fun interface Listener {
        fun onStateChanged(state: State)
    }

    private const val PREFS_NAME = "neko_lan_transfer"
    private const val KEY_ROOT = "share_root"

    private val listeners = CopyOnWriteArraySet<Listener>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val nsdBusy = AtomicBoolean(false)

    @Volatile
    private var server: HttpTransferServer? = null

    @Volatile
    private var nsdManager: NsdManager? = null
    private var registrationListener: NsdManager.RegistrationListener? = null

    @Volatile
    var state: State = State(false, 0, null, null)
        private set

    fun addListener(listener: Listener) {
        listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun encodeText(): String = state.url.orEmpty()

    @Synchronized
    fun start(context: Context, rootDir: File): Boolean {
        val app = context.applicationContext ?: context
        val canonical =
            try {
                rootDir.canonicalFile
            } catch (_: Exception) {
                rootDir.absoluteFile
            }
        val existing = server
        if (existing != null && existing.isRunning && state.rootPath == canonical.absolutePath) {
            return true
        }
        existing?.stop()
        server = null
        unregisterNsd()
        val strings = loadStrings(app)
        val created =
            HttpTransferServer(
                rootDir = canonical,
                preferredPort = HttpTransferServer.DEFAULT_PORT,
                strings = strings,
                logger = { message -> NekoLog.i(LogTag.SHARE, message) },
            )
        if (!created.start()) {
            state = State(false, 0, null, canonical.absolutePath, "start_failed")
            dispatch()
            return false
        }
        server = created
        val ip = localIpv4()
        val url = if (ip != null) "http://$ip:${created.port}/" else null
        state =
            State(
                running = true,
                port = created.port,
                url = url,
                rootPath = canonical.absolutePath,
                error = if (url == null) "no_network" else null,
            )
        registerNsd(app, created.port)
        dispatch()
        NekoLog.i(LogTag.SHARE, "LAN transfer started on port ${created.port}")
        return true
    }

    @Synchronized
    fun stop(context: Context? = null) {
        server?.stop()
        server = null
        unregisterNsd()
        if (state.running || state.error != null) {
            state = State(false, 0, null, state.rootPath, null)
            dispatch()
            NekoLog.i(LogTag.SHARE, "LAN transfer stopped")
        }
    }

    @Synchronized
    fun refreshNetwork() {
        if (!state.running) return
        val ip = localIpv4()
        val port = state.port
        val url = if (ip != null) "http://$ip:$port/" else null
        val updated = state.copy(url = url, error = if (url == null) "no_network" else null)
        if (updated != state) {
            state = updated
            dispatch()
        }
    }

    private fun dispatch() {
        val snapshot = state
        mainHandler.post {
            for (listener in listeners) {
                try {
                    listener.onStateChanged(snapshot)
                } catch (_: Exception) {
                }
            }
        }
    }

    fun loadSavedRoot(context: Context): File {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_ROOT, null)
        if (!saved.isNullOrBlank()) {
            val file = File(saved)
            if (file.exists() && file.isDirectory) return file
        }
        return defaultRoot(context)
    }

    fun saveRoot(context: Context, folder: File) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_ROOT, folder.absolutePath).apply()
    }

    fun defaultRoot(context: Context): File {
        val external = try {
            Environment.getExternalStorageDirectory()
        } catch (_: Exception) {
            null
        }
        if (external != null && external.exists()) return external
        return context.applicationContext.getExternalFilesDir(null) ?: context.filesDir
    }

    /** Returns the preferred local IPv4 address on an active Wi-Fi / hotspot / Ethernet link. */
    @JvmStatic
    fun localIpv4(): String? {
        var preferred: String? = null
        var fallback: String? = null
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (networkInterface in Collections.list(interfaces)) {
                if (!networkInterface.isUp || networkInterface.isLoopback) continue
                val name = networkInterface.name.lowercase(Locale.ROOT)
                val preferredInterface =
                    name.startsWith("wlan") ||
                        name.startsWith("wifi") ||
                        name.startsWith("swlan") ||
                        name.startsWith("ap") ||
                        name.startsWith("eth") ||
                        name.startsWith("en") ||
                        name.startsWith("rndis")
                for (address in Collections.list(networkInterface.inetAddresses)) {
                    if (address !is Inet4Address) continue
                    if (address.isLoopbackAddress || address.isLinkLocalAddress) continue
                    val host = address.hostAddress ?: continue
                    if (preferredInterface) {
                        preferred = host
                    } else if (fallback == null) {
                        fallback = host
                    }
                }
                if (preferred != null && preferredInterface) break
            }
        } catch (_: Exception) {
        }
        return preferred ?: fallback
    }

    private fun loadStrings(context: Context): TransferPageStrings =
        TransferPageStrings(
            pageTitle = context.getString(R.string.lan_web_page_title),
            brand = context.getString(R.string.appbar_name),
            title = context.getString(R.string.lan_transfer),
            subtitle = context.getString(R.string.lan_web_subtitle),
            uploadTitle = context.getString(R.string.lan_web_upload_title),
            uploadHint = context.getString(R.string.lan_web_upload_hint),
            uploadButton = context.getString(R.string.lan_web_upload_button),
            uploading = context.getString(R.string.lan_web_uploading),
            filesTitle = context.getString(R.string.lan_web_files_title),
            emptyFolder = context.getString(R.string.lan_web_empty),
            parentFolder = context.getString(R.string.lan_web_parent),
            uploadSuccess = context.getString(R.string.lan_web_upload_success),
            uploadedCount = context.getString(R.string.lan_web_uploaded_count),
            footer = context.getString(R.string.lan_web_footer),
            home = context.getString(R.string.lan_web_home),
        )

    private fun registerNsd(context: Context, port: Int) {
        if (!nsdBusy.compareAndSet(false, true)) return
        try {
            val manager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
            if (manager == null) {
                nsdBusy.set(false)
                return
            }
            val model = (Build.MODEL ?: "Android").replace(Regex("[^A-Za-z0-9-]"), "")
            val suffix = Random.nextInt(100, 1000)
            val serviceName = "NekoFiles-${model.take(18).ifEmpty { "Device" }}-$suffix"
            val info =
                NsdServiceInfo().apply {
                    this.serviceName = serviceName
                    serviceType = LanDiscovery.SERVICE_TYPE
                    this.port = port
                }
            val listener =
                object : NsdManager.RegistrationListener {
                    override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                        nsdBusy.set(false)
                    }

                    override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        nsdBusy.set(false)
                        NekoLog.w(LogTag.SHARE, "NSD registration failed: $errorCode")
                    }

                    override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}

                    override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                }
            nsdManager = manager
            registrationListener = listener
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            nsdBusy.set(false)
            NekoLog.w(LogTag.SHARE, "NSD register error: ${e.javaClass.simpleName}")
        }
    }

    private fun unregisterNsd() {
        val manager = nsdManager ?: return
        val listener = registrationListener ?: return
        nsdManager = null
        registrationListener = null
        nsdBusy.set(false)
        try {
            manager.unregisterService(listener)
        } catch (_: Exception) {
        }
    }
}
