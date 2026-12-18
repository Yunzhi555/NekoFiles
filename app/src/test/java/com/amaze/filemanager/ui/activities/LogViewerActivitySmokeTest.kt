package com.amaze.filemanager.ui.activities

import androidx.test.core.app.ActivityScenario
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24])
class LogViewerActivitySmokeTest {
    @Test
    fun logViewerLaunches() {
        ActivityScenario.launch(LogViewerActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.findViewById<android.view.View>(com.amaze.filemanager.R.id.logRecycler)
            }
        }
    }

    @Test
    fun privilegedAccessLaunches() {
        ActivityScenario.launch(PrivilegedAccessActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.findViewById<android.view.View>(com.amaze.filemanager.R.id.privileged_root)
            }
        }
    }

    @Test
    fun imageViewerInflates() {
        val temp = java.io.File.createTempFile("neko_viewer_", ".png")
        try {
            val intent =
                android.content.Intent(
                    androidx.test.core.app.ApplicationProvider.getApplicationContext(),
                    ImageViewerActivity::class.java,
                ).putExtra("nekofiles_image_path", temp.absolutePath)
            ActivityScenario.launch<ImageViewerActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    activity.findViewById<android.view.View>(com.amaze.filemanager.R.id.image_viewer_root)
                }
            }
        } finally {
            temp.delete()
        }
    }

    @Test
    fun aboutLaunches() {
        ActivityScenario.launch(AboutActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.findViewById<android.view.View>(com.amaze.filemanager.R.id.about_scroll)
            }
        }
    }
}
