/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.filesystem.install

import com.amaze.filemanager.R

/** Groups Android permissions for readable display in the package / permission dialogs. */
object ApkPermissionCatalog {
    data class Group(val titleRes: Int, val permissions: List<String>, val dangerous: Boolean)

    private val GROUPS =
        listOf(
            Group(
                R.string.perm_group_camera,
                listOf("android.permission.CAMERA"),
                true,
            ),
            Group(
                R.string.perm_group_microphone,
                listOf(
                    "android.permission.RECORD_AUDIO",
                    "android.permission.CAPTURE_AUDIO_OUTPUT",
                ),
                true,
            ),
            Group(
                R.string.perm_group_location,
                listOf(
                    "android.permission.ACCESS_FINE_LOCATION",
                    "android.permission.ACCESS_COARSE_LOCATION",
                    "android.permission.ACCESS_BACKGROUND_LOCATION",
                ),
                true,
            ),
            Group(
                R.string.perm_group_storage,
                listOf(
                    "android.permission.READ_EXTERNAL_STORAGE",
                    "android.permission.WRITE_EXTERNAL_STORAGE",
                    "android.permission.MANAGE_EXTERNAL_STORAGE",
                    "android.permission.READ_MEDIA_IMAGES",
                    "android.permission.READ_MEDIA_VIDEO",
                    "android.permission.READ_MEDIA_AUDIO",
                    "android.permission.READ_MEDIA_VISUAL_USER_SELECTED",
                ),
                true,
            ),
            Group(
                R.string.perm_group_contacts,
                listOf(
                    "android.permission.READ_CONTACTS",
                    "android.permission.WRITE_CONTACTS",
                    "android.permission.GET_ACCOUNTS",
                ),
                true,
            ),
            Group(
                R.string.perm_group_phone,
                listOf(
                    "android.permission.READ_PHONE_STATE",
                    "android.permission.CALL_PHONE",
                    "android.permission.READ_CALL_LOG",
                    "android.permission.WRITE_CALL_LOG",
                    "android.permission.ADD_VOICEMAIL",
                    "android.permission.USE_SIP",
                    "android.permission.PROCESS_OUTGOING_CALLS",
                    "android.permission.READ_PHONE_NUMBERS",
                    "android.permission.ANSWER_PHONE_CALLS",
                ),
                true,
            ),
            Group(
                R.string.perm_group_sms,
                listOf(
                    "android.permission.SEND_SMS",
                    "android.permission.RECEIVE_SMS",
                    "android.permission.READ_SMS",
                    "android.permission.RECEIVE_WAP_PUSH",
                    "android.permission.RECEIVE_MMS",
                ),
                true,
            ),
            Group(
                R.string.perm_group_calendar,
                listOf(
                    "android.permission.READ_CALENDAR",
                    "android.permission.WRITE_CALENDAR",
                ),
                true,
            ),
            Group(
                R.string.perm_group_nearby,
                listOf(
                    "android.permission.BLUETOOTH",
                    "android.permission.BLUETOOTH_ADMIN",
                    "android.permission.BLUETOOTH_SCAN",
                    "android.permission.BLUETOOTH_CONNECT",
                    "android.permission.BLUETOOTH_ADVERTISE",
                    "android.permission.ACCESS_FINE_LOCATION",
                    "android.permission.NEARBY_WIFI_DEVICES",
                ),
                true,
            ),
            Group(
                R.string.perm_group_notifications,
                listOf("android.permission.POST_NOTIFICATIONS"),
                true,
            ),
        )

    private val permissionToGroup: Map<String, Group> =
        HashMap<String, Group>().apply {
            for (g in GROUPS) {
                for (p in g.permissions) put(p, g)
            }
        }

    @JvmStatic
    fun groupOf(permission: String): Group? = permissionToGroup[permission]

    @JvmStatic
    fun isDangerous(permission: String): Boolean = permissionToGroup[permission]?.dangerous == true

    /** Returns permissions grouped by category, dangerous groups first, then normal permissions. */
    @JvmStatic
    fun groupPermissions(permissions: List<String>): List<Pair<Group?, List<String>>> {
        val grouped = LinkedHashMap<Group, MutableList<String>>()
        val others = ArrayList<String>()
        for (p in permissions) {
            val g = permissionToGroup[p]
            if (g == null) others.add(p) else grouped.getOrPut(g) { ArrayList() }.add(p)
        }
        val result = ArrayList<Pair<Group?, List<String>>>()
        for ((g, list) in grouped) result.add(Pair(g, list))
        if (others.isNotEmpty()) result.add(Pair(null, others))
        return result
    }
}
