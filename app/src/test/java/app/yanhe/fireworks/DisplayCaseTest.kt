package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class DisplayCaseTest {
    @Test fun paletteAndRecipeReachTheMeshInRgbaByteOrder() {
        assertEquals(0x2fadff, meshRgb(ShotPalette.Gold.spark))
        assertEquals(0xff8c25, meshRgb(ShotPalette.Blue.spark))
        assertEquals(0x48bcff, meshRgb(0xffbc48))
        val recipe = FireworkRecipe(FireworkPattern.WillowRain, 0xfbbf24, 0x3880f0,
            0xf3a120, 1f, .5f, 0f, .05f)
        assertEquals(0x24bffb, meshRgb(recipe.colorAt(0f, false)))
        assertEquals(0xf08038, meshRgb(recipe.colorAt(1f, false)))
        assertEquals(0x20a1f3, meshRgb(recipe.colorAt(.5f, true)))
    }

    @Test fun tableContactFollowsTheScaledCaseThenTheExposedLaunchPad() {
        for (step in 0..100) {
            val t = step / 100f
            val scale = DisplayCase.fieldScale(t, true)
            val lift = DisplayCase.tableLift(t)
            if (t <= .38f) assertEquals(0f, lift + scale * DisplayCase.Base, .00001f)
            if (t >= .50f) assertEquals(0f, lift + scale * DisplayCase.Pad, .00001f)
            if (step > 0) assertTrue(abs(lift - DisplayCase.tableLift((step-1)/100f)) < .013f)
        }
    }

    @Test fun caseIsInsideTheVolumeAndUsesValidNonDegenerateTriangles() {
        val mesh = DisplayCase.geometry()
        assertTrue(mesh.vertices.size in 1..65535)
        assertEquals(0, mesh.indices.size % 3)
        for (v in mesh.vertices) {
            assertTrue(abs(v.x * DisplayCase.PreviewScale) < .45f)
            assertTrue(abs(v.z * DisplayCase.PreviewScale) < .45f)
            assertTrue(abs(v.y * DisplayCase.PreviewScale + DisplayCase.PreviewY) < .45f)
        }
        for ((a,b,c) in mesh.indices.chunked(3)) {
            val p = mesh.vertices[a]
            val q = mesh.vertices[b]
            val r = mesh.vertices[c]
            val ux = q.x-p.x
            val uy = q.y-p.y
            val uz = q.z-p.z
            val vx = r.x-p.x
            val vy = r.y-p.y
            val vz = r.z-p.z
            assertTrue(abs(uy*vz-uz*vy) + abs(uz*vx-ux*vz) + abs(ux*vy-uy*vx) > 1e-11f)
        }
    }

    @Test fun centreIsClearAndTheStageUncoversBeforeHalfExpansion() {
        val window = DisplayCase.geometry().vertices.filter {
            it.z > .50f && abs(it.x) < .45f && it.y in 0f..0.78f
        }
        assertTrue(window.isNotEmpty())
        assertTrue(window.all { it.rgba ushr 24 < 16 })
        assertEquals(1f, DisplayCase.opacity(0f), 0f)
        assertEquals(0f, DisplayCase.opacity(.38f), 0f)
        for (i in 1..100) assertTrue(DisplayCase.opacity(i/100f) <= DisplayCase.opacity((i-1)/100f))
    }

    @Test fun launchReflectionHasTwoPeaksAndEndsBeforeNextShot() {
        val launch = FireworkTiming.LaunchSeconds
        assertTrue(DisplayCase.poolIntensity(0f) > 0f)
        assertTrue(DisplayCase.poolIntensity(launch - .001f) < .01f)
        assertTrue(DisplayCase.poolIntensity(launch) > DisplayCase.poolIntensity(0f))
        assertEquals(0f, DisplayCase.poolIntensity(FireworkTiming.ShotSeconds), 0f)
    }

    @Test fun compactCaseAndControlsHaveSeparateFrontViewsAndExpandedFieldRecentres() {
        val stage = computeStagePlacement(0f)
        val scale = DisplayCase.fieldScale(0f, false)
        val panel = controlPosition(0f)
        val expandedPanel = controlPosition(1f)
        assertEquals(panel.x, expandedPanel.x, 1e-5f)
        assertTrue(expandedPanel.y < panel.y)
        assertEquals(expandedPanel, controlPosition(2f))
        // Project rays onto a plane one metre in front of the stage viewer.
        val left = (stage.x - scale * DisplayCase.HalfWidth) / (-stage.z - scale * DisplayCase.HalfDepth)
        assertTrue(left > (panel.x + .43f) / -panel.z)
        assertEquals(0f, computeStagePlacement(1f).x, 1e-5f)
        assertEquals(1f, DisplayCase.fieldScale(0f, true), 1e-5f)
        for (anchored in listOf(false, true)) {
            assertEquals(3.2f, DisplayCase.fieldScale(1f, anchored), 1e-5f)
        }
    }
}
