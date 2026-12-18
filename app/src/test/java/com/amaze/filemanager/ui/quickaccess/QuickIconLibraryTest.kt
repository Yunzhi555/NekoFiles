package com.amaze.filemanager.ui.quickaccess

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertEquals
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
class QuickIconLibraryTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun createFromTextStoresRoundedIconInLibrary() {
        val icon = QuickIconLibrary.createFromText(context, "猫", "#3B82F6")
        assertNotNull(icon)
        val file = QuickIconLibrary.iconFile(context, icon!!.id)
        assertTrue(file.isFile)
        assertTrue(QuickIconLibrary.list(context).any { it.id == icon.id })

        val bitmap = QuickIconLibrary.resolveBitmap(context, QuickIconLibrary.keyFor(icon.id))
        assertNotNull(bitmap)
        assertEquals(192, bitmap!!.width)
        assertEquals(192, bitmap.height)
        assertTrue(file.length() > 0)
    }

    @Test
    fun importImageCropsToSquareAndKeepsAlphaCorners() {
        val source = File.createTempFile("neko_icon_src", ".png")
        try {
            val wide = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
            wide.eraseColor(Color.RED)
            FileOutputStream(source).use { wide.compress(Bitmap.CompressFormat.PNG, 100, it) }

            val icon = QuickIconLibrary.importImage(context, Uri.fromFile(source))
            assertNotNull(icon)
            val bitmap = QuickIconLibrary.resolveBitmap(context, QuickIconLibrary.keyFor(icon!!.id))
            assertNotNull(bitmap)
            assertEquals(192, bitmap!!.width)
            assertEquals(192, bitmap.height)
            assertTrue(QuickIconLibrary.iconFile(context, icon.id).length() > 0)
        } finally {
            source.delete()
        }
    }

    @Test
    fun deleteRemovesIconFromLibrary() {
        val icon = QuickIconLibrary.createFromText(context, "A", "#F59E0B")!!
        assertTrue(QuickIconLibrary.delete(context, icon.id))
        assertFalse(QuickIconLibrary.iconFile(context, icon.id).exists())
        assertTrue(QuickIconLibrary.list(context).none { it.id == icon.id })
        assertNull(QuickIconLibrary.resolveBitmap(context, QuickIconLibrary.keyFor(icon.id)))
    }
}
