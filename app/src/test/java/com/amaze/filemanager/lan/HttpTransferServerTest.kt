package com.amaze.filemanager.lan

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

class HttpTransferServerTest {
    @get:Rule val tempFolder = TemporaryFolder()

    private lateinit var root: File
    private lateinit var server: HttpTransferServer
    private var port: Int = 0

    @Before
    fun setUp() {
        root = tempFolder.newFolder("share")
        File(root, "hello.txt").writeText("hello world", StandardCharsets.UTF_8)
        val sub = File(root, "sub").apply { mkdirs() }
        File(sub, "note.md").writeText("# Note", StandardCharsets.UTF_8)
        tempFolder.newFile("secret.txt").writeText("outside", StandardCharsets.UTF_8)
        server = HttpTransferServer(root, preferredPort = 0)
        assertTrue(server.start())
        port = server.port
        assertTrue(port > 0)
    }

    @After
    fun tearDown() {
        server.stop()
    }

    private fun url(path: String) = URL("http://127.0.0.1:$port$path")

    private fun get(path: String, headers: Map<String, String> = emptyMap()): Pair<Int, ByteArray> {
        val connection = url(path).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 5000
        connection.readTimeout = 5000
        headers.forEach { (key, value) -> connection.setRequestProperty(key, value) }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
        connection.disconnect()
        return code to bytes
    }

    @Test
    fun listingShowsFilesFoldersAndUploadForm() {
        val (code, bytes) = get("/")
        assertEquals(200, code)
        val body = String(bytes, StandardCharsets.UTF_8)
        assertTrue(body.contains("hello.txt"))
        assertTrue(body.contains("sub"))
        assertTrue(body.contains("enctype=\"multipart/form-data\""))
        assertTrue(body.contains("/download?path=hello.txt"))
        assertTrue(body.contains("/?dir=sub"))

        val (subCode, subBytes) = get("/?dir=sub")
        assertEquals(200, subCode)
        val subBody = String(subBytes, StandardCharsets.UTF_8)
        assertTrue(subBody.contains("note.md"))
        assertTrue(subBody.contains("Up one level"))
    }

    @Test
    fun downloadReturnsFileAndSupportsRanges() {
        val (code, bytes) = get("/download?path=hello.txt")
        assertEquals(200, code)
        assertEquals("hello world", String(bytes, StandardCharsets.UTF_8))

        val connection = url("/download?path=hello.txt").openConnection() as HttpURLConnection
        connection.setRequestProperty("Range", "bytes=0-4")
        val rangeCode = connection.responseCode
        val rangeBytes = connection.inputStream.use { it.readBytes() }
        assertEquals(206, rangeCode)
        assertEquals("hello", String(rangeBytes, StandardCharsets.UTF_8))
        connection.disconnect()

        val (missingCode, _) = get("/download?path=missing.txt")
        assertEquals(404, missingCode)
    }

    @Test
    fun rejectsPathTraversal() {
        val (code1, _) = get("/download?path=../secret.txt")
        assertEquals(404, code1)
        val (code2, _) = get("/download?path=%2e%2e%2fsecret.txt")
        assertEquals(404, code2)
        val (code3, _) = get("/?dir=..")
        assertEquals(404, code3)
        assertTrue(server.resolveRelative("../secret.txt") == null)
        assertNotNull(server.resolveRelative("sub"))
    }

    private fun multipartBody(
        boundary: String,
        filename: String,
        content: ByteArray,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        fun write(text: String) = out.write(text.toByteArray(StandardCharsets.UTF_8))
        write("--$boundary\r\n")
        write("Content-Disposition: form-data; name=\"file\"; filename=\"$filename\"\r\n")
        write("Content-Type: application/octet-stream\r\n\r\n")
        out.write(content)
        write("\r\n--$boundary--\r\n")
        return out.toByteArray()
    }

    private fun upload(dir: String, boundary: String, body: ByteArray): HttpURLConnection {
        val connection = url("/upload?dir=$dir").openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 5000
        connection.readTimeout = 5000
        connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        connection.setFixedLengthStreamingMode(body.size)
        connection.outputStream.use { it.write(body) }
        return connection
    }

    @Test
    fun uploadSavesUtf8FilenameAndBinaryContent() {
        val boundary = "----NekoBoundary7MA4YWxkTrZu0gW"
        val content = ByteArray(512) { (it * 31 % 256).toByte() } + "\r\nfake--data".toByteArray()
        val body = multipartBody(boundary, "测试 文件.bin", content)
        val connection = upload("sub", boundary, body)
        val code = connection.responseCode
        val location = connection.getHeaderField("Location")
        connection.disconnect()
        assertEquals(303, code)
        assertTrue(location!!.contains("dir=sub"))
        assertTrue(location.contains("uploaded=1"))

        val saved = File(root, "sub/测试 文件.bin")
        assertTrue(saved.exists())
        assertTrue(content.contentEquals(saved.readBytes()))
    }

    @Test
    fun uploadSanitizesTraversalAndAvoidsOverwrite() {
        val boundary = "----NekoBoundarySecond"
        val first = multipartBody(boundary, "../../evil.txt", "first".toByteArray())
        val c1 = upload("", boundary, first)
        assertEquals(303, c1.responseCode)
        c1.disconnect()
        val saved = File(root, "evil.txt")
        assertTrue(saved.exists())
        assertFalse(File(root.parentFile, "evil.txt").exists())

        val second = multipartBody(boundary, "evil.txt", "second".toByteArray())
        val c2 = upload("", boundary, second)
        assertEquals(303, c2.responseCode)
        c2.disconnect()
        val duplicate = File(root, "evil (1).txt")
        assertTrue(duplicate.exists())
        assertEquals("first", saved.readText())
        assertEquals("second", duplicate.readText())
    }

    @Test
    fun stopClosesServer() {
        server.stop()
        assertFalse(server.isRunning)
        var refused = false
        for (attempt in 0 until 10) {
            try {
                java.net.Socket().use { socket ->
                    socket.connect(java.net.InetSocketAddress("127.0.0.1", port), 300)
                }
            } catch (_: IOException) {
                refused = true
                break
            }
            Thread.sleep(30)
        }
        assertTrue(refused)
    }
}
