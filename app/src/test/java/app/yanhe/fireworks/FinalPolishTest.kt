package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import org.junit.Assert.*
import org.junit.Test

class FinalPolishTest {
    @Test fun volumeDisposalCannotUnregisterActiveStage() {
        val events = mutableListOf<String>()
        val system = PlaybackRegistration({ events += "on" }, { events += "off" })
        system.acquire() // volume
        system.acquire() // stage
        system.release() // volume disappears
        assertEquals(listOf("on"), events)
        system.release()
        system.acquire() // direct entry from home
        system.release()
        assertEquals(listOf("on", "off", "on", "off"), events)
    }

    @Test fun completedOrFailedPlaybackCannotResumeWithNoClock() {
        val player = ProgramPlayback()
        player.togglePause()
        assertEquals(PlaybackPhase.Idle, player.phase)
        player.play(FireworkProgram.default())
        player.togglePause()
        assertEquals(PlaybackPhase.Paused, player.phase)
        player.fail()
        player.togglePause()
        assertEquals(PlaybackPhase.Failed, player.phase)
    }

    @Test fun previewCounterFollowsDelayedCuesAndIgnoresAnOldClock() {
        val show = ShowDirector.tideShow
        val player = ProgramPlayback()
        player.play(show)
        val clock = player.run!!
        clock.advance(19.01f) {}
        player.update(clock)
        assertEquals(5, player.launched)
        clock.advance(.40f) {}
        player.update(clock)
        assertEquals(6, player.launched)
        player.play(show)
        player.update(clock)
        assertEquals(0, player.launched)
        assertEquals(0, player.seconds)
    }

    @Test fun soloAndLongCoversRemainBoundedAndDeterministic() {
        val shot = FireworkProgram.default().shots.first()
        val long = FireworkProgram(List(60) { shot.copy(id = it + 1, seconds = it * 3) })
        assertTrue(long.valid())
        for (show in listOf(FireworkProgram(listOf(shot)), long, FireworkProgram.default(), ShowDirector.tideShow)) {
            val cover = coverBlooms(show)
            assertEquals(cover, coverBlooms(show))
            assertEquals(minOf(3, show.shots.size), cover.size)
            assertTrue(cover.all { it.x in .57f.. .90f && it.y in .25f.. .68f })
            assertEquals(cover.size, cover.map { it.shot.id }.distinct().size)
        }
        assertEquals(setOf(1, 30, 60), coverBlooms(long).map { it.shot.id }.toSet())
    }

    @Test fun finalePreservesLanesChaseAndPalette() {
        val tide = ShowDirector.tideShow
        assertEquals(32, tide.shots.size)
        assertEquals(16, tide.shots.distinctBy { it.seconds }.size)
        val show = tide.withFormation(tide.shots.lastIndex, SalvoFormation.Rightward)!!
        val cover = coverBlooms(show.inPalette(ShotPalette.Blue)).sortedBy { it.start }
        assertEquals(LaunchPosition.entries.toList(), cover.map { it.shot.position })
        assertTrue(cover.zipWithNext().all { (a, b) -> a.x < b.x && a.start < b.start })
        assertTrue(cover.all { it.shot.palette == ShotPalette.Blue })
        assertEquals(LaunchPosition.entries.reversed(),
            coverBlooms(show.mirrored()).sortedBy { it.start }.map { it.shot.position })
    }

    @Test fun allRecipeProjectionsHaveTheirOwnSilhouette() {
        val sample = ShowDirector.tideShow.shots.first { it.recipe != null }
        val silhouettes = FireworkPattern.entries.map { pattern ->
            val shot = sample.copy(recipe = sample.recipe!!.copy(pattern = pattern))
            val sparks = shot.coverSparks()
            assertEquals(sparks, shot.coverSparks())
            assertTrue(sparks.all { it.displacement.getDistance() < .7f && it.thickness > 0f })
            sparks.map { it.displacement }
        }
        assertEquals(FireworkPattern.entries.size, silhouettes.distinct().size)
    }

    @Test fun rimHighlightsStayOnBevelsAndFadeBeforeNextRound() {
        val peak = FireworkTiming.LaunchSeconds
        for (lane in LaunchPosition.entries) {
            val mesh = DisplayCase.rimGeometry(lane)
            assertTrue(mesh.indices.all { it in mesh.vertices.indices })
            assertTrue(mesh.vertices.all { it.y <= DisplayCase.Floor + .01f || it.y >= DisplayCase.Top - .04f })
            val bright = mesh.vertices.maxBy { it.rgba and 255 }
            assertEquals(lane.x * 1.47f, bright.x, .03f)
        }
        for (shape in BurstShape.entries) {
            assertEquals(0f, DisplayCase.rimIntensity(-.05f, shape, 3))
            assertEquals(0f, DisplayCase.rimIntensity(3f, shape, 3))
            val solo = DisplayCase.rimIntensity(peak, shape, 1)
            assertTrue(solo in .4f.. .5f)
            assertTrue(DisplayCase.rimIntensity(peak, shape, 3) < solo)
        }
    }
}
