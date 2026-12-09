package app.yanhe.fireworks

import app.yanhe.fireworks.content.BurstShape
import app.yanhe.fireworks.content.FireworkPreviewState
import app.yanhe.fireworks.content.FireworkProgram
import app.yanhe.fireworks.content.LaunchPosition
import app.yanhe.fireworks.content.MaxProgramShots
import app.yanhe.fireworks.content.ProgramClock
import app.yanhe.fireworks.content.ProgramShot
import app.yanhe.fireworks.content.ShotPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShowcaseProgramTest {
    @Test
    fun showcaseCoversShapesColorsAndPositionsWithValidSpacing() {
        val program = FireworkProgram.showcase()
        assertEquals(MaxProgramShots, program.shots.size)
        assertEquals(program.shots.size, program.shots.map { it.id }.distinct().size)
        assertEquals(BurstShape.entries.toSet(), program.shots.map { it.shape }.toSet())
        assertEquals(ShotPalette.entries.toSet(), program.shots.map { it.palette }.toSet())
        assertEquals(LaunchPosition.entries.toSet(), program.shots.map { it.position }.toSet())
        program.shots.forEachIndexed { index, shot -> assertTrue(program.canSchedule(index, shot.seconds)) }
        assertEquals(24, program.durationSeconds)

        val clock = ProgramClock(program)
        val launched = mutableListOf<ProgramShot>()
        repeat(24) { clock.advance(1f) { launched.add(it) } }
        assertEquals(program.shots, launched)
        assertTrue(clock.finished)
    }

    @Test
    fun previewSnapshotKeepsTheSelectedShapeAndPalette() {
        val state = FireworkPreviewState()
        for (shape in BurstShape.entries) {
            for (warm in listOf(true, false)) {
                state.shape = shape
                state.warm = warm
                val shot = state.snapshot()
                assertEquals(shape, shot.shape)
                assertEquals(if (warm) ShotPalette.Gold else ShotPalette.Blue, shot.palette)
                assertEquals(LaunchPosition.Center, shot.position)
            }
        }
        val previous = state.snapshot()
        state.shape = BurstShape.Sphere
        state.warm = true
        assertEquals(BurstShape.Heart, previous.shape)
        assertEquals(ShotPalette.Blue, previous.palette)
    }
}
