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
    fun delayedFramesDispatchEveryDueShotOnceInOrder() {
        val clock = ProgramClock(FireworkProgram.default())
        val launches = mutableListOf<ProgramShot>()

        clock.advance(0.5f) { launches.add(it) }
        assertTrue(launches.isEmpty())
        clock.advance(4f) { launches.add(it) }
        assertEquals(listOf(1, 4), launches.map { it.seconds })
        clock.advance(3.5f) { launches.add(it) }
        assertEquals(listOf(1, 4, 8), launches.map { it.seconds })
        assertFalse(clock.finished)
        repeat(2) { clock.advance(6f) { launches.add(it) } }
        assertEquals(listOf(1, 2, 3), launches.map { it.id })
        assertEquals(12.0, clock.seconds, 0.0)
        assertTrue(clock.finished)
    }

    @Test
    fun editingAValidShotDoesNotChangeAPreviousPlaybackSnapshot() {
        val state = FireworkProgramState()
        val previous = ProgramClock(state.program)
        state.selected = 1
        assertFalse(state.program.canSchedule(1, 3))
        assertFalse(state.program.canSchedule(1, 6))

        state.edit { it.copy(seconds = 5, palette = ShotPalette.Gold, position = LaunchPosition.Right) }
        val edited = ProgramClock(state.program)
        assertEquals(listOf(1, 4, 8), previous.shots.map { it.seconds })
        assertEquals(listOf(1, 5, 8), edited.shots.map { it.seconds })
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
        assertEquals(listOf(1, 4, 8, 11), state.program.shots.map { it.seconds })
        assertEquals(14, state.program.durationSeconds)
        assertEquals(3, previous.shots.size)
        val clock = ProgramClock(state.program)
        val launches = mutableListOf<ProgramShot>()
        clock.advance(14f) { launches.add(it) }
        assertEquals(listOf(1, 4, 8, 11), launches.map { it.seconds })
        assertTrue(clock.finished)
        state.removeSelected()
        assertEquals(12, state.program.durationSeconds)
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
