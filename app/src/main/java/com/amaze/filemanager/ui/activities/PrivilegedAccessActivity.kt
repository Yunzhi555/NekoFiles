/*
 * Copyright (C) 2026 NekoFiles contributors
 *
 * This file is part of NekoFiles (based on Amaze File Manager).
 *
 * NekoFiles is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.amaze.filemanager.ui.activities

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.MenuItem
import android.view.View
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.Toolbar
import com.amaze.filemanager.R
import com.amaze.filemanager.filesystem.privileged.PrivilegedAccessManager
import com.amaze.filemanager.filesystem.privileged.PrivilegedAccessManager.BackendKind
import com.amaze.filemanager.filesystem.privileged.PrivilegedAccessManager.Mode
import com.amaze.filemanager.filesystem.privileged.PrivilegedAccessManager.Status
import com.amaze.filemanager.ui.activities.superclasses.ThemedActivity
import kotlin.concurrent.thread

/** Status, diagnostics and channel-switching page for Shizuku/Sui, Root and SAF. */
class PrivilegedAccessActivity : ThemedActivity(), PrivilegedAccessManager.Listener {

    private lateinit var modeGroup: RadioGroup
    private lateinit var modeAuto: RadioButton
    private lateinit var modeShizuku: RadioButton
    private lateinit var modeRoot: RadioButton
    private lateinit var modeSaf: RadioButton
    private lateinit var currentBackendText: TextView
    private lateinit var fallbackText: TextView
    private lateinit var shizukuStatusText: TextView
    private lateinit var rootStatusText: TextView
    private lateinit var safStatusText: TextView
    private lateinit var progressText: TextView

    private var updating = false

    private val safPicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (data != null && data.data != null) {
                val uri: Uri = data.data!!
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                    Toast.makeText(this, R.string.privileged_saf_granted, Toast.LENGTH_SHORT).show()
                } catch (t: Throwable) {
                    Toast
                        .makeText(this, R.string.privileged_saf_grant_failed, Toast.LENGTH_SHORT)
                        .show()
                }
            }
            refresh()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_privileged_access)

        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.privileged_title)
        initStatusBarResources(findViewById(R.id.privileged_root))
        com.amaze.filemanager.ui.NekoAnim.stagger(findViewById(R.id.privileged_card), 0)

        modeGroup = findViewById(R.id.modeGroup)
        modeAuto = findViewById(R.id.modeAuto)
        modeShizuku = findViewById(R.id.modeShizuku)
        modeRoot = findViewById(R.id.modeRoot)
        modeSaf = findViewById(R.id.modeSaf)
        currentBackendText = findViewById(R.id.currentBackendText)
        fallbackText = findViewById(R.id.fallbackText)
        shizukuStatusText = findViewById(R.id.shizukuStatusText)
        rootStatusText = findViewById(R.id.rootStatusText)
        safStatusText = findViewById(R.id.safStatusText)
        progressText = findViewById(R.id.progressText)

        modeGroup.setOnCheckedChangeListener { _, checkedId ->
            if (updating) return@setOnCheckedChangeListener
            val mode =
                when (checkedId) {
                    R.id.modeShizuku -> Mode.SHIZUKU
                    R.id.modeRoot -> Mode.ROOT
                    R.id.modeSaf -> Mode.SAF
                    else -> Mode.AUTO
                }
            PrivilegedAccessManager.setMode(mode)
            showProgress(true)
            PrivilegedAccessManager.refreshAsync(probeRoot = mode == Mode.ROOT) { refresh() }
        }

        findViewById<AppCompatButton>(R.id.shizukuOpenButton).setOnClickListener {
            val pkg =
                when {
                    isInstalled("moe.shizuku.privileged.api") -> "moe.shizuku.privileged.api"
                    isInstalled("com.sui") -> "com.sui"
                    isInstalled("moe.shizuku.manager") -> "moe.shizuku.manager"
                    else -> null
                }
            if (pkg == null) {
                Toast.makeText(this, R.string.privileged_open_shizuku_missing, Toast.LENGTH_LONG)
                    .show()
            } else {
                try {
                    startActivity(packageManager.getLaunchIntentForPackage(pkg))
                } catch (t: Throwable) {
                    Toast.makeText(this, R.string.privileged_open_shizuku_missing, Toast.LENGTH_LONG)
                        .show()
                }
            }
        }

        findViewById<AppCompatButton>(R.id.shizukuRequestButton).setOnClickListener {
            val st = PrivilegedAccessManager.status()
            if (!st.shizukuRunning) {
                Toast.makeText(this, R.string.privileged_shizuku_not_running, Toast.LENGTH_LONG)
                    .show()
            } else {
                PrivilegedAccessManager.requestShizukuPermission()
                Toast.makeText(this, R.string.privileged_shizuku_requesting, Toast.LENGTH_SHORT)
                    .show()
                showProgress(true)
            }
        }

        findViewById<AppCompatButton>(R.id.shizukuRestartButton).setOnClickListener {
            PrivilegedAccessManager.restartShizukuService()
            Toast.makeText(this, R.string.privileged_shizuku_restarting, Toast.LENGTH_SHORT).show()
            showProgress(true)
        }

        findViewById<AppCompatButton>(R.id.rootTestButton).setOnClickListener {
            showProgress(true)
            thread(name = "neko-root-test") {
                val ok = PrivilegedAccessManager.testRoot()
                runOnUiThread {
                    showProgress(false)
                    Toast.makeText(
                            this,
                            if (ok) R.string.privileged_root_ok else R.string.privileged_root_fail,
                            Toast.LENGTH_SHORT,
                        )
                        .show()
                    refresh()
                }
            }
        }

        findViewById<AppCompatButton>(R.id.safGrantButton).setOnClickListener { pickSafDirectory() }

        findViewById<AppCompatButton>(R.id.refreshButton).setOnClickListener {
            showProgress(true)
            PrivilegedAccessManager.refreshAsync(probeRoot = true) { refresh() }
        }

        val visible = PrivilegedAccessManager.status()
        bind(visible)
        refresh()
    }

    override fun onStart() {
        super.onStart()
        PrivilegedAccessManager.addListener(this)
        refresh()
    }

    override fun onStop() {
        super.onStop()
        PrivilegedAccessManager.removeListener(this)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    override fun onPrivilegedStatusChanged() {
        runOnUiThread { refresh() }
    }

    private fun refresh() {
        showProgress(true)
        PrivilegedAccessManager.refreshAsync(probeRoot = false) { st ->
            bind(st)
            showProgress(false)
        }
    }

    private fun showProgress(show: Boolean) {
        progressText.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun isInstalled(pkg: String): Boolean =
        try {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(pkg, 0)
            true
        } catch (t: Throwable) {
            false
        }

    private fun bind(st: Status) {
        updating = true
        val checked =
            when (st.mode) {
                Mode.SHIZUKU -> R.id.modeShizuku
                Mode.ROOT -> R.id.modeRoot
                Mode.SAF -> R.id.modeSaf
                else -> R.id.modeAuto
            }
        modeGroup.check(checked)
        updating = false

        val backendLabel =
            when (st.activeBackend) {
                BackendKind.SHIZUKU -> getString(R.string.privileged_backend_shizuku)
                BackendKind.ROOT -> getString(R.string.privileged_backend_root)
                BackendKind.SAF -> getString(R.string.privileged_backend_saf)
                else -> getString(R.string.privileged_backend_none)
            }
        currentBackendText.text =
            getString(R.string.privileged_current_backend, backendLabel, modeLabel(st.mode))
        if (st.fallbackReason != null) {
            fallbackText.visibility = View.VISIBLE
            fallbackText.text = getString(R.string.privileged_reason_prefix, st.fallbackReason)
        } else {
            fallbackText.visibility = View.GONE
        }

        shizukuStatusText.text =
            buildString {
                append(getString(R.string.privileged_shizuku_provider, st.providerName))
                append('\n')
                append(
                    getString(
                        R.string.privileged_shizuku_version,
                        st.shizukuVersion ?: getString(R.string.privileged_state_unknown),
                    )
                )
                append('\n')
                append(
                    getString(
                        R.string.privileged_shizuku_service,
                        if (st.shizukuRunning) getString(R.string.privileged_state_running)
                        else getString(R.string.privileged_state_not_running),
                        if (st.shizukuRunning)
                            getString(R.string.privileged_shizuku_service_ver, st.shizukuServiceVersion)
                        else "-",
                    )
                )
                append('\n')
                append(
                    getString(
                        R.string.privileged_shizuku_auth,
                        if (st.shizukuAuthorized) getString(R.string.privileged_state_authorized)
                        else getString(R.string.privileged_state_unauthorized),
                        if (st.shizukuBound) getString(R.string.privileged_state_bound)
                        else getString(R.string.privileged_state_unbound),
                    )
                )
            }

        rootStatusText.text =
            if (st.rootAvailable) {
                getString(
                    R.string.privileged_root_state_ok,
                    st.rootUid,
                    st.rootIdentity ?: "-",
                )
            } else {
                getString(
                    R.string.privileged_root_state_fail,
                    if (st.rootChecked) getString(R.string.privileged_root_rejected)
                    else getString(R.string.privileged_state_not_tested),
                )
            }

        safStatusText.text =
            buildString {
                append(getString(R.string.privileged_saf_count, st.safGrantedCount))
                append('\n')
                append(
                    if (st.safAndroidDataGranted)
                        getString(R.string.privileged_saf_android_granted)
                    else getString(R.string.privileged_saf_android_missing)
                )
            }
    }

    private fun modeLabel(mode: Mode): String =
        when (mode) {
            Mode.SHIZUKU -> getString(R.string.privileged_mode_shizuku_short)
            Mode.ROOT -> getString(R.string.privileged_mode_root_short)
            Mode.SAF -> getString(R.string.privileged_mode_saf_short)
            else -> getString(R.string.privileged_mode_auto_short)
        }

    private fun pickSafDirectory() {
        val initial =
            DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents",
                "primary:Android/data",
            )
        val intent =
            Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                )
                .putExtra(DocumentsContract.EXTRA_INITIAL_URI, initial)
        try {
            safPicker.launch(intent)
        } catch (t: Throwable) {
            Toast.makeText(this, R.string.privileged_saf_no_picker, Toast.LENGTH_SHORT).show()
        }
    }
}
