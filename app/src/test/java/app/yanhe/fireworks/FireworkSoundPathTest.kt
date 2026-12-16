package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.*
import org.junit.Test

class FireworkSoundPathTest {
    private val shot = ProgramShot(1, 0, BurstShape.Sphere, ShotPalette.Gold, LaunchPosition.Left, 17)
    private val launch = FireworkTiming.LaunchSeconds
    private val recipe = FireworkRecipe(FireworkPattern.SpiralGalaxy, 0, 0, 0, 1f, .55f, 0f, .061f)

    private fun point(time: Float, lane: Int, item: ProgramShot = shot, pitch: Int = 1) =
        FireworkSoundPath.position(item, time, lane, pitch)

    private fun distance(a: SoundPoint, b: SoundPoint): Float {
        val x = a.x - b.x
        val y = a.y - b.y
        val z = a.z - b.z
        return sqrt(x * x + y * y + z * z)
    }

    @Test fun everyProfileUsesTwoDistinctShortResourcesInLoaderOrder() {
        val names = mutableSetOf<String>()
        for (profile in 0 until FireworkSoundVariation.Count) for (lane in 1..2) {
            assertEquals(names.size, FireworkSpatialMix.index(profile, lane))
            val name = FireworkSpatialMix.assetFile(profile, lane)
            assertEquals("ember-${profile + 1}-$lane.wav", name)
            assertTrue(names.add(name))
        }
        assertEquals(16, names.size)
        assertTrue(FireworkSpatialMix.active(0f))
        assertTrue(FireworkSpatialMix.active(launch + FireworkEventTiming.cracklingDelay(4)))
        assertFalse(FireworkSpatialMix.active(2.60f))
        assertFalse(FireworkSpatialMix.active(3f))
        assertTrue(FireworkSpatialMix.EmberSeconds < FireworkTiming.ShotSeconds)
        assertTrue(FireworkSpatialMix.EmberLevel in 0f..FireworkSpatialMix.MainLevel)
    }

    @Test fun centreTracksTheVisualLaunchAndStaysAtTheBurst() {
        for (position in LaunchPosition.entries) {
            val item = shot.copy(position = position)
            for (time in listOf(-1f, 0f, launch * .5f, launch, launch + 1f, 3.6f)) {
                val y = FireworkTiming.launchHeight(-.15f, time / launch)
                for (pitch in 0..2) assertEquals(SoundPoint(position.x, y, 0f), point(time, 0, item, pitch))
            }
        }
    }

    @Test fun twoWakesLagDuringAscentAndFanOutFromTheBurstWithoutAJunctionJump() {
        for (lane in 1..2) {
            assertTrue(point(launch / 2, lane).y < point(launch / 2, 0).y)
            assertEquals(point(0f, 0), point(0f, lane))
            assertEquals(0f, distance(point(launch, 0), point(launch, lane)), .00001f)
            assertTrue(distance(point(launch - .001f, lane), point(launch + .001f, lane)) < .003f)
            val centre = point(launch, 0)
            val radii = listOf(.06f, .18f, .45f, .65f).map { distance(centre, point(launch + it, lane)) }
            assertTrue(radii.zipWithNext().all { (a, b) -> b > a })
            assertTrue(radii.drop(1).all { it in 0.22f..0.43f })
        }
    }

    @Test fun eachPitchAndSeedSelectsStableOpposingSidesRegardlessOfQueryOrder() {
        val time = launch + .48f
        val a = point(time, 1)
        val b = point(time, 2)
        assertTrue(a.x < shot.position.x && b.x > shot.position.x)
        assertEquals(-a.z, b.z, .00001f)
        assertEquals(2 * shot.position.x, a.x + b.x, .00001f)
        assertEquals(b, point(time, 1, shot.copy(seed = 18)))
        assertEquals(b, point(time, 1, pitch = 0))
        assertEquals(b, point(time, 1, pitch = 2))
        point(launch, 1)
        assertEquals(a, point(time, 1))
    }

    @Test fun shapeAndRecipeAffectDepthFallAndMotionInsideTheLocalField() {
        val time = launch + 1f
        assertTrue(abs(point(time, 1, shot.copy(shape = BurstShape.Saturn)).z) >
            abs(point(time, 1, shot.copy(shape = BurstShape.Ring)).z))
        assertTrue(point(time, 1, shot.copy(shape = BurstShape.Willow)).y <
            point(time, 1, shot.copy(shape = BurstShape.Heart)).y)
        val still = shot.copy(recipe = recipe.copy(pattern = FireworkPattern.Crown))
        assertTrue(abs(point(time, 2, shot.copy(recipe = recipe)).z) > abs(point(time, 2, still).z))
        val extremes = listOf(null, recipe.copy(depth = .08f, gravity = .008f, spread = .65f),
            recipe.copy(depth = .85f, gravity = .15f, spread = 1.25f))
        for (shape in BurstShape.entries) for (settings in extremes) {
            val item = shot.copy(shape = shape, recipe = settings)
            for (lane in 1..2) {
                var last = point(0f, lane, item)
                for (step in 1..360) {
                    val p = point(step / 100f, lane, item)
                    assertTrue(abs(p.x - item.position.x) <= .48f && abs(p.z) <= .23f)
                    assertTrue(distance(p, last) < .03f)
                    last = p
                }
            }
        }
    }

    @Test fun launchPuffAndDepthTailsMeetAtTheVisualBurst() {
        val puff = point(.13f, 3)
        assertTrue(puff.z > .08f && puff.y < point(.13f, 0).y)
        assertTrue(point(.025f, 3).z < puff.z && point(.22f, 3).z < puff.z)
        assertEquals(point(.13f, 0), point(.13f, 4))
        for (lane in 3..4) {
            assertEquals(point(0f, 0), point(0f, lane))
            assertEquals(point(launch, 0), point(launch, lane))
            assertTrue(distance(point(launch - .001f, lane), point(launch + .001f, lane)) < .002f)
        }
    }

    @Test fun frontArcApproachesAndFallsWhileTheOppositeReflectionRecedes() {
        val centre = point(launch, 0)
        val near = point(launch + .65f, 3)
        val far = point(launch + .65f, 4)
        assertTrue(near.x < centre.x && far.x > centre.x)
        assertTrue(near.y < centre.y && far.y > centre.y)
        assertTrue(near.z > .29f && far.z < -.40f)
        val early = point(launch + .15f, 3)
        val late = point(launch + 1.2f, 3)
        assertTrue(early.z < near.z && late.z < near.z)
        assertTrue(early.x > near.x && late.x > near.x)
        assertTrue(late.y < near.y)
        val rearZ = listOf(.15f, .45f, .8f, 1.2f, 1.6f).map { point(launch + it, 4).z }
        assertTrue(rearZ.zipWithNext().all { (a, b) -> b < a })
        assertTrue(rearZ.last() in -0.70f..-0.50f)
    }

    @Test fun depthSideSelectionMirrorsTheArcWithoutChangingDistanceOrElevation() {
        val time = launch + .50f
        for (lane in 3..4) {
            val base = point(time, lane)
            val mirror = point(time, lane, pitch = 2)
            assertEquals(2f * shot.position.x, base.x + mirror.x, .00001f)
            assertEquals(base.y, mirror.y, 0f)
            assertEquals(base.z, mirror.z, 0f)
            assertEquals(mirror, point(time, lane, shot.copy(seed = 18)))
            val deep = point(time, lane, shot.copy(recipe = recipe.copy(depth = .85f)))
            assertTrue(abs(deep.z) > abs(base.z))
            assertTrue(abs(deep.x - shot.position.x) > abs(base.x - shot.position.x))
        }
    }

    @Test fun nearAndFarPathsStayContinuousAndBoundedAcrossAllRecipes() {
        for (pattern in FireworkPattern.entries) {
            val item = shot.copy(recipe = recipe.copy(pattern = pattern, depth = .85f, spread = 1.25f, gravity = .15f))
            for (lane in 3..4) {
                var last = point(0f, lane, item)
                for (step in 1..240) {
                    val p = point(step / 100f, lane, item)
                    assertTrue(abs(p.x - item.position.x) <= .43f)
                    assertTrue(if (lane == 3) p.z in 0f..0.33f else p.z in -0.70f..0f)
                    assertTrue(distance(p, last) < .03f)
                    last = p
                }
            }
        }
    }
}
