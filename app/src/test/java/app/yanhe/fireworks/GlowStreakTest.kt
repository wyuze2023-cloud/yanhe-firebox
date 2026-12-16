package app.yanhe.fireworks

import app.yanhe.fireworks.content.writeGlowPoint
import app.yanhe.fireworks.content.writeGlowStreak
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlowStreakTest {
    // The existing mesh contract uses 18 vertices with a 16-byte position/color stride.
    private val slotBytes = 18 * 16

    @Test
    fun axialAndObliqueStreaksWriteFiniteVerticesWithinTheirSlot() {
        val heads = listOf(
            floatArrayOf(1f, 0f, 0f),
            floatArrayOf(0f, 1f, 0f),
            floatArrayOf(0f, 0f, 1f),
            floatArrayOf(0.3f, -0.4f, 0.5f),
        )
        for (head in heads) {
            val buffer = ByteBuffer.allocate(slotBytes * 3).order(ByteOrder.LITTLE_ENDIAN)
            repeat(buffer.capacity()) { buffer.put(it, 0x5a.toByte()) }
            writeGlowStreak(buffer, 1, head[0], head[1], head[2], 0f, 0f, 0f,
                0.01f, 0x123456, 180)
            for (index in 0 until slotBytes) {
                assertEquals(0x5a.toByte(), buffer.get(index))
                assertEquals(0x5a.toByte(), buffer.get(slotBytes * 2 + index))
            }
            repeat(18) { vertex ->
                val offset = slotBytes + vertex * 16
                repeat(3) { axis -> assertTrue(buffer.getFloat(offset + axis * 4).isFinite()) }
                assertEquals(if (vertex % 9 == 0) 180 else 0,
                    buffer.getInt(offset + 12) ushr 24)
            }
        }
    }

    @Test
    fun zeroLengthStreakMatchesGlowPoint() {
        val streak = ByteBuffer.allocate(slotBytes).order(ByteOrder.LITTLE_ENDIAN)
        val point = ByteBuffer.allocate(slotBytes).order(ByteOrder.LITTLE_ENDIAN)
        writeGlowStreak(streak, 0, 1f, 2f, 3f, 1f, 2f, 3f, 0.01f, 0x123456, 180)
        writeGlowPoint(point, 0, 1f, 2f, 3f, 0.01f, 0x123456, 180)
        assertTrue(streak.array().contentEquals(point.array()))
    }

    @Test
    fun glowAlphaClampsAndEdgesAreDimmed() {
        for ((alpha, expected) in listOf(-1 to 0, 0 to 0, 255 to 255, 300 to 255)) {
            val buffer = ByteBuffer.allocate(slotBytes * 2).order(ByteOrder.LITTLE_ENDIAN)
            writeGlowPoint(buffer, 0, 0f, 0f, 0f, 0.01f, 0x123456, alpha)
            writeGlowStreak(buffer, 1, 0f, 0f, 0f, 1f, 1f, 1f, 0.01f, 0x123456, alpha)
            repeat(36) { vertex ->
                val color = buffer.getInt(vertex * 16 + 12)
                val expectedRgb = if (vertex % 9 == 0) 0x123456 else (0x123456 and 0xF8F8F8) ushr 3
                assertEquals(expectedRgb, color and 0xFFFFFF)
                assertEquals(if (vertex % 9 == 0) expected else 0, color ushr 24)
            }
        }
    }
}
