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
package com.amaze.filemanager.ui.dialogs

import android.app.Dialog
import android.os.Bundle
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import com.amaze.filemanager.R
import com.amaze.filemanager.filesystem.webdav.WebDavConnections
import com.amaze.filemanager.ui.activities.MainActivity
import com.amaze.filemanager.ui.theme.AppTheme
import com.amaze.filemanager.utils.DataUtils
import com.amaze.filemanager.utils.Utils

/** Simple dialog to add a WebDAV server; saved entries show up in the drawer servers list. */
class WebDavConnectDialog : DialogFragment() {

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val ctx = requireActivity()
        val view = layoutInflater.inflate(R.layout.dialog_webdav_connect, null)
        val nameEdit = view.findViewById<EditText>(R.id.webdav_name)
        val hostEdit = view.findViewById<EditText>(R.id.webdav_host)
        val portEdit = view.findViewById<EditText>(R.id.webdav_port)
        val pathEdit = view.findViewById<EditText>(R.id.webdav_path)
        val userEdit = view.findViewById<EditText>(R.id.webdav_username)
        val passEdit = view.findViewById<EditText>(R.id.webdav_password)
        val httpsBox = view.findViewById<CheckBox>(R.id.webdav_https)

        val builder = AlertDialog.Builder(ctx).setView(view).setTitle(R.string.webdav_dialog_title)
        if (ctx is MainActivity) {
            when (ctx.appTheme) {
                AppTheme.DARK -> builder.setView(view)
                AppTheme.BLACK -> builder.setView(view)
                else -> {}
            }
        }
        val dialog = builder
            .setPositiveButton(R.string.webdav_save, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()

        dialog.setOnShowListener {
            val ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            ok.setOnClickListener {
                val host = hostEdit.text.toString().trim()
                if (host.isEmpty()) {
                    Toast.makeText(ctx, R.string.webdav_invalid_host, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val name =
                    nameEdit.text.toString().trim().ifEmpty { host.ifEmpty { "WebDAV" } }
                val uri =
                    WebDavConnections.buildUri(
                        httpsBox.isChecked,
                        host,
                        portEdit.text.toString(),
                        pathEdit.text.toString(),
                        userEdit.text.toString().trim(),
                        passEdit.text.toString(),
                    )
                val dataUtils = DataUtils.getInstance()
                if (dataUtils.containsServer(uri) == -1) {
                    WebDavConnections.save(ctx, name, uri)
                    dataUtils.addServer(arrayOf(name, uri))
                    (ctx as? MainActivity)?.let { activity ->
                        activity.drawer.refreshDrawer()
                        activity.currentMainFragment?.loadlist(
                            uri,
                            false,
                            com.amaze.filemanager.fileoperations.filesystem.OpenMode.WEBDAV,
                            false,
                        )
                    }
                } else {
                    Toast.makeText(ctx, R.string.connection_exists, Toast.LENGTH_SHORT).show()
                }
                dismiss()
            }
        }
        return dialog
    }
}
