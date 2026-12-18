package com.amaze.filemanager.ui.activities

import android.view.View
import androidx.test.core.app.ActivityScenario
import com.amaze.filemanager.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24])
class DualPaneActivityTest {
    @Test
    fun narrowLayoutShowsOnePaneWithSwitcher() {
        ActivityScenario.launch(DualPaneActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertNotNull(activity.findViewById<View>(R.id.dualPaneRoot))
                val switcher = activity.findViewById<View>(R.id.paneSwitcher)
                val paneA = activity.findViewById<View>(R.id.paneA)
                val paneB = activity.findViewById<View>(R.id.paneB)
                assertEquals(View.VISIBLE, switcher.visibility)
                assertEquals(View.VISIBLE, paneA.visibility)
                assertEquals(View.GONE, paneB.visibility)

                activity.findViewById<View>(R.id.paneTabB).performClick()
                assertEquals(View.GONE, paneA.visibility)
                assertEquals(View.VISIBLE, paneB.visibility)
            }
        }
    }

    @Test
    @Config(sdk = [24], qualifiers = "w720dp-h1024dp")
    fun wideLayoutShowsBothPanesSideBySide() {
        ActivityScenario.launch(DualPaneActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val switcher = activity.findViewById<View>(R.id.paneSwitcher)
                val paneA = activity.findViewById<View>(R.id.paneA)
                val paneB = activity.findViewById<View>(R.id.paneB)
                assertEquals(View.GONE, switcher.visibility)
                assertEquals(View.VISIBLE, paneA.visibility)
                assertEquals(View.VISIBLE, paneB.visibility)
            }
        }
    }
}
