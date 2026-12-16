package app.yanhe.fireworks

import app.yanhe.fireworks.content.HandheldFireworkType
import app.yanhe.fireworks.content.HandheldSoundClip
import app.yanhe.fireworks.content.HandheldSparkCapacity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HandheldEffectProfileTest {
    @Test
    fun fiveHandheldEffectsHaveDistinctProfilesWithinTheSparkBuffer() {
        val profiles = HandheldFireworkType.entries.map { it.effectProfile }

        assertEquals(5, profiles.toSet().size)
        assertTrue(profiles.all { it.estimatedPeakSparks() <= HandheldSparkCapacity })
        assertTrue(profiles.all { it.batchSize * it.lifetimeSeconds / it.intervalSeconds >= 250f })
        assertEquals(5, HandheldFireworkType.LightPainting.effectProfile.bridgeSparksPerEmission)
        val otherProfiles = HandheldFireworkType.entries
            .filter { it != HandheldFireworkType.LightPainting }
            .map { it.effectProfile }
        assertTrue(otherProfiles.all { it.bridgeSparksPerEmission == 0 })
    }

    @Test
    fun handheldTypesMapToExpectedSpatialSoundClips() {
        assertEquals(HandheldSoundClip.Sparkle, HandheldSoundClip.forType(HandheldFireworkType.FairyWand))
        assertEquals(HandheldSoundClip.Painting, HandheldSoundClip.forType(HandheldFireworkType.LightPainting))
        assertEquals(HandheldSoundClip.Starfall, HandheldSoundClip.forType(HandheldFireworkType.StarfallScepter))
        assertEquals(HandheldSoundClip.Salvo, HandheldSoundClip.forType(HandheldFireworkType.Gatling))
        assertEquals(HandheldSoundClip.Flame, HandheldSoundClip.forType(HandheldFireworkType.FlameFan))
        assertEquals(5, HandheldFireworkType.entries.map(HandheldSoundClip::forType).toSet().size)
    }
}
