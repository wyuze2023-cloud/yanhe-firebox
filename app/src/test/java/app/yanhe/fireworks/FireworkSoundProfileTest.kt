package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class FireworkSoundProfileTest {
    private fun shot(shape: BurstShape, seed: Int = 17) =
        ProgramShot(1, 1, shape, ShotPalette.Gold, LaunchPosition.Center, seed)

    @Test fun multiStageShapesAlwaysSelectTheirMatchingCue() {
        for (seed in listOf(-17, 0, 17, Int.MAX_VALUE)) {
            assertEquals(4, FireworkSoundVariation.forShot(shot(BurstShape.DoublePeony, seed)))
            assertEquals(5, FireworkSoundVariation.forShot(shot(BurstShape.Crossette, seed)))
            assertEquals(6, FireworkSoundVariation.forShot(shot(BurstShape.Crackling, seed)))
        }
    }

    @Test fun allShapesHaveValidDeterministicProfilesAndAllEightCuesAreReachable() {
        val choices = BurstShape.entries.flatMap { shape ->
            (0..20).map { seed ->
                val selected = FireworkSoundVariation.forShot(shot(shape, seed))
                assertEquals(selected, FireworkSoundVariation.forShot(shot(shape, seed)))
                assertTrue(selected in 0 until FireworkSoundVariation.Count)
                selected
            }
        }
        assertEquals((0 until FireworkSoundVariation.Count).toSet(), choices.toSet())
    }

    @Test fun depthPairSharesFourNearFamiliesAndKeepsEightDistinctFarTracks() {
        val nearFiles = listOf(1, 2, 3, 4, 1, 3, 3, 2)
        val companions = mutableSetOf<String>()
        assertEquals(2, FireworkSpatialMix.EmberCount)
        assertEquals(2, FireworkSpatialMix.DepthCount)
        assertEquals(3, FireworkSpatialMix.NearLane)
        assertEquals(4, FireworkSpatialMix.FarLane)
        for (profile in 0 until FireworkSoundVariation.Count) {
            val near = FireworkSpatialMix.depthAssetFile(profile, 3)
            val far = FireworkSpatialMix.depthAssetFile(profile, 4)
            assertEquals("near-${nearFiles[profile]}.wav", near)
            assertEquals("far-${profile + 1}.wav", far)
            companions += near
            companions += far
        }
        assertEquals(12, companions.size)
    }

    @Test fun companionLevelsAndLifetimeLeaveTheOriginalMixIntact() {
        assertEquals(.78f, FireworkSpatialMix.MainLevel, 0f)
        assertEquals(.58f, FireworkSpatialMix.companionLevel(1), 0f)
        assertEquals(.58f, FireworkSpatialMix.companionLevel(2), 0f)
        assertEquals(.25f, FireworkSpatialMix.companionLevel(3), 0f)
        assertEquals(.72f, FireworkSpatialMix.companionLevel(4), 0f)
        assertFalse(FireworkSpatialMix.active(-.001f))
        assertTrue(FireworkSpatialMix.active(0f))
        assertTrue(FireworkSpatialMix.active(2.599f))
        assertFalse(FireworkSpatialMix.active(2.60f))
    }

    @Test fun invalidProfilesAndCrossedCompanionLanesFailBeforeLoading() {
        for (profile in listOf(-1, FireworkSoundVariation.Count)) {
            for (lane in 3..4) assertThrows(IllegalArgumentException::class.java) {
                FireworkSpatialMix.depthAssetFile(profile, lane)
            }
        }
        for (lane in listOf(0, 1, 2, 5)) assertThrows(IllegalArgumentException::class.java) {
            FireworkSpatialMix.depthAssetFile(0, lane)
        }
        for (lane in 3..4) assertThrows(IllegalArgumentException::class.java) {
            FireworkSpatialMix.assetFile(0, lane)
        }
        for (lane in listOf(0, 5)) assertThrows(IllegalArgumentException::class.java) {
            FireworkSpatialMix.companionLevel(lane)
        }
    }

    @Test fun threeBakedPitchesMapToTwentyFourUniqueAssetsWithoutChangingCentreNames() {
        assertEquals(3, FireworkSoundVariation.PitchCount)
        assertEquals(24, FireworkSoundVariation.AssetCount)
        val indexes = mutableSetOf<Int>()
        val filenames = mutableSetOf<String>()
        for (profile in 0 until FireworkSoundVariation.Count) {
            val stem = if (profile == 0) "firework" else "firework-${profile + 1}"
            assertEquals("$stem-low.wav", FireworkSoundVariation.assetFile(profile, 0))
            assertEquals("$stem.wav", FireworkSoundVariation.assetFile(profile, 1))
            assertEquals("$stem-high.wav", FireworkSoundVariation.assetFile(profile, 2))
            for (pitch in 0 until FireworkSoundVariation.PitchCount) {
                indexes += FireworkSoundVariation.assetIndex(profile, pitch)
                filenames += FireworkSoundVariation.assetFile(profile, pitch)
            }
        }
        assertEquals((0 until FireworkSoundVariation.AssetCount).toSet(), indexes)
        assertEquals(FireworkSoundVariation.AssetCount, filenames.size)
        assertEquals(-.5f, FireworkSoundVariation.pitchSemitones(0), 0f)
        assertEquals(0f, FireworkSoundVariation.pitchSemitones(1), 0f)
        assertEquals(.5f, FireworkSoundVariation.pitchSemitones(2), 0f)
    }

    @Test fun allSixAscentStylesShareTheCentresThreePitchSuffixes() {
        assertEquals(6, FireworkSoundVariation.AscentCount)
        val files = mutableSetOf<String>()
        for (style in 0 until FireworkSoundVariation.AscentCount) {
            for ((pitch, suffix) in listOf("-low", "", "-high").withIndex()) {
                val name = FireworkSoundVariation.ascentFile(style, pitch)
                assertEquals("ascent-${style + 1}$suffix.wav", name)
                assertTrue(files.add(name))
            }
        }
        assertEquals(18, files.size)
        assertEquals(FireworkSoundVariation.AscentAssetCount, files.size)
        for ((style, pitch) in listOf(-1 to 1, 6 to 1, 0 to -1, 0 to 3)) {
            assertThrows(IllegalArgumentException::class.java) {
                FireworkSoundVariation.ascentFile(style, pitch)
            }
        }
    }

    @Test fun ascentExpiresAtTheBurstWhileLongerCompanionsContinue() {
        val burst = FireworkTiming.LaunchSeconds
        assertEquals(.85f, burst, 0f)
        assertEquals(.12f, FireworkSpatialMix.MainReverb, 0f)
        assertFalse(FireworkSoundVariation.ascentActive(-.001f))
        assertTrue(FireworkSoundVariation.ascentActive(0f))
        assertTrue(FireworkSoundVariation.ascentActive(burst - 1f / 48000f))
        assertFalse(FireworkSoundVariation.ascentActive(burst))
        assertFalse(FireworkSoundVariation.ascentActive(1f))
        assertTrue(FireworkSpatialMix.active(burst))
    }

    @Test fun oneAscentBagCoversAllProfilesWithoutRepeatingAcrossSixShotGroups() {
        val mixed = FireworkPitchShuffle(Random(9427))
        val single = FireworkPitchShuffle(Random(9427))
        val styles = List(180) { i ->
            mixed.next(i % FireworkSoundVariation.Count)
            single.next(0)
            val style = mixed.nextAscent()
            assertEquals(single.nextAscent(), style)
            style
        }
        styles.chunked(6).forEach { assertEquals((0..5).toSet(), it.toSet()) }
        styles.zipWithNext().forEach { (a, b) -> assertNotEquals(a, b) }
        assertTrue(styles.chunked(6).distinct().size > 1)
    }

    @Test fun drawingAscentStylesDoesNotDisturbThePerProfilePitchBags() {
        val withAscents = FireworkPitchShuffle(Random(9185))
        val noAscents = FireworkPitchShuffle(Random(9185))
        repeat(240) { i ->
            val profile = i % FireworkSoundVariation.Count
            assertEquals(noAscents.next(profile), withAscents.next(profile))
            withAscents.nextAscent()
        }
    }

    @Test fun eachProfileShufflesThreePitchesWithoutRepeatedNeighboursAcrossRefills() {
        val shuffle = FireworkPitchShuffle(Random(3719))
        for (profile in 0 until FireworkSoundVariation.Count) {
            val selected = List(90) { shuffle.next(profile) }
            selected.chunked(3).forEach { assertEquals(setOf(0, 1, 2), it.toSet()) }
            selected.zipWithNext().forEach { (before, after) -> assertNotEquals(before, after) }
        }
    }

    @Test fun injectedRandomReproducesInterleavedProfileChoices() {
        val first = FireworkPitchShuffle(Random(82137))
        val second = FireworkPitchShuffle(Random(82137))
        val perProfile = Array(FireworkSoundVariation.Count) { mutableListOf<Int>() }
        repeat(30) {
            for (profile in (0 until FireworkSoundVariation.Count).reversed()) {
                val pitch = first.next(profile)
                assertEquals(pitch, second.next(profile))
                perProfile[profile] += pitch
            }
        }
        perProfile.forEach { choices ->
            choices.chunked(3).forEach { assertEquals(setOf(0, 1, 2), it.toSet()) }
            choices.zipWithNext().forEach { (before, after) -> assertNotEquals(before, after) }
        }
    }

    @Test fun pitchMappingAndShuffleRejectOutOfRangeInputs() {
        val shuffle = FireworkPitchShuffle(Random(1))
        val invalidCalls = listOf<() -> Unit>(
            { FireworkSoundVariation.assetIndex(-1, 0) },
            { FireworkSoundVariation.assetIndex(8, 0) },
            { FireworkSoundVariation.assetFile(0, -1) },
            { FireworkSoundVariation.assetFile(0, 3) },
            { FireworkSoundVariation.pitchSemitones(3) },
            { shuffle.next(-1) },
            { shuffle.next(8) },
        )
        invalidCalls.forEach { invalid ->
            try {
                invalid()
                fail("Expected invalid audio profile or pitch to be rejected")
            } catch (_: IllegalArgumentException) {
                // Invalid values must fail before indexing a resource or shuffle bag.
            }
        }
    }

    @Test fun stagedEventsMatchVisualDelaysAndFinishInsideTheVisualWindow() {
        assertEquals(.672f, FireworkEventTiming.DoublePeonyDelay, .00001f)
        for (i in 0..19) {
            assertEquals(.696f + (i % 4) * .060f, FireworkEventTiming.crossetteDelay(i), .00001f)
            assertEquals(.552f + (i % 5) * .156f, FireworkEventTiming.cracklingDelay(i), .00001f)
            assertTrue(FireworkEventTiming.cracklingDelay(i) < FireworkTiming.FadeSeconds)
        }
        assertTrue(FireworkTiming.LaunchSeconds + FireworkEventTiming.cracklingDelay(4) < FireworkSpatialMix.EmberSeconds)
        assertTrue(FireworkSpatialMix.EmberSeconds < 3f)
    }

    @Test fun twoSalvoVoicesCoverTheEmissionInterval() {
        val interval = HandheldFireworkType.Gatling.effectProfile.intervalSeconds
        assertTrue(HandheldSoundClip.SalvoDurationSeconds <= 2 * interval)
    }

    @Test fun envelopeRampsUpAndFullyReleasesWithoutNegativeGain() {
        val envelope = HandheldSoundEnvelope()
        assertEquals(0f, envelope.gain, 0f)
        assertEquals(.5f, envelope.advance(.0175f, .2f), .00001f)
        assertEquals(1f, envelope.advance(.0175f, .2f), .00001f)
        envelope.release()
        assertEquals(.5f, envelope.advance(.1f, .2f), .00001f)
        assertEquals(0f, envelope.advance(.1f, .2f), .00001f)
        assertEquals(0f, envelope.advance(10f, .2f), 0f)
    }

    @Test fun repinchResumesFromCurrentGainAndResetIsImmediate() {
        val envelope = HandheldSoundEnvelope()
        envelope.advance(1f, .2f)
        envelope.release()
        envelope.advance(.05f, .2f)
        val fadingGain = envelope.gain
        envelope.hold()
        assertEquals(fadingGain, envelope.gain, 0f)
        assertFalse(envelope.releasing)
        assertTrue(envelope.advance(.01f, .2f) > fadingGain)
        envelope.reset()
        assertEquals(0f, envelope.gain, 0f)
        assertFalse(envelope.releasing)
    }

    @Test fun envelopeIsStableAcrossFrameRatesAndRejectsNegativeTime() {
        for (fps in listOf(30, 60, 90, 120)) {
            val envelope = HandheldSoundEnvelope()
            repeat(fps) { envelope.advance(1f / fps, .2f) }
            assertEquals(1f, envelope.gain, .00001f)
            assertEquals(1f, envelope.advance(-10f, .2f), 0f)
            envelope.release()
            repeat(fps) { envelope.advance(1f / fps, .2f) }
            assertEquals(0f, envelope.gain, 0f)
        }
    }
}
