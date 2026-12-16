package app.yanhe.fireworks

import app.yanhe.fireworks.content.FireworkTiming
import app.yanhe.fireworks.content.FireworkSoundVariation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FireworkTimingTest {
    @Test
    fun launchRisesFromTheBaseToTheHigherBurstPoint() {
        assertEquals(-0.15f, FireworkTiming.launchHeight(-0.15f, 0f), 0f)
        assertEquals(0.475f, FireworkTiming.launchHeight(-0.15f, 1f), 0.000001f)
        assertEquals(0.475f, FireworkTiming.launchHeight(-0.15f, 2f), 0.000001f)
    }

    @Test
    fun shotSeedSelectsAStableVariedSound() {
        val seeds = listOf(18421, 27653, 36587, 45817, 54731, 63829)
        val choices = seeds.map(FireworkSoundVariation::forSeed)

        assertEquals(choices, seeds.map(FireworkSoundVariation::forSeed))
        assertTrue(choices.toSet().size >= 3)
        assertTrue(choices.all { it in 0 until FireworkSoundVariation.Count })
    }

    @Test
    fun heartIsTransparentBeforeRendererHidesTheShot() {
        val burstAgeAtHide = FireworkTiming.ShotSeconds - FireworkTiming.LaunchSeconds
        for (fraction in listOf(0.95f, 0.975f, 1f)) {
            val lifetime = FireworkTiming.FadeSeconds * fraction
            assertEquals(0f, FireworkTiming.heartOpacity(burstAgeAtHide, lifetime), 0.000001f)
            assertEquals(0f, FireworkTiming.heartOpacity(burstAgeAtHide + 0.1f, lifetime), 0f)
        }
        assertTrue(FireworkTiming.ShotSeconds in 3.5f..3.55f)
    }

    @Test
    fun heartHoldsItsContourThenFadesContinuously() {
        val lifetime = FireworkTiming.FadeSeconds
        assertEquals(1f, FireworkTiming.heartOpacity(0f, lifetime), 0f)
        assertEquals(1f, FireworkTiming.heartOpacity(lifetime * 0.55f, lifetime), 0.000001f)
        assertEquals(0.5f, FireworkTiming.heartOpacity(lifetime * 0.775f, lifetime), 0.000001f)
        var previous = 1f
        for (step in 1..240) {
            val opacity = FireworkTiming.heartOpacity(lifetime * step / 240f, lifetime)
            assertTrue(opacity in 0f..1f)
            assertTrue(opacity <= previous)
            assertTrue(previous - opacity < 0.015f)
            previous = opacity
        }
        assertEquals(0f, previous, 0.000001f)
    }
}
