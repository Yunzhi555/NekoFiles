/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.ui.activities

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MenuItem
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import com.amaze.filemanager.R
import com.amaze.filemanager.asynchronous.services.LanTransferService
import com.amaze.filemanager.lan.HttpTransferManager
import com.amaze.filemanager.lan.LanDiscovery
import com.amaze.filemanager.lan.QrCodeUtils
import com.amaze.filemanager.logging.LogTag
import com.amaze.filemanager.logging.NekoLog
import com.amaze.filemanager.ui.activities.superclasses.ThemedActivity
import com.amaze.filemanager.ui.batch.BatchFileOps
import java.io.File

/**
 * LAN transfer hub: starts/stops the local HTTP server, shows the address as a QR code, scans
 * links from another device and discovers nearby NekoFiles devices via NSD.
 */
class LanTransferActivity : ThemedActivity() {
    private lateinit var statusBadge: TextView
    private lateinit var warningText: TextView
    private lateinit var qrGroup: LinearLayout
    private lateinit var qrImage: ImageView
    private lateinit var urlText: TextView
    private lateinit var startButton: AppCompatButton
    private lateinit var stopButton: AppCompatButton
    private lateinit var copyButton: LinearLayout
    private lateinit var scanButton: LinearLayout
    private lateinit var discoverButton: LinearLayout
    private lateinit var folderPath: TextView
    private lateinit var changeFolderButton: TextView
    private lateinit var devicesCard: LinearLayout
    private lateinit var devicesList: LinearLayout
    private lateinit var devicesProgress: View
    private lateinit var devicesEmpty: TextView
    private lateinit var refreshDevicesButton: ImageButton

    private var shareRoot: File? = null
    private var lastQrUrl: String? = null
    private var qrVisible = false
    private var previousError: String? = null
    private var discovery: LanDiscovery? = null
    private val handler = Handler(Looper.getMainLooper())

    private val stateListener =
        HttpTransferManager.Listener { state ->
            runOnUiThread {
                if (!isFinishing && !isDestroyed) renderState(state)
            }
        }

    private val discoveryTimeout =
        Runnable {
            if (::devicesList.isInitialized && devicesList.childCount == 0) {
                devicesProgress.visibility = View.GONE
                devicesEmpty.visibility = View.VISIBLE
            }
        }

    private val scanLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val text = result.data?.getStringExtra(QrScanActivity.EXTRA_RESULT)?.trim().orEmpty()
                if (QrCodeUtils.looksLikeWebLink(text)) {
                    showScanResultDialog(text)
                } else {
                    Toast.makeText(this, R.string.lan_scan_invalid, Toast.LENGTH_SHORT).show()
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lan_transfer)

        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.lan_transfer)
        initStatusBarResources(findViewById(R.id.lanTransferRoot))

        statusBadge = findViewById(R.id.lanStatusBadge)
        warningText = findViewById(R.id.lanWarningText)
        qrGroup = findViewById(R.id.lanQrGroup)
        qrImage = findViewById(R.id.lanQrImage)
        urlText = findViewById(R.id.lanUrlText)
        startButton = findViewById(R.id.lanStartButton)
        stopButton = findViewById(R.id.lanStopButton)
        copyButton = findViewById(R.id.lanCopyButton)
        scanButton = findViewById(R.id.lanScanButton)
        discoverButton = findViewById(R.id.lanDiscoverButton)
        folderPath = findViewById(R.id.lanFolderPath)
        changeFolderButton = findViewById(R.id.lanChangeFolderButton)
        devicesCard = findViewById(R.id.lanDevicesCard)
        devicesList = findViewById(R.id.lanDevicesList)
        devicesProgress = findViewById(R.id.lanDevicesProgress)
        devicesEmpty = findViewById(R.id.lanDevicesEmpty)
        refreshDevicesButton = findViewById(R.id.lanRefreshDevicesButton)

        shareRoot = HttpTransferManager.loadSavedRoot(this)
        updateFolderUi()

        startButton.setOnClickListener { startSharing() }
        stopButton.setOnClickListener { stopSharing() }
        copyButton.setOnClickListener { copyLink(HttpTransferManager.state.url) }
        scanButton.setOnClickListener {
            try {
                scanLauncher.launch(Intent(this, QrScanActivity::class.java))
            } catch (e: Exception) {
                NekoLog.w(LogTag.SHARE, "Unable to launch QR scanner: ${e.javaClass.simpleName}")
                Toast.makeText(this, R.string.lan_scan_unavailable, Toast.LENGTH_SHORT).show()
            }
        }
        discoverButton.setOnClickListener { toggleDevicesPanel() }
        refreshDevicesButton.setOnClickListener { startDiscovery() }
        changeFolderButton.setOnClickListener { chooseFolder() }
        urlText.setOnLongClickListener {
            copyLink(HttpTransferManager.state.url)
            true
        }

        HttpTransferManager.addListener(stateListener)
        renderState(HttpTransferManager.state)
    }

    override fun onResume() {
        super.onResume()
        HttpTransferManager.refreshNetwork()
        renderState(HttpTransferManager.state)
    }

    override fun onStart() {
        super.onStart()
        if (::devicesCard.isInitialized && devicesCard.visibility == View.VISIBLE) {
            startDiscovery()
        }
    }

    override fun onStop() {
        super.onStop()
        stopDiscovery()
    }

    override fun onDestroy() {
        super.onDestroy()
        HttpTransferManager.removeListener(stateListener)
        handler.removeCallbacks(discoveryTimeout)
        stopDiscovery()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun updateFolderUi() {
        folderPath.text = shareRoot?.absolutePath ?: ""
    }

    private fun renderState(state: HttpTransferManager.State) {
        val running = state.running
        if (running) {
            statusBadge.setText(R.string.lan_status_running)
            statusBadge.background = ContextCompat.getDrawable(this, R.drawable.neko_lan_badge_on)
            statusBadge.setTextColor(ContextCompat.getColor(this, R.color.primary_pink))
        } else {
            statusBadge.setText(R.string.lan_status_stopped)
            statusBadge.background = ContextCompat.getDrawable(this, R.drawable.neko_lan_badge_off)
            statusBadge.setTextColor(Color.WHITE)
        }
        startButton.visibility = if (running) View.GONE else View.VISIBLE
        stopButton.visibility = if (running) View.VISIBLE else View.GONE

        val url = state.url
        if (running && !url.isNullOrBlank()) {
            urlText.text = url
            if (lastQrUrl != url) {
                lastQrUrl = url
                qrImage.setImageBitmap(QrCodeUtils.encode(url, 720))
            }
            if (!qrVisible) revealQr()
        } else {
            hideQr()
        }

        if (running && state.error == "no_network") {
            warningText.setText(R.string.lan_wifi_off)
            warningText.visibility = View.VISIBLE
        } else {
            warningText.visibility = View.GONE
        }

        if (!running && state.error == "start_failed" && previousError != "start_failed") {
            Toast.makeText(this, R.string.lan_error_port, Toast.LENGTH_LONG).show()
        }
        previousError = state.error
    }

    private fun revealQr() {
        qrVisible = true
        val offset = 10f * resources.displayMetrics.density
        qrGroup.visibility = View.VISIBLE
        qrGroup.alpha = 0f
        qrGroup.translationY = -offset
        qrGroup.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(240)
            .setInterpolator(DecelerateInterpolator(2f))
            .start()
    }

    private fun hideQr() {
        if (!qrVisible && qrGroup.visibility != View.VISIBLE) return
        qrVisible = false
        qrGroup.animate().cancel()
        qrGroup.visibility = View.GONE
        qrGroup.alpha = 0f
        lastQrUrl = null
    }

    private fun startSharing() {
        val folder = shareRoot
        if (folder == null || !folder.exists() || !folder.isDirectory) {
            Toast.makeText(this, R.string.lan_error_folder, Toast.LENGTH_SHORT).show()
            return
        }
        if (HttpTransferManager.localIpv4() == null) {
            Toast.makeText(this, R.string.lan_wifi_off, Toast.LENGTH_LONG).show()
            return
        }
        HttpTransferManager.saveRoot(this, folder)
        val intent =
            Intent(this, LanTransferService::class.java)
                .setAction(LanTransferService.ACTION_START)
                .putExtra(LanTransferService.EXTRA_ROOT, folder.absolutePath)
        try {
            ContextCompat.startForegroundService(this, intent)
        } catch (e: Exception) {
            NekoLog.w(LogTag.SHARE, "Unable to start LAN service: ${e.javaClass.simpleName}")
            Toast.makeText(this, R.string.lan_error_start, Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopSharing() {
        try {
            startService(
                Intent(this, LanTransferService::class.java).setAction(LanTransferService.ACTION_STOP),
            )
        } catch (_: Exception) {
        }
        HttpTransferManager.stop(this)
    }

    private fun copyLink(url: String?) {
        if (url.isNullOrBlank()) {
            Toast.makeText(this, R.string.lan_no_link, Toast.LENGTH_SHORT).show()
            return
        }
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText("NekoFiles LAN", url))
        Toast.makeText(this, R.string.lan_copied, Toast.LENGTH_SHORT).show()
    }

    private fun openBrowser(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_app_found, Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, R.string.no_app_found, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showScanResultDialog(url: String) {
        AlertDialog.Builder(this)
            .setTitle(R.string.lan_scan_result_title)
            .setMessage(url)
            .setPositiveButton(R.string.lan_scan_open_browser) { _, _ -> openBrowser(url) }
            .setNeutralButton(R.string.lan_copy_url) { _, _ -> copyLink(url) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun chooseFolder() {
        val start = shareRoot?.takeIf { it.isDirectory } ?: HttpTransferManager.defaultRoot(this)
        BatchFileOps.showFolderPicker(this, getString(R.string.lan_choose_folder), start) { folder ->
            if (!folder.isDirectory || !folder.canRead()) {
                Toast.makeText(this, R.string.lan_error_folder, Toast.LENGTH_SHORT).show()
            } else {
                shareRoot = folder
                HttpTransferManager.saveRoot(this, folder)
                updateFolderUi()
                if (HttpTransferManager.state.running) startSharing()
            }
        }
    }

    private fun toggleDevicesPanel() {
        if (devicesCard.visibility == View.VISIBLE) {
            devicesCard.visibility = View.GONE
            stopDiscovery()
        } else {
            devicesCard.visibility = View.VISIBLE
            startDiscovery()
        }
    }

    private fun startDiscovery() {
        if (::devicesCard.isInitialized) devicesCard.visibility = View.VISIBLE
        handler.removeCallbacks(discoveryTimeout)
        devicesList.removeAllViews()
        devicesProgress.visibility = View.VISIBLE
        devicesEmpty.visibility = View.GONE
        stopDiscovery()
        val created =
            LanDiscovery(applicationContext, { devices ->
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) renderDevices(devices)
                }
            })
        discovery = created
        created.start()
        handler.postDelayed(discoveryTimeout, 7000)
    }

    private fun stopDiscovery() {
        handler.removeCallbacks(discoveryTimeout)
        discovery?.stop()
        discovery = null
    }

    private fun renderDevices(devices: List<LanDiscovery.Device>) {
        devicesList.removeAllViews()
        if (devices.isEmpty()) {
            devicesProgress.visibility = View.VISIBLE
            devicesEmpty.visibility = View.GONE
            return
        }
        handler.removeCallbacks(discoveryTimeout)
        devicesProgress.visibility = View.GONE
        devicesEmpty.visibility = View.GONE
        for (device in devices) {
            val row = layoutInflater.inflate(R.layout.item_lan_device, devicesList, false)
            row.findViewById<TextView>(R.id.lanDeviceName).text = device.name
            row.findViewById<TextView>(R.id.lanDeviceAddress).text = device.addressLabel
            row.setOnClickListener { openBrowser(device.url) }
            devicesList.addView(row)
        }
    }
}
