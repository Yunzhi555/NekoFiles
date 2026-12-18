/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.filesystem.install

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24])
class ApkBundleInspectorTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun createBundle(name: String): File {
        val file = File(context.cacheDir, name)
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(
                """{"package_name":"com.example.demo","version_name":"1.2.3","version_code":7,"app_name":"Demo"}"""
                    .toByteArray(),
            )
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("com.example.demo.apk"))
            zip.write(byteArrayOf(1, 2, 3, 4))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("split_config.arm64_v8a.apk"))
            zip.write(byteArrayOf(5, 6, 7))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("resources/icon.png"))
            zip.write(byteArrayOf(8))
            zip.closeEntry()
        }
        return file
    }

    @Test
    fun parsesEntriesAndMetadataFromBundle() {
        val info = ApkBundleInspector.inspect(context, createBundle("demo.xapk"))
        assertNull(info.error)
        assertTrue(info.isBundle)
        assertEquals(listOf("com.example.demo.apk", "split_config.arm64_v8a.apk"), info.apkEntries)
        assertEquals("com.example.demo.apk", info.baseEntry)
        assertEquals(1, info.splitCount)
        assertEquals("com.example.demo", info.packageName)
        assertEquals("Demo", info.label)
        assertNotNull(info.extractedBaseApk)
        assertTrue(info.extractedBaseApk!!.exists())
    }

    @Test
    fun reportsMissingApkInsideArchive() {
        val file = File(context.cacheDir, "empty.apks")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("readme.txt"))
            zip.write("no apk".toByteArray())
            zip.closeEntry()
        }
        val info = ApkBundleInspector.inspect(context, file)
        assertNotNull(info.error)
        assertEquals(0, info.apkEntries.size)
    }

    @Test
    fun classifiesDangerousPermissionsIntoGroups() {
        val perms =
            listOf(
                "android.permission.CAMERA",
                "android.permission.READ_CONTACTS",
                "android.permission.INTERNET",
            )
        assertTrue(ApkPermissionCatalog.isDangerous("android.permission.CAMERA"))
        assertEquals(3, ApkPermissionCatalog.groupPermissions(perms).size)
        val groups = ApkPermissionCatalog.groupPermissions(perms)
        assertEquals(1, groups.last().second.size)
        assertEquals("android.permission.INTERNET", groups.last().second[0])
    }
}
