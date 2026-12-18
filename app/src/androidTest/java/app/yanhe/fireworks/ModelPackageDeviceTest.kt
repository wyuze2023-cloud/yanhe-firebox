package app.yanhe.fireworks

import androidx.test.platform.app.InstrumentationRegistry
import app.yanhe.fireworks.content.R3Package
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class ModelPackageDeviceTest {
    @Test fun extractBundledModelOnAndroid() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue("yanhe-r3.zip" in app.assets.list("director").orEmpty())
        val dir = File(app.cacheDir, "offline-model-test").apply { mkdirs() }
        val installed = File(dir, R3Package.fileName)
        require(!installed.exists())
        try {
            R3Package.install(dir, app.assets) {}
            assertEquals(R3Package.modelSize, installed.length())
            assertFalse(File(dir, "yanhe-r3.zip").exists())
        } finally {
            installed.delete()
        }
        Unit
    }
}
