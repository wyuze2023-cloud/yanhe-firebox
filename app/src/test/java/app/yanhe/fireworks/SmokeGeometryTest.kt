package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class SmokeGeometryTest {
    private val shots = FireworkProgram.showcase().shots
    private val data = ByteBuffer.allocate(SmokeGeometry.VertexCount * SmokeGeometry.Stride)
        .order(ByteOrder.LITTLE_ENDIAN)

    @Test fun replayAndPauseAreDeterministic() {
        assertTrue(SmokeGeometry.frame(data, shots, 7f, 24f))
        val expected = data.array().copyOf()
        assertTrue(SmokeGeometry.frame(data, shots, 21.85f, 24f))
        assertTrue(SmokeGeometry.frame(data, shots, 7f, 24f))
        assertArrayEquals(expected, data.array())
        assertFalse(SmokeGeometry.frame(data, shots, .5f, 24f))
        assertFalse(SmokeGeometry.frame(data, shots, 24f, 24f))
    }

    @Test fun pooledGeometryHasDepthAndStaysInsideMeshAndAtlas() {
        val indices = ByteBuffer.allocate(SmokeGeometry.IndexCount * 2)
        SmokeGeometry.indices(indices)
        for (i in 0 until SmokeGeometry.IndexCount) {
            assertTrue(indices.getShort(2*i).toInt() in 0 until SmokeGeometry.VertexCount)
        }
        for (shape in BurstShape.entries) {
            val program = shots.map { it.copy(shape = shape) }
            for (t in listOf(2f, 7f, 9f, 19f, 21.8f, 23.9f)) {
                assertTrue(SmokeGeometry.frame(data, program, t, 24f))
                var near = 0f
                var far = 0f
                for (i in 0 until SmokeGeometry.VertexCount) {
                    val offset = i * SmokeGeometry.Stride
                    if (data.getInt(offset+20) == 0) continue
                    assertTrue(data.getFloat(offset) in -1.6f..1.6f)
                    assertTrue(data.getFloat(offset+4) in -.7f..1.5f)
                    val depth = data.getFloat(offset+8)
                    assertTrue(depth in -1f..1f)
                    near = maxOf(near, depth)
                    far = minOf(far, depth)
                    assertTrue(data.getFloat(offset+12) in 0f..1f)
                    assertTrue(data.getFloat(offset+16) in 0f..1f)
                }
                assertTrue(near - far > .1f)
            }
        }
    }

    @Test fun secondaryLightFollowsExistingStages() {
        for ((shape, onset) in mapOf(
            BurstShape.Crackling to FireworkEventTiming.CracklingDelay,
            BurstShape.Crossette to FireworkEventTiming.CrossetteDelay,
            BurstShape.DoublePeony to FireworkEventTiming.DoublePeonyDelay,
        )) {
            assertEquals(0f, NightLight.echo(shape, onset))
            assertTrue(NightLight.echo(shape, onset + .08f) > 0f)
            assertEquals(0f, NightLight.echo(shape, 1.65f))
            assertEquals(0f, NightLight.echo(BurstShape.Heart, onset + .08f))
        }
    }
}
