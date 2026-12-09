package app.yanhe.fireworks

import app.yanhe.fireworks.content.HeartContour
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeartContourTest {
    @Test
    fun samplesCoverTheClosedContourWithEvenSpacing() {
        // 1200 mesh slots leave approximately 84 outline samples per depth layer.
        val count = 84
        for (phase in listOf(0.0, 0.137, 0.618)) {
            val angles = List(count) { sample ->
                HeartContour.angleAt(phase + sample.toDouble() / count)
            }
            val points = angles.map(::pointAt)
            val gaps = points.indices.map { index ->
                val next = points[(index + 1) % count]
                hypot(next[0] - points[index][0], next[1] - points[index][1])
            }
            val average = gaps.average()
            assertTrue(gaps.max() < average * 1.05)
            // Chords across the two cusps can be short. Integrate the curve to check arc spacing.
            val arcs = angles.indices.map { index ->
                val start = angles[index]
                var end = angles[(index + 1) % count]
                if (end < start) end += 2 * PI
                var previous = pointAt(start)
                var length = 0.0
                for (step in 1..64) {
                    val next = pointAt(start + (end - start) * step / 64)
                    length += hypot(next[0] - previous[0], next[1] - previous[1])
                    previous = next
                }
                length
            }
            assertTrue(arcs.max() / arcs.min() < 1.01)
            assertTrue(points.maxOf { it[0] } > 0.99)
            assertTrue(points.minOf { it[0] } < -0.99)
            assertTrue(points.minOf { it[1] } < -0.90)
        }
    }

    @Test
    fun seededOffsetsWrapInBothDirections() {
        assertEquals(0.0, HeartContour.angleAt(0.0), 0.0)
        assertEquals(0.0, HeartContour.angleAt(1.0), 0.0)
        assertEquals(HeartContour.angleAt(0.25), HeartContour.angleAt(-0.75), 0.000001)
        assertEquals(HeartContour.angleAt(0.25), HeartContour.angleAt(12345.25), 0.000001)
        assertTrue(HeartContour.angleAt(0.9999) < 2 * PI)
    }

    private fun pointAt(angle: Double): DoubleArray {
        val sine = sin(angle)
        return doubleArrayOf(
            sine * sine * sine,
            (13 * cos(angle) - 5 * cos(2 * angle) -
                2 * cos(3 * angle) - cos(4 * angle) + 2) / 16.0,
        )
    }
}
