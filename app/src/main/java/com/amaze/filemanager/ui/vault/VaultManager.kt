/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.ui.vault

import android.content.Context
import android.util.Base64
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject

data class VaultItem(
    val id: String,
    val name: String,
    val size: Long,
    val addedAt: Long,
    val mime: String,
)

/**
 * Encrypted vault stored in app-private storage. Files are encrypted with AES-256-GCM using a key
 * derived from the user's vault password (PBKDF2). File names and metadata live in an index file
 * inside the same private directory.
 */
object VaultManager {
    private const val PREFS = "neko_vault"
    private const val KEY_SALT = "salt"
    private const val KEY_HASH = "hash"
    private const val DIR_NAME = "neko_vault"
    private const val INDEX_NAME = "index.json"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    private fun prefs(context: Context) =
        context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun vaultDir(context: Context) = File(context.filesDir, DIR_NAME).apply { mkdirs() }

    private fun itemsDir(context: Context) = File(vaultDir(context), "items").apply { mkdirs() }

    private fun indexFile(context: Context) = File(vaultDir(context), INDEX_NAME)

    fun hasVault(context: Context): Boolean = !prefs(context).getString(KEY_HASH, null).isNullOrEmpty()

    fun setupPassword(context: Context, password: String): Boolean {
        if (password.length < MIN_PASSWORD_LENGTH) return false
        val salt = VaultCrypto.newSalt()
        val hash = VaultCrypto.deriveKey(password.toCharArray(), salt)
        prefs(context)
            .edit()
            .putString(KEY_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
            .apply()
        return true
    }

    /** Returns the derived AES key when [password] matches, otherwise null. */
    fun unlock(context: Context, password: String): ByteArray? {
        val p = prefs(context)
        val saltRaw = p.getString(KEY_SALT, null) ?: return null
        val hashRaw = p.getString(KEY_HASH, null) ?: return null
        return try {
            val salt = Base64.decode(saltRaw, Base64.NO_WRAP)
            val expected = Base64.decode(hashRaw, Base64.NO_WRAP)
            val actual = VaultCrypto.deriveKey(password.toCharArray(), salt)
            if (MessageDigest.isEqual(expected, actual)) actual else null
        } catch (e: Exception) {
            null
        }
    }

    @Synchronized
    fun listItems(context: Context): List<VaultItem> {
        val file = indexFile(context)
        if (!file.isFile) return emptyList()
        val result = ArrayList<VaultItem>()
        try {
            val array = JSONArray(file.readText())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val name = obj.optString("name")
                if (id.isBlank() || name.isBlank()) continue
                if (!File(itemsDir(context), "$id.bin").isFile) continue
                result.add(
                    VaultItem(
                        id = id,
                        name = name,
                        size = obj.optLong("size", 0L),
                        addedAt = obj.optLong("addedAt", 0L),
                        mime = obj.optString("mime", "application/octet-stream"),
                    ),
                )
            }
        } catch (e: Exception) {
            // corrupted index: return what we can
        }
        return result.sortedByDescending { it.addedAt }
    }

    @Synchronized
    fun importItem(
        context: Context,
        key: ByteArray,
        displayName: String,
        mime: String,
        input: InputStream,
    ): VaultItem? {
        val safeName = displayName.substringAfterLast('/').ifBlank { "file" }
        val id = UUID.randomUUID().toString()
        val target = File(itemsDir(context), "$id.bin")
        val tmp = File(itemsDir(context), "$id.part")
        var total = 0L
        try {
            FileOutputStream(tmp).use { rawOut ->
                val iv = VaultCrypto.randomBytes(IV_BYTES)
                rawOut.write(iv)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(
                    Cipher.ENCRYPT_MODE,
                    SecretKeySpec(key, "AES"),
                    GCMParameterSpec(TAG_BITS, iv),
                )
                val cipherOut = CipherOutputStream(rawOut, cipher)
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    cipherOut.write(buffer, 0, n)
                    total += n
                }
                cipherOut.flush()
                cipherOut.close()
            }
            if (!tmp.renameTo(target)) {
                tmp.delete()
                return null
            }
            val item =
                VaultItem(
                    id = id,
                    name = safeName,
                    size = total,
                    addedAt = System.currentTimeMillis(),
                    mime = mime.ifBlank { "application/octet-stream" },
                )
            val items = listItems(context).toMutableList()
            items.add(item)
            writeIndex(context, items)
            return item
        } catch (e: Exception) {
            tmp.delete()
            target.delete()
            return null
        }
    }

    @Synchronized
    fun exportItem(context: Context, key: ByteArray, id: String, output: OutputStream): Boolean {
        val source = File(itemsDir(context), "$id.bin")
        if (!source.isFile) return false
        return try {
            FileInputStream(source).use { input ->
                val iv = ByteArray(IV_BYTES)
                var read = 0
                while (read < IV_BYTES) {
                    val n = input.read(iv, read, IV_BYTES - read)
                    if (n < 0) return false
                    read += n
                }
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    SecretKeySpec(key, "AES"),
                    GCMParameterSpec(TAG_BITS, iv),
                )
                CipherInputStream(input, cipher).use { cipherIn -> cipherIn.copyTo(output) }
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    @Synchronized
    fun deleteItem(context: Context, id: String) {
        File(itemsDir(context), "$id.bin").delete()
        val items = listItems(context).filterNot { it.id == id }
        writeIndex(context, items)
    }

    fun itemFile(context: Context, id: String): File = File(itemsDir(context), "$id.bin")

    private fun writeIndex(context: Context, items: List<VaultItem>) {
        val array = JSONArray()
        for (item in items) {
            array.put(
                JSONObject()
                    .put("id", item.id)
                    .put("name", item.name)
                    .put("size", item.size)
                    .put("addedAt", item.addedAt)
                    .put("mime", item.mime),
            )
        }
        try {
            indexFile(context).writeText(array.toString())
        } catch (e: Exception) {
            // ignore write failure
        }
    }

    const val MIN_PASSWORD_LENGTH = 4
}
