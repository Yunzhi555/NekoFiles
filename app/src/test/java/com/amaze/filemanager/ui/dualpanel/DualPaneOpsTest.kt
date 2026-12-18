package com.amaze.filemanager.ui.dualpanel

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DualPaneOpsTest {
    private fun tempDir(): File = File.createTempFile("neko_dual_", "").let {
        it.delete()
        it.mkdirs()
        it
    }

    @Test
    fun uniqueTargetAppendsCounter() {
        val dir = tempDir()
        try {
            File(dir, "a.txt").writeText("1")
            assertEquals("a (1).txt", DualPaneOps.uniqueTarget(dir, "a.txt").name)
            File(dir, "a (1).txt").writeText("2")
            assertEquals("a (2).txt", DualPaneOps.uniqueTarget(dir, "a.txt").name)
            assertEquals("b.txt", DualPaneOps.uniqueTarget(dir, "b.txt").name)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun copyIntoCopiesFolderRecursively() {
        val src = tempDir()
        val dest = tempDir()
        try {
            val folder = File(src, "photos")
            folder.mkdirs()
            File(folder, "one.jpg").writeText("one")
            File(folder, "sub").mkdirs()
            File(folder, "sub/two.jpg").writeText("two")

            val target = DualPaneOps.copyInto(folder, dest)
            assertNotNull(target)
            assertEquals("photos", target!!.name)
            assertTrue(File(dest, "photos/one.jpg").exists())
            assertTrue(File(dest, "photos/sub/two.jpg").exists())
            assertTrue(folder.exists())
        } finally {
            src.deleteRecursively()
            dest.deleteRecursively()
        }
    }

    @Test
    fun moveIntoMovesAndDeletesSource() {
        val src = tempDir()
        val dest = tempDir()
        try {
            val file = File(src, "note.txt").apply { writeText("hello") }
            val target = DualPaneOps.moveInto(file, dest)
            assertNotNull(target)
            assertTrue(File(dest, "note.txt").exists())
            assertFalse(file.exists())
            assertEquals("hello", File(dest, "note.txt").readText())
        } finally {
            src.deleteRecursively()
            dest.deleteRecursively()
        }
    }

    @Test
    fun folderCannotBeCopiedIntoItself() {
        val src = tempDir()
        try {
            val folder = File(src, "parent").apply { mkdirs() }
            val inner = File(folder, "child").apply { mkdirs() }
            assertNull(DualPaneOps.copyInto(folder, inner))
            assertNull(DualPaneOps.moveInto(folder, inner))
            assertTrue(DualPaneOps.isInside(inner, folder))
            assertFalse(DualPaneOps.isInside(File(src, "other"), folder))
        } finally {
            src.deleteRecursively()
        }
    }

    @Test
    fun deleteRecursiveRemovesTree() {
        val dir = tempDir()
        try {
            val folder = File(dir, "tree").apply { mkdirs() }
            File(folder, "x.txt").writeText("x")
            File(folder, "nested").mkdirs()
            assertTrue(DualPaneOps.deleteRecursive(folder))
            assertFalse(folder.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
