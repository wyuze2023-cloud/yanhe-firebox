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
    private val parts = zip.toList().chunked(128).map { it.toByteArray() }
    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }
    private val archive = ModelArchive(zip.size.toLong(), 128, parts.map(::hash), data.size.toLong(), hash(data))

    @Test fun resumesAfterCompletePartsAndReplacesOnlyVerifiedModel() {
        val file = temp.newFile()
        file.writeBytes(zip.copyOf(185))
        val fetched = mutableListOf<Int>()
        archive.prepare(file, false, {}, {}) { i, consume ->
            fetched.add(i)
            consume(parts[i].inputStream())
        }
        assertEquals((1 until parts.size).toList(), fetched)
        val target = temp.newFile()
        target.writeText("old")
        archive.extract(file, target, {}, {})
        assertArrayEquals(data, target.readBytes())
    }

    @Test fun corruptLocalZipNeverFetchesOrModifiesSource() {
        val file = temp.newFile()
        val bad = zip.copyOf().apply { this[1] = 0 }
        file.writeBytes(bad)
        assertThrows(IllegalArgumentException::class.java) {
            archive.prepare(file, true, {}, {}) { _, _ -> fail() }
        }
        assertArrayEquals(bad, file.readBytes())
    }

    @Test fun corruptDownloadIsRejectedAndRetryRestartsAtBadPart() {
        val file = temp.newFile()
        assertThrows(IllegalStateException::class.java) {
            archive.prepare(file, false, {}, {}) { i, consume ->
                consume(if (i == 1) ByteArray(128).inputStream() else parts[i].inputStream())
            }
        }
        archive.prepare(file, false, {}, {}) { i, consume ->
            assertTrue(i >= 1)
            consume(parts[i].inputStream())
        }
        assertArrayEquals(zip, file.readBytes())
    }

    @Test fun wrongDigestOrCancellationPreservesOriginal() {
        val file = temp.newFile().apply { writeBytes(zip) }
        val target = temp.newFile().apply { writeText("old") }
        val bad = ModelArchive(zip.size.toLong(), 128, parts.map(::hash), data.size.toLong(), hash(zip))
        assertThrows(IllegalStateException::class.java) { bad.extract(file, target, {}, {}) }
        assertThrows(InterruptedException::class.java) { archive.extract(file, target, { throw InterruptedException() }, {}) }
        assertEquals("old", target.readText())
        assertFalse(File(target.path + ".tmp").exists())
    }

    @Test fun actualReleaseZipRoundTrip() {
        val root = System.getenv("YANHE_GGUF_REPLAY")
        assumeTrue(root != null)
        val file = File(root, "yanhe-r3.zip")
        assumeTrue(file.isFile)
        val hashes = File("src/main/assets/director/parts.txt").readLines().map { it.substringBefore(' ') }
        val actual = ModelArchive(R3Package.zipSize, R3Package.chunkSize, hashes, R3Package.modelSize, R3Package.modelHash)
        actual.prepare(file, true, {}, {}) { _, _ -> fail() }
        val target = temp.newFile()
        actual.extract(file, target, {}, {})
        assertEquals(R3Package.modelSize, target.length())
    }
}
