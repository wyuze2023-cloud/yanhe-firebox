package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import org.junit.Assert.*
import org.junit.Test

class StageEntranceTest {
    @Test fun caseReleasesSmoothlyAtHeadsetRefreshRates() {
        for (hz in listOf(60, 72, 90, 120)) {
            val frames = (StageEntrance.ExpandMs * hz + 999) / 1000
            var last = 0f
            var case = 1f
            for (frame in 0..frames) {
                val t = StageEntrance.entranceProgress(frame * 1000f / hz / StageEntrance.ExpandMs)
                assertTrue(t >= last && t <= 1f)
                assertTrue(t - last < .018f)
                assertTrue(DisplayCase.opacity(t) <= case)
                case = DisplayCase.opacity(t)
                last = t
            }
            assertEquals(1f, last, 0f)
            assertEquals(0f, case, 0f)
        }
    }

    @Test fun motionIsResponsiveWithoutSpeedingUpShowTime() {
        assertTrue(StageEntrance.CoverFadeMs < 150 && StageEntrance.PanelMs < 150)
        assertTrue(StageEntrance.SwitchMs < 300 && StageEntrance.ExpandMs <= 1100)
        assertEquals(.5f, StageEntrance.entranceProgress(.5f), .00001f)
        assertEquals(.85f, FireworkTiming.LaunchSeconds, .00001f)
        assertEquals(.39f, GroundCue.CandleBeat, .00001f)
    }

    @Test fun latePanoramaHasIndependentFadeAndMixedKeepsItsOwnMask() {
        assertEquals(0f, StageEntrance.skyOpacity(0f, true, 1f), 0f)
        assertEquals(.5f, StageEntrance.skyOpacity(.5f, true, 1f), .00001f)
        assertEquals(1f, StageEntrance.skyOpacity(1f, true, 0f), 0f)
        assertEquals(.46f, StageEntrance.skyOpacity(1f, false, .5f), .00001f)
        assertTrue(StageEntrance.MaxWaitMs >= StageEntrance.ExpandMs)
    }

    @Test fun roomSurvivesLateTextureCompletionAndNeverDimsTheControls() {
        for (ready in listOf(false, true)) {
            val target = StageEntrance.skyTarget(room = true, available = ready)
            assertEquals(0f, StageEntrance.skyOpacity(target, true, 1f), 0f)
        }
        assertEquals(0f, StageEntrance.skyTarget(false, false), 0f)
        assertEquals(1f, StageEntrance.skyTarget(false, true), 0f)
    }

    @Test fun onlyAnUninterruptedShowCanHideSettings() {
        for (phase in PlaybackPhase.entries) {
            assertEquals(phase == PlaybackPhase.Playing, StageEntrance.canSimplify(phase, "", false, false))
            for (tool in listOf("场地", "节目", "指尖")) {
                assertFalse(StageEntrance.canSimplify(phase, tool, false, false))
            }
            assertFalse(StageEntrance.canSimplify(phase, "", true, false))
            assertFalse(StageEntrance.canSimplify(phase, "", false, true))
        }
    }
}
