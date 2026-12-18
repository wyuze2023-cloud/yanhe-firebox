package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import com.pico.spatial.core.math.Vector3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.*
import org.junit.Test

class ParticleContinuityTest {
    @Test fun isolatedMeshTimeoutRecoversButRepeatedRejectionRemainsVisible() {
        val guard = MeshWriteGuard()
        assertEquals(MeshWrite.Deferred, guard.record(false))
        assertEquals(MeshWrite.Updated, guard.record(true))
        assertEquals(MeshWrite.Deferred, guard.record(false))
        assertEquals(MeshWrite.Failed, guard.record(false))
        assertEquals(MeshWrite.Updated, guard.record(true))
    }

    private val slot = 18 * 16
    private val count = 3400
    private val rays = (count - 64) / 3
    private fun buffer() = ByteBuffer.allocate(slot * count).order(ByteOrder.LITTLE_ENDIAN)
    private fun alpha(b: ByteBuffer, point: Int) = b.getInt(point * slot + 12) ushr 24

    @Test fun burstAndTrailAlphaStayContinuousAcrossShapeChangesAndGlitter() {
        val frame = buffer()
        val previous = IntArray(rays * 3)
        val examples = FireworkProgram.showcase().shots
        for (shape in BurstShape.entries) {
            val shot = examples.firstOrNull { it.shape == shape } ?: examples.first().copy(shape = shape)
            val mesh = FireworkFrame(count, shot).apply { pointSizeScale = 1f / sqrt(3.2f) }
            for (hz in listOf(60, 90)) {
                var headPeak = 0
                var trailPeak = 0
                var peakAfterBurst = 0
                var lingering = 0
                for (sample in 0..(FireworkTiming.FadeSeconds * hz).toInt()) {
                    mesh.writeFrame(frame, FireworkTiming.LaunchSeconds + sample.toFloat() / hz)
                    for (i in previous.indices) {
                        val a = alpha(frame, i)
                        val diff = abs(a - previous[i])
                        if (sample > 0) {
                            if (i % 3 == 0) headPeak = maxOf(headPeak, diff)
                            else trailPeak = maxOf(trailPeak, diff)
                            if (sample >= hz && sample < hz * 1.5f) peakAfterBurst = maxOf(peakAfterBurst, diff)
                        }
                        previous[i] = a
                        if (i % 3 == 1 && a > 0 && previous[i - 1] == 0) lingering++
                    }
                }
                println("$shape $hz Hz max alpha step head=$headPeak trail=$trailPeak mid=$peakAfterBurst")
                assertTrue("$shape head=$headPeak", headPeak < 128)
                assertTrue("$shape tail=$trailPeak", trailPeak < 100)
                assertTrue("$shape middle=$peakAfterBurst", peakAfterBurst < 100)
                assertTrue("$shape needs independent afterglow", lingering > 0)
                mesh.writeFrame(frame, FireworkTiming.ShotSeconds)
                assertTrue("$shape should finish dark", previous.indices.all { alpha(frame, it) == 0 })
            }
        }
    }

    @Test fun seekingAndReplayingDoNotDependOnFrameHistory() {
        val shot = FireworkProgram.showcase().shots.first().copy(shape = BurstShape.Crackling)
        val mesh = FireworkFrame(count, shot)
        val a = buffer()
        val b = buffer()
        mesh.writeFrame(a, 1.84f)
        mesh.writeFrame(b, 2.23f)
        mesh.writeFrame(b, .5f)
        mesh.writeFrame(b, 1.84f)
        assertArrayEquals(a.array(), b.array())
    }

    @Test fun exposureOnlyExtendsBackAndKeepsBrightCentre() {
        val b = buffer()
        writeGlowPoint(b, 0, 0f, 0f, 0f, .01f, 0xffffff, 245, travelX = .2f)
        assertEquals(245, alpha(b, 0))
        assertEquals(0f, b.getFloat(0), 0f)
        assertEquals(.01f, b.getFloat(16), .00001f)
        assertEquals(-.026f, b.getFloat(5 * 16), .00001f)
        assertEquals(.01f, b.getFloat(3 * 16 + 4), .00001f)
    }

    @Test fun emissionIsDistributedWithoutChangingBudgetOrAudioRate() {
        for (type in HandheldFireworkType.entries) {
            val profile = type.effectProfile
            val slots = profile.batchSize + profile.bridgeSparksPerEmission
            for (hz in listOf(60, 90)) {
                val clock = HandheldEmissionClock()
                val delta = 1f / hz
                val indices = mutableListOf<Int>()
                var pulses = 0
                repeat(3 * hz) {
                    var lastAge = Float.MAX_VALUE
                    val start = indices.size
                    pulses += clock.advance(type, delta) { index, age ->
                        assertTrue(age in 0f..delta && age < lastAge)
                        lastAge = age
                        indices.add(index)
                    }
                    assertTrue(abs(indices.size - start - slots * delta / profile.intervalSeconds) <= 1.001f)
                }
                assertTrue(abs(indices.size - 3f * slots / profile.intervalSeconds) <= 1.001f)
                assertEquals((indices.size + slots - 1) / slots, pulses)
                assertEquals((0 until slots).toSet(), indices.take(slots).toSet())
                clock.reset()
                assertEquals(1, clock.advance(type, .001f) { index, _ -> assertEquals(0, index) })
            }
        }
    }

    @Test fun interpolationTracksMovementButSkipsLostOrDiscontinuousPoses() {
        val start = computeEmissionFrame(Vector3.ZERO, null, null, Vector3(0f, 0f, -1f))
        val end = start.copy(origin = Vector3(.12f, 0f, -.02f))
        assertEquals(.03f, interpolateEmission(start, end, .25f).origin.x, .00001f)
        assertSame(end, interpolateEmission(null, end, .25f))
        val jump = end.copy(origin = Vector3(1f, 0f, 0f))
        assertSame(jump, interpolateEmission(start, jump, .25f))
    }

    @Test fun shortFlashesStaySparseAndLeaveMostTrajectoriesSteady() {
        val keys = IntArray(rays) { SparkFlash.key(113, it) }
        val seen = BooleanArray(rays)
        var peak = 0
        var sustained = 0
        val run = IntArray(rays)
        for (tick in 0..2400 step 2) {
            val seconds = tick / 1000f
            var bright = 0
            for ((i, key) in keys.withIndex()) {
                val pulse = SparkFlash.pulse(key, seconds, seconds / 2.4f)
                assertTrue(pulse in 0f..1f)
                if (SparkFlash.group(key) < 65) assertEquals(0f, pulse, 0f)
                if (pulse > 0f) {
                    sustained = maxOf(sustained, ++run[i])
                } else run[i] = 0
                if (pulse > .85f) {
                    seen[i] = true
                    bright++
                }
            }
            peak = maxOf(peak, bright)
        }
        assertTrue(seen.count { it } in 320..465)
        assertTrue(peak in 8..65)
        assertTrue(sustained * 2 in 75..108)
    }

    @Test fun handheldGlitterNeverBlinksOutOrHardSwitches() {
        for (type in HandheldFireworkType.entries) {
            val lifetime = type.effectProfile.lifetimeSeconds * .78f
            for (seed in 0 until type.effectProfile.batchSize) {
                var last = 1f
                for (tick in 0..(60 * lifetime).toInt()) {
                    val age = tick / 60f
                    val current = handheldShimmer(type, age / lifetime, age, seed)
                    assertTrue(current > .29f && abs(current - last) < .4f)
                    last = current
                }
            }
        }
    }
}
