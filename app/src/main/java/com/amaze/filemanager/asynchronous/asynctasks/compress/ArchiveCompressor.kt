/*
 * Copyright (C) 2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */

package com.amaze.filemanager.asynchronous.asynctasks.compress

import com.amaze.filemanager.filesystem.compressed.ArchiveCompressionLevel
import com.amaze.filemanager.filesystem.compressed.ArchiveCompressionOptions
import com.amaze.filemanager.filesystem.compressed.ArchiveFormat
import net.lingala.zip4j.io.outputstream.SplitOutputStream
import net.lingala.zip4j.io.outputstream.ZipOutputStream
import net.lingala.zip4j.model.Zip4jConfig
import net.lingala.zip4j.model.ZipModel
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionLevel
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.Date

/** Thrown when a compression task was cancelled by the user. */
class ArchiveCancelledException : IOException("Archive compression cancelled")

/** Progress callbacks used by [ArchiveCompressor]. */
interface ArchiveProgressListener {
    fun onFileStarted(file: File) {}

    /** Called after [bytes] uncompressed bytes were consumed for the current entry. */
    fun onBytesWritten(bytes: Long) {}

    fun isCancelled(): Boolean = false
}

/**
 * Creates archives in the formats supported by [ArchiveFormat].
 *
 * ZIP archives are written through zip4j's streaming API so they can be encrypted (AES-256),
 * split into numbered volumes, and still report byte-level progress and cancellation. TAR family
 * archives are written through Apache Commons Compress.
 */
object ArchiveCompressor {
    private const val BUFFER_SIZE = 32 * 1024

    /**
     * True when [options] describe a plain, non-split, standard-level ZIP that the legacy
     * `java.util.zip` writer in `ZipService` already handles (kept for metadata compatibility).
     */
    @JvmStatic
    fun usesLegacyZip(options: ArchiveCompressionOptions): Boolean =
        options.format == ArchiveFormat.ZIP &&
            !options.isEncrypted &&
            !options.isSplit &&
            options.level == ArchiveCompressionLevel.NORMAL

    @JvmStatic
    @Throws(IOException::class)
    fun compress(
        files: List<File>,
        target: File,
        options: ArchiveCompressionOptions,
        listener: ArchiveProgressListener,
    ) {
        target.parentFile?.mkdirs()
        when (options.format) {
            ArchiveFormat.ZIP -> compressZip(files, target, options, listener)
            else -> compressTar(files, target, options, listener)
        }
    }

    /** Deletes [target] and, for split ZIP archives, all sibling `.z01`, `.z02`... volumes. */
    @JvmStatic
    fun deleteArchive(target: File) {
        val parent = target.parentFile
        val name = target.name
        val base = if (name.endsWith(".zip", ignoreCase = true)) name.dropLast(4) else name
        target.delete()
        if (parent == null) return
        val pattern = Regex("^${Regex.escape(base)}\\.z\\d{2,}$", RegexOption.IGNORE_CASE)
        parent.listFiles()?.forEach { child ->
            if (child.isFile && pattern.matches(child.name)) child.delete()
        }
    }

    private fun compressZip(
        files: List<File>,
        target: File,
        options: ArchiveCompressionOptions,
        listener: ArchiveProgressListener,
    ) {
        val output =
            if (options.isSplit) {
                SplitOutputStream(target, options.splitSizeBytes)
            } else {
                SplitOutputStream(target)
            }
        val password = options.effectivePassword?.toCharArray()
        val zos =
            ZipOutputStream(
                output,
                password,
                Zip4jConfig(Charsets.UTF_8, BUFFER_SIZE, false),
                ZipModel(),
            )
        try {
            for (file in files) {
                addZipFile(file, file.name, options, zos, listener)
            }
        } finally {
            runCatching { zos.close() }
        }
    }

    private fun addZipFile(
        file: File,
        entryName: String,
        options: ArchiveCompressionOptions,
        zos: ZipOutputStream,
        listener: ArchiveProgressListener,
    ) {
        if (listener.isCancelled()) throw ArchiveCancelledException()
        if (file.isDirectory) {
            val children = file.listFiles() ?: return
            children.sortedBy { it.name }.forEach { child ->
                addZipFile(child, "$entryName/${child.name}", options, zos, listener)
            }
            return
        }
        listener.onFileStarted(file)
        val encrypted = options.isEncrypted
        val params =
            ZipParameters().apply {
                fileNameInZip = entryName.replace('\\', '/')
                compressionMethod = CompressionMethod.DEFLATE
                compressionLevel = options.level.toZip4jLevel()
                setLastModifiedFileTime(file.lastModified())
                setEncryptFiles(encrypted)
                if (encrypted) {
                    encryptionMethod = EncryptionMethod.AES
                    aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
                }
            }
        zos.putNextEntry(params)
        copyStream(file, listener) { buffer, len -> zos.write(buffer, 0, len) }
        zos.closeEntry()
    }

    private fun compressTar(
        files: List<File>,
        target: File,
        options: ArchiveCompressionOptions,
        listener: ArchiveProgressListener,
    ) {
        val fileOut = FileOutputStream(target)
        val baseOut: OutputStream = BufferedOutputStream(fileOut, BUFFER_SIZE)
        val compressedOut: OutputStream =
            when (options.format) {
                ArchiveFormat.TAR -> baseOut
                ArchiveFormat.TAR_GZ -> GzipCompressorOutputStream(baseOut)
                ArchiveFormat.TAR_BZ2 -> BZip2CompressorOutputStream(baseOut)
                ArchiveFormat.TAR_XZ -> XZCompressorOutputStream(baseOut)
                else -> baseOut
            }
        val tos = TarArchiveOutputStream(compressedOut, "UTF-8")
        tos.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
        tos.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
        try {
            for (file in files) {
                addTarFile(file, file.name, tos, listener)
            }
            tos.finish()
        } finally {
            runCatching { tos.close() }
        }
    }

    private fun addTarFile(
        file: File,
        entryName: String,
        tos: TarArchiveOutputStream,
        listener: ArchiveProgressListener,
    ) {
        if (listener.isCancelled()) throw ArchiveCancelledException()
        if (file.isDirectory) {
            val dirEntry =
                TarArchiveEntry("$entryName/").apply {
                    size = 0L
                    mode = TarArchiveEntry.DEFAULT_DIR_MODE
                    modTime = Date(file.lastModified())
                }
            tos.putArchiveEntry(dirEntry)
            tos.closeArchiveEntry()
            val children = file.listFiles() ?: return
            children.sortedBy { it.name }.forEach { child ->
                addTarFile(child, "$entryName/${child.name}", tos, listener)
            }
            return
        }
        listener.onFileStarted(file)
        val entry =
            TarArchiveEntry(file, entryName).apply {
                size = file.length()
                mode = TarArchiveEntry.DEFAULT_FILE_MODE
                modTime = Date(file.lastModified())
            }
        tos.putArchiveEntry(entry)
        copyStream(file, listener) { buffer, len -> tos.write(buffer, 0, len) }
        tos.closeArchiveEntry()
    }

    private inline fun copyStream(
        file: File,
        listener: ArchiveProgressListener,
        write: (ByteArray, Int) -> Unit,
    ) {
        val buffer = ByteArray(BUFFER_SIZE)
        BufferedInputStream(FileInputStream(file)).use { input ->
            while (true) {
                if (listener.isCancelled()) throw ArchiveCancelledException()
                val read = input.read(buffer)
                if (read <= 0) break
                write(buffer, read)
                listener.onBytesWritten(read.toLong())
            }
        }
    }

    private fun ArchiveCompressionLevel.toZip4jLevel(): CompressionLevel =
        when (this) {
            ArchiveCompressionLevel.FAST -> CompressionLevel.FAST
            ArchiveCompressionLevel.NORMAL -> CompressionLevel.NORMAL
            ArchiveCompressionLevel.MAXIMUM -> CompressionLevel.MAXIMUM
        }
}
