package app.yanhe.fireworks

import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.yanhe.fireworks.platform.LaunchActivity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExampleInstrumentedTest {
    @Test
    fun launchesPlanarWindowActivity() {
        ActivityScenario.launch(LaunchActivity::class.java).use { scenario ->
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
            scenario.onActivity { activity ->
                assertEquals(InstrumentationRegistry.getInstrumentation().targetContext.packageName, activity.packageName)
            }
        }
    }
}
