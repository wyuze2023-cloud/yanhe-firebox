package app.yanhe.fireworks

import app.yanhe.fireworks.content.FireworkTiming
import app.yanhe.fireworks.content.NightLight
import org.junit.Assert.*
import org.junit.Test

class NightLightTest {
    @Test fun reflectionFollowsBurstAndClearsBeforeNextCue() {
        val launch = FireworkTiming.LaunchSeconds
        assertEquals(0f, NightLight.energy(launch - .001f))
        val peak = NightLight.energy(launch)
        assertTrue(peak in .1f.. .18f)
        assertTrue(NightLight.energy(launch + .3f) < peak / 3)
        assertTrue(NightLight.energy(launch + 1f) > 0f)
        assertEquals(0f, NightLight.energy(FireworkTiming.ShotSeconds))
        for (i in 1..220) assertTrue(NightLight.energy(launch+i*.01f) <= NightLight.energy(launch+(i-1)*.01f))
    }

    @Test fun colorRetainsHueWithoutCrushingShadows() {
        assertTrue(NightLight.channel(0) > 0f)
        assertTrue(NightLight.channel(37) < NightLight.channel(140))
        assertEquals(1f, NightLight.channel(255), .0001f)
    }
}
