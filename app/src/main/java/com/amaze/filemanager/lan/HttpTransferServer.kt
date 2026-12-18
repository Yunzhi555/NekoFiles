/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.lan

import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/** Text snippets rendered into the browser pages. Filled from Android resources by the manager. */
data class TransferPageStrings(
    val pageTitle: String = "NekoFiles · LAN Transfer",
    val brand: String = "NekoFiles",
    val title: String = "LAN Transfer",
    val subtitle: String = "Browse, download and upload files directly between this device and any browser on the same network.",
    val uploadTitle: String = "Send files to this device",
    val uploadHint: String = "Choose one or more files, or drop them here",
    val uploadButton: String = "Upload",
    val uploading: String = "Uploading…",
    val filesTitle: String = "Shared files",
    val emptyFolder: String = "This folder is empty",
    val parentFolder: String = "Up one level",
    val uploadSuccess: String = "Upload complete",
    val uploadedCount: String = "%1\$d file(s) uploaded",
    val footer: String = "Files travel directly over your local network and never leave it.",
    val home: String = "Home",
)

/**
 * Minimal, dependency-free HTTP/1.1 file server used for LAN transfer. It exposes [rootDir] as a
 * tiny web page: visitors can browse folders, download files and upload files (multipart form).
 * Paths are canonicalised before use so requests can never escape the shared folder.
 */
class HttpTransferServer(
    rootDir: File,
    private val preferredPort: Int = DEFAULT_PORT,
    private val strings: TransferPageStrings = TransferPageStrings(),
    private val logger: (String) -> Unit = {},
) {
    private val root: File = try {
        rootDir.canonicalFile
    } catch (_: IOException) {
        rootDir.absoluteFile
    }

    @Volatile
    private var running = false
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val activeClients = AtomicInteger(0)

    var port: Int = -1
        private set

    val isRunning: Boolean
        get() = running

    fun start(): Boolean {
        if (running) return true
        if (!root.exists() && !root.mkdirs()) {
            logger("Cannot create share folder")
            return false
        }
        if (!root.isDirectory) {
            logger("Share path is not a directory")
            return false
        }
        val candidates =
            if (preferredPort == 0) listOf(0)
            else (preferredPort until preferredPort + PORT_ATTEMPTS).toList()
        var bound: ServerSocket? = null
        var lastError: Exception? = null
        for (candidate in candidates) {
            try {
                val socket = ServerSocket()
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(candidate))
                bound = socket
                port = socket.localPort
                break
            } catch (e: Exception) {
                lastError = e
            }
        }
        if (bound == null) {
            logger("Unable to bind transfer port: ${lastError?.message}")
            return false
        }
        serverSocket = bound
        running = true
        acceptThread = Thread({ acceptLoop(bound) }, "NekoLanHttpAccept").apply {
            isDaemon = true
            start()
        }
        logger("LAN HTTP server started on port $port")
        return true
    }

    fun stop() {
        if (!running && serverSocket == null) return
        running = false
        try {
            serverSocket?.close()
        } catch (_: IOException) {
        }
        serverSocket = null
        acceptThread?.interrupt()
        acceptThread = null
        logger("LAN HTTP server stopped")
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (running) {
            val client = try {
                socket.accept()
            } catch (_: IOException) {
                if (!running) break else continue
            }
            if (activeClients.get() >= MAX_CLIENTS) {
                try {
                    client.close()
                } catch (_: IOException) {
                }
                continue
            }
            activeClients.incrementAndGet()
            Thread({ handleClient(client) }, "NekoLanHttpClient").apply {
                isDaemon = true
                start()
            }
        }
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = SOCKET_TIMEOUT_MS
            val source = BufferedSource(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream(), 64 * 1024)
            val requestLine = source.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) {
                sendSimple(output, 400, "text/plain; charset=utf-8", "Bad Request".toByteArray())
                output.flush()
                return
            }
            val method = parts[0].uppercase(Locale.ROOT)
            val target = parts[1]
            val headers = HashMap<String, String>()
            while (true) {
                val line = source.readLine() ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase(Locale.ROOT)] =
                        line.substring(colon + 1).trim()
                }
            }
            val path = target.substringBefore('?')
            val query = parseQuery(target.substringAfter('?', ""))
            val headOnly = method == "HEAD"

            when {
                method == "GET" || method == "HEAD" -> when (path) {
                    "/", "/index.html" -> handleListing(output, query, headOnly)
                    "/download" -> handleDownload(output, query, headers, headOnly)
                    "/favicon.ico" -> sendSimple(output, 204, "image/x-icon", ByteArray(0), headOnly)
                    else -> sendSimple(
                        output,
                        404,
                        "text/html; charset=utf-8",
                        errorPage("404", "Not found").toByteArray(StandardCharsets.UTF_8),
                        headOnly,
                    )
                }
                method == "POST" && path == "/upload" -> handleUpload(source, headers, query, output)
                else -> sendSimple(output, 405, "text/plain; charset=utf-8", "Method Not Allowed".toByteArray())
            }
            output.flush()
        } catch (e: Exception) {
            logger("HTTP client error: ${e.javaClass.simpleName}")
        } finally {
            activeClients.decrementAndGet()
            try {
                socket.close()
            } catch (_: IOException) {
            }
        }
    }

    private fun parseQuery(raw: String): Map<String, String> {
        if (raw.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (pair in raw.split('&')) {
            if (pair.isEmpty()) continue
            val idx = pair.indexOf('=')
            val key = if (idx >= 0) pair.substring(0, idx) else pair
            val value = if (idx >= 0) pair.substring(idx + 1) else ""
            result[decodeUrl(key)] = decodeUrl(value)
        }
        return result
    }

    private fun decodeUrl(value: String): String =
        try {
            URLDecoder.decode(value, "UTF-8")
        } catch (_: Exception) {
            value
        }

    private fun encodeUrl(value: String): String =
        try {
            URLEncoder.encode(value, "UTF-8").replace("+", "%20")
        } catch (_: Exception) {
            value
        }

    /** Resolves a relative path against the shared root, refusing traversal or symlink escapes. */
    fun resolveRelative(relative: String): File? {
        val cleaned = relative.replace('\\', '/').trim('/')
        if (cleaned.contains("\u0000")) return null
        val candidate =
            if (cleaned.isEmpty()) root
            else File(root, cleaned)
        val canonical = try {
            candidate.canonicalFile
        } catch (_: IOException) {
            return null
        }
        val rootPath = root.path
        return when {
            canonical.path == rootPath -> canonical
            canonical.path.startsWith(rootPath + File.separator) -> canonical
            else -> null
        }
    }

    private fun relativeOf(file: File): String {
        val rootPath = root.path
        val path = file.path
        val rel = when {
            path == rootPath -> ""
            path.startsWith(rootPath + File.separator) -> path.substring(rootPath.length + 1)
            else -> ""
        }
        return rel.replace(File.separatorChar, '/')
    }

    private fun handleListing(
        output: OutputStream,
        query: Map<String, String>,
        headOnly: Boolean,
    ) {
        val relative = query["dir"].orEmpty()
        val dir = resolveRelative(relative)
        if (dir == null || !dir.isDirectory) {
            sendSimple(
                output,
                404,
                "text/html; charset=utf-8",
                errorPage("404", "Folder not found").toByteArray(StandardCharsets.UTF_8),
                headOnly,
            )
            return
        }
        val rel = relativeOf(dir)
        val entries = try {
            dir.listFiles()?.toList() ?: emptyList()
        } catch (_: SecurityException) {
            emptyList()
        }
        val sorted =
            entries.sortedWith(
                compareBy<File> { !it.isDirectory }
                    .thenBy { it.name.lowercase(Locale.getDefault()) },
            )
        val html = renderListing(rel, sorted, query["uploaded"]?.toIntOrNull() ?: 0)
        sendSimple(
            output,
            200,
            "text/html; charset=utf-8",
            html.toByteArray(StandardCharsets.UTF_8),
            headOnly,
        )
    }

    private fun renderListing(relative: String, entries: List<File>, uploaded: Int): String {
        val sb = StringBuilder(8192)
        sb.append("<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">")
        sb.append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
        sb.append("<title>").append(escapeHtml(strings.pageTitle)).append("</title>")
        sb.append("<style>")
        sb.append(
            """
            :root{--brand:#FF7A59;--brand2:#F0508A;--ink:#1B1F2A;--muted:#6B7280;--line:#E7E9F0;--bg:#F5F6FA}
            *{box-sizing:border-box}
            body{margin:0;font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,"Noto Sans SC","PingFang SC",sans-serif;background:var(--bg);color:var(--ink)}
            .hero{background:linear-gradient(135deg,#FF7A59 0%,#F0508A 52%,#6C63FF 100%);color:#fff;padding:26px 20px 46px}
            .wrap{max-width:860px;margin:0 auto}
            .brand{display:flex;align-items:center;gap:10px;font-weight:700;font-size:17px;letter-spacing:.2px}
            .logo{width:34px;height:34px;border-radius:12px;background:rgba(255,255,255,.22);display:flex;align-items:center;justify-content:center;font-size:18px;font-weight:800}
            h1{margin:16px 0 6px;font-size:24px;line-height:1.25}
            .sub{opacity:.9;font-size:14px;line-height:1.55;margin:0;max-width:640px}
            .main{max-width:860px;margin:-26px auto 0;padding:0 16px 36px}
            .card{background:#fff;border-radius:18px;box-shadow:0 10px 30px rgba(23,28,45,.08);padding:18px;margin-bottom:14px}
            h2{margin:0 0 12px;font-size:16px}
            .upload{border:1.5px dashed #D9DDE8;border-radius:14px;padding:16px;text-align:center;background:#FAFAFD}
            .upload p{margin:0 0 10px;color:var(--muted);font-size:13px}
            .file-input{width:100%;margin-bottom:12px;font-size:13px}
            .btn{display:inline-flex;align-items:center;justify-content:center;border:0;border-radius:12px;padding:11px 22px;font-weight:600;font-size:14px;cursor:pointer;background:linear-gradient(135deg,var(--brand),var(--brand2));color:#fff;text-decoration:none}
            .btn:disabled{opacity:.65;cursor:default}
            .crumbs{display:flex;flex-wrap:wrap;align-items:center;gap:6px;font-size:13px;color:var(--muted);margin-bottom:4px}
            .crumbs a{color:var(--brand);text-decoration:none;font-weight:600}
            .row{display:flex;align-items:center;gap:12px;padding:11px 6px;border-top:1px solid var(--line);text-decoration:none;color:inherit}
            .row:first-child{border-top:0}
            .ico{width:38px;height:38px;border-radius:12px;display:flex;align-items:center;justify-content:center;flex:0 0 38px;background:#FFF1EC}
            .ico.dir{background:#EEF0FF}
            .name{flex:1;min-width:0;font-size:14px;font-weight:600;word-break:break-word}
            .meta{font-size:12px;color:var(--muted);white-space:nowrap;text-align:right;line-height:1.5}
            .badge{display:inline-block;background:#E9F9F0;color:#15803D;border-radius:999px;padding:8px 13px;font-size:13px;font-weight:600;margin-bottom:12px}
            .empty{text-align:center;color:var(--muted);padding:30px 8px;font-size:14px}
            .foot{text-align:center;color:var(--muted);font-size:12px;margin-top:18px;line-height:1.6;padding:0 8px}
            @media (max-width:520px){.meta .date{display:none}.hero{padding:22px 18px 42px}h1{font-size:21px}}
            """.trimIndent(),
        )
        sb.append("</style></head><body>")
        sb.append("<div class=\"hero\"><div class=\"wrap\"><div class=\"brand\"><span class=\"logo\">N</span>")
        sb.append(escapeHtml(strings.brand)).append("</div><h1>")
        sb.append(escapeHtml(strings.title)).append("</h1><p class=\"sub\">")
        sb.append(escapeHtml(strings.subtitle)).append("</p></div></div><div class=\"main\">")

        // Upload card
        sb.append("<div class=\"card\"><h2>").append(escapeHtml(strings.uploadTitle)).append("</h2>")
        sb.append("<form method=\"post\" action=\"/upload?dir=").append(encodeUrl(relative))
        sb.append("\" enctype=\"multipart/form-data\" class=\"upload\" onsubmit=\"var b=this.querySelector('button');b.disabled=true;b.textContent='")
        sb.append(escapeJs(strings.uploading)).append("';\">")
        sb.append("<p>").append(escapeHtml(strings.uploadHint)).append("</p>")
        sb.append("<input class=\"file-input\" type=\"file\" name=\"file\" multiple required>")
        sb.append("<button class=\"btn\" type=\"submit\">").append(escapeHtml(strings.uploadButton))
        sb.append("</button></form></div>")

        // Files card
        sb.append("<div class=\"card\"><h2>").append(escapeHtml(strings.filesTitle)).append("</h2>")
        if (uploaded > 0) {
            sb.append("<div class=\"badge\">")
            if (uploaded == 1) sb.append(escapeHtml(strings.uploadSuccess))
            else sb.append(escapeHtml(formatCount(strings.uploadedCount, uploaded)))
            sb.append("</div>")
        }
        sb.append("<div class=\"crumbs\">")
        sb.append("<a href=\"/\">").append(escapeHtml(strings.home)).append("</a>")
        if (relative.isNotEmpty()) {
            val segments = relative.split('/').filter { it.isNotEmpty() }
            var acc = ""
            for (segment in segments) {
                acc = if (acc.isEmpty()) segment else "$acc/$segment"
                sb.append("<span>/</span><a href=\"/?dir=").append(encodeUrl(acc)).append("\">")
                sb.append(escapeHtml(segment)).append("</a>")
            }
        }
        sb.append("</div><div class=\"list\">")

        if (relative.isNotEmpty()) {
            val parent = relative.substringBeforeLast('/', "")
            sb.append("<a class=\"row\" href=\"/?dir=").append(encodeUrl(parent)).append("\">")
            sb.append("<span class=\"ico dir\">").append(FOLDER_SVG).append("</span>")
            sb.append("<span class=\"name\">").append(escapeHtml(strings.parentFolder)).append("</span></a>")
        }
        if (entries.isEmpty()) {
            sb.append("<div class=\"empty\">").append(escapeHtml(strings.emptyFolder)).append("</div>")
        } else {
            val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            for (file in entries) {
                val name = file.name
                val childRel = if (relative.isEmpty()) name else "$relative/$name"
                val href =
                    if (file.isDirectory) "/?dir=" + encodeUrl(childRel)
                    else "/download?path=" + encodeUrl(childRel)
                sb.append("<a class=\"row\" href=\"").append(escapeHtml(href)).append("\">")
                if (file.isDirectory) {
                    sb.append("<span class=\"ico dir\">").append(FOLDER_SVG).append("</span>")
                } else {
                    sb.append("<span class=\"ico\">").append(FILE_SVG).append("</span>")
                }
                sb.append("<span class=\"name\">").append(escapeHtml(name)).append("</span>")
                sb.append("<span class=\"meta\">")
                if (file.isDirectory) {
                    sb.append("—")
                } else {
                    sb.append("<span class=\"size\">").append(escapeHtml(formatSize(file.length()))).append("</span>")
                    sb.append("<br class=\"date-br\"><span class=\"date\">")
                    sb.append(escapeHtml(dateFormat.format(Date(file.lastModified())))).append("</span>")
                }
                sb.append("</span></a>")
            }
        }
        sb.append("</div></div>")
        sb.append("<div class=\"foot\">").append(escapeHtml(strings.footer)).append("</div>")
        sb.append("</div></body></html>")
        return sb.toString()
    }

    private fun formatCount(template: String, count: Int): String =
        try {
            String.format(Locale.getDefault(), template, count)
        } catch (_: Exception) {
            "$count"
        }

    private fun handleDownload(
        output: OutputStream,
        query: Map<String, String>,
        headers: Map<String, String>,
        headOnly: Boolean,
    ) {
        val relative = query["path"].orEmpty()
        val file = resolveRelative(relative)
        if (file == null || !file.exists()) {
            sendSimple(
                output,
                404,
                "text/html; charset=utf-8",
                errorPage("404", "File not found").toByteArray(StandardCharsets.UTF_8),
                headOnly,
            )
            return
        }
        if (file.isDirectory) {
            sendRedirect(output, "/?dir=" + encodeUrl(relativeOf(file)))
            return
        }
        val length = file.length()
        var start = 0L
        var end = length - 1
        var partial = false
        val range = headers["range"]
        if (!range.isNullOrBlank() && range.startsWith("bytes=")) {
            val spec = range.removePrefix("bytes=").substringBefore(',').trim()
            val dash = spec.indexOf('-')
            if (dash >= 0) {
                val startStr = spec.substring(0, dash)
                val endStr = spec.substring(dash + 1)
                try {
                    if (startStr.isEmpty()) {
                        val suffix = endStr.toLong()
                        if (suffix > 0) start = (length - suffix).coerceAtLeast(0)
                    } else {
                        start = startStr.toLong()
                        if (endStr.isNotEmpty()) end = endStr.toLong()
                    }
                } catch (_: NumberFormatException) {
                    start = 0
                    end = length - 1
                }
            }
        }
        if (length == 0L) {
            start = 0
            end = -1
        } else {
            if (start < 0) start = 0
            if (start >= length) {
                sendSimple(output, 416, "text/plain; charset=utf-8", "Range Not Satisfiable".toByteArray())
                return
            }
            if (end >= length) end = length - 1
            if (end < start) end = start
            partial = range != null && start > 0 || (range != null && end < length - 1) || (range != null && start == 0L && end < length - 1)
        }
        val contentLength = if (length == 0L) 0L else end - start + 1
        val asciiName = file.name.replace(Regex("[\\r\\n\"\\\\]"), "_").replace(Regex("[^\\x20-\\x7E]"), "_")
        val header = buildString {
            if (partial) {
                append("HTTP/1.1 206 Partial Content\r\n")
            } else {
                append("HTTP/1.1 200 OK\r\n")
            }
            append("Content-Type: ").append(contentTypeFor(file.name)).append("\r\n")
            append("Content-Disposition: attachment; filename=\"").append(asciiName)
            append("\"; filename*=UTF-8''").append(encodeUrl(file.name)).append("\r\n")
            append("Accept-Ranges: bytes\r\n")
            if (partial) {
                append("Content-Range: bytes ").append(start).append('-').append(end).append('/')
                append(length).append("\r\n")
            }
            append("Content-Length: ").append(contentLength).append("\r\n")
            append("Connection: close\r\n")
            append("Cache-Control: no-store\r\n\r\n")
        }
        output.write(header.toByteArray(StandardCharsets.US_ASCII))
        if (headOnly) {
            logger("HTTP download (head) file")
            return
        }
        try {
            FileInputStream(file).use { input ->
                var skipped = 0L
                while (skipped < start) {
                    val s = input.skip(start - skipped)
                    if (s <= 0) {
                        if (input.read() < 0) break
                        else skipped++
                    } else {
                        skipped += s
                    }
                }
                val buffer = ByteArray(64 * 1024)
                var remaining = contentLength
                while (remaining > 0) {
                    val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                    val read = input.read(buffer, 0, toRead)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    remaining -= read
                }
            }
            logger("HTTP download completed")
        } catch (e: IOException) {
            logger("HTTP download interrupted: ${e.javaClass.simpleName}")
        }
    }

    private fun handleUpload(
        source: BufferedSource,
        headers: Map<String, String>,
        query: Map<String, String>,
        output: OutputStream,
    ) {
        val contentType = headers["content-type"].orEmpty()
        if (!contentType.lowercase(Locale.ROOT).startsWith("multipart/form-data")) {
            sendSimple(
                output,
                400,
                "text/html; charset=utf-8",
                errorPage("400", "Expected multipart upload").toByteArray(StandardCharsets.UTF_8),
            )
            return
        }
        val boundary = extractBoundary(contentType)
        if (boundary.isNullOrEmpty()) {
            sendSimple(
                output,
                400,
                "text/html; charset=utf-8",
                errorPage("400", "Missing multipart boundary").toByteArray(StandardCharsets.UTF_8),
            )
            return
        }
        val relative = query["dir"].orEmpty()
        val targetDir = resolveRelative(relative)
        if (targetDir == null || !targetDir.isDirectory) {
            sendSimple(
                output,
                404,
                "text/html; charset=utf-8",
                errorPage("404", "Upload folder not found").toByteArray(StandardCharsets.UTF_8),
            )
            return
        }
        val uploaded =
            try {
                MultipartReader(source, boundary, targetDir, logger).readAll()
            } catch (e: IOException) {
                logger("HTTP upload failed: ${e.message}")
                sendSimple(
                    output,
                    400,
                    "text/html; charset=utf-8",
                    errorPage("400", "Upload failed").toByteArray(StandardCharsets.UTF_8),
                )
                return
            }
        logger("HTTP upload received ${uploaded.size} file(s)")
        val location = "/?dir=" + encodeUrl(relativeOf(targetDir)) + "&uploaded=" + uploaded.size
        sendRedirect(output, location)
    }

    private fun extractBoundary(contentType: String): String? {
        val idx = contentType.lowercase(Locale.ROOT).indexOf("boundary=")
        if (idx < 0) return null
        var value = contentType.substring(idx + 9)
        val semi = value.indexOf(';')
        if (semi >= 0) value = value.substring(0, semi)
        value = value.trim()
        if (value.startsWith("\"") && value.endsWith("\"") && value.length >= 2) {
            value = value.substring(1, value.length - 1)
        }
        return value.ifEmpty { null }
    }

    private fun sendRedirect(output: OutputStream, location: String) {
        val header =
            "HTTP/1.1 303 See Other\r\n" +
                "Location: $location\r\n" +
                "Content-Length: 0\r\n" +
                "Connection: close\r\n\r\n"
        output.write(header.toByteArray(StandardCharsets.US_ASCII))
    }

    private fun sendSimple(
        output: OutputStream,
        code: Int,
        contentType: String,
        body: ByteArray,
        headOnly: Boolean = false,
    ) {
        val header =
            "HTTP/1.1 $code ${reasonPhrase(code)}\r\n" +
                "Content-Type: $contentType\r\n" +
                "Content-Length: ${body.size}\r\n" +
                "Connection: close\r\n" +
                "Cache-Control: no-store\r\n\r\n"
        output.write(header.toByteArray(StandardCharsets.US_ASCII))
        if (!headOnly) output.write(body)
    }

    private fun reasonPhrase(code: Int): String =
        when (code) {
            200 -> "OK"
            204 -> "No Content"
            206 -> "Partial Content"
            303 -> "See Other"
            400 -> "Bad Request"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            416 -> "Range Not Satisfiable"
            else -> "OK"
        }

    private fun errorPage(code: String, message: String): String =
        "<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>$code</title>" +
            "<style>body{margin:0;font-family:sans-serif;background:#F5F6FA;color:#1B1F2A;display:flex;align-items:center;justify-content:center;min-height:100vh}" +
            ".box{background:#fff;border-radius:18px;padding:28px 32px;box-shadow:0 10px 30px rgba(23,28,45,.08);text-align:center}" +
            "h1{margin:0 0 8px;font-size:34px;color:#FF7A59}p{margin:0;color:#6B7280}</style></head>" +
            "<body><div class=\"box\"><h1>${escapeHtml(code)}</h1><p>${escapeHtml(message)}</p></div></body></html>"

    private fun escapeHtml(value: String): String {
        val sb = StringBuilder(value.length + 16)
        for (c in value) {
            when (c) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '\"' -> sb.append("&quot;")
                '\'' -> sb.append("&#39;")
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun escapeJs(value: String): String =
        value.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ")

    private fun contentTypeFor(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "svg" -> "image/svg+xml"
            "mp4" -> "video/mp4"
            "webm" -> "video/webm"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "flac" -> "audio/flac"
            "pdf" -> "application/pdf"
            "txt", "md", "log", "json", "xml", "csv" -> "text/plain; charset=utf-8"
            "zip" -> "application/zip"
            "apk" -> "application/vnd.android.package-archive"
            else -> "application/octet-stream"
        }
    }

    private fun formatSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble() / 1024.0
        var idx = 0
        while (value >= 1024.0 && idx < units.lastIndex) {
            value /= 1024.0
            idx++
        }
        return String.format(Locale.getDefault(), if (value >= 100) "%.0f %s" else "%.1f %s", value, units[idx])
    }

    /** Streaming multipart parser: writes uploaded parts straight to disk. */
    private class MultipartReader(
        private val source: BufferedSource,
        private val boundary: String,
        private val targetDir: File,
        private val logger: (String) -> Unit,
    ) {
        private val marker = "\r\n--$boundary".toByteArray(StandardCharsets.ISO_8859_1)

        fun readAll(): List<String> {
            val uploaded = ArrayList<String>()
            val firstLine = source.readLine() ?: return uploaded
            if (!firstLine.startsWith("--$boundary")) {
                throw IOException("Invalid multipart start")
            }
            var finished = firstLine.endsWith("--")
            while (!finished) {
                var disposition: String? = null
                while (true) {
                    val headerLine = source.readLine() ?: throw IOException("Truncated part headers")
                    if (headerLine.isEmpty()) break
                    val colon = headerLine.indexOf(':')
                    if (colon > 0 && headerLine.substring(0, colon).trim().equals("Content-Disposition", true)) {
                        disposition = headerLine.substring(colon + 1).trim()
                    }
                }
                val filename = disposition?.let { extractFilename(it) }
                if (!filename.isNullOrBlank()) {
                    val safeName = sanitizeFilename(filename)
                    val destination = uniqueFile(targetDir, safeName)
                    FileOutputStream(destination).use { out ->
                        finished = !source.readPartBody(marker, out)
                    }
                    uploaded.add(destination.name)
                } else {
                    finished = !source.readPartBody(marker, null)
                }
            }
            return uploaded
        }

        private fun extractFilename(disposition: String): String? {
            val star = Regex("filename\\*\\s*=\\s*([^']*)'[^']*'([^;]+)", RegexOption.IGNORE_CASE)
                .find(disposition)
            if (star != null) {
                val encoded = star.groupValues[2].trim().trim('"')
                return percentDecode(encoded)
            }
            val quoted = Regex("filename\\s*=\\s*\"((?:[^\"\\\\]|\\\\.)*)\"", RegexOption.IGNORE_CASE)
                .find(disposition)
            if (quoted != null) {
                return quoted.groupValues[1].replace("\\\"", "\"").replace("\\\\", "\\")
            }
            val bare = Regex("filename\\s*=\\s*([^;\\r\\n]+)", RegexOption.IGNORE_CASE)
                .find(disposition)
            return bare?.groupValues?.get(1)?.trim()?.trim('"')
        }

        private fun percentDecode(value: String): String {
            val out = ByteArrayOutputStream()
            var i = 0
            while (i < value.length) {
                val c = value[i]
                if (c == '%' && i + 2 < value.length) {
                    val hex = value.substring(i + 1, i + 3)
                    val parsed = hex.toIntOrNull(16)
                    if (parsed != null) {
                        out.write(parsed)
                        i += 3
                        continue
                    }
                }
                out.write(c.toString().toByteArray(StandardCharsets.UTF_8))
                i++
            }
            return String(out.toByteArray(), StandardCharsets.UTF_8)
        }

        private fun sanitizeFilename(raw: String): String {
            val base = raw.substringAfterLast('/').substringAfterLast('\\')
            val cleaned = buildString {
                for (c in base) {
                    when {
                        c.code < 0x20 || c == '<' || c == '>' || c == ':' || c == '"' || c == '/' || c == '\\' || c == '|' || c == '?' || c == '*' -> append('_')
                        else -> append(c)
                    }
                }
            }.trim().trimEnd('.', ' ')
            if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") {
                return "upload_${System.currentTimeMillis()}"
            }
            return cleaned.take(160)
        }

        private fun uniqueFile(dir: File, name: String): File {
            var candidate = File(dir, name)
            if (!candidate.exists()) return candidate
            val dot = name.lastIndexOf('.')
            val stem = if (dot > 0) name.substring(0, dot) else name
            val ext = if (dot > 0) name.substring(dot) else ""
            var index = 1
            while (index < 10000) {
                candidate = File(dir, "$stem ($index)$ext")
                if (!candidate.exists()) return candidate
                index++
            }
            return File(dir, "${stem}_${System.currentTimeMillis()}$ext")
        }
    }

    /** Small buffered socket reader that supports pushing bytes back for multipart parsing. */
    private class BufferedSource(private val input: InputStream) {
        private var pending = ByteArray(0)
        private var pendingPos = 0

        fun unread(bytes: ByteArray, offset: Int, length: Int) {
            if (length <= 0) return
            val leftoverCount = (pending.size - pendingPos).coerceAtLeast(0)
            val combined = ByteArray(length + leftoverCount)
            System.arraycopy(bytes, offset, combined, 0, length)
            if (leftoverCount > 0) {
                System.arraycopy(pending, pendingPos, combined, length, leftoverCount)
            }
            pending = combined
            pendingPos = 0
        }

        fun read(): Int {
            if (pendingPos < pending.size) {
                return pending[pendingPos++].toInt() and 0xFF
            }
            return input.read()
        }

        fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (pendingPos < pending.size) {
                val count = minOf(length, pending.size - pendingPos)
                System.arraycopy(pending, pendingPos, buffer, offset, count)
                pendingPos += count
                return count
            }
            return input.read(buffer, offset, length)
        }

        fun readLine(): String? {
            val out = ByteArrayOutputStream(128)
            while (true) {
                val b = read()
                if (b < 0) {
                    return if (out.size() == 0) null else String(out.toByteArray(), StandardCharsets.UTF_8)
                }
                if (b == '\n'.code) {
                    val bytes = out.toByteArray()
                    val len = if (bytes.isNotEmpty() && bytes[bytes.size - 1] == '\r'.code.toByte()) bytes.size - 1 else bytes.size
                    return String(bytes, 0, len, StandardCharsets.UTF_8)
                }
                out.write(b)
                if (out.size() > MAX_LINE_BYTES) throw IOException("Header line too long")
            }
        }

        /**
         * Copies the current part body into [out] until [marker] is reached. Consumes the marker
         * and the trailing CRLF or "--" sequence. Returns true when another part follows.
         */
        fun readPartBody(marker: ByteArray, out: OutputStream?): Boolean {
            var carry = ByteArray(0)
            val chunk = ByteArray(32 * 1024)
            while (true) {
                val read = read(chunk, 0, chunk.size)
                if (read < 0) throw IOException("Unexpected end of multipart body")
                val data =
                    if (carry.isEmpty()) {
                        chunk.copyOf(read)
                    } else {
                        ByteArray(carry.size + read).also {
                            System.arraycopy(carry, 0, it, 0, carry.size)
                            System.arraycopy(chunk, 0, it, carry.size, read)
                        }
                    }
                val index = indexOf(data, marker)
                if (index >= 0) {
                    out?.write(data, 0, index)
                    val after = index + marker.size
                    if (after < data.size) unread(data, after, data.size - after)
                    val first = read()
                    val second = read()
                    if (first == '-'.code && second == '-'.code) {
                        val maybeCr = read()
                        if (maybeCr == '\r'.code) read()
                        return false
                    }
                    if (first == '\r'.code && second == '\n'.code) return true
                    throw IOException("Malformed multipart boundary")
                } else {
                    val keep = minOf(marker.size - 1, data.size)
                    out?.write(data, 0, data.size - keep)
                    carry = data.copyOfRange(data.size - keep, data.size)
                }
            }
        }

        private fun indexOf(data: ByteArray, pattern: ByteArray): Int {
            if (pattern.isEmpty() || data.size < pattern.size) return -1
            val limit = data.size - pattern.size
            val first = pattern[0]
            var i = 0
            while (i <= limit) {
                if (data[i] == first) {
                    var matched = true
                    for (j in 1 until pattern.size) {
                        if (data[i + j] != pattern[j]) {
                            matched = false
                            break
                        }
                    }
                    if (matched) return i
                }
                i++
            }
            return -1
        }
    }

    companion object {
        const val DEFAULT_PORT = 8899
        private const val PORT_ATTEMPTS = 12
        private const val MAX_CLIENTS = 16
        private const val SOCKET_TIMEOUT_MS = 30_000
        private const val MAX_LINE_BYTES = 64 * 1024

        private const val FOLDER_SVG =
            "<svg width=\"20\" height=\"20\" viewBox=\"0 0 24 24\" fill=\"#6C63FF\"><path d=\"M10,4H4c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V8c0,-1.1 -0.9,-2 -2,-2h-8l-2,-2z\"/></svg>"
        private const val FILE_SVG =
            "<svg width=\"20\" height=\"20\" viewBox=\"0 0 24 24\" fill=\"#FF7A59\"><path d=\"M6,2c-1.1,0 -2,0.9 -2,2v16c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2V8l-6,-6H6zM13,9V3.5L18.5,9H13z\"/></svg>"
    }
}
