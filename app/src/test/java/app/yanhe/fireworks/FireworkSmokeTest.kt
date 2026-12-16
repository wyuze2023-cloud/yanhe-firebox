package app.yanhe.fireworks

import app.yanhe.fireworks.content.FireworkSmoke
import org.junit.Assert.*
import org.junit.Test

class FireworkSmokeTest {
    @Test fun cloudsDisperseWithinThePoolBudget() {
        assertEquals(0f, FireworkSmoke.density(-1f))
        assertTrue(FireworkSmoke.density(.4f) > FireworkSmoke.density(5f))
        assertTrue(FireworkSmoke.density(5f) > 0f)
        assertEquals(0f, FireworkSmoke.density(3f * FireworkSmoke.Banks))
    }

    @Test fun finalCloudFadesBeforePlaybackStops() {
        assertEquals(1f, FireworkSmoke.endFade(1f))
        assertEquals(.5f, FireworkSmoke.endFade(.425f))
        assertEquals(0f, FireworkSmoke.endFade(0f))
    }

    @Test fun nextFlashRelightsDriftingSmoke() {
        val x = FireworkSmoke.drift(5f)
        assertTrue(x > 0f)
        val distant = FireworkSmoke.illumination(5f, 0f, .56f - x)
        assertTrue(distant > 0f)
        assertTrue(distant < FireworkSmoke.illumination(5f, 0f, 0f))
        assertEquals(0f, FireworkSmoke.illumination(5f, 5f, 0f))
    }
}
