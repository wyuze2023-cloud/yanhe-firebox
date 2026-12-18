package app.yanhe.fireworks

import app.yanhe.fireworks.content.FireworkTiming
import app.yanhe.fireworks.content.NightLight
import app.yanhe.fireworks.content.BurstShape
import app.yanhe.fireworks.content.FireworkSmoke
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

    @Test fun terrainHoldsColourAndFadesBeforeTheNextLaunch() {
        fun terrain(t: Float, count: Int = 1, remaining: Float = 4f) =
            NightLight.reflectedEnergy(FireworkTiming.LaunchSeconds + t, BurstShape.Sphere, count, remaining)
        assertEquals(0f, terrain(-.001f), 0f)
        assertEquals(.29f, terrain(0f), .0001f)
        assertTrue(terrain(1f) > .055f)
        assertTrue(terrain(2f) > .008f)
        assertEquals(0f, terrain(2.61f), 0f)
        assertTrue(terrain(2f, remaining = .15f) < terrain(2f))
        assertEquals(0f, terrain(2.15f, remaining = 0f), 0f)
        for (i in 1..270) assertTrue(terrain(i / 100f) <= terrain((i-1) / 100f))
        for (n in 2..3) {
            assertTrue(terrain(0f, n) * n in .40f.. .46f)
            for (i in 1..260) assertTrue(terrain(i / 100f, n) * n <= .46f)
        }
        assertTrue(FireworkSmoke.illumination(2f, 2f, 0f) > 0f)
        assertTrue(NightLight.floorLight(FireworkTiming.LaunchSeconds + 1.65f) > 0f)
        assertEquals(0f, NightLight.floorLight(FireworkTiming.ShotSeconds), 0f)
    }

    @Test fun colorRetainsHueWithoutCrushingShadows() {
        assertTrue(NightLight.channel(0) > 0f)
        assertTrue(NightLight.channel(37) < NightLight.channel(140))
        assertEquals(1f, NightLight.channel(255), .0001f)
    }
}
