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
package com.amaze.filemanager.ui.dialogs

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import com.amaze.filemanager.R
import com.amaze.filemanager.adapters.data.AppDataParcelable
import com.amaze.filemanager.application.AppConfig
import com.amaze.filemanager.filesystem.files.FileUtils
import com.amaze.filemanager.ui.activities.superclasses.PreferenceActivity
import com.amaze.filemanager.ui.base.BaseBottomSheetFragment
import com.amaze.filemanager.ui.dialogs.chooser.ChooserMode
import com.amaze.filemanager.ui.dialogs.chooser.ChooserSheetController
import com.amaze.filemanager.ui.icons.MimeTypes
import com.amaze.filemanager.utils.queryIntentActivitiesCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import org.slf4j.Logger
import org.slf4j.LoggerFactory

/**
 * "Open with" bottom sheet: searchable grid with system-recommended apps and all apps, plus
 * "Open as…" (MIME override) and a system chooser fallback.
 */
class OpenFileDialogFragment : BaseBottomSheetFragment() {
    private var uri: Uri? = null
    private var mimeType: String? = null
    private var useNewStack: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        uri = arguments?.getParcelable(KEY_URI)
        mimeType = arguments?.getString(KEY_MIME_TYPE)
        useNewStack = arguments?.getBoolean(KEY_USE_NEW_STACK) ?: false
        setStyle(STYLE_NORMAL, R.style.appBottomSheetDialogTheme)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.sheet_app_chooser, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val uriValue = uri ?: return
        val mimeValue = mimeType ?: MimeTypes.ALL_MIME_TYPES
        val activity = activity as? PreferenceActivity
        ChooserSheetController(
            fragment = this,
            root = view,
            mode = ChooserMode.OPEN,
            uris = arrayListOf(uriValue),
            mime = mimeValue,
            useNewStack = useNewStack,
            onOpenAs =
                if (activity != null) {
                    { FileUtils.openWith(uriValue, activity, useNewStack) }
                } else {
                    null
                },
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

    override fun onPause() {
        super.onPause()
        dismissAllowingStateLoss()
    }

    companion object {
        private val log: Logger = LoggerFactory.getLogger(OpenFileDialogFragment::class.java)

        private const val KEY_URI = "uri"
        private const val KEY_MIME_TYPE = "mime_type"
        private const val KEY_USE_NEW_STACK = "use_new_stack"
        private const val KEY_PREFERENCES_DEFAULT = "_DEFAULT"
        const val KEY_PREFERENCES_LAST = "_LAST"

        /** Shows the open-with sheet directly. */
        fun show(
            activity: PreferenceActivity,
            uri: Uri,
            mimeType: String,
            useNewStack: Boolean,
        ): OpenFileDialogFragment {
            val fragment = newInstance(uri, mimeType, useNewStack)
            fragment.show(activity.supportFragmentManager, OpenFileDialogFragment::class.java.simpleName)
            return fragment
        }

        /**
         * Opens the file using previously set default app or shows a bottom sheet dialog
         */
        fun openFileOrShow(
            uri: Uri,
            mimeType: String,
            useNewStack: Boolean,
            activity: PreferenceActivity,
            forceChooser: Boolean,
        ) {
            if (mimeType == MimeTypes.ALL_MIME_TYPES ||
                forceChooser ||
                !getPreferenceAndStartActivity(uri, mimeType, useNewStack, activity)
            ) {
                if (forceChooser) {
                    clearMimeTypePreference(
                        MimeTypes.getMimeType(uri.toString(), false),
                        activity.prefs,
                    )
                }
                show(activity, uri, mimeType, useNewStack)
            }
        }

        private fun newInstance(
            uri: Uri,
            mimeType: String,
            useNewStack: Boolean,
        ): OpenFileDialogFragment {
            val args = Bundle()
            val fragment = OpenFileDialogFragment()
            args.putParcelable(KEY_URI, uri)
            args.putString(KEY_MIME_TYPE, mimeType)
            args.putBoolean(KEY_USE_NEW_STACK, useNewStack)
            fragment.arguments = args
            return fragment
        }

        private fun startActivity(context: Context, intent: Intent) {
            try {
                context.startActivity(intent)
            } catch (e: ActivityNotFoundException) {
                log.error(e.message, e)
                Toast.makeText(context, R.string.no_app_found, Toast.LENGTH_SHORT).show()
                throw e
            }
        }

        /**
         * Builds an intent with the necessary permission flags for external apps to open the uri.
         */
        fun buildIntent(
            context: Context,
            uri: Uri,
            mimeType: String,
            useNewStack: Boolean,
            className: String?,
            packageName: String?,
        ): Intent {
            val chooserIntent = Intent()
            chooserIntent.action = Intent.ACTION_VIEW
            chooserIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            chooserIntent.setDataAndType(uri, mimeType)

            for (resolveInfo in
                context.packageManager.queryIntentActivitiesCompat(
                    chooserIntent,
                    PackageManager.MATCH_DEFAULT_ONLY,
                )) {
                context.grantUriPermission(
                    resolveInfo.activityInfo.packageName,
                    uri,
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }

            if (useNewStack) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    chooserIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
                } else {
                    chooserIntent.addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                            or Intent.FLAG_ACTIVITY_TASK_ON_HOME,
                    )
                }
            }
            className?.run {
                packageName?.run { chooserIntent.setClassName(packageName, className) }
            }
            return chooserIntent
        }

        private fun getPreferenceAndStartActivity(
            uri: Uri,
            mimeType: String,
            useNewStack: Boolean,
            activity: PreferenceActivity,
        ): Boolean {
            val classAndPackageRaw =
                activity.prefs.getString(mimeType.plus(KEY_PREFERENCES_DEFAULT), null)
            var result = false
            if (!classAndPackageRaw.isNullOrEmpty()) {
                try {
                    val classNameAndPackageName = classAndPackageRaw.split(" ")
                    val intent =
                        buildIntent(
                            activity,
                            uri,
                            mimeType,
                            useNewStack,
                            classNameAndPackageName[0],
                            classNameAndPackageName[1],
                        )
                    startActivity(activity, intent)
                    result = true
                } catch (e: Exception) {
                    activity.prefs
                        .edit()
                        .putString(mimeType.plus(KEY_PREFERENCES_DEFAULT), null)
                        .apply()
                }
            }
            return result
        }

        /**
         * Sets last open app preference for bottom sheet file chooser.
         */
        fun setLastOpenedApp(
            appDataParcelable: AppDataParcelable,
            preferenceActivity: PreferenceActivity,
        ) {
            preferenceActivity.prefs
                .edit()
                .putString(
                    appDataParcelable.openFileParcelable?.mimeType.plus(KEY_PREFERENCES_LAST),
                    String.format(
                        "%s %s",
                        appDataParcelable.openFileParcelable?.className,
                        appDataParcelable.openFileParcelable?.packageName,
                    ),
                )
                .apply()
        }

        /** Clears all default apps set preferences for mime types */
        fun clearPreferences(sharedPreferences: SharedPreferences) {
            AppConfig.getInstance().runInBackground {
                val keys = HashSet<String>()
                sharedPreferences.all.keys.forEach {
                    if (it.endsWith(KEY_PREFERENCES_DEFAULT) || it.endsWith(KEY_PREFERENCES_LAST)) {
                        keys.add(it)
                    }
                }
                keys.forEach { sharedPreferences.edit().remove(it).apply() }
            }
        }

        private fun clearMimeTypePreference(
            mimeType: String,
            sharedPreferences: SharedPreferences,
        ) {
            sharedPreferences.edit().remove(mimeType.plus(KEY_PREFERENCES_DEFAULT)).apply()
        }
    }
}
