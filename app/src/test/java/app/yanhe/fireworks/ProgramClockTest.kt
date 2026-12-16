package app.yanhe.fireworks

import app.yanhe.fireworks.content.FireworkProgram
import app.yanhe.fireworks.content.FireworkProgramState
import app.yanhe.fireworks.content.BurstShape
import app.yanhe.fireworks.content.LaunchPosition
import app.yanhe.fireworks.content.ProgramClock
import app.yanhe.fireworks.content.ProgramShot
import app.yanhe.fireworks.content.ShotPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgramClockTest {
    @Test
    fun programsSwitchIndependentlyAndPlaybackKeepsItsSnapshot() {
        val state = FireworkProgramState()
        val originalId = state.library.activeId
        val playback = ProgramClock(state.program)
        state.createProgram(copyCurrent = true)
        val copiedId = state.library.activeId
        state.renameProgram("锦冠之夜")
        state.edit { it.copy(shape = BurstShape.Willow) }
        assertEquals(2, state.library.programs.size)
        assertEquals(BurstShape.Willow, state.program.shots.first().shape)
        state.switchProgram(originalId)
        assertEquals(BurstShape.Sphere, state.program.shots.first().shape)
        assertEquals(BurstShape.Sphere, playback.shots.first().shape)
        state.switchProgram(copiedId)
        assertEquals("锦冠之夜", state.library.active.name)
        assertEquals(BurstShape.Willow, state.program.shots.first().shape)
    }

    @Test
    fun generatedProgramsAreAddedAndLastProgramCannotBeDeleted() {
        val state = FireworkProgramState()
        val original = state.library.active
        state.replaceWithGenerated(FireworkProgram.showcase(), "云阶初明")
        assertEquals(2, state.library.programs.size)
        assertEquals(original, state.library.programs.first())
        assertEquals("云阶初明", state.library.active.name)
        state.deleteProgram(state.library.activeId)
        assertEquals(original.id, state.library.activeId)
        state.deleteProgram(original.id)
        assertEquals(1, state.library.programs.size)
        state.switchProgram("missing")
        state.renameProgram("   ")
        assertEquals(original, state.library.active)
    }

    @Test
    fun switchingResetsShotSelectionAndCopyEditsDoNotChangeSource() {
        val state = FireworkProgramState()
        val originalId = state.library.activeId
        state.createProgram()
        state.addShot()
        state.renameProgram("x".repeat(50))
        assertEquals(40, state.library.active.name.length)
        assertEquals(3, state.selected)
        state.switchProgram(originalId)
        assertEquals(0, state.selected)
        assertEquals(3, state.program.shots.size)
    }

    @Test
    fun delayedFramesDispatchEveryDueShotOnceInOrder() {
        val clock = ProgramClock(FireworkProgram.default())
        val launches = mutableListOf<ProgramShot>()

        clock.advance(0.5f) { launches.add(it) }
        assertTrue(launches.isEmpty())
        clock.advance(5f) { launches.add(it) }
        assertEquals(listOf(1, 5), launches.map { it.seconds })
        clock.advance(3.5f) { launches.add(it) }
        assertEquals(listOf(1, 5, 9), launches.map { it.seconds })
        assertFalse(clock.finished)
        repeat(2) { clock.advance(6f) { launches.add(it) } }
        assertEquals(listOf(1, 2, 3), launches.map { it.id })
        assertEquals(13.0, clock.seconds, 0.0)
        assertTrue(clock.finished)
    }

    @Test
    fun editingAValidShotDoesNotChangeAPreviousPlaybackSnapshot() {
        val state = FireworkProgramState()
        val previous = ProgramClock(state.program)
        state.selected = 1
        assertFalse(state.program.canSchedule(1, 3))
        assertFalse(state.program.canSchedule(1, 7))

        state.edit { it.copy(seconds = 6, palette = ShotPalette.Gold, position = LaunchPosition.Right) }
        val edited = ProgramClock(state.program)
        assertEquals(listOf(1, 5, 9), previous.shots.map { it.seconds })
        assertEquals(listOf(1, 6, 9), edited.shots.map { it.seconds })
        assertEquals(ShotPalette.Blue, previous.shots[1].palette)
        assertEquals(ShotPalette.Gold, edited.shots[1].palette)
        assertEquals(LaunchPosition.Right, edited.shots[1].position)
        assertEquals(previous.shots[1].seed, edited.shots[1].seed)
    }

    @Test
    fun addingAndRemovingShotsUpdatesDurationAndPreservesSnapshot() {
        val state = FireworkProgramState()
        val previous = ProgramClock(state.program)
        state.addShot()
        assertEquals(listOf(1, 5, 9, 12), state.program.shots.map { it.seconds })
        assertEquals(16, state.program.durationSeconds)
        assertEquals(3, previous.shots.size)
        val clock = ProgramClock(state.program)
        val launches = mutableListOf<ProgramShot>()
        clock.advance(16f) { launches.add(it) }
        assertEquals(listOf(1, 5, 9, 12), launches.map { it.seconds })
        assertTrue(clock.finished)
        state.removeSelected()
        assertEquals(13, state.program.durationSeconds)
        repeat(3) { state.removeSelected() }
        assertEquals(1, state.program.shots.size)
        assertEquals(0, state.selected)
    }

    @Test
    fun volumetricPreviewFollowsTheEditedProgramSelection() {
        val state = FireworkProgramState()
        val fallback = state.program.shots.first().copy(id = 0, seconds = 0)
        assertEquals(fallback, state.volumePreviewShot(fallback))

        state.editorOpen = true
        state.selected = 1
        assertEquals(state.program.shots[1], state.volumePreviewShot(fallback))

        state.edit { it.copy(shape = BurstShape.Heart, position = LaunchPosition.Right) }
        assertEquals(state.program.shots[1], state.volumePreviewShot(fallback))
        assertEquals(BurstShape.Heart, state.volumePreviewShot(fallback).shape)
        assertEquals(LaunchPosition.Right, state.volumePreviewShot(fallback).position)

        state.editorOpen = false
        assertEquals(fallback, state.volumePreviewShot(fallback))
    }
}
