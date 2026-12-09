package app.yanhe.fireworks.content

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

internal object HeartContour {
    private const val Segments = 1024
    private val tau = 2.0 * PI
    private val distances = DoubleArray(Segments + 1).apply {
        var previousX = 0.0
        var previousY = 7.0 / 16.0
        for (index in 1..Segments) {
            val angle = index * tau / Segments
            val sine = sin(angle)
            val x = sine * sine * sine
            val y = (13 * cos(angle) - 5 * cos(2 * angle) -
                2 * cos(3 * angle) - cos(4 * angle) + 2) / 16.0
            this[index] = this[index - 1] + hypot(x - previousX, y - previousY)
            previousX = x
            previousY = y
        }
    }

    fun angleAt(fraction: Double): Double {
        val wrapped = fraction - kotlin.math.floor(fraction)
        val distance = wrapped * distances.last()
        val match = distances.binarySearch(distance)
        if (match >= 0) return match * tau / Segments
        val upper = -match - 1
        val lower = upper - 1
        val weight = (distance - distances[lower]) / (distances[upper] - distances[lower])
        return (lower + weight) * tau / Segments
    }
}
