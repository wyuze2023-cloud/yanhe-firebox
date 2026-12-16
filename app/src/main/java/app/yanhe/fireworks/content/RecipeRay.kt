package app.yanhe.fireworks.content

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// The cover and the spatial renderer sample the same authored recipe.
internal data class RecipeRay(val x: Float, val y: Float, val z: Float)

internal fun recipeDirection(
    recipe: FireworkRecipe,
    ray: Int,
    rayCount: Int,
    goldenAngle: Float,
    phase: Float,
): RecipeRay {
    val progress = (ray + 0.5f) / rayCount
    val height = 1f - 2f * progress
    val horizontal = sqrt(1f - height * height)
    val angle = ray * goldenAngle + phase + recipe.twist * height
    val x: Float
    val y: Float
    val z: Float
    when (recipe.pattern) {
        FireworkPattern.SpiralGalaxy -> {
            val radius = sqrt(progress)
            val arm = ray % 3 * (2f * PI.toFloat() / 3f)
            val spiralAngle = radius * 8f * PI.toFloat() + arm + phase
            x = cos(spiralAngle) * radius
            y = sin(radius * 6f * PI.toFloat() + arm) * 0.20f
            z = sin(spiralAngle) * radius
        }
        FireworkPattern.DoubleHelix -> {
            val strand = if (ray % 2 == 0) 0f else PI.toFloat()
            val helixAngle = height * 5f * PI.toFloat() + phase + strand
            x = cos(helixAngle) * 0.74f
            y = height
            z = sin(helixAngle) * 0.78f
        }
        FireworkPattern.Crown -> {
            val petals = sin(angle * 7f)
            val radius = 0.78f + 0.12f * cos(angle * 7f)
            x = cos(angle) * radius
            y = 0.20f + 0.32f * petals
            z = sin(angle) * radius
        }
        FireworkPattern.TidalWave -> {
            val ripple = 1f + 0.13f * sin(angle * 5f + height * 8f)
            x = horizontal * cos(angle) * ripple
            y = height + 0.10f * sin(angle * 3f + phase)
            z = horizontal * sin(angle) * ripple
        }
        FireworkPattern.WillowRain -> {
            x = horizontal * cos(angle) * (0.86f + progress * 0.12f)
            y = 0.66f - progress * 1.45f
            z = horizontal * sin(angle)
        }
        FireworkPattern.PrismOrbit -> {
            val starRadius = 0.70f + 0.22f * cos(angle * 5f)
            x = horizontal * cos(angle) * starRadius
            y = height * 0.72f + 0.12f * sin(angle * 5f + phase)
            z = sin(angle * 2f + phase) * 0.72f
        }
    }
    return RecipeRay(x, y, z)
}
