package app.yanhe.fireworks

import app.yanhe.fireworks.content.computeFieldAppearance
import app.yanhe.fireworks.content.computeStagePlacement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FireworkFieldAppearanceTest {
    @Test
    fun compactStageMovesContinuouslyIntoExpandedViewingArea() {
        val compact = computeStagePlacement(0f)
        val halfway = computeStagePlacement(0.5f)
        val expanded = computeStagePlacement(1f)
        assertEquals(1.15f, compact.y, 1e-4f)
        assertEquals(-1.8f, compact.z, 1e-4f)
        assertEquals(0.92f, expanded.y, 1e-4f)
        assertEquals(-2.8f, expanded.z, 1e-4f)
        assertEquals((compact.y + expanded.y) / 2f, halfway.y, 1e-4f)
        assertEquals((compact.z + expanded.z) / 2f, halfway.z, 1e-4f)
    }

    @Test
    fun stagePlacementClampsExpansionToSupportedRange() {
        val compact = computeStagePlacement(-1f)
        val expanded = computeStagePlacement(2f)
        assertEquals(1.15f, compact.y, 1e-4f)
        assertEquals(-1.8f, compact.z, 1e-4f)
        assertEquals(0.92f, expanded.y, 1e-4f)
        assertEquals(-2.8f, expanded.z, 1e-4f)
    }

    @Test
    fun desktopScaleKeepsPlinthAndMarkersReadable() {
        val normal = computeFieldAppearance(expansion = 0f, showcase = false)
        assertTrue(normal.coreVisible)
        assertEquals(0.82f, normal.coreOpacity, 1e-4f)
        assertEquals(0.88f, normal.padOpacity, 1e-4f)
        assertEquals(0.88f, normal.markerOpacity, 1e-4f)
    }

    @Test
    fun expandedShowcaseHidesPlinthAndSoftensPadAndMarkers() {
        val expandedNormal = computeFieldAppearance(expansion = 1f, showcase = false)
        val expandedShowcase = computeFieldAppearance(expansion = 1f, showcase = true)
        assertFalse(expandedNormal.coreVisible)
        assertFalse(expandedShowcase.coreVisible)
        assertEquals(0f, expandedShowcase.coreOpacity, 1e-4f)
        assertTrue(expandedShowcase.padOpacity < expandedNormal.padOpacity)
        assertTrue(expandedShowcase.markerOpacity < expandedNormal.markerOpacity)
        assertTrue(expandedShowcase.padOpacity in 0.18f..0.28f)
        assertTrue(expandedShowcase.markerOpacity in 0.18f..0.26f)
    }

    @Test
    fun clampsOutOfRangeExpansionValues() {
        val low = computeFieldAppearance(expansion = -0.5f, showcase = true)
        val zero = computeFieldAppearance(expansion = 0f, showcase = true)
        val high = computeFieldAppearance(expansion = 1.5f, showcase = true)
        val one = computeFieldAppearance(expansion = 1f, showcase = true)
        assertEquals(zero, low)
        assertEquals(one, high)
    }
}
