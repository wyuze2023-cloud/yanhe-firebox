package app.yanhe.fireworks.content

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

internal data class SoundPoint(val x: Float, val y: Float, val z: Float)

/** Positions are local metres. The field parent supplies placement and expansion exactly once. */
internal object FireworkSoundPath {
    fun position(shot: ProgramShot, ageSeconds: Float, lane: Int, pitch: Int, extraRise: Float = 0f): SoundPoint {
        require(lane in 0..4 && pitch in 0 until FireworkSoundVariation.PitchCount)
        val launch = (ageSeconds / FireworkTiming.LaunchSeconds).coerceIn(0f, 1f)
        val x = shot.formation.x(shot.position, launch)
        val y = shot.formation.y(shot.position, launch, extraRise)
        if (lane == 0 || launch == 0f || ageSeconds == FireworkTiming.LaunchSeconds) {
            return SoundPoint(x, y, 0f)
        }

        // Assign each independent tail to a side once per shot, including across pause/seek.
        val firstSide = if (((shot.seed xor pitch) and 1) == 0) -1f else 1f
        val side = if (lane == 1) firstSide else -firstSide
        if (launch < 1f) {
            if (lane == 4) return SoundPoint(x, y, 0f)
            if (lane == 3) {
                // A short foreground puff crests at 20% of the ascent, then rejoins the shell.
                val remaining = (1f - launch) * (1f - launch)
                val puff = 12f * launch * remaining * remaining
                return SoundPoint(x + firstSide * .035f * puff, y - .075f * puff, .090f * puff)
            }
            val wake = 4f * launch * (1f - launch)
            return SoundPoint(x + side * .028f * wake, y - .050f * wake, side * .014f * wake)
        }

        val age = (ageSeconds - FireworkTiming.LaunchSeconds).coerceIn(0f, FireworkTiming.FadeSeconds)
        val recipe = shot.recipe
        val depth = recipe?.depth ?: when (shot.shape) {
            BurstShape.Ring, BurstShape.Heart -> .25f
            BurstShape.Saturn -> .70f
            BurstShape.Willow, BurstShape.Palm -> .42f
            BurstShape.Chrysanthemum -> .62f
            else -> .55f
        }
        val gravity = recipe?.gravity ?: when (shot.shape) {
            BurstShape.Heart -> .008f
            BurstShape.Willow -> .118f
            BurstShape.Palm -> .082f
            BurstShape.Chrysanthemum -> .048f
            else -> .061f
        }
        // Use the visual pattern's angular rate for a small depth oscillation.
        // Keeping each tail on its side avoids sweeping the listener at full scale.
        val rotation = when (recipe?.pattern) {
            FireworkPattern.SpiralGalaxy -> 1.45f
            FireworkPattern.DoubleHelix -> 1.85f
            FireworkPattern.PrismOrbit -> 1.15f
            FireworkPattern.TidalWave -> .65f
            else -> 0f
        }
        if (lane >= 3) {
            val width = firstSide * (recipe?.spread ?: 1f) * (1f + .10f * sin(rotation * age))
            if (lane == 3) {
                // The front arc approaches (+Z), glides across the flank and sinks away.
                // With recipe depth <= .85, Z peaks at .328 local metres before field scaling.
                val approach = smooth(age / .65f)
                val arc = smooth(age / 1.18f)
                val retreat = smooth((age - .65f) / .94f)
                val lateral = .235f * 4f * arc * (1f - arc) + .085f * arc
                val drop = (.22f * arc + gravity * age * age).coerceAtMost(.42f)
                val z = (.26f + .08f * depth) * approach * (1f - .35f * retreat)
                return SoundPoint(x + width * lateral, y + .055f * approach - drop, z)
            }
            // The darker reflection recedes on the opposite flank, slightly above the shell.
            val fade = 1f - exp(-age / .57f)
            return SoundPoint(x - width * .31f * fade, y + .15f * fade, -(.53f + .19f * depth) * fade)
        }
        val angle = .14f + .36f * depth + .14f * sin(rotation * age)
        val reach = .36f + .08f * ((recipe?.spread ?: 1f) - 1f)
        val offset = side * reach * (1f - exp(-age / .145f))
        val fall = (gravity * age * age).coerceAtMost(.38f)
        return SoundPoint(x + offset * cos(angle), y + .12f * offset - fall, offset * sin(angle))
    }

    private fun smooth(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return p * p * (3f - 2f * p)
    }
}
