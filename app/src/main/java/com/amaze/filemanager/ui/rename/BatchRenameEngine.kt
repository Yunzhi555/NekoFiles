/*
 * Copyright (C) 2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */

package com.amaze.filemanager.ui.rename

import com.amaze.filemanager.filesystem.privileged.PrivilegedAccessManager
import java.io.File
import java.util.Locale
import java.util.UUID

enum class BatchRenameMode {
    SEQUENCE,
    REPLACE,
    ADD_PREFIX,
    ADD_SUFFIX,
    CHANGE_EXT,
    REGEX,
}

/** Complete rule description for a batch rename operation. */
data class BatchRenameRule(
    val mode: BatchRenameMode = BatchRenameMode.SEQUENCE,
    // Sequential numbering
    val seqPrefix: String = "",
    val seqStart: Long = 1L,
    val seqStep: Long = 1L,
    val seqDigits: Int = 3,
    val seqKeepExtension: Boolean = true,
    // Find & replace / affixes
    val find: String = "",
    val replacement: String = "",
    val caseSensitive: Boolean = false,
    val affix: String = "",
    // Extension
    val newExtension: String = "",
    // Regex
    val regexPattern: String = "",
    val regexReplacement: String = "",
)

enum class BatchRenameStatus {
    OK,
    UNCHANGED,
    INVALID,
    DUPLICATE,
    EXISTS,
}

enum class BatchRenameConflictPolicy {
    SKIP,
    AUTO_RENAME,
    OVERWRITE,
}

data class BatchRenameEntry(
    val source: File,
    val targetName: String,
    val status: BatchRenameStatus,
)

data class BatchRenamePlan(
    val entries: List<BatchRenameEntry>,
    val renameCount: Int,
    val conflictCount: Int,
    val error: String? = null,
) {
    val executableEntries: List<BatchRenameEntry>
        get() =
            entries.filter {
                it.status == BatchRenameStatus.OK && it.targetName != it.source.name
            }
}

data class BatchRenameResult(
    val success: Int,
    val failures: List<String>,
)

/**
 * Pure rule + plan + execution engine shared by the file browser, search results, storage analyzer
 * and recent files pages. The plan can be built repeatedly for live preview without touching disk.
 */
object BatchRenameEngine {
    fun splitName(name: String, isDirectory: Boolean): Pair<String, String> {
        if (isDirectory) return name to ""
        val dot = name.lastIndexOf('.')
        return if (dot > 0 && dot < name.length - 1) {
            name.substring(0, dot) to name.substring(dot)
        } else {
            name to ""
        }
    }

    fun computeNewName(file: File, rule: BatchRenameRule, index: Int): String {
        val isDir = file.isDirectory
        val name = file.name
        val (base, ext) = splitName(name, isDir)
        return when (rule.mode) {
            BatchRenameMode.SEQUENCE -> {
                val number = rule.seqStart + rule.seqStep * index.toLong()
                val digits = rule.seqDigits.coerceIn(1, 12)
                val formatted = String.format(Locale.US, "%0${digits}d", number)
                val suffix = if (!isDir && rule.seqKeepExtension) ext else ""
                rule.seqPrefix + formatted + suffix
            }
            BatchRenameMode.REPLACE -> {
                if (rule.find.isEmpty()) name
                else if (rule.caseSensitive) {
                    name.replace(rule.find, rule.replacement)
                } else {
                    Regex(Regex.escape(rule.find), RegexOption.IGNORE_CASE)
                        .replace(name, Regex.escapeReplacement(rule.replacement))
                }
            }
            BatchRenameMode.ADD_PREFIX -> rule.affix + name
            BatchRenameMode.ADD_SUFFIX -> base + rule.affix + ext
            BatchRenameMode.CHANGE_EXT -> {
                if (isDir) {
                    name
                } else {
                    val normalized = rule.newExtension.trim().trimStart('.')
                    if (normalized.isEmpty()) base else "$base.$normalized"
                }
            }
            BatchRenameMode.REGEX -> {
                if (rule.regexPattern.isEmpty()) name
                else {
                    val options =
                        if (rule.caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
                    Regex(rule.regexPattern, options).replace(name, rule.regexReplacement)
                }
            }
        }
    }

    fun buildPlan(
        files: List<File>,
        rule: BatchRenameRule,
        policy: BatchRenameConflictPolicy = BatchRenameConflictPolicy.SKIP,
    ): BatchRenamePlan {
        val sources = files.distinctBy { it.absolutePath }
        if (rule.mode == BatchRenameMode.REGEX && rule.regexPattern.isNotEmpty()) {
            try {
                Regex(rule.regexPattern)
            } catch (e: Exception) {
                return BatchRenamePlan(
                    entries = emptyList(),
                    renameCount = 0,
                    conflictCount = 0,
                    error = e.message ?: "Invalid regex",
                )
            }
        }

        val working = ArrayList<MutableEntry>(sources.size)
        sources.forEachIndexed { index, file ->
            val newName =
                try {
                    computeNewName(file, rule, index)
                } catch (e: Exception) {
                    file.name
                }
            working.add(MutableEntry(file, newName, validate(file, newName)))
        }

        // Duplicate target names inside the same parent folder.
        val targetGroups = HashMap<String, MutableList<MutableEntry>>()
        for (entry in working) {
            if (entry.status != BatchRenameStatus.OK) continue
            val key = parentKey(entry.source) + "\u0000" + entry.targetName.lowercase(Locale.ROOT)
            targetGroups.getOrPut(key) { ArrayList() }.add(entry)
        }
        for (group in targetGroups.values) {
            if (group.size > 1) {
                for (i in 1 until group.size) group[i].status = BatchRenameStatus.DUPLICATE
            }
        }

        // Detect targets that already exist on disk. A target that is the source of another item
        // in this same batch is fine because that item will be moved away (handled in two phases).
        val changingSourcePaths =
            working
                .filter { it.status == BatchRenameStatus.OK && it.targetName != it.source.name }
                .map { it.source.absolutePath }
                .toHashSet()
        for (entry in working) {
            if (entry.status != BatchRenameStatus.OK) continue
            if (entry.targetName == entry.source.name) {
                entry.status = BatchRenameStatus.UNCHANGED
                continue
            }
            val target = File(entry.source.parentFile, entry.targetName)
            if (target.exists() && target.absolutePath !in changingSourcePaths) {
                entry.status = BatchRenameStatus.EXISTS
            }
        }

        when (policy) {
            BatchRenameConflictPolicy.OVERWRITE -> {
                for (entry in working) {
                    if (entry.status == BatchRenameStatus.EXISTS) entry.status = BatchRenameStatus.OK
                }
            }
            BatchRenameConflictPolicy.AUTO_RENAME -> {
                val assigned =
                    working
                        .filter { it.status == BatchRenameStatus.OK }
                        .map { parentKey(it.source) + "\u0000" + it.targetName.lowercase(Locale.ROOT) }
                        .toMutableSet()
                val sourceNamesByParent: MutableMap<String, MutableSet<String>> =
                    sources.groupBy { parentKey(it) }.mapValues { entry ->
                        entry.value.map { it.name.lowercase(Locale.ROOT) }.toMutableSet()
                    }.toMutableMap()
                for (entry in working) {
                    val resolvable =
                        entry.status == BatchRenameStatus.DUPLICATE ||
                            entry.status == BatchRenameStatus.EXISTS
                    if (!resolvable) continue
                    val parent = entry.source.parentFile
                    val pKey = parentKey(entry.source)
                    val names = sourceNamesByParent.getOrPut(pKey) { HashSet<String>() }
                    val (base, ext) = splitName(entry.targetName, entry.source.isDirectory)
                    var candidate = entry.targetName
                    var n = 1
                    while (true) {
                        val key = pKey + "\u0000" + candidate.lowercase(Locale.ROOT)
                        val conflictsWithSource =
                            names.contains(candidate.lowercase(Locale.ROOT)) &&
                                candidate != entry.source.name
                        val onDisk = parent != null && File(parent, candidate).exists()
                        if (key !in assigned && !conflictsWithSource && !onDisk) break
                        candidate = "$base ($n)$ext"
                        n++
                        if (n > 10000) break
                    }
                    entry.targetName = candidate
                    entry.status = BatchRenameStatus.OK
                    assigned.add(pKey + "\u0000" + candidate.lowercase(Locale.ROOT))
                    names.add(candidate.lowercase(Locale.ROOT))
                }
            }
            BatchRenameConflictPolicy.SKIP -> {
                // Conflicts stay marked and are skipped during execution.
            }
        }

        val entries =
            working.map { BatchRenameEntry(it.source, it.targetName, it.status) }
        val renameCount =
            entries.count {
                it.status == BatchRenameStatus.OK && it.targetName != it.source.name
            }
        val conflictCount =
            entries.count {
                it.status == BatchRenameStatus.DUPLICATE ||
                    it.status == BatchRenameStatus.EXISTS ||
                    it.status == BatchRenameStatus.INVALID
            }
        return BatchRenamePlan(entries, renameCount, conflictCount)
    }

    private fun validate(file: File, newName: String): BatchRenameStatus {
        if (newName.isEmpty() || newName == "." || newName == "..") {
            return BatchRenameStatus.INVALID
        }
        if (newName.contains('/') || newName.contains('\u0000')) {
            return BatchRenameStatus.INVALID
        }
        for (ch in newName) {
            if (ch.code < 0x20) return BatchRenameStatus.INVALID
        }
        return if (newName == file.name) BatchRenameStatus.UNCHANGED else BatchRenameStatus.OK
    }

    private fun parentKey(file: File): String = file.parentFile?.absolutePath ?: ""

    private class MutableEntry(
        val source: File,
        var targetName: String,
        var status: BatchRenameStatus,
    )

    /** Executes the plan synchronously. Call from a background thread. */
    fun execute(plan: BatchRenamePlan): BatchRenameResult {
        val entries = plan.executableEntries
        if (entries.isEmpty()) return BatchRenameResult(0, emptyList())

        val sourcePaths = entries.map { it.source.absolutePath }.toHashSet()
        val targetPaths = entries.map { targetPath(it).absolutePath }.toHashSet()
        val tempDirSuffix = UUID.randomUUID().toString().take(8)

        // Items whose source is the target of another item must be moved aside first so that
        // swaps/renames within the same folder never clobber each other.
        val staged = HashMap<BatchRenameEntry, File>()
        var success = 0
        val failures = ArrayList<String>()

        // Prepare overwrite targets that are not part of this batch.
        for (entry in entries) {
            val target = targetPath(entry)
            if (target.exists() && target.absolutePath !in sourcePaths) {
                deleteRecursive(target)
            }
        }

        for (entry in entries) {
            val src = entry.source
            if (src.absolutePath in targetPaths) {
                val temp = File(src.parentFile, ".__neko_tmp_${tempDirSuffix}_${staged.size}")
                if (!renameOnDisk(src, temp)) {
                    failures.add(src.name)
                    continue
                }
                staged[entry] = temp
            } else {
                staged[entry] = src
            }
        }

        for (entry in entries) {
            val current = staged[entry] ?: continue
            val target = targetPath(entry)
            if (target.exists() && target.absolutePath !in sourcePaths && target != current) {
                deleteRecursive(target)
            }
            if (renameOnDisk(current, target)) {
                success++
            } else {
                failures.add(entry.source.name)
                // Best effort rollback for staged items that could not reach their target.
                if (current != entry.source && current.exists()) {
                    renameOnDisk(current, entry.source)
                }
            }
        }
        return BatchRenameResult(success, failures)
    }

    private fun targetPath(entry: BatchRenameEntry): File =
        File(entry.source.parentFile, entry.targetName)

    private fun renameOnDisk(source: File, target: File): Boolean {
        if (source.absolutePath == target.absolutePath) return true
        return try {
            if (source.renameTo(target)) return true
            if (PrivilegedAccessManager.shouldUsePrivileged(source.path)) {
                return PrivilegedAccessManager.rename(source.path, target.absolutePath)
            }
            false
        } catch (e: Exception) {
            false
        }
    }

    private fun deleteRecursive(file: File) {
        try {
            if (file.isDirectory) {
                file.listFiles()?.forEach { deleteRecursive(it) }
            }
            file.delete()
        } catch (_: Exception) {
            // ignore
        }
    }
}
