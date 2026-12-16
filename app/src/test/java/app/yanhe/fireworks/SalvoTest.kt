package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import app.yanhe.fireworks.data.ProgramCodec
import java.nio.ByteBuffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SalvoTest {
    private val base = FireworkProgram.default()
    private val triple = base.withFinalSalvo()!!

    @Test fun simultaneousLaunchesAreAtomicAndSnapshotSafe() {
        val state = FireworkProgramState()
        val old = ProgramClock(state.program)
        state.addSalvo()
        assertEquals(LaunchPosition.Right,state.program.shots[state.selected].position)
        state.addSalvo()
        state.addSalvo()
        assertEquals(5,state.program.shots.size)
        assertEquals(3,state.program.shots.take(3).map { it.position }.distinct().size)
        val clock = ProgramClock(state.program)
        state.cyclePosition()
        assertEquals(LaunchPosition.Right,state.program.shots[state.selected].position)
        assertTrue(state.program.valid())
        state.removeSelected()
        val counts = mutableListOf<Int>()
        clock.advanceRounds(.5f) { fail() }
        clock.advanceRounds(.5f) { counts += it.size }
        assertEquals(listOf(3),counts)
        assertEquals(5,clock.upcoming!!.first().seconds)
        clock.advanceRounds(12f) { counts += it.size }
        assertEquals(listOf(3,1,1),counts)
        assertTrue(clock.finished)
        assertEquals(3,old.shots.size)
        assertEquals(4,state.program.shots.size)
    }

    @Test fun shiftWholeRoundAndPreventPositionCollisions() {
        val state = FireworkProgramState()
        state.selected = 2
        state.addSalvo()
        state.shiftRound(-1)
        assertEquals(listOf(1,5,8,8),state.program.shots.map { it.seconds })
        state.shiftRound(-1)
        state.edit { it.copy(position=LaunchPosition.Right) }
        assertEquals(LaunchPosition.Left,state.program.shots.last().position)
        state.cyclePosition()
        assertEquals(LaunchPosition.Left,state.program.shots.last().position)
        state.shiftRound(169)
        state.shiftRound(1)
        assertEquals(listOf(1,5,177,177),state.program.shots.map { it.seconds })
        assertEquals(180,state.program.durationSeconds)
        state.addShot()
        assertEquals(4,state.program.shots.size)
        state.addSalvo()
        assertTrue(state.program.valid())
    }

    @Test fun fullLengthLibraryRoundTripAndLegacyRead() {
        val max = FireworkProgram(List(60) { i -> base.shots[i%3].copy(id=i+1,seconds=i*3) })
        assertEquals(180,max.durationSeconds)
        val mixed = max.copy(shots=triple.shots.map { it.copy(seconds=0) }+max.shots.drop(3))
        val library = ProgramLibrary(listOf(SavedProgram("a","长节目",mixed),SavedProgram("b","原版",base)),"a")
        assertEquals(library,ProgramCodec.decode(JSONObject(ProgramCodec.encode(library).toString())))
        for (v in 1..3) assertEquals(base,ProgramCodec.decode(ProgramCodec.encodeProgram(base).put("version",v).put("durationSeconds",12)).active.program)
        val clock = ProgramClock(mixed)
        val seen = mutableListOf<Int>()
        clock.advance(180f) { seen += it.id }
        assertEquals((1..60).toList(),seen)
        assertTrue(clock.finished)
        assertNull(mixed.followedBy(base))
    }

    @Test fun rejectOverlapOutOfRangeDuplicateIdsAndUnorderedInput() {
        val a = base.shots[0]
        val b = base.shots[1]
        for (bad in listOf(b.copy(seconds=1,position=a.position), b.copy(seconds=2),
            b.copy(seconds=0),b.copy(seconds=178),b.copy(id=1))) {
            val p = FireworkProgram(listOf(a,bad))
            assertFalse(p.valid())
            assertThrows(IllegalArgumentException::class.java) { ProgramCodec.encodeProgram(p) }
        }
        val doc=ProgramCodec.encodeProgram(triple)
        val rows=doc.getJSONArray("shots")
        rows.getJSONObject(1).put("position",rows.getJSONObject(0).getString("position"))
        assertThrows(IllegalArgumentException::class.java) { ProgramCodec.decode(doc) }
    }

    @Test fun threeRoundsOfSmokeFitAndAiSegmentsKeepTheirOrder() {
        val full = triple.followedBy(triple)!!.followedBy(triple)!!
        assertEquals(listOf(1,1,1,4,4,4,7,7,7),full.shots.map { it.seconds })
        assertEquals(9,full.shots.distinctBy { it.id }.size)
        assertEquals(LaunchPosition.Center,full.shots.last().position)
        val buf=ByteBuffer.allocate(SmokeGeometry.VertexCount*SmokeGeometry.Stride)
        assertTrue(SmokeGeometry.frame(buf,full.shots,7.8f,12f))
        assertNull(full.withFinalSalvo())
        assertEquals(listOf(1,5,9),base.shots.map { it.seconds })
    }

    @Test fun serialCapacityStartsAtZeroAndEndsAt177() {
        val state=FireworkProgramState()
        state.shiftRound(-1)
        state.selected = 1
        state.shiftRound(-2)
        state.selected = 2
        state.shiftRound(-3)
        repeat(60) { state.addShot() }
        assertEquals(60,state.program.shots.size)
        assertEquals(180,state.program.durationSeconds)
        assertEquals(177,state.program.shots.last().seconds)
    }

    @Test fun tideShowHasSingleDoubleAndTripleCuesAcrossTheMinute() {
        val show = ShowDirector.tideShow
        val clock = ProgramClock(show)
        assertEquals(84,clock.durationSeconds)
        assertEquals(16,clock.rounds.size)
        assertEquals(setOf(1,2,3),clock.rounds.map { it.size }.toSet())
        assertEquals(show,ProgramCodec.decode(ProgramCodec.encodeProgram(show)).active.program)
        val launched = mutableListOf<ProgramShot>()
        repeat(84*90+1) { clock.advance(1f/90) { shot -> launched += shot } }
        assertEquals(show.shots.sortedBy { it.launchTime }, launched)
        assertTrue(clock.finished)
        assertEquals(3,launched.count { it.seconds == 80 })
    }

    @Test fun longEditorStopsAtCapacity() {
        val state=FireworkProgramState()
        repeat(80) { state.addShot() }
        // The default starts at 1s and includes a 4s gap. The time limit comes first.
        assertEquals(59,state.program.shots.size)
        assertEquals(177,state.program.shots.last().seconds)
        state.addSalvo()
        assertEquals(60,state.program.shots.size)
        state.addSalvo()
        assertEquals(60,state.program.shots.size)
        assertTrue(state.program.valid())
    }
}
