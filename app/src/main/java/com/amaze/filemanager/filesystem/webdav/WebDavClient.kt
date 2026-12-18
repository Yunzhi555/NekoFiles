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

import android.util.Base64
import android.util.Xml
import com.amaze.filemanager.logging.LogTag
import com.amaze.filemanager.logging.NekoLog
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.StringReader
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class WebDavEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
)

/** Parsed WebDAV connection URI: webdav(s)://user:pass@host:port/path */
data class WebDavConnectionInfo(
    val scheme: String,
    val host: String,
    val port: Int,
    val username: String,
    val password: String?,
    val basePath: String,
) {
    val isSecure: Boolean get() = scheme.equals("webdavs", ignoreCase = true)

    val httpBase: String
        get() {
            val proto = if (isSecure) "https" else "http"
            val defaultPort = if (isSecure) 443 else 80
            val portPart = if (port > 0 && port != defaultPort) ":$port" else ""
            return "$proto://$host$portPart"
        }

    /** scheme://userinfo@host:port (no path). */
    val uriPrefix: String
        get() {
            val userPart =
                if (username.isEmpty()) ""
                else "$username" + (password?.let { ":$it" } ?: "") + "@"
            val portPart = if (port > 0) ":$port" else ""
            return "$scheme://$userPart$host$portPart"
        }

    fun httpUrlForDecodedPath(decodedPath: String): String =
        httpBase + encodePath(decodedPath)

    fun encodePath(decodedPath: String): String {
        val normalized = if (decodedPath.startsWith("/")) decodedPath else "/$decodedPath"
        return normalized
            .split('/')
            .joinToString("/") { seg ->
                if (seg.isEmpty()) seg
                else URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
            }
    }

    companion object {
        fun parse(uri: String?): WebDavConnectionInfo? {
            if (uri == null) return null
            val scheme =
                when {
                    uri.startsWith("webdav://", ignoreCase = true) -> "webdav"
                    uri.startsWith("webdavs://", ignoreCase = true) -> "webdavs"
                    else -> return null
                }
            val rest = uri.substring(scheme.length + 3)
            val slash = rest.indexOf('/')
            val authority = if (slash >= 0) rest.substring(0, slash) else rest
            val rawPath = if (slash >= 0) rest.substring(slash) else "/"
            val at = authority.lastIndexOf('@')
            val rawUserInfo = if (at >= 0) authority.substring(0, at) else ""
            val hostPort = if (at >= 0) authority.substring(at + 1) else authority
            val username: String
            val password: String?
            if (rawUserInfo.contains(':')) {
                username = decode(rawUserInfo.substringBefore(':'))
                password = decode(rawUserInfo.substringAfter(':'))
            } else {
                username = decode(rawUserInfo)
                password = null
            }
            var host = hostPort
            var port = 0
            val colon = hostPort.lastIndexOf(':')
            if (colon > 0 && !hostPort.endsWith("]")) {
                host = hostPort.substring(0, colon)
                port = hostPort.substring(colon + 1).toIntOrNull() ?: 0
            }
            if (host.isEmpty()) return null
            val decodedPath =
                try {
                    URLDecoder.decode(rawPath, "UTF-8")
                } catch (t: Throwable) {
                    rawPath
                }
            val basePath = if (decodedPath.isEmpty()) "/" else decodedPath
            return WebDavConnectionInfo(scheme, host, port, username, password, basePath)
        }

        private fun decode(s: String): String =
            try {
                URLDecoder.decode(s, "UTF-8")
            } catch (t: Throwable) {
                s
            }

        fun encodeSegment(s: String): String =
            try {
                URLEncoder.encode(s, "UTF-8").replace("+", "%20")
            } catch (t: Throwable) {
                s
            }
    }
}

/** Minimal HTTP WebDAV client (PROPFIND / GET / PUT / MKCOL / DELETE / MOVE / COPY). */
object WebDavClient {
    private const val PROPFIND_BODY =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<d:propfind xmlns:d=\"DAV:\"><d:prop>" +
            "<d:resourcetype/><d:getcontentlength/><d:getlastmodified/>" +
            "</d:prop></d:propfind>"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(90, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private fun authHeader(info: WebDavConnectionInfo): String? =
        if (info.username.isEmpty() && info.password == null) null
        else Credentials.basic(info.username, info.password ?: "", Charsets.UTF_8)

    /** Decoded server path for a full WebDAV URI (e.g. /dav/my folder). */
    private fun decodedPathOf(info: WebDavConnectionInfo, uri: String): String {
        val rest = uri.substring(info.scheme.length + 3)
        val slash = rest.indexOf('/')
        val rawPath = if (slash >= 0) rest.substring(slash) else "/"
        return try {
            URLDecoder.decode(rawPath, "UTF-8").ifEmpty { "/" }
        } catch (t: Throwable) {
            rawPath
        }
    }

    private fun httpUrl(info: WebDavConnectionInfo, uri: String): String =
        info.httpUrlForDecodedPath(decodedPathOf(info, uri))

    private fun requestBuilder(info: WebDavConnectionInfo, url: String): Request.Builder {
        val b = Request.Builder().url(url)
        authHeader(info)?.let { b.header("Authorization", it) }
        return b
    }

    private fun propfind(info: WebDavConnectionInfo, uri: String, depth: Int): List<WebDavEntry>? {
        val url = httpUrl(info, uri)
        val body = PROPFIND_BODY.toRequestBody("application/xml; charset=utf-8".toMediaType())
        val req =
            requestBuilder(info, url)
                .method("PROPFIND", body)
                .header("Depth", depth.toString())
                .build()
        return try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 207) {
                    NekoLog.w(LogTag.NETWORK, "WebDAV PROPFIND failed code=${resp.code} url=$url")
                    return null
                }
                val text = resp.body?.string() ?: return null
                parseMultiStatus(text, info)
            }
        } catch (t: Throwable) {
            NekoLog.w(LogTag.NETWORK, "WebDAV PROPFIND error: ${t.message}")
            null
        }
    }

    private fun parseMultiStatus(xml: String, info: WebDavConnectionInfo): List<WebDavEntry> {
        val entries = ArrayList<WebDavEntry>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xml))
        var event = parser.eventType
        var href: String? = null
        var isDir = false
        var size = 0L
        var mtime = 0L
        var inResponse = false
        var inPropstat = false
        var inProp = false
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val local = parser.name.substringAfter(':').lowercase(Locale.US)
                    when (local) {
                        "response" -> {
                            inResponse = true
                            href = null
                            isDir = false
                            size = 0L
                            mtime = 0L
                        }
                        "propstat" -> inPropstat = true
                        "prop" -> inProp = true
                        "collection" -> if (inResponse && inProp) isDir = true
                        "href" -> if (inResponse && !inProp) href = parser.nextText().trim()
                        "getcontentlength" ->
                            if (inResponse && inProp) {
                                size = parser.nextText().trim().toLongOrNull() ?: 0L
                            }
                        "getlastmodified" ->
                            if (inResponse && inProp) {
                                mtime = parseHttpDate(parser.nextText().trim())
                            }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val local = parser.name.substringAfter(':').lowercase(Locale.US)
                    when (local) {
                        "prop" -> inProp = false
                        "propstat" -> inPropstat = false
                        "response" -> {
                            inResponse = false
                            val h = href
                            if (h != null) {
                                val decoded =
                                    try {
                                        URLDecoder.decode(h, "UTF-8")
                                    } catch (t: Throwable) {
                                        h
                                    }
                                val selfPath = decodedPathOf(info, info.uriPrefix + "/")
                                val normalized = decoded.trimEnd('/')
                                val clean = if (normalized.isEmpty()) "/" else normalized
                                if (clean != selfPath.trimEnd('/')) {
                                    val name = clean.substringAfterLast('/')
                                    if (name.isNotEmpty()) {
                                        entries.add(
                                            WebDavEntry(
                                                name = name,
                                                path =
                                                    info.uriPrefix +
                                                        info.encodePath(clean),
                                                isDirectory = isDir,
                                                size = if (isDir) 0L else size,
                                                lastModified = mtime,
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            event = parser.next()
        }
        return entries
    }

    private fun parseHttpDate(value: String): Long {
        val patterns =
            arrayOf(
                "EEE, dd MMM yyyy HH:mm:ss zzz",
                "EEE, dd MMM yyyy HH:mm:ss Z",
                "EEE, d MMM yyyy HH:mm:ss zzz",
            )
        for (p in patterns) {
            try {
                val fmt = SimpleDateFormat(p, Locale.US)
                fmt.timeZone = TimeZone.getTimeZone("GMT")
                val d = fmt.parse(value)
                if (d != null) return d.time
            } catch (_: Throwable) {
            }
        }
        return 0L
    }

    fun list(uri: String): List<WebDavEntry>? {
        val info = WebDavConnectionInfo.parse(uri) ?: return null
        val list = propfind(info, uri, 1)
        if (list == null) return null
        return list
    }

    fun stat(uri: String): WebDavEntry? {
        val info = WebDavConnectionInfo.parse(uri) ?: return null
        val list = propfind(info, uri, 0) ?: return null
        if (list.isNotEmpty()) return list[0]
        val decoded = decodedPathOf(info, uri)
        val clean = decoded.trimEnd('/')
        val name = clean.substringAfterLast('/').ifEmpty { "/" }
        // Depth 0 may return the document itself; check raw response presence.
        return try {
            val url = httpUrl(info, uri)
            val body = PROPFIND_BODY.toRequestBody("application/xml; charset=utf-8".toMediaType())
            val req =
                requestBuilder(info, url)
                    .method("PROPFIND", body)
                    .header("Depth", "0")
                    .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful || resp.code == 207) {
                    WebDavEntry(uri, name, false, 0L, 0L)
                } else null
            }
        } catch (t: Throwable) {
            null
        }
    }

    private fun simpleRequest(
        info: WebDavConnectionInfo,
        method: String,
        uri: String,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Boolean {
        return try {
            val b = requestBuilder(info, httpUrl(info, uri)).method(method, null)
            for ((k, v) in extraHeaders) b.header(k, v)
            client.newCall(b.build()).execute().use { resp ->
                val ok = resp.isSuccessful || resp.code == 207
                if (!ok) {
                    NekoLog.w(LogTag.NETWORK, "WebDAV $method failed code=${resp.code}")
                }
                ok
            }
        } catch (t: Throwable) {
            NekoLog.w(LogTag.NETWORK, "WebDAV $method error: ${t.message}")
            false
        }
    }

    fun mkdir(uri: String): Boolean {
        val info = WebDavConnectionInfo.parse(uri) ?: return false
        return try {
            val req = requestBuilder(info, httpUrl(info, uri)).method("MKCOL", null).build()
            client.newCall(req).execute().use { resp ->
                // 201 created; 405 = already exists
                resp.isSuccessful || resp.code == 405
            }
        } catch (t: Throwable) {
            NekoLog.w(LogTag.NETWORK, "WebDAV MKCOL error: ${t.message}")
            false
        }
    }

    fun delete(uri: String): Boolean {
        val info = WebDavConnectionInfo.parse(uri) ?: return false
        return simpleRequest(info, "DELETE", uri)
    }

    fun rename(srcUri: String, dstUri: String): Boolean {
        val info = WebDavConnectionInfo.parse(srcUri) ?: return false
        val destination = httpUrl(info, dstUri)
        return simpleRequest(
            info,
            "MOVE",
            srcUri,
            mapOf("Destination" to destination, "Overwrite" to "T"),
        )
    }

    fun copy(srcUri: String, dstUri: String): Boolean {
        val info = WebDavConnectionInfo.parse(srcUri) ?: return false
        val destination = httpUrl(info, dstUri)
        return simpleRequest(
            info,
            "COPY",
            srcUri,
            mapOf("Destination" to destination, "Overwrite" to "T", "Depth" to "infinity"),
        )
    }

    fun openRead(uri: String): InputStream? {
        val info = WebDavConnectionInfo.parse(uri) ?: return null
        return try {
            val req = requestBuilder(info, httpUrl(info, uri)).get().build()
            val resp = client.newCall(req).execute()
            if (!resp.isSuccessful) {
                resp.close()
                return null
            }
            val stream = resp.body?.byteStream() ?: run {
                resp.close()
                return null
            }
            object : FilterInputStream(stream) {
                override fun close() {
                    try {
                        super.close()
                    } finally {
                        resp.close()
                    }
                }
            }
        } catch (t: Throwable) {
            NekoLog.w(LogTag.NETWORK, "WebDAV GET error: ${t.message}")
            null
        }
    }

    fun openWrite(uri: String): OutputStream? {
        val info = WebDavConnectionInfo.parse(uri) ?: return null
        val tmp = try {
            File.createTempFile("webdav_upload_", ".tmp", null)
        } catch (t: Throwable) {
            return null
        }
        val fos = try {
            FileOutputStream(tmp)
        } catch (t: Throwable) {
            tmp.delete()
            return null
        }
        return object : FilterOutputStream(fos) {
            private var closed = false

            override fun close() {
                if (closed) return
                closed = true
                try {
                    super.close()
                } catch (_: Throwable) {
                }
                try {
                    val body: RequestBody =
                        tmp.asRequestBody("application/octet-stream".toMediaType())
                    val req =
                        requestBuilder(info, httpUrl(info, uri))
                            .put(body)
                            .header("Content-Length", tmp.length().toString())
                            .build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            NekoLog.w(
                                LogTag.NETWORK,
                                "WebDAV PUT failed code=${resp.code} url=${httpUrl(info, uri)}",
                            )
                        }
                    }
                } catch (t: Throwable) {
                    NekoLog.w(LogTag.NETWORK, "WebDAV PUT error: ${t.message}")
                } finally {
                    tmp.delete()
                }
            }
        }
    }

    /** Quick reachability / auth test used by the connection dialog. */
    fun testConnection(uri: String): Boolean {
        val info = WebDavConnectionInfo.parse(uri) ?: return false
        return propfind(info, uri, 0) != null
    }
}
