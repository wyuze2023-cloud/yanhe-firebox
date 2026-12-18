package app.yanhe.fireworks.content

import kotlin.math.abs
import kotlin.math.sqrt

internal object FireworkSmoke {
    // A three-second minimum gap bounds the number of simultaneous clouds.
    const val Banks = 9 // Three overlapping rounds of up to three plumes.
    const val Lifetime = 7.5f

    fun drift(age: Float) = age * .027f

    fun endFade(remaining: Float): Float {
        val t = (remaining / .85f).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun density(age: Float): Float {
        if (age <= 0f || age >= Lifetime) return 0f
        val fade = 1f - age / Lifetime
        return (age / .32f).coerceAtMost(1f) * fade * (1.3f - .3f * fade)
    }

    fun illumination(age: Float, flashAge: Float, distance: Float): Float {
        if (flashAge < 0f) return 0f
        val tail = (1f - flashAge / NightLight.AfterglowSeconds).coerceAtLeast(0f)
        val flash = (1f - flashAge / .55f).coerceAtLeast(0f)
        val falloff = 1f / (1f + 3.8f * abs(distance))
        // Old smoke catches the next flash before the new plume is fully formed.
        return sqrt(density(age) * falloff) * (.38f * flash + .30f * tail)
    }
}
