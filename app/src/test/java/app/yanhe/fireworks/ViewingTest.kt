package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import org.junit.Assert.*
import org.junit.Test

class ViewingTest {
    @Test fun toneChangesKeepChoreographyAndRecipes() {
        val original = app.yanhe.fireworks.data.OfflineAiFireworkPresets.all.first().program
        val blue = original.inPalette(ShotPalette.Blue)
        assertTrue(blue.valid())
        assertEquals(blue, blue.inPalette(ShotPalette.Blue))
        original.shots.zip(blue.shots).forEach { (before, after) ->
            assertEquals(before, after.copy(palette = before.palette, recipe = before.recipe))
            assertEquals(before.recipe?.pattern, after.recipe?.pattern)
            assertEquals(ShotPalette.Blue.spark, after.recipe?.primaryColor)
        }
    }

    @Test fun mirrorPreservesTimingAndIsReversible() {
        val original = ShowDirector.tideShow
        val mirrored = original.mirrored()
        assertTrue(mirrored.valid())
        assertNotEquals(original, mirrored)
        assertEquals(original.shots.map { it.launchTime }, mirrored.shots.map { it.launchTime })
        assertEquals(original, mirrored.mirrored())
    }

    @Test fun unsavedShowCanBeWatchedAndDismissedWithoutChangingLibrary() {
        val state = FireworkProgramState()
        val library = state.library
        val tide = ShowDirector.tideShow
        state.offerShow("潮生万象", DirectorDraft(tide, 0))
        assertEquals(tide, state.viewingProgram)
        state.offerShow("倒影", DirectorDraft(tide.mirrored(), 0))
        state.previousShow()
        assertEquals("潮生万象", state.draftTitle)
        assertEquals(tide, state.viewingProgram)
        state.dismissShow()
        assertEquals(library, state.library)
        assertEquals(library.active.program, state.viewingProgram)
        assertFalse(state.hasPreviousDraft)
    }

    @Test fun saveAsKeepsOriginalAndSelection() {
        val state = FireworkProgramState()
        val original = state.library.active
        val draft = DirectorDraft(ShowDirector.tideShow, 2)
        state.offerShow("海", draft)
        state.keepShow()
        assertEquals(original, state.library.programs.first())
        assertEquals(draft.program, state.program)
        assertEquals(2, state.selected)
        assertNull(state.draftPreview)
        assertEquals("海", state.library.active.name)
    }
}
