package app.yanhe.fireworks

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import app.yanhe.fireworks.content.FireworkProgram
import app.yanhe.fireworks.content.LaunchPosition
import app.yanhe.fireworks.content.ShotPalette
import app.yanhe.fireworks.content.ProgramLibrary
import app.yanhe.fireworks.content.SavedProgram
import app.yanhe.fireworks.content.FireworkProgramState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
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
    fun libraryRoundTripAndLegacyMigrationPreserveAllPrograms() {
        val file = File.createTempFile("program-library-", ".json", context().cacheDir)
        try {
            val store = ProgramStore(file)
            val original = FireworkProgram.default()
            store.write(original)
            val legacy = file.readText().replace("\"durationSeconds\": 13", "\"durationSeconds\": 12")
            for (version in 1..3) {
                file.writeText(legacy.replace("\"version\": 3", "\"version\": $version"))
                assertEquals(original, store.readLibrary()!!.active.program)
            }
            val migrated = store.readLibrary()!!
            assertEquals(original, migrated.active.program)
            val second = SavedProgram("second", "星河入室", FireworkProgram.showcase())
            val library = ProgramLibrary(migrated.programs + second, second.id)
            store.writeLibrary(library)
            assertEquals(library, ProgramStore(file).readLibrary())
            assertEquals(second.program, store.read())
            val previous = file.readText()
            assertThrows(IllegalArgumentException::class.java) {
                store.writeLibrary(library.copy(activeId = "missing"))
            }
            assertEquals(previous, file.readText())
            assertThrows(IllegalArgumentException::class.java) {
                store.writeLibrary(library.copy(programs = listOf(second, second)))
            }
            file.writeText(previous.replace("\"activeId\": \"second\"", "\"activeId\": \"missing\""))
            assertThrows(IllegalArgumentException::class.java) { store.readLibrary() }
        } finally {
            file.delete()
        }
    }

    @Test
    fun rapidEditsAndSwitchingPersistTogetherAndRestoreAfterRecreation() = runBlocking {
        val file = File.createTempFile("program-library-state-", ".json", context().cacheDir)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        try {
            val store = ProgramStore(file)
            store.write(FireworkProgram.default())
            val state = FireworkProgramState()
            withContext(Dispatchers.Main) { state.initialize(store, scope) }
            withTimeout(5000) { while (!state.ready) delay(10) }
            val expected = withContext(Dispatchers.Main) {
                val originalId = state.library.activeId
                state.createProgram(copyCurrent = true)
                state.renameProgram("多节烟花之夜")
                state.addShot()
                state.switchProgram(originalId)
                state.edit { it.copy(palette = ShotPalette.Blue) }
                state.library
            }
            withTimeout(5000) {
                while (withContext(Dispatchers.IO) { store.readLibrary() } != expected) delay(10)
            }
            val recreated = FireworkProgramState()
            withContext(Dispatchers.Main) { recreated.initialize(ProgramStore(file), scope) }
            withTimeout(5000) { while (!recreated.ready) delay(10) }
            assertEquals(expected, recreated.library)
            assertEquals(4, recreated.library.programs[1].program.shots.size)
        } finally {
            scope.cancel()
            file.delete()
        }
    }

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
                valid.replace("\"seconds\": 5", "\"seconds\": 2"))) {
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
            file.writeText(file.readText().replace("\"version\": 3", "\"version\": 1")
                .replace("\"durationSeconds\": 13", "\"durationSeconds\": 12"))
            assertEquals(original, store.read())
            val extended = FireworkProgram(original.shots + original.shots.last().copy(id = 4, seconds = 12))
            assertEquals(listOf(1, 2, 3, 4), extended.shots.map { it.id })
            store.write(extended)
            assertEquals(16, extended.durationSeconds)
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
