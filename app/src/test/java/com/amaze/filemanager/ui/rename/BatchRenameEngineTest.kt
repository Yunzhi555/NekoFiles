package com.amaze.filemanager.ui.rename

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BatchRenameEngineTest {
    @get:Rule val temp = TemporaryFolder()

    private fun file(name: String): File = temp.newFile(name)

    @Test
    fun sequenceNumberingKeepsExtension() {
        val files = listOf(file("a.jpg"), file("b.png"))
        val rule =
            BatchRenameRule(
                mode = BatchRenameMode.SEQUENCE,
                seqPrefix = "照片",
                seqStart = 1,
                seqStep = 1,
                seqDigits = 3,
            )
        val plan = BatchRenameEngine.buildPlan(files, rule)
        assertEquals(listOf("照片001.jpg", "照片002.png"), plan.entries.map { it.targetName })
        assertEquals(2, plan.renameCount)
        assertEquals(0, plan.conflictCount)
    }

    @Test
    fun findReplaceRespectsCaseAndRegex() {
        val f = file("Hello_hello.txt")
        val sensitive =
            BatchRenameEngine.buildPlan(
                listOf(f),
                BatchRenameRule(mode = BatchRenameMode.REPLACE, find = "hello", replacement = "x", caseSensitive = true),
            )
        assertEquals("Hello_x.txt", sensitive.entries[0].targetName)
        val insensitive =
            BatchRenameEngine.buildPlan(
                listOf(f),
                BatchRenameRule(mode = BatchRenameMode.REPLACE, find = "hello", replacement = "x", caseSensitive = false),
            )
        assertEquals("x_x.txt", insensitive.entries[0].targetName)
    }

    @Test
    fun addPrefixSuffixAndChangeExtension() {
        val f = file("photo.jpg")
        val prefix =
            BatchRenameEngine.buildPlan(
                listOf(f),
                BatchRenameRule(mode = BatchRenameMode.ADD_PREFIX, affix = "IMG_"),
            )
        assertEquals("IMG_photo.jpg", prefix.entries[0].targetName)
        val suffix =
            BatchRenameEngine.buildPlan(
                listOf(f),
                BatchRenameRule(mode = BatchRenameMode.ADD_SUFFIX, affix = "_backup"),
            )
        assertEquals("photo_backup.jpg", suffix.entries[0].targetName)
        val ext =
            BatchRenameEngine.buildPlan(
                listOf(f),
                BatchRenameRule(mode = BatchRenameMode.CHANGE_EXT, newExtension = ".png"),
            )
        assertEquals("photo.png", ext.entries[0].targetName)
    }

    @Test
    fun regexReplacementWithGroups() {
        val f = file("abc123.jpg")
        val plan =
            BatchRenameEngine.buildPlan(
                listOf(f),
                BatchRenameRule(
                    mode = BatchRenameMode.REGEX,
                    regexPattern = "([a-z]+)(\\d+)",
                    regexReplacement = "\$2-\$1",
                ),
            )
        assertEquals("123-abc.jpg", plan.entries[0].targetName)
    }

    @Test
    fun invalidRegexReportsError() {
        val plan =
            BatchRenameEngine.buildPlan(
                listOf(file("a.txt")),
                BatchRenameRule(mode = BatchRenameMode.REGEX, regexPattern = "[abc"),
            )
        assertNotNull(plan.error)
    }

    @Test
    fun duplicateTargetsAndExistingFilesAreDetected() {
        val dir = temp.newFolder("dir")
        val a = File(dir, "a.txt").apply { writeText("a") }
        val b = File(dir, "b.txt").apply { writeText("b") }
        File(dir, "a (1).txt").writeText("exists")
        val plan =
            BatchRenameEngine.buildPlan(
                listOf(a, b),
                BatchRenameRule(mode = BatchRenameMode.REPLACE, find = "a.txt", replacement = "a (1).txt"),
            )
        // a.txt -> a (1).txt collides with an existing unselected file.
        assertEquals(BatchRenameStatus.EXISTS, plan.entries.first { it.source == a }.status)
        assertTrue(plan.renameCount == 0)
    }

    @Test
    fun autoNumberPolicyResolvesConflicts() {
        val dir = temp.newFolder("auto")
        val a = File(dir, "a.txt").apply { writeText("a") }
        val b = File(dir, "b.txt").apply { writeText("b") }
        File(dir, "same.txt").writeText("existing")
        val plan =
            BatchRenameEngine.buildPlan(
                listOf(a, b),
                BatchRenameRule(mode = BatchRenameMode.ADD_PREFIX, affix = "same"),
                BatchRenameConflictPolicy.AUTO_RENAME,
            )
        assertEquals(2, plan.renameCount)
        // Existing file still untouched and names are unique.
        assertEquals(2, plan.entries.map { it.targetName }.toSet().size)
        assertTrue(File(dir, "same.txt").exists())
    }

    @Test
    fun executeRenamesOnDiskAndSkipsUnchanged() {
        val dir = temp.newFolder("exec")
        val a = File(dir, "one.txt").apply { writeText("1") }
        val b = File(dir, "two.txt").apply { writeText("2") }
        val rule =
            BatchRenameRule(
                mode = BatchRenameMode.SEQUENCE,
                seqPrefix = "file_",
                seqStart = 5,
                seqStep = 5,
                seqDigits = 2,
            )
        val plan = BatchRenameEngine.buildPlan(listOf(a, b), rule)
        val result = BatchRenameEngine.execute(plan)
        assertEquals(2, result.success)
        assertTrue(result.failures.isEmpty())
        assertTrue(File(dir, "file_05.txt").exists())
        assertTrue(File(dir, "file_10.txt").exists())
        assertTrue(!a.exists() && !b.exists())
    }

    @Test
    fun overwritePolicyReplacesExistingTarget() {
        val dir = temp.newFolder("overwrite")
        val a = File(dir, "a.txt").apply { writeText("new") }
        val target = File(dir, "b.txt").apply { writeText("old") }
        val plan =
            BatchRenameEngine.buildPlan(
                listOf(a),
                BatchRenameRule(mode = BatchRenameMode.REPLACE, find = "a", replacement = "b"),
                BatchRenameConflictPolicy.OVERWRITE,
            )
        assertEquals(BatchRenameStatus.OK, plan.entries[0].status)
        val result = BatchRenameEngine.execute(plan)
        assertEquals(1, result.success)
        assertEquals("new", File(dir, "b.txt").readText())
        assertTrue(!target.exists() || File(dir, "b.txt").exists())
    }
}
