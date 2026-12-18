package app.yanhe.fireworks

import app.yanhe.fireworks.content.ModelArchive
import app.yanhe.fireworks.content.R3Package
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelArchiveTest {
    @get:Rule val temp = TemporaryFolder()
    private val data = ByteArray(4096) { (it * 37).toByte() }
    private val zip = ByteArrayOutputStream().apply {
        ZipOutputStream(this).use {
            it.putNextEntry(ZipEntry(R3Package.fileName))
            it.write(data)
            it.closeEntry()
        }
    }.toByteArray()
    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }
    private val archive = ModelArchive(data.size.toLong(), hash(data))

    @Test fun nonSeekableStreamReplacesOnlyVerifiedModel() {
        val target = temp.newFile().apply { writeText("old") }
        val progress = mutableListOf<String>()
        archive.extract(zip.inputStream(), target, {}, {
            assertEquals("old", target.readText())
            progress.add(it)
        })
        assertTrue(progress.last().endsWith("100%"))
        assertArrayEquals(data, target.readBytes())
    }

    @Test fun truncatedOrOversizedInputLeavesNoPartialModel() {
        val target = temp.newFile().apply { writeText("old") }
        assertThrows(java.io.IOException::class.java) {
            archive.extract(zip.copyOf(zip.size / 2).inputStream(), target, {}, {})
        }
        assertThrows(IllegalArgumentException::class.java) {
            ModelArchive(64, hash(data)).extract(zip.inputStream(), target, {}, {})
        }
        assertEquals("old", target.readText())
        assertFalse(File(target.path + ".tmp").exists())
    }

    @Test fun unexpectedEntryNameRejected() {
        val changed = zip.clone().also { it[30] = 'z'.code.toByte() }
        val target = temp.newFile()
        assertThrows(IllegalArgumentException::class.java) {
            archive.extract(changed.inputStream(), target, {}, {})
        }
        assertEquals(0L, target.length())
    }

    @Test fun wrongDigestOrCancellationPreservesOriginal() {
        val target = temp.newFile().apply { writeText("old") }
        val bad = ModelArchive(data.size.toLong(), hash(zip))
        assertThrows(IllegalStateException::class.java) { bad.extract(zip.inputStream(), target, {}, {}) }
        var written = false
        assertThrows(InterruptedException::class.java) {
            archive.extract(zip.inputStream(), target, { if (written) throw InterruptedException() }, { written = true })
        }
        assertEquals("old", target.readText())
        assertFalse(File(target.path + ".tmp").exists())
    }

    @Test fun actualReleaseZipRoundTrip() {
        val root = System.getenv("YANHE_GGUF_REPLAY")
        assumeTrue(root != null)
        val file = File(root, "yanhe-r3.zip")
        assumeTrue(file.isFile)
        val target = temp.newFile()
        ModelArchive(R3Package.modelSize, R3Package.modelHash).extract(file.inputStream(), target, {}, {})
        assertEquals(R3Package.modelSize, target.length())
    }
}
