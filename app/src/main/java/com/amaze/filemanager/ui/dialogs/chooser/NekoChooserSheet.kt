/*
 * Copyright (C) 2014-2026 Arpit Khurana <arpitkh96@gmail.com>, Vishal Nehra <vishalmeham2@gmail.com>,
 * Emmanuel Messulam<emmanuelbendavid@gmail.com>, Raymond Lai <airwave209gt at gmail.com> and Contributors.
 *
 * This file is part of NekoFiles (based on Amaze File Manager).
 *
 * NekoFiles is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.amaze.filemanager.ui.dialogs.chooser

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.FragmentActivity
import com.amaze.filemanager.R
import com.amaze.filemanager.ui.activities.superclasses.PreferenceActivity
import com.amaze.filemanager.ui.base.BaseBottomSheetFragment
import com.amaze.filemanager.ui.dialogs.OpenFileDialogFragment
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/** Entry points for the share sheet and open-with sheet. */
object NekoChooserSheet {
    /**
     * Shows the share sheet. Returns false when no FragmentActivity is available and the caller
     * should fall back to the platform chooser.
     */
    fun showShare(activity: FragmentActivity?, uris: ArrayList<Uri>, mime: String): Boolean {
        if (activity == null || activity.isFinishing || activity.isDestroyed || uris.isEmpty()) {
            return false
        }
        return try {
            val fragment = ShareSheetFragment.newInstance(uris, mime)
            fragment.show(activity.supportFragmentManager, ShareSheetFragment::class.java.simpleName)
            true
        } catch (e: Exception) {
            false
        }
    }

    fun showOpen(
        context: Context,
        uris: ArrayList<Uri>,
        mime: String,
        useNewStack: Boolean = false,
    ): Boolean {
        if (uris.isEmpty()) return false
        val activity = context as? PreferenceActivity ?: return false
        if (activity.isFinishing || activity.isDestroyed) return false
        return try {
            OpenFileDialogFragment.show(activity, uris[0], mime, useNewStack)
            true
        } catch (e: Exception) {
            false
        }
    }
}

class ShareSheetFragment : BaseBottomSheetFragment() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NORMAL, R.style.appBottomSheetDialogTheme)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.sheet_app_chooser, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        @Suppress("DEPRECATION")
        val uris = arguments?.getParcelableArrayList<Uri>(KEY_URIS) ?: arrayListOf()
        val mime = arguments?.getString(KEY_MIME) ?: "*/*"
        ChooserSheetController(
            fragment = this,
            root = view,
            mode = ChooserMode.SHARE,
            uris = uris,
            mime = mime,
            useNewStack = false,
        )
            .bind()
    }

    override fun onStart() {
        super.onStart()
        (dialog as? BottomSheetDialog)?.behavior?.let { behavior ->
            behavior.state = BottomSheetBehavior.STATE_EXPANDED
            behavior.skipCollapsed = true
            behavior.isDraggable = false
        }
    }

    companion object {
        private const val KEY_URIS = "uris"
        private const val KEY_MIME = "mime"

        fun newInstance(uris: ArrayList<Uri>, mime: String): ShareSheetFragment {
            val fragment = ShareSheetFragment()
            fragment.arguments =
                Bundle().apply {
                    putParcelableArrayList(KEY_URIS, uris)
                    putString(KEY_MIME, mime)
                }
            return fragment
        }
    }
}
