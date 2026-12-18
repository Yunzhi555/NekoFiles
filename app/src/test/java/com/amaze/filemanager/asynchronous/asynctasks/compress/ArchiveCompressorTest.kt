/*
 * Copyright (C) 2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */

package com.amaze.filemanager.asynchronous.asynctasks.compress

import com.amaze.filemanager.filesystem.compressed.ArchiveCompressionLevel
import com.amaze.filemanager.filesystem.compressed.ArchiveCompressionOptions
import com.amaze.filemanager.filesystem.compressed.ArchiveFormat
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.Random

class ArchiveCompressorTest {
    @get:Rule val tempFolder = TemporaryFolder()

    private fun sampleTree(): Pair<File, ByteArray> {
        val root = File(tempFolder.root, "payload")
        File(root, "nested").mkdirs()
        val top = File(root, "a.txt").apply { writeText("hello neko") }
        val nested = File(root, "nested/b.bin")
        val data = ByteArray(200_000).also { Random(7).nextBytes(it) }
        nested.writeBytes(data)
        File(root, "empty").mkdirs()
        return root to data
    }

    private fun noopListener() = object : ArchiveProgressListener {}

    @Test
    fun testPlainZipIsLegacyEligible() {
        assertTrue(ArchiveCompressor.usesLegacyZip(ArchiveCompressionOptions.DEFAULT))
        assertFalse(
            ArchiveCompressor.usesLegacyZip(
                ArchiveCompressionOptions(password = "secret"),
            ),
        )
        assertFalse(
            ArchiveCompressor.usesLegacyZip(
                ArchiveCompressionOptions(splitSizeBytes = 64 * 1024L),
            ),
        )
        assertFalse(
            ArchiveCompressor.usesLegacyZip(
                ArchiveCompressionOptions(level = ArchiveCompressionLevel.FAST),
            ),
        )
        assertFalse(
            ArchiveCompressor.usesLegacyZip(
                ArchiveCompressionOptions(format = ArchiveFormat.TAR_GZ),
            ),
        )
    }

    @Test
    fun testEncryptedZipCreatedAndExtractable() {
        val (root, data) = sampleTree()
        val target = File(tempFolder.root, "secret.zip")

        ArchiveCompressor.compress(
            listOf(root),
            target,
            ArchiveCompressionOptions(
                format = ArchiveFormat.ZIP,
                password = "neko-pass",
                level = ArchiveCompressionLevel.NORMAL,
            ),
            noopListener(),
        )

        val zip = ZipFile(target, "neko-pass".toCharArray())
        assertTrue(zip.isValidZipFile)
        assertTrue(zip.isEncrypted)
        val names = zip.fileHeaders.map { it.fileName }.sorted()
        assertEquals(listOf("payload/a.txt", "payload/nested/b.bin"), names)

        var wrongPasswordFailed = false
        try {
            ZipFile(target, "wrong".toCharArray()).extractAll(File(tempFolder.root, "wrong").path)
        } catch (e: ZipException) {
            wrongPasswordFailed = true
        }
        assertTrue(wrongPasswordFailed)

        val out = File(tempFolder.root, "extracted")
        zip.extractAll(out.path)
        assertEquals("hello neko", File(out, "payload/a.txt").readText())
        assertArrayEquals(data, File(out, "payload/nested/b.bin").readBytes())
    }

    @Test
    fun testSplitEncryptedZipVolumesAndCleanup() {
        val (root, data) = sampleTree()
        val target = File(tempFolder.root, "split.zip")

        ArchiveCompressor.compress(
            listOf(root),
            target,
            ArchiveCompressionOptions(
                format = ArchiveFormat.ZIP,
                password = "split-pass",
                splitSizeBytes = 64 * 1024L,
                level = ArchiveCompressionLevel.FAST,
            ),
            noopListener(),
        )

        assertTrue(target.exists())
        assertTrue(File(tempFolder.root, "split.z01").exists())
        val zip = ZipFile(target, "split-pass".toCharArray())
        assertTrue(zip.isSplitArchive)
        assertTrue(zip.isEncrypted)

        val out = File(tempFolder.root, "split-out")
        zip.extractAll(out.path)
        assertArrayEquals(data, File(out, "payload/nested/b.bin").readBytes())
        assertEquals("hello neko", File(out, "payload/a.txt").readText())

        ArchiveCompressor.deleteArchive(target)
        assertFalse(target.exists())
        assertFalse(File(tempFolder.root, "split.z01").exists())
        assertEquals(0, tempFolder.root.listFiles().orEmpty().count { it.name.startsWith("split.") })
    }

    @Test
    fun testCompressionCancellationStopsAndLeavesPartialFile() {
        val (root, _) = sampleTree()
        val target = File(tempFolder.root, "cancelled.zip")
        var written = 0L
        val listener =
            object : ArchiveProgressListener {
                override fun onBytesWritten(bytes: Long) {
                    written += bytes
                }

                override fun isCancelled(): Boolean = written >= 1024
            }
        var cancelled = false
        try {
            ArchiveCompressor.compress(
                listOf(root),
                target,
                ArchiveCompressionOptions(level = ArchiveCompressionLevel.FAST),
                listener,
            )
        } catch (e: ArchiveCancelledException) {
            cancelled = true
        }
        assertTrue(cancelled)
        ArchiveCompressor.deleteArchive(target)
        assertFalse(target.exists())
    }

    @Test
    fun testTarFamilyArchivesContainTree() {
        val (root, data) = sampleTree()
        val formats =
            listOf(
                ArchiveFormat.TAR,
                ArchiveFormat.TAR_GZ,
                ArchiveFormat.TAR_BZ2,
                ArchiveFormat.TAR_XZ,
            )
        for (format in formats) {
            val target = File(tempFolder.root, "out${format.extension}")
            ArchiveCompressor.compress(
                listOf(root),
                target,
                ArchiveCompressionOptions(format = format),
                noopListener(),
            )
            assertTrue("${format.name} missing", target.exists())
            val entries = readTarEntries(target, format)
            assertTrue("${format.name} missing dir", entries.containsKey("payload/"))
            assertTrue("${format.name} missing empty dir", entries.containsKey("payload/empty/"))
            assertEquals("hello neko", String(entries["payload/a.txt"]!!))
            assertArrayEquals(data, entries["payload/nested/b.bin"])
        }
    }

    private fun readTarEntries(target: File, format: ArchiveFormat): Map<String, ByteArray> {
        val raw: InputStream =
            when (format) {
                ArchiveFormat.TAR -> BufferedInputStream(FileInputStream(target))
                ArchiveFormat.TAR_GZ ->
                    GzipCompressorInputStream(BufferedInputStream(FileInputStream(target)))
                ArchiveFormat.TAR_BZ2 ->
                    BZip2CompressorInputStream(BufferedInputStream(FileInputStream(target)))
                ArchiveFormat.TAR_XZ ->
                    XZCompressorInputStream(BufferedInputStream(FileInputStream(target)))
                else -> error("not a tar format")
            }
        val result = LinkedHashMap<String, ByteArray>()
        TarArchiveInputStream(raw).use { tis ->
            var entry = tis.nextTarEntry
            while (entry != null) {
                result[entry.name] = if (entry.isDirectory) ByteArray(0) else tis.readBytes()
                entry = tis.nextTarEntry
            }
        }
        assertNotNull(target.name, result)
        return result
    }

    @Test
    fun testFastZipWithoutPasswordStillValid() {
        val (root, data) = sampleTree()
        val target = File(tempFolder.root, "fast.zip")
        ArchiveCompressor.compress(
            listOf(root),
            target,
            ArchiveCompressionOptions(level = ArchiveCompressionLevel.FAST),
            noopListener(),
        )
        val zip = ZipFile(target)
        assertTrue(zip.isValidZipFile)
        assertFalse(zip.isEncrypted)
        val out = File(tempFolder.root, "fast-out")
        zip.extractAll(out.path)
        assertArrayEquals(data, File(out, "payload/nested/b.bin").readBytes())
    }
}
