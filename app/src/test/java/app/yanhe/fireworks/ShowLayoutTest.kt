package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import com.pico.spatial.core.math.Vector3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.sqrt
import org.junit.Assert.*
import org.junit.Test

class ShowLayoutTest {
    @Test fun expandedShowMovesBackWithAWiderBloomAndPreservesSoundDirection() {
        val old = showLayout(1f, false, false)
        val show = showLayout(1f, true, false)
        val eye = Vector3(0f, 1.55f, 0f)
        val height = SalvoFormation.Flat.y(LaunchPosition.Center, 1f)
        assertEquals(-4.65f, show.origin.z, .0001f)
        assertTrue(show.origin.y + height * show.fieldScale in 3.5f..4f)
        fun angle(layout: ShowLayout): Float {
            val rise = layout.origin.y + height * layout.fieldScale - eye.y
            val distance = sqrt(layout.origin.z * layout.origin.z + rise * rise)
            return atan(.36f * layout.bloomScale * layout.fieldScale / distance)
        }
        assertTrue(angle(show) / angle(old) in 1.20f..1.35f)
        for (lane in LaunchPosition.entries) {
            val local = Vector3(lane.x, height, 0f)
            val visual = show.origin + local * show.fieldScale - eye
            val sound = show.origin + (show.soundOffset + local * show.soundScale) * show.fieldScale - eye
            assertEquals(old.origin.z, sound.z, .0001f)
            assertEquals(visual.x / visual.z, sound.x / sound.z, .0001f)
            assertEquals(visual.y / visual.z, sound.y / sound.z, .0001f)
        }
    }

    @Test fun unchangedCaseAndAnchorsWithContinuousExpansionAboveFloor() {
        var previous = showLayout(0f, true, false)
        for (step in 0..100) {
            val t = step / 100f
            val anchored = showLayout(t, true, true)
            assertEquals(DisplayCase.fieldScale(t, true), anchored.fieldScale, 0f)
            assertEquals(1f, anchored.bloomScale, 0f)
            assertEquals(1f, anchored.soundScale, 0f)
            val layout = showLayout(t, true, false)
            if (t <= .38f) assertEquals(showLayout(t, false, false), layout)
            assertTrue(layout.origin.y + DisplayCase.Pad * layout.fieldScale > 0f)
            assertTrue(previous.origin.z - layout.origin.z in 0f.. .06f)
            assertTrue(layout.fieldScale - previous.fieldScale in 0f.. .09f)
            previous = layout
        }
    }

    @Test fun expandedShellFitsTheMeshAndStaysInFrontOfTheViewer() {
        val layout = showLayout(1f, true, false)
        val data = ByteBuffer.allocate(3400 * 18 * 16).order(ByteOrder.LITTLE_ENDIAN)
        val base = FireworkProgram.showcase().shots.first()
        for (shape in BurstShape.entries) for (formation in SalvoFormation.entries) {
            val shot = base.copy(shape = shape, position = LaunchPosition.Right, formation = formation)
            val mesh = FireworkFrame(3400, shot).apply {
                pointSizeScale = layout.pointScale
                bloomScale = layout.bloomScale
            }
            var widest = 0f
            for (frame in 0..35) {
                mesh.writeFrame(data, frame * .1f)
                for (offset in 0 until data.capacity() step 16) {
                    val x = data.getFloat(offset)
                    val y = data.getFloat(offset + 4)
                    val z = data.getFloat(offset + 8)
                    assertTrue(abs(x) <= 1.32f && abs(y - .02f) <= 1.46f && abs(z) <= 1f)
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
