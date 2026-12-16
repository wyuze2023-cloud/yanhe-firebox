package app.yanhe.fireworks

import app.yanhe.fireworks.content.GuideStop
import app.yanhe.fireworks.content.SpatialGuide
import org.junit.Assert.*
import org.junit.Test

class SpatialGuideTest {
    @Test fun directStageDoesNotConsumeTheCaseTip() {
        val guide = SpatialGuide()
        guide.restart()
        guide.finish(GuideStop.Home)
        guide.finish(GuideStop.Sky)
        assertFalse(guide.wants(GuideStop.Home))
        assertFalse(guide.wants(GuideStop.Sky))
        assertTrue(guide.wants(GuideStop.Case))
    }

    @Test fun dismissalIsIndependentAndReplayRestoresAllStops() {
        val guide = SpatialGuide()
        guide.restart()
        repeat(2) { guide.finish(GuideStop.Case) }
        assertFalse(guide.wants(GuideStop.Case))
        assertTrue(guide.wants(GuideStop.Sky))
        guide.skip()
        assertTrue(GuideStop.entries.none(guide::wants))
        guide.restart()
        assertTrue(GuideStop.entries.all(guide::wants))
    }
}
