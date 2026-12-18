package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import org.junit.Assert.*
import org.junit.Test

class DirectorDraftTest {
    private val source = DirectorDraft(FireworkProgram.default(), 0)
    private val galaxy = """{"op":"改","发":2,"形":"星河","色":"冰蓝","尾":"金","位":"左"}"""

    @Test fun selectedOnly() {
        val draft = source.applyCommand(galaxy, null)
        assertEquals(1, draft.index)
        assertEquals(LaunchPosition.Left, draft.shot.position)
        assertEquals(FireworkPattern.SpiralGalaxy, draft.shot.recipe!!.pattern)
        assertEquals(0x84eaff, draft.shot.recipe!!.primaryColor)
        assertEquals(0xffc34e, draft.shot.recipe!!.secondaryColor)
        assertEquals(source.program.shots[1].seed, draft.shot.seed)
        assertEquals(source.program.shots[0], draft.program.shots[0])
        assertEquals(source.program.shots[2], draft.program.shots[2])
        assertEquals(FireworkProgram.default(), source.program)
    }

    @Test fun followupAndUndo() {
        val a = source.applyCommand(galaxy,null)
        val b = a.applyCommand("""{"op":"改","发":2,"旋转":-1,"重力":-1}""", source)
        val old = a.shot.recipe!!
        val new = b.shot.recipe!!
        assertTrue(new.twist < old.twist && new.gravity < old.gravity)
        assertEquals(old.copy(twist=new.twist,gravity=new.gravity),new)
        assertEquals(a,b.applyCommand("""{"op":"撤销"}""",a))
    }

    @Test fun conflictAndUnsupportedDoNotMutate() {
        listOf(
            """{"op":"改","发":1,"延时":2}""",
            """{"op":"改","发":3,"延时":50}""",
            """{"op":"改","发":0,"位":"中"}""",
            """{"op":"改","发":1,"形":"环","色":"未知"}""",
            """{"op":"改","发":1,"旋转":-1}""",
            """{"op":"改","发":1,"位":"中","extra":0}""",
            """{"op":"改","发":1.5,"位":"右"}""",
            """{"op":"新","节目":[]}""", """{"op":"询问"}""", """{"op":"撤销"}""",
            galaxy.dropLast(1)
        ).forEach { raw -> assertTrue(raw,runCatching { source.applyCommand(raw,null) }.isFailure) }
        assertEquals(FireworkProgram.default(),source.program)
    }

    @Test fun newShowAndTiming() {
        val theme = """{"op":"新","节目":[{"形":"潮汐","色":"蓝"},{"形":"星河","色":"紫"},{"形":"金雨","色":"金"}]}"""
        val draft = source.applyCommand(theme,null)
        assertEquals(listOf(1,5,9),draft.program.shots.map { it.seconds })
        assertEquals(FireworkPattern.WillowRain,draft.program.shots.last().recipe!!.pattern)
        val edited = draft.applyCommand("""{"op":"改","发":2,"延时":1}""",source)
        assertEquals(6,edited.shot.seconds)
        assertTrue(edited.description.contains("星河"))
    }

    @Test fun previewNeverWritesLibrary() {
        val state = FireworkProgramState()
        val original = state.library
        val draft = source.applyCommand(galaxy,null)
        state.draftPreview = draft
        assertEquals(draft.shot,state.volumePreviewShot(source.shot))
        state.draftPreview = null
        assertEquals(source.shot,state.volumePreviewShot(source.shot))
        assertEquals(original,state.library)
    }
}
