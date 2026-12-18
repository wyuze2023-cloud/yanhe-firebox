package app.yanhe.fireworks

import app.yanhe.fireworks.content.GuideStop
import app.yanhe.fireworks.content.SpatialGuide
import app.yanhe.fireworks.content.GuideTips
import app.yanhe.fireworks.content.PlaybackPhase
import org.junit.Assert.*
import org.junit.Test

class SpatialGuideTest {
    @Test fun homeFollowsTheActionAndDoesNotOfferUnavailableModelControls() {
        fun tip(panel: String = "", draft: Boolean = false, ready: Boolean = true,
                typed: Boolean = false, working: Boolean = false, loading: Boolean = false) =
            GuideTips.home(panel, draft, ready, typed, working, loading, ready || loading).detail
        assertTrue("试填示例" in tip())
        assertFalse("试填示例" in tip(ready = false))
        assertTrue("星河入室" in tip(ready = false, loading = true))
        assertTrue("AI 编排并预演" in tip(typed = true))
        assertTrue("取消" in tip(typed = true, working = true))
        assertTrue("另存节目" in tip(draft = true))
        assertFalse("另存节目" in tip(panel = "tune"))
        assertTrue("逐发调整" in tip(panel = "library"))
    }

    @Test fun caseUsesTheAvailableControlAndPrioritizesChangedProgram() {
        fun tip(phase: PlaybackPhase, shell: Boolean = true, changed: Boolean = false) =
            GuideTips.caseTip(shell, phase, changed).detail
        assertTrue("暂停节目" in tip(PlaybackPhase.Playing))
        assertTrue("继续节目" in tip(PlaybackPhase.Paused))
        assertTrue("恢复外壳" in tip(PlaybackPhase.Playing, shell = false))
        assertTrue("放映最新节目" in tip(PlaybackPhase.Finished, shell = false, changed = true))
        assertTrue("沉浸放映" in tip(PlaybackPhase.Finished))
    }

    @Test fun previewLeavesOneSaveHintForTheReturningDraft() {
        val guide = SpatialGuide()
        guide.restart()
        guide.finish(GuideStop.Home)
        guide.finish(GuideStop.Case)
        assertTrue(guide.wants(GuideStop.Draft))
        guide.finish(GuideStop.Draft)
        assertTrue(guide.wants(GuideStop.Sky))
        assertFalse(guide.wants(GuideStop.Draft))
    }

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
