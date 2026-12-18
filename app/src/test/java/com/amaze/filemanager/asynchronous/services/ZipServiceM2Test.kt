/*
 * Copyright (C) 2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */

package com.amaze.filemanager.asynchronous.services

import android.content.Context
import android.content.Intent
import android.os.Build.VERSION_CODES.N
import android.os.Looper.getMainLooper
import androidx.test.core.app.ApplicationProvider
import com.amaze.filemanager.asynchronous.services.ZipService.Companion.KEY_COMPRESS_FILES
import com.amaze.filemanager.asynchronous.services.ZipService.Companion.KEY_COMPRESS_FORMAT
import com.amaze.filemanager.asynchronous.services.ZipService.Companion.KEY_COMPRESS_LEVEL
import com.amaze.filemanager.asynchronous.services.ZipService.Companion.KEY_COMPRESS_PASSWORD
import com.amaze.filemanager.asynchronous.services.ZipService.Companion.KEY_COMPRESS_PATH
import com.amaze.filemanager.asynchronous.services.ZipService.Companion.KEY_COMPRESS_SPLIT_BYTES
import com.amaze.filemanager.filesystem.HybridFileParcelable
import com.amaze.filemanager.filesystem.compressed.ArchiveFormat
import com.amaze.filemanager.shadows.ShadowMultiDex
import net.lingala.zip4j.ZipFile
import org.awaitility.Awaitility.await
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.io.File
import java.util.Random
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@LooperMode(LooperMode.Mode.PAUSED)
@Config(shadows = [ShadowMultiDex::class], sdk = [N])
class ZipServiceM2Test {
    @Test
    fun testServiceCreatesEncryptedSplitZip() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val workDir = File(context.cacheDir, "neko-zip-m2").apply {
            deleteRecursively()
            mkdirs()
        }
        val data = ByteArray(200_000).also { Random(11).nextBytes(it) }
        val source = File(workDir, "data.bin").apply { writeBytes(data) }
        val target = File(workDir, "enc.zip")

        val intent =
            Intent()
                .setClass(context, ZipService::class.java)
                .putParcelableArrayListExtra(
                    KEY_COMPRESS_FILES,
                    ArrayList(listOf(HybridFileParcelable(source.absolutePath))),
                )
                .putExtra(KEY_COMPRESS_PATH, target.absolutePath)
                .putExtra(KEY_COMPRESS_FORMAT, ArchiveFormat.ZIP.name)
                .putExtra(KEY_COMPRESS_PASSWORD, "abc123")
                .putExtra(KEY_COMPRESS_SPLIT_BYTES, 64 * 1024L)
                .putExtra(KEY_COMPRESS_LEVEL, "fast")

        Robolectric.buildService(ZipService::class.java, intent).bind().startCommand(0, 0)
        shadowOf(getMainLooper()).idle()

        await().atMost(20, TimeUnit.SECONDS).until {
            try {
                val zf = ZipFile(target, "abc123".toCharArray())
                target.exists() &&
                    File(workDir, "enc.z01").exists() &&
                    zf.isValidZipFile &&
                    zf.isSplitArchive &&
                    zf.fileHeaders.size == 1
            } catch (e: Throwable) {
                false
            }
        }

        val out = File(workDir, "out")
        ZipFile(target, "abc123".toCharArray()).extractAll(out.path)
        assertArrayEquals(data, File(out, "data.bin").readBytes())
        assertTrue(File(workDir, "enc.z01").exists())
    }
}
