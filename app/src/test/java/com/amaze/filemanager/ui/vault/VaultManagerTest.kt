package com.amaze.filemanager.ui.vault

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24])
class VaultManagerTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun passwordSetupAndUnlock() {
        val password = "neko-1234"
        assertTrue(VaultManager.setupPassword(context, password))
        assertTrue(VaultManager.hasVault(context))
        assertNotNull(VaultManager.unlock(context, password))
        assertNull(VaultManager.unlock(context, "wrong-pass"))
        assertFalse(VaultManager.setupPassword(context, "12"))
    }

    @Test
    fun importListExportDeleteRoundTrip() {
        val password = "roundtrip-88"
        VaultManager.setupPassword(context, password)
        val key = VaultManager.unlock(context, password)!!
        val content = "Hello Neko Vault 保险箱".toByteArray(Charsets.UTF_8)
        val item =
            VaultManager.importItem(
                context,
                key,
                "secret.txt",
                "text/plain",
                ByteArrayInputStream(content),
            )
        assertNotNull(item)
        assertTrue(VaultManager.listItems(context).any { it.id == item!!.id && it.name == "secret.txt" })

        val out = ByteArrayOutputStream()
        assertTrue(VaultManager.exportItem(context, key, item!!.id, out))
        assertArrayEquals(content, out.toByteArray())

        // Encrypted blob on disk must not contain the plaintext.
        val raw = VaultManager.itemFile(context, item.id).readBytes()
        assertFalse(String(raw, Charsets.ISO_8859_1).contains("Neko Vault"))

        VaultManager.deleteItem(context, item.id)
        assertTrue(VaultManager.listItems(context).none { it.id == item.id })
    }

    @Test
    fun streamCryptoRoundTripAndWrongKeyFails() {
        val key = VaultCrypto.deriveKey("pw".toCharArray(), VaultCrypto.newSalt(), 2_000)
        val plain = ByteArray(200_000) { (it % 251).toByte() }
        val encrypted = VaultCrypto.encrypt(key, plain)
        assertArrayEquals(plain, VaultCrypto.decrypt(key, encrypted))
        val wrong = VaultCrypto.deriveKey("other".toCharArray(), VaultCrypto.newSalt(), 2_000)
        var failed = false
        try {
            VaultCrypto.decrypt(wrong, encrypted)
        } catch (e: Exception) {
            failed = true
        }
        assertTrue(failed)
    }
}
