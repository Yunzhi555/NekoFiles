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

import android.graphics.drawable.Drawable

/** One selectable target shown in the app chooser sheet (share / open with). */
data class ChooserTarget(
    val id: String,
    val label: String,
    val packageName: String?,
    val activityName: String?,
    val icon: Drawable?,
    val priority: Int = 0,
    val preferredOrder: Int = 0,
    val isDefault: Boolean = false,
)
