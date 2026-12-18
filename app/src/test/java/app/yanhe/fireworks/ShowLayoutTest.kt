package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import com.pico.spatial.core.math.Vector3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.PI
import kotlin.math.sqrt
import org.junit.Assert.*
import org.junit.Test

class ShowLayoutTest {
    @Test fun expandedShowMovesBackWithAWiderBloomAndPreservesSoundDirection() {
        val old = showLayout(1f, false, false)
        val show = showLayout(1f, true, false)
        val eye = Vector3(0f, 1.55f, 0f)
        val height = SalvoFormation.Flat.y(LaunchPosition.Center, 1f, show.extraRise)
        assertEquals(-10f, show.origin.z, .0001f)
        assertEquals(7.5f, show.fieldScale, .0001f)
        assertEquals(1.32f * 5.5f, show.bloomScale * show.fieldScale, .0001f)
        assertTrue(show.origin.y + height * show.fieldScale in 7.2f..7.4f)
        // The shell retains its physical radius, but subtends a smaller angle than at 6.8 m.
        val rise = show.origin.y + height * show.fieldScale - eye.y
        val radius = .36f * show.bloomScale * show.fieldScale
        fun angle(z: Float) = atan(radius / sqrt(z * z + rise * rise))
        assertTrue(angle(show.origin.z) / angle(6.8f) in .75f.. .82f)
        assertTrue(Math.toDegrees(atan(rise / -show.origin.z).toDouble()) in 29.0..31.0)
        assertEquals(.169f, show.origin.y + DisplayCase.Pad * show.fieldScale, .0001f)
        for (lane in LaunchPosition.entries) {
            val local = Vector3(lane.x, height, 0f)
            val visual = show.origin + local * show.fieldScale - eye
            val sound = show.origin + (show.soundOffset + local * show.soundScale) * show.fieldScale - eye
            assertEquals(old.origin.z, sound.z, .0001f)
            assertEquals(visual.x / visual.z, sound.x / sound.z, .0001f)
            assertEquals(visual.y / visual.z, sound.y / sound.z, .0001f)
        }
    }

    @Test fun riseFollowsEveryFormationFromMuzzleToBreakInBothSoundAndLight() {
        val show = showLayout(1f, true, false)
        val base = FireworkProgram.showcase().shots.first()
        for (formation in SalvoFormation.entries) for (position in LaunchPosition.entries) {
            val shot = base.copy(position = position, formation = formation)
            for (i in 0..20) {
                val u = i / 20f
                val source = FireworkSoundPath.position(shot, u * FireworkTiming.LaunchSeconds, 0, 0, show.extraRise)
                val expected = formation.y(position, u) + show.extraRise * u * (2f - u)
                assertEquals(expected, source.y, .00001f)
                assertEquals(expected, formation.y(position, u, show.extraRise), .00001f)
            }
        }
    }

    @Test fun unchangedCaseAndAnchorsWithContinuousExpansionAboveFloor() {
        var previous = showLayout(0f, true, false)
        for (step in 0..100) {
            val t = step / 100f
            val anchored = showLayout(t, true, true)
            assertEquals(DisplayCase.fieldScale(t, true), anchored.fieldScale, 0f)
            assertEquals(1f, anchored.bloomScale, 0f)
            assertEquals(0f, anchored.extraRise, 0f)
            assertEquals(0f, showLayout(t, false, false).extraRise, 0f)
            assertEquals(1f, anchored.soundScale, 0f)
            val layout = showLayout(t, true, false)
            if (t <= .38f) assertEquals(showLayout(t, false, false), layout)
            assertTrue(layout.origin.y + DisplayCase.Pad * layout.fieldScale > 0f)
            assertTrue(previous.origin.z - layout.origin.z in 0f.. .19f)
            assertTrue(layout.fieldScale - previous.fieldScale in 0f.. .13f)
            previous = layout
        }
    }

    @Test fun heartAndRingFaceTheSeatWithoutShearingEitherHalf() {
        val show = showLayout(1f, true, false)
        val a = ByteBuffer.allocate(3400 * 18 * 16).order(ByteOrder.LITTLE_ENDIAN)
        val b = ByteBuffer.allocate(a.capacity()).order(ByteOrder.LITTLE_ENDIAN)
        val elapsed = .8f // Before wind begins, gravity is the only world-space displacement.
        val time = FireworkTiming.LaunchSeconds + elapsed / FireworkTiming.MotionRate
        for (shape in listOf(BurstShape.Heart, BurstShape.Ring)) for (lane in LaunchPosition.entries) {
            val shot = FireworkProgram.showcase().shots.single { it.shape == shape }.copy(position = lane)
            val frame = FireworkFrame(3400, shot)
            frame.writeFrame(a, time)
            frame.setLayout(show)
            frame.writeFrame(b, time)
            val x = shot.burstX * show.fieldScale + show.origin.x
            val y = (shot.burstY + show.extraRise) * show.fieldScale + show.origin.y - ShowEyeHeight
            val z = show.origin.z
            val distance = sqrt(x*x + y*y + z*z)
            val gravity = if (shape == BurstShape.Heart) .008f else .022f
            val baseY = shot.burstY - gravity * elapsed * elapsed
            for (i in 0 until (3400 - 64) / 3) {
                val offset = i * 3 * 18 * 16
                val dx = b.getFloat(offset) - shot.burstX
                val dy = b.getFloat(offset + 4) - baseY - show.extraRise
                val dz = b.getFloat(offset + 8)
                val flatX = a.getFloat(offset) - shot.burstX
                val flatY = a.getFloat(offset + 4) - baseY
                val flatZ = a.getFloat(offset + 8)
                // Depth along the seat normal and the 3D radius must both survive the rotation.
                assertEquals(flatZ * show.bloomScale, -(x*dx + y*dy + z*dz) / distance, .00001f)
                assertEquals(sqrt(flatX*flatX + flatY*flatY + flatZ*flatZ) * show.bloomScale,
                    sqrt(dx*dx + dy*dy + dz*dz), .00001f)
            }
        }
    }

    @Test fun movingAWideShellToTheWingNeverBendsItsOuterTrajectories() {
        val layout = showLayout(1f, true, false)
        val a = ByteBuffer.allocate(3400 * 18 * 16).order(ByteOrder.LITTLE_ENDIAN)
        val b = ByteBuffer.allocate(a.capacity()).order(ByteOrder.LITTLE_ENDIAN)
        for (shape in listOf(BurstShape.Willow, BurstShape.Sphere, BurstShape.Chrysanthemum)) {
            val center = FireworkProgram.showcase().shots.first().copy(shape = shape, position = LaunchPosition.Center)
            val wing = center.copy(position = LaunchPosition.Right)
            val front = FireworkFrame(3400, center).apply { setLayout(layout) }
            val right = FireworkFrame(3400, wing).apply { setLayout(layout) }
            for (age in listOf(1.5f, 2.4f, 3.05f)) {
                front.writeFrame(a, age)
                right.writeFrame(b, age)
                // Check both sparks and the two trail samples at identical ages.
                for (offset in 0 until a.capacity() step 18 * 16) {
                    if (a.getInt(offset + 12) ushr 24 == 0) continue
                    assertEquals(a.getFloat(offset) + wing.burstX, b.getFloat(offset), .00001f)
                    assertEquals(a.getFloat(offset + 8), b.getFloat(offset + 8), .00001f)
                }
            }
        }
    }

    @Test fun chrysanthemumOuterRaysReachEverySector() {
        val shot = FireworkProgram.showcase().shots.single { it.shape == BurstShape.Chrysanthemum }
        val b = ByteBuffer.allocate(3400 * 18 * 16).order(ByteOrder.LITTLE_ENDIAN)
        val time = 1f
        FireworkFrame(3400, shot).writeFrame(b, FireworkTiming.LaunchSeconds + time / FireworkTiming.MotionRate)
        val reach = FloatArray(12)
        for (i in 0 until (3400 - 64) / 3) {
            val offset = i * 3 * 18 * 16
            val x = b.getFloat(offset) - shot.burstX
            val y = b.getFloat(offset + 4) - shot.burstY + .048f * time * time
            val sector = ((atan2(y, x) + PI) / (2 * PI) * reach.size).toInt() % reach.size
            reach[sector] = maxOf(reach[sector], sqrt(x * x + y * y))
        }
        assertTrue(reach.contentToString(), reach.min() > .9f * reach.max())
    }

    @Test fun expandedShellFitsTheMeshAndStaysInFrontOfTheViewer() {
        val layout = showLayout(1f, true, false)
        val data = ByteBuffer.allocate(3400 * 18 * 16).order(ByteOrder.LITTLE_ENDIAN)
        val base = FireworkProgram.showcase().shots.first()
        for (shape in BurstShape.entries) for (formation in SalvoFormation.entries) {
            val shot = base.copy(shape = shape, position = LaunchPosition.Right, formation = formation)
            val mesh = FireworkFrame(3400, shot).apply { setLayout(layout) }
            var widest = 0f
            for (frame in 0..35) {
                mesh.writeFrame(data, frame * .1f)
                for (offset in 0 until data.capacity() step 16) {
                    val x = data.getFloat(offset)
                    val y = data.getFloat(offset + 4)
                    val z = data.getFloat(offset + 8)
                    assertTrue(abs(x) <= 1.32f && abs(y - .02f) <= 1.77f && abs(z) <= 1f)
                    val depth = -layout.origin.z - z * layout.fieldScale
                    assertTrue(depth > .5f)
                    widest = maxOf(widest, atan(abs(x) * layout.fieldScale / depth))
                }
            }
            println("$shape $formation half angle = ${Math.toDegrees(widest.toDouble())}")
            assertTrue("$shape $formation half angle = ${Math.toDegrees(widest.toDouble())}", widest < .88f)
        }
    }
}
