package app.yanhe.fireworks.content

import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Offset
import app.yanhe.fireworks.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

internal enum class BurstShape(@StringRes val title: Int) {
    Sphere(R.string.shape_sphere),
    Ring(R.string.shape_ring),
    Heart(R.string.shape_heart),
    Chrysanthemum(R.string.shape_chrysanthemum),
    Willow(R.string.shape_willow),
    Palm(R.string.shape_palm),
    Saturn(R.string.shape_saturn),
    DoublePeony(R.string.shape_double_peony),
    Crossette(R.string.shape_crossette),
    Crackling(R.string.shape_crackling);

    // Positions are centered at the burst and normalized to the short side of the preview.
    fun sparks(seed: Int): List<Spark> {
        val random = Random(seed)
        return List(144) { index ->
            val angle = TAU * index / 144f
            val size = 0.82f + random.nextFloat() * 0.18f
            val direction = when (this) {
                Sphere -> {
                    // Project a spherical shell, with a small spread in shell thickness.
                    val z = 2f * random.nextFloat() - 1f
                    val radius = 0.34f * sqrt(1f - z * z)
                    val azimuth = random.nextFloat() * TAU
                    Offset(radius * cos(azimuth), radius * sin(azimuth))
                }
                Ring -> Offset(cos(angle) * 0.36f, sin(angle) * 0.23f)
                Heart -> {
                    val sine = sin(angle)
                    val x = 16f * sine * sine * sine
                    val y = 13f * cos(angle) - 5f * cos(2f * angle) -
                        2f * cos(3f * angle) - cos(4f * angle)
                    Offset(x / 51f, -(y + 2f) / 51f)
                }
                Chrysanthemum -> {
                    val radius = if (index % 4 == 0) 0.18f else 0.38f
                    Offset(cos(angle) * radius, sin(angle) * radius)
                }
                Willow -> {
                    val radius = 0.34f * (0.72f + (index % 5) * 0.07f)
                    Offset(cos(angle) * radius, sin(angle) * radius * 0.72f + 0.08f)
                }
                Palm -> {
                    val armAngle = (index % 7) * (TAU / 7f) + ((index / 7) % 3 - 1) * 0.06f
                    val armRadius = 0.16f + (index / 7) / 21f * 0.24f
                    Offset(cos(armAngle) * armRadius, sin(armAngle) * armRadius)
                }
                Saturn -> {
                    if (index % 3 == 0) {
                        Offset(cos(angle) * 0.38f, sin(angle) * 0.12f)
                    } else {
                        val z = 2f * random.nextFloat() - 1f
                        val r = 0.18f * sqrt(1f - z * z)
                        val az = random.nextFloat() * TAU
                        Offset(r * cos(az), r * sin(az))
                    }
                }
                DoublePeony -> {
                    val radius = if (index % 3 == 0) 0.19f else 0.37f
                    Offset(cos(angle) * radius, sin(angle) * radius)
                }
                Crossette -> {
                    val groupAngle = (index / 4) * (TAU / 36f)
                    val split = (index % 4 - 1.5f) * 0.045f
                    Offset(cos(groupAngle) * 0.33f - sin(groupAngle) * split, sin(groupAngle) * 0.33f + cos(groupAngle) * split)
                }
                Crackling -> {
                    val cluster = index % 9
                    val clusterAngle = cluster * (TAU / 9f)
                    val localAngle = angle * 5f
                    Offset(cos(clusterAngle) * 0.25f + cos(localAngle) * 0.11f, sin(clusterAngle) * 0.25f + sin(localAngle) * 0.11f)
                }
            }
            val spread = if (this == Sphere) size else 0.96f + random.nextFloat() * 0.08f
            Spark(
                displacement = direction * spread,
                lifetime = 1.25f + random.nextFloat() * 0.75f,
                thickness = 0.65f + random.nextFloat() * 0.8f,
            )
        }
    }
}

private val TAU = (2 * PI).toFloat()

internal data class Spark(val displacement: Offset, val lifetime: Float, val thickness: Float)
