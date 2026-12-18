package com.amaze.filemanager.ui.cleanup

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24])
class CleanupAdvisorTest {
    private fun tempRoot(): File = File.createTempFile("neko_cleanup_", "").let {
        it.delete()
        it.mkdirs()
        it
    }

    @Test
    fun suggestsJunkDuplicatesInstallersAndEmptyFolders() {
        val root = tempRoot()
        try {
            File(root, "photo.jpg").writeBytes(ByteArray(4096) { 7 })
            File(root, "backup").mkdirs()
            File(root, "backup/photo_copy.jpg").writeBytes(ByteArray(4096) { 7 })
            File(root, "empty.log").writeText("")
            File(root, "notes.tmp").writeText("temp")
            File(root, "cache").mkdirs()
            File(root, "cache/blob.bin").writeBytes(ByteArray(2048) { 1 })
            File(root, "app.apk").writeBytes(ByteArray(3000) { 2 })
            File(root, "empty_dir").mkdirs()

            val groups = CleanupAdvisor.scan(root)
            val byKind = groups.associateBy { it.kind }

            val junk = byKind[CleanupKind.JUNK_FILES]!!
            assertEquals(2, junk.files.size)
            assertTrue(junk.files.any { it.name == "notes.tmp" })
            assertTrue(junk.files.any { it.name == "empty.log" })

            val junkDirs = byKind[CleanupKind.JUNK_FOLDERS]!!
            assertEquals(1, junkDirs.files.size)
            assertEquals(2048L, junkDirs.totalBytes)

            val duplicates = byKind[CleanupKind.DUPLICATE_COPIES]!!
            assertEquals(1, duplicates.files.size)
            assertEquals("photo_copy.jpg", duplicates.files[0].name)
            assertEquals(4096L, duplicates.totalBytes)

            val installers = byKind[CleanupKind.INSTALLERS]!!
            assertEquals(1, installers.files.size)
            assertEquals(3000L, installers.totalBytes)

            val empties = byKind[CleanupKind.EMPTY_FOLDERS]!!
            assertEquals(1, empties.files.size)
            assertEquals("empty_dir", empties.files[0].name)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun differentContentWithSameSizeIsNotDuplicate() {
        val root = tempRoot()
        try {
            File(root, "a.bin").writeBytes(ByteArray(4096) { 1 })
            File(root, "b.bin").writeBytes(ByteArray(4096) { 2 })
            val groups = CleanupAdvisor.scan(root)
            assertTrue(groups.none { it.kind == CleanupKind.DUPLICATE_COPIES })
        } finally {
            root.deleteRecursively()
        }
    }
}
