package app.yanhe.fireworks

import androidx.test.platform.app.InstrumentationRegistry
import app.yanhe.fireworks.content.R3Package
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class ModelPackageDeviceTest {
    @Test fun extractReleaseFromLocalArchiveOnAndroid() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(requireNotNull(app.getExternalFilesDir(null)), "rc4-archive-test")
        val source = File(dir, "yanhe-r3.zip")
        assumeTrue(source.exists())
        val hashes = app.assets.open("director/parts.txt").bufferedReader().readLines().map { it.substringBefore(' ') }
        val installed = File(dir, R3Package.fileName)
        require(!installed.exists())
        try {
            R3Package.install(dir, hashes) {}
            assertEquals(R3Package.modelSize, installed.length())
            assertEquals(R3Package.zipSize, source.length())
        } finally {
            installed.delete()
        }
        Unit
    }
}
