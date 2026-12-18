/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.ui.activities

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.format.Formatter
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.Toolbar
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.amaze.filemanager.R
import com.amaze.filemanager.logging.LogTag
import com.amaze.filemanager.logging.NekoLog
import com.amaze.filemanager.ui.activities.superclasses.ThemedActivity
import com.amaze.filemanager.ui.vault.VaultAdapter
import com.amaze.filemanager.ui.vault.VaultItem
import com.amaze.filemanager.ui.vault.VaultManager
import java.util.concurrent.Executors

/**
 * Built-in vault: set a password, import files to be encrypted with AES-256-GCM inside
 * app-private storage, export them back to a chosen document location, or delete them.
 */
class VaultActivity : ThemedActivity() {
    private lateinit var authContainer: View
    private lateinit var contentContainer: View
    private lateinit var authTitle: TextView
    private lateinit var authSubtitle: TextView
    private lateinit var passwordInput: EditText
    private lateinit var confirmInput: EditText
    private lateinit var errorText: TextView
    private lateinit var authButton: AppCompatButton
    private lateinit var summaryTitle: TextView
    private lateinit var summaryDetail: TextView
    private lateinit var importButton: AppCompatButton
    private lateinit var emptyText: TextView
    private lateinit var list: RecyclerView
    private lateinit var adapter: VaultAdapter

    private val executor = Executors.newSingleThreadExecutor()
    private var key: ByteArray? = null
    private var pendingExport: VaultItem? = null
    private var pickingDocument = false

    private val importLauncher =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            pickingDocument = false
            if (uris.isNullOrEmpty()) return@registerForActivityResult
            importUris(uris)
        }

    private val exportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
            pickingDocument = false
            val item = pendingExport
            pendingExport = null
            if (uri != null && item != null) exportItem(item, uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_vault)

        val toolbar = findViewById<Toolbar>(R.id.vaultToolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.vault_title)
        initStatusBarResources(findViewById(R.id.vaultRoot))

        authContainer = findViewById(R.id.vaultAuthContainer)
        contentContainer = findViewById(R.id.vaultContentContainer)
        authTitle = findViewById(R.id.vaultAuthTitle)
        authSubtitle = findViewById(R.id.vaultAuthSubtitle)
        passwordInput = findViewById(R.id.vaultPasswordInput)
        confirmInput = findViewById(R.id.vaultConfirmInput)
        errorText = findViewById(R.id.vaultErrorText)
        authButton = findViewById(R.id.vaultAuthButton)
        summaryTitle = findViewById(R.id.vaultSummaryTitle)
        summaryDetail = findViewById(R.id.vaultSummaryDetail)
        importButton = findViewById(R.id.vaultImportButton)
        emptyText = findViewById(R.id.vaultEmptyText)
        list = findViewById(R.id.vaultList)

        adapter =
            VaultAdapter(
                onExport = { item -> beginExport(item) },
                onDelete = { item -> confirmDelete(item) },
            )
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter

        authButton.setOnClickListener {
            if (VaultManager.hasVault(this)) unlock() else createVault()
        }
        importButton.setOnClickListener {
            if (key == null) return@setOnClickListener
            pickingDocument = true
            importLauncher.launch(arrayOf("*/*"))
        }
        configureAuthUi()
    }

    private fun configureAuthUi() {
        val hasVault = VaultManager.hasVault(this)
        authContainer.visibility = View.VISIBLE
        contentContainer.visibility = View.GONE
        errorText.visibility = View.GONE
        passwordInput.setText("")
        confirmInput.setText("")
        if (hasVault) {
            authTitle.setText(R.string.vault_unlock_title)
            authSubtitle.setText(R.string.vault_unlock_subtitle)
            authButton.setText(R.string.vault_unlock_action)
            confirmInput.visibility = View.GONE
        } else {
            authTitle.setText(R.string.vault_setup_title)
            authSubtitle.setText(R.string.vault_setup_subtitle)
            authButton.setText(R.string.vault_create_action)
            confirmInput.visibility = View.VISIBLE
        }
    }

    private fun createVault() {
        val password = passwordInput.text?.toString().orEmpty()
        val confirm = confirmInput.text?.toString().orEmpty()
        when {
            password.length < VaultManager.MIN_PASSWORD_LENGTH -> {
                showError(getString(R.string.vault_error_short, VaultManager.MIN_PASSWORD_LENGTH))
                return
            }
            password != confirm -> {
                showError(getString(R.string.vault_error_mismatch))
                return
            }
        }
        if (!VaultManager.setupPassword(this, password)) {
            showError(getString(R.string.vault_error_create))
            return
        }
        val unlockedKey = VaultManager.unlock(this, password)
        if (unlockedKey == null) {
            showError(getString(R.string.vault_error_create))
            return
        }
        key = unlockedKey
        NekoLog.i(LogTag.VAULT, "vault created")
        enterVault()
    }

    private fun unlock() {
        val password = passwordInput.text?.toString().orEmpty()
        val unlockedKey = VaultManager.unlock(this, password)
        if (unlockedKey == null) {
            showError(getString(R.string.vault_error_wrong_password))
            return
        }
        key = unlockedKey
        NekoLog.i(LogTag.VAULT, "vault unlocked")
        enterVault()
    }

    private fun enterVault() {
        errorText.visibility = View.GONE
        passwordInput.setText("")
        confirmInput.setText("")
        authContainer.visibility = View.GONE
        contentContainer.visibility = View.VISIBLE
        refreshItems()
    }

    private fun showError(message: String) {
        errorText.text = message
        errorText.visibility = View.VISIBLE
    }

    private fun refreshItems() {
        val items = VaultManager.listItems(this)
        adapter.submit(items)
        val total = items.sumOf { it.size }
        summaryTitle.text = getString(R.string.vault_summary_count, items.size)
        summaryDetail.text = getString(R.string.vault_summary_size, Formatter.formatFileSize(this, total))
        val empty = items.isEmpty()
        emptyText.visibility = if (empty) View.VISIBLE else View.GONE
        list.visibility = if (empty) View.GONE else View.VISIBLE
    }

    private fun importUris(uris: List<Uri>) {
        val currentKey = key ?: return
        Toast.makeText(this, R.string.vault_importing, Toast.LENGTH_SHORT).show()
        executor.execute {
            var success = 0
            for (uri in uris) {
                try {
                    val name = queryDisplayName(uri)
                    val mime = contentResolver.getType(uri) ?: "application/octet-stream"
                    val input = contentResolver.openInputStream(uri)
                    if (input == null) continue
                    val item =
                        input.use {
                            VaultManager.importItem(this, currentKey, name, mime, it)
                        }
                    if (item != null) success++
                } catch (e: Exception) {
                    NekoLog.w(LogTag.VAULT, "vault import failed", e)
                }
            }
            val imported = success
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                Toast.makeText(
                    this,
                    getString(R.string.vault_import_result, imported, uris.size),
                    Toast.LENGTH_SHORT,
                ).show()
                if (key != null) refreshItems()
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String {
        try {
            contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (index >= 0) {
                            val value = cursor.getString(index)
                            if (!value.isNullOrBlank()) return value
                        }
                    }
                }
        } catch (e: Exception) {
            // fall through
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    }

    private fun beginExport(item: VaultItem) {
        if (key == null) return
        pendingExport = item
        pickingDocument = true
        exportLauncher.launch(item.name)
    }

    private fun exportItem(item: VaultItem, uri: Uri) {
        val currentKey = key ?: return
        executor.execute {
            val ok =
                try {
                    val output = contentResolver.openOutputStream(uri)
                    if (output == null) {
                        false
                    } else {
                        output.use { VaultManager.exportItem(this, currentKey, item.id, it) }
                    }
                } catch (e: Exception) {
                    NekoLog.w(LogTag.VAULT, "vault export failed", e)
                    false
                }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                Toast.makeText(
                    this,
                    if (ok) R.string.vault_export_done else R.string.vault_export_failed,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    private fun confirmDelete(item: VaultItem) {
        AlertDialog.Builder(this)
            .setTitle(R.string.vault_delete_confirm_title)
            .setMessage(getString(R.string.vault_delete_confirm_message, item.name))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.vault_delete) { _, _ ->
                VaultManager.deleteItem(this, item.id)
                NekoLog.i(LogTag.VAULT, "vault item deleted")
                refreshItems()
            }
            .show()
    }

    private fun lock() {
        key?.fill(0)
        key = null
        pendingExport = null
        adapter.submit(emptyList())
        configureAuthUi()
    }

    override fun onStop() {
        super.onStop()
        if (!pickingDocument && key != null) lock()
    }

    override fun onDestroy() {
        key?.fill(0)
        key = null
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
