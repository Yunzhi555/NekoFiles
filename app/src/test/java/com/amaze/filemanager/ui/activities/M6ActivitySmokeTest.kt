package com.amaze.filemanager.ui.activities

import android.content.Intent
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.amaze.filemanager.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24])
class M6ActivitySmokeTest {
    @Test
    fun vaultShowsSetupStateOnFirstLaunch() {
        ActivityScenario.launch(VaultActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val auth = activity.findViewById<View>(R.id.vaultAuthContainer)
                val content = activity.findViewById<View>(R.id.vaultContentContainer)
                val confirm = activity.findViewById<View>(R.id.vaultConfirmInput)
                assertEquals(View.VISIBLE, auth.visibility)
                assertEquals(View.GONE, content.visibility)
                assertEquals(View.VISIBLE, confirm.visibility)
                assertNotNull(activity.findViewById<View>(R.id.vaultAuthButton))
            }
        }
    }

    @Test
    fun cleanupAdvisorInflates() {
        val temp = java.io.File.createTempFile("neko_cleanup_root_", "").let {
            it.delete()
            it.mkdirs()
            it
        }
        java.io.File(temp, "junk.tmp").writeText("x")
        try {
            val intent =
                Intent(
                    ApplicationProvider.getApplicationContext(),
                    CleanupAdvisorActivity::class.java,
                ).putExtra(CleanupAdvisorActivity.EXTRA_ROOT, temp.absolutePath)
            ActivityScenario.launch<CleanupAdvisorActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    assertNotNull(activity.findViewById<View>(R.id.cleanupList))
                    assertNotNull(activity.findViewById<View>(R.id.cleanupExecuteButton))
                    assertNotNull(activity.findViewById<View>(R.id.cleanupSummary))
                }
            }
        } finally {
            temp.deleteRecursively()
        }
    }
}
