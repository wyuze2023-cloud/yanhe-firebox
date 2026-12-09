package app.yanhe.fireworks

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import app.yanhe.fireworks.content.FireworkProgram
import app.yanhe.fireworks.content.LaunchPosition
import app.yanhe.fireworks.content.ShotPalette
import app.yanhe.fireworks.data.ProgramStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ProgramStoreTest {
    @Test
    fun missingFileAndRoundTripPreserveEveryShotField() {
        val file = File.createTempFile("program-store-", ".json", context().cacheDir)
        file.delete()
        try {
            val store = ProgramStore(file)
            assertNull(store.read())
            val original = FireworkProgram.default()
            val edited = FireworkProgram(original.shots.mapIndexed { index, shot ->
                if (index == 1) shot.copy(seconds = 5, palette = ShotPalette.Gold, position = LaunchPosition.Right)
                else shot
            })
            store.write(edited)
            assertEquals(edited, ProgramStore(file).read())
        } finally {
            file.delete()
        }
    }

    @Test
    fun invalidAndFutureDataIsRejectedWithoutChangingIt() {
        val file = File.createTempFile("program-store-", ".json", context().cacheDir)
        try {
            val store = ProgramStore(file)
            store.write(FireworkProgram.default())
            val valid = file.readText()
            for (invalid in listOf("{", valid.replace("\"version\": 3", "\"version\": 99"),
                valid.replace("\"seconds\": 4", "\"seconds\": 2"))) {
                file.writeText(invalid)
                assertThrows(Exception::class.java) { store.read() }
                assertEquals(invalid, file.readText())
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun readsVersionOneAndStoresVariableShotCount() {
        val file = File.createTempFile("program-store-", ".json", context().cacheDir)
        try {
            val store = ProgramStore(file)
            val original = FireworkProgram.default()
            store.write(original)
            file.writeText(file.readText().replace("\"version\": 3", "\"version\": 1"))
            assertEquals(original, store.read())
            val extended = FireworkProgram(original.shots + original.shots.last().copy(id = 4, seconds = 11))
            assertEquals(listOf(1, 2, 3, 4), extended.shots.map { it.id })
            store.write(extended)
            assertEquals(14, extended.durationSeconds)
            assertEquals(extended, ProgramStore(file).read())
            val single = FireworkProgram(listOf(original.shots.last()))
            store.write(single)
            assertEquals(single, ProgramStore(file).read())
        } finally {
            file.delete()
        }
    }

    @Test
    fun failedWriteKeepsPreviousProgram() {
        val file = File.createTempFile("program-store-", ".json", context().cacheDir)
        try {
            val store = ProgramStore(file)
            val original = FireworkProgram.default()
            store.write(original)
            val invalid = FireworkProgram(original.shots.map { it.copy(id = 1) })
            assertThrows(IllegalArgumentException::class.java) { store.write(invalid) }
            assertEquals(original, store.read())
        } finally {
            file.delete()
        }
    }

    private fun context(): Context = ApplicationProvider.getApplicationContext()
}
