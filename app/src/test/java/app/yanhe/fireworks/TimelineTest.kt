package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import org.junit.Assert.*
import org.junit.Test

class TimelineTest {
    @Test fun sectionsNeverSplitASalvo() {
        val state = FireworkProgramState()
        repeat(3) { state.addShot() }
        repeat(2) { state.addSalvo() }
        state.addShot()
        val map = RoundIndex(state.program)
        assertEquals(listOf(6,1), map.sections.map { it.size })
        assertEquals(listOf(5,6,7), map.rounds[5])
        assertEquals(5, map.roundOf(7))
        assertEquals(6, map.roundOf(8))
    }

    @Test fun undoRestoresSelectionAndRedoBranches() {
        val state = FireworkProgramState()
        state.addSalvo()
        val pair = state.program
        val index = state.selected
        state.removeSelected()
        val single = state.program
        state.undo()
        assertEquals(pair, state.program)
        assertEquals(index, state.selected)
        state.redo()
        assertEquals(single, state.program)
        state.undo()
        state.cyclePosition() // locked symmetric duet, no change
        assertTrue(state.canRedo)
        state.edit { it.copy(shape = BurstShape.Ring) }
        assertFalse(state.canRedo)
        assertTrue(state.program.valid())
    }

    @Test fun historyIsBoundedAndIsolated() {
        val state = FireworkProgramState()
        repeat(40) { state.cyclePosition() }
        repeat(32) { state.undo() }
        assertFalse(state.canUndo)
        assertTrue(state.canRedo)
        val first = state.library.activeId
        state.createProgram()
        assertFalse(state.canRedo)
        state.addShot()
        state.switchProgram(first)
        assertFalse(state.canUndo)
    }
}
