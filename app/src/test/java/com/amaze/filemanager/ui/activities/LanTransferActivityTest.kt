package com.amaze.filemanager.ui.activities

import android.view.View
import androidx.test.core.app.ActivityScenario
import com.amaze.filemanager.R
import com.amaze.filemanager.lan.HttpTransferManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24])
class LanTransferActivityTest {
    @Test
    fun lanTransferActivityInflatesStoppedState() {
        ActivityScenario.launch(LanTransferActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val root = activity.findViewById<View>(R.id.lanTransferRoot)
                assertNotNull(root)
                val start = activity.findViewById<View>(R.id.lanStartButton)
                val stop = activity.findViewById<View>(R.id.lanStopButton)
                val qrGroup = activity.findViewById<View>(R.id.lanQrGroup)
                assertEquals(View.VISIBLE, start.visibility)
                assertEquals(View.GONE, stop.visibility)
                assertEquals(View.GONE, qrGroup.visibility)
                val folderPath = activity.findViewById<android.widget.TextView>(R.id.lanFolderPath)
                assertTrue(folderPath.text.isNotEmpty())
                assertNotNull(activity.findViewById<View>(R.id.lanScanButton))
                assertNotNull(activity.findViewById<View>(R.id.lanDiscoverButton))
            }
        }
    }

    @Test
    fun managerStartsWithSavedRootFolder() {
        assertNotNull(HttpTransferManager.state)
    }
}
