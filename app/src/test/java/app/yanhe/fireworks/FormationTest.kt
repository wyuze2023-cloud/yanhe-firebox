package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import app.yanhe.fireworks.data.ProgramCodec
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class FormationTest {
    private val base = FireworkProgram.default().withFinalSalvo()!!
    private fun round(mode: SalvoFormation) = base.withFormation(0, mode)!!

    @Test fun chaseUsesPhysicalLaneOrderAcrossPausesAndSkippedFrames() {
        for (mode in listOf(SalvoFormation.Rightward, SalvoFormation.Leftward)) {
            val clock = ProgramClock(round(mode))
            val expected = if (mode.direction > 0) LaunchPosition.entries.toList() else LaunchPosition.entries.reversed()
            val seen = mutableListOf<LaunchPosition>()
            clock.advance(1f) { seen += it.position }
            assertEquals(expected.take(1), seen)
            clock.advance(0f) { fail() }
            clock.advance(.21f) { seen += it.position }
            assertEquals(expected.take(2), seen)
            clock.advance(10f) { seen += it.position }
            assertEquals(expected, seen)
            val delayed = ProgramClock(round(mode))
            val all = mutableListOf<LaunchPosition>()
            delayed.advance(12f) { all += it.position }
            assertEquals(expected,all)
        }
    }

    @Test fun noAutomaticRetimingAndLastShotGetsFullTail() {
        val state = FireworkProgramState()
        state.addSalvo()
        val old = state.program
        state.shiftRound(1)
        val tight = state.program
        state.setFormation(SalvoFormation.Rightward)
        assertEquals(tight,state.program)
        state.shiftRound(-1)
        assertEquals(old,state.program)
        state.setFormation(SalvoFormation.Rightward)
        assertTrue(state.program.shots.take(2).all { it.formation.chase })
        assertFalse(state.program.canShift(0,1))
        state.removeSelected()
        assertEquals(SalvoFormation.Flat,state.program.shots.first().formation)
        val long = FireworkProgram(round(SalvoFormation.Leftward).shots.map { it.copy(seconds=176) })
        assertTrue(long.valid())
        assertEquals(180,long.durationSeconds)
        assertFalse(long.canShift(0,1))
        assertTrue(long.shots.maxOf { it.launchTime } + FireworkTiming.ShotSeconds < 180f)
        val next = round(SalvoFormation.Leftward).followedBy(base)!!
        assertEquals(5,next.shots.last().seconds)
    }

    @Test fun lateFinaleHasNoLostCuesAcrossFrameRates() {
        val late = FireworkProgram(round(SalvoFormation.Leftward).shots.map { it.copy(seconds=176) })
        for (fps in listOf(60,72,90,120)) {
            val clock=ProgramClock(late)
            val times=mutableListOf<Double>()
            clock.advance(175f) { fail() }
            repeat(5*fps+1) {
                clock.advance(1f/fps) { cue ->
                    assertTrue(clock.seconds >= cue.launchTime)
                    assertTrue(clock.seconds-cue.launchTime <= 1.0/fps + .00001)
                    times += clock.seconds
                }
            }
            assertEquals(3,times.size)
            assertTrue(clock.finished)
            assertTrue(times.last()+FireworkTiming.ShotSeconds < clock.durationSeconds)
        }
    }

    @Test fun codecPreservesFormationAndLegacyFlatDefaults() {
        for (mode in SalvoFormation.entries) {
            val show=round(mode)
            val doc=ProgramCodec.encodeProgram(show)
            assertEquals(show,ProgramCodec.decode(doc).active.program)
            if (mode==SalvoFormation.Flat) assertFalse(doc.toString().contains("formation"))
            doc.getJSONArray("shots").getJSONObject(1).put("formation","unknown")
            assertThrows(IllegalArgumentException::class.java) { ProgramCodec.decode(doc) }
        }
        val mixed=base.shots.toMutableList()
        mixed[0]=mixed.first().copy(formation=SalvoFormation.Fan)
        assertFalse(FireworkProgram(mixed).valid())
    }

    @Test fun actualMeshAndSpatialVoiceMeetAtSameBlastPoint() {
        val count = 3400
        val stride = 18*16
        val data=ByteBuffer.allocate(count*stride).order(ByteOrder.LITTLE_ENDIAN)
        val flash=((count-64)/3*3+60)*stride
        for (mode in SalvoFormation.entries) for (shot in round(mode).shots) {
            val burst=FireworkTiming.LaunchSeconds
            val mesh=FireworkFrame(count,shot)
            mesh.writeFrame(data,burst)
            val point=FireworkSoundPath.position(shot,burst,0,1)
            assertEquals(shot.burstX,data.getFloat(flash),.00001f)
            assertEquals(shot.burstY,data.getFloat(flash+4),.00001f)
            assertEquals(shot.burstX,point.x,.00001f)
            assertEquals(shot.burstY,point.y,.00001f)
            assertEquals(shot.position.x,mode.x(shot.position,0f),.00001f)
            assertEquals(-.15f,mode.y(shot.position,0f),.00001f)
        }
    }

    @Test fun halosFollowDelayedBurstsWithoutEarlySmoke() {
        val show = round(SalvoFormation.Leftward)
        val order=ProgramClock(show).launchOrder
        val buf=ByteBuffer.allocate(SmokeGeometry.VertexCount*SmokeGeometry.Stride)
        assertFalse(SmokeGeometry.frame(buf,order,1.64f,12f))
        for (n in 1..3) {
            val now=order[n-1].launchTime+FireworkTiming.LaunchSeconds+.01f
            assertTrue(SmokeGeometry.frame(buf,order,now,12f))
            for (i in 0 until n) {
                val offset=((n*SmokeGeometry.Wisps+i)*9+4)*SmokeGeometry.Stride
                assertEquals(order[i].burstX,buf.getFloat(offset),.00001f)
                assertEquals(order[i].burstY,buf.getFloat(offset+4),.00001f)
            }
        }
    }
}
