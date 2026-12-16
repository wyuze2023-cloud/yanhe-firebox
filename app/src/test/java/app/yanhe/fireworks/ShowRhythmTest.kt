package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import app.yanhe.fireworks.data.ProgramCodec
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class ShowRhythmTest {
    private fun assertWings(round: List<ProgramShot>) {
        val left = round.single { it.position == LaunchPosition.Left }
        val right = round.single { it.position == LaunchPosition.Right }
        assertEquals(left.copy(id = right.id, position = LaunchPosition.Right), right)
        assertEquals(-left.burstX, right.burstX, .00001f)
        assertEquals(left.burstY, right.burstY, .00001f)
    }

    @Test fun simultaneousPairsAreMirroredButSweepsStayDirectional() {
        val pair = SpatialShow.parse("最后两发扇形齐射，一共三发")
            .arrange("3|舒缓|蓝球|金柳|蓝环", true).program
        val shows = listOf(pair, FireworkProgram.default().withFinalSalvo()!!,
            FireworkProgram.showcase(), ShowDirector.tideShow)
        for (program in shows) {
            val clock = ProgramClock(program)
            for (round in clock.rounds.filter { it.size > 1 }) {
                if (round.first().formation.chase) {
                    val order = round.sortedBy { it.launchTime }
                    val direction = order.first().formation.direction
                    assertTrue(order.zipWithNext().all { (a,b) ->
                        (b.burstX - a.burstX) * direction > 0f && b.launchTime > a.launchTime
                    })
                    assertTrue(order.none { it.id in clock.reflectedIds })
                } else {
                    assertWings(round)
                    assertTrue(round.single { it.position == LaunchPosition.Right }.id in clock.reflectedIds)
                }
            }
            val cover = coverBlooms(program).filter { it.shot.position != LaunchPosition.Center }
            assertEquals(2, cover.size)
            assertEquals(.741f * 2, cover.sumOf { it.x.toDouble() }.toFloat(), .00001f)
            assertEquals(cover.first().scale, cover.last().scale, 0f)
            assertEquals(cover.first().y, cover.last().y, 0f)
        }
    }

    @Test fun mirroredParticleCentresStayOppositeDuringLiftBloomAndFall() {
        val show = ProgramClock(ShowDirector.tideShow)
        val bytes = 3400 * 18 * 16
        val a = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val b = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (round in show.rounds.filter { it.size > 1 && !it.first().formation.chase }) {
            val left = FireworkFrame(3400, round.first())
            val right = FireworkFrame(3400, round.last(), reflected = true)
            for (time in listOf(.42f, .85f, 1.40f, 2.10f, 3.05f)) {
                left.writeFrame(a, time)
                right.writeFrame(b, time)
                for (p in 0 until (3400 - 64) / 3 step 7) {
                    val i = p * 3 * 18 * 16
                    assertEquals(-a.getFloat(i), b.getFloat(i), .00001f)
                    assertEquals(a.getFloat(i+4), b.getFloat(i+4), .00001f)
                    assertEquals(a.getFloat(i+8), b.getFloat(i+8), .00001f)
                    assertEquals(a.getInt(i+12), b.getInt(i+12))
                }
            }
        }
    }

    @Test fun creatingAndEditingASalvoFromCentreKeepsBothWings() {
        val state = FireworkProgramState()
        state.selected = 1
        state.addSalvo()
        assertWings(state.program.shots.filter { it.seconds == 5 })
        state.edit { it.copy(shape = BurstShape.Crackling) }
        assertWings(state.program.shots.filter { it.seconds == 5 })
        state.addSalvo()
        state.edit { it.copy(shape = BurstShape.Heart) }
        val triple = state.program.shots.filter { it.seconds == 5 }
        assertWings(triple)
        assertEquals(BurstShape.Heart, triple.single { it.position == LaunchPosition.Center }.shape)
    }

    @Test fun oldExportsKeepCuesAndAllowLastEmbersToFinish() {
        val old = FireworkProgram.default().let { p ->
            FireworkProgram(p.shots.mapIndexed { i, s -> s.copy(seconds = listOf(1,4,8)[i]) })
        }
        val doc = ProgramCodec.encodeProgram(old).put("durationSeconds", 12)
        assertEquals(old, ProgramCodec.decode(doc).active.program)
        val tide = ShowDirector.tideShow
        val exported = ProgramCodec.encodeProgram(tide).put("durationSeconds", 83)
        assertEquals(tide, ProgramCodec.decode(exported).active.program)
        assertThrows(IllegalArgumentException::class.java) { ProgramCodec.decode(exported.put("durationSeconds", 82)) }
        assertEquals(2.2f, FireworkTiming.visualAge(2.2f, 177f), .00001f)
        assertEquals(FireworkTiming.ShotSeconds, FireworkTiming.visualAge(3f, 177f), .00001f)
        assertEquals(3f, FireworkTiming.visualAge(3f, 176f), .00001f)
    }
}
