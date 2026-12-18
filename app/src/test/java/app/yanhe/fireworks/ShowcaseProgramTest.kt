package app.yanhe.fireworks

import app.yanhe.fireworks.content.BurstShape
import app.yanhe.fireworks.content.FireworkPreviewState
import app.yanhe.fireworks.content.FireworkProgram
import app.yanhe.fireworks.content.LaunchPosition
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
        assertEquals(8, program.shots.size)
        assertEquals(program.shots.size, program.shots.map { it.id }.distinct().size)
        assertTrue(program.shots.map { it.shape }.distinct().size >= 3)
        assertTrue(program.shots.all { it.shape in BurstShape.entries })
        assertEquals(setOf(ShotPalette.Gold, ShotPalette.Copper, ShotPalette.Strontium,
            ShotPalette.Barium, ShotPalette.Violet, ShotPalette.Sodium), program.shots.map { it.palette }.toSet())
        assertEquals(LaunchPosition.entries.toSet(), program.shots.map { it.position }.toSet())
        program.shots.forEachIndexed { index, shot -> assertTrue(program.canSchedule(index, shot.seconds)) }
        assertEquals(30, program.durationSeconds)

        val clock = ProgramClock(program)
        val launched = mutableListOf<ProgramShot>()
        repeat(30) { clock.advance(1f) { launched.add(it) } }
        assertEquals(program.shots, launched)
        assertTrue(clock.finished)
    }

    @Test
    fun previewSnapshotKeepsTheSelectedShapeAndPalette() {
        val state = FireworkPreviewState()
        for (shape in BurstShape.entries) {
            for (palette in ShotPalette.entries) {
                state.shape = shape
                state.palette = palette
                val shot = state.snapshot()
                assertEquals(shape, shot.shape)
                assertEquals(palette, shot.palette)
                assertEquals(LaunchPosition.Center, shot.position)
            }
        }
        val previous = state.snapshot()
        state.shape = BurstShape.Sphere
        state.palette = ShotPalette.Gold
        assertEquals(BurstShape.entries.last(), previous.shape)
        assertEquals(ShotPalette.Silver, previous.palette)
    }
}
