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
package com.amaze.filemanager.filesystem.webdav

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Persists user-added WebDAV connections (name + URI) in app-private preferences. */
object WebDavConnections {
    private const val PREFS = "neko_webdav_connections"
    private const val KEY = "connections"

    fun load(context: Context): ArrayList<Array<String>> {
        val result = ArrayList<Array<String>>()
        try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY, null) ?: return result
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name")
                val uri = obj.optString("uri")
                if (name.isNotEmpty() && uri.isNotEmpty()) {
                    result.add(arrayOf(name, uri))
                }
            }
        } catch (_: Throwable) {
        }
        return result
    }

    fun save(context: Context, name: String, uri: String) {
        val existing = load(context)
        val list = existing.filter { it[1] != uri }.map { arrayOf(it[0], it[1]) }.toMutableList()
        list.add(arrayOf(name, uri))
        persist(context, list)
    }

    fun remove(context: Context, uri: String) {
        val list = load(context).filter { it[1] != uri }.map { arrayOf(it[0], it[1]) }
        persist(context, list)
    }

    private fun persist(context: Context, list: List<Array<String>>) {
        val arr = JSONArray()
        for (item in list) {
            val obj = JSONObject()
            obj.put("name", item[0])
            obj.put("uri", item[1])
            arr.put(obj)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    fun buildUri(
        secure: Boolean,
        host: String,
        port: String,
        path: String,
        username: String,
        password: String,
    ): String {
        val scheme = if (secure) "webdavs" else "webdav"
        val cleanHost = host.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
        val portNum = port.trim().toIntOrNull() ?: 0
        val pathPart =
            if (path.isBlank()) "/"
            else if (path.startsWith("/")) path else "/$path"
        val encodedPath =
            pathPart
                .split('/')
                .joinToString("/") { seg ->
                    if (seg.isEmpty()) seg else WebDavConnectionInfo.encodeSegment(seg)
                }
        val userPart =
            if (username.isEmpty()) ""
            else {
                WebDavConnectionInfo.encodeSegment(username) +
                    (if (password.isNotEmpty()) ":" + WebDavConnectionInfo.encodeSegment(password) else "") +
                    "@"
            }
        val portPart = if (portNum > 0) ":$portNum" else ""
        return "$scheme://$userPart$cleanHost$portPart$encodedPath"
    }
}
