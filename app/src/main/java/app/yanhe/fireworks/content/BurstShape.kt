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
    Heart(R.string.shape_heart);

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
