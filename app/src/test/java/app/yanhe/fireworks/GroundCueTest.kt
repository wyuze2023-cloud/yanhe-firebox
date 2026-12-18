package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import app.yanhe.fireworks.data.ProgramCodec
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class GroundCueTest {
    private val stride = 18 * 16
    private fun buffer() = ByteBuffer.allocate(GroundCue.Slots * stride).order(ByteOrder.LITTLE_ENDIAN)
    private val first = FireworkProgram.default().shots.first()

    @Test fun midpointsAndChaseRespectTheThreePrimaryLanes() {
        assertEquals(-.175f, GroundCue.origin(-1), .00001f)
        assertEquals(.175f, GroundCue.origin(1), .00001f)
        val ports = listOf(LaunchPosition.Left.x, GroundCue.origin(-1), LaunchPosition.Center.x,
            GroundCue.origin(1), LaunchPosition.Right.x)
        val show = showLayout(1f, true, false)
        ports.zipWithNext().forEach { (left, right) ->
            assertEquals(1.3125f, (right - left) * show.fieldScale, .00001f)
        }
        for (formation in SalvoFormation.entries) {
            val cue = GroundCue(listOf(first.copy(formation = formation)), 0)
            for (side in listOf(-1, 1)) {
                val wing = if (side == -1) LaunchPosition.Left else LaunchPosition.Right
                assertEquals((formation.delay(wing) + formation.delay(LaunchPosition.Center)) / 2,
                    cue.offset(side), .00001f)
            }
        }
    }

    @Test fun sampledPairsAreMirroredAndFadeWithoutAnAerialBreak() {
        val b = buffer()
        for (style in GroundStyle.entries) {
            val pair = listOf(first, first.copy(id = 2, position = LaunchPosition.Right))
            val cue = GroundCue(pair, style.ordinal)
            assertEquals(style, cue.style)
            var high = 0f
            var depth = 0f
            var lit = 0
            for (frame in 0..180) {
                cue.write(b, frame / 90f, 1f)
                for (i in 0 until GroundCue.Slots / 2) {
                    val l = i * stride
                    val r = l + b.capacity() / 2
                    assertEquals(b.getInt(l+12), b.getInt(r+12))
                    if (b.getInt(l+12) ushr 24 == 0) continue
                    assertTrue(frame in 1..179)
                    assertEquals(-b.getFloat(l), b.getFloat(r), .00001f)
                    assertEquals(b.getFloat(l+4), b.getFloat(r+4), .00001f)
                    assertEquals(b.getFloat(l+8), b.getFloat(r+8), .00001f)
                    val y = b.getFloat(l+4) - GroundCue.Base
                    assertTrue(y in 0f.. .59f)
                    high = maxOf(high, y)
                    depth = maxOf(depth, abs(b.getFloat(l+8)))
                    lit++
                }
            }
            println("$style peak=$high")
            assertTrue(high > .42f && depth > .01f && lit > 1000)
            val replay = buffer()
            GroundCue(pair, style.ordinal).write(replay, .53f, .46f)
            cue.write(b, .53f, .46f)
            assertEquals(replay, b)
        }
    }

    @Test fun showcaseInterleavesBothSidesAndEndsWithAllFiveLanesTogether() {
        val cues = FireworkProgram.showcase().shots.groupBy { it.seconds }.values
            .mapIndexed { index, shots -> GroundCue(shots, index) }
        val b = buffer()
        for ((index, cue) in cues.withIndex()) {
            for (side in listOf(-1, 1)) {
                val start = when (index) {
                    1 -> if (side == -1) .195f else .39f
                    2 -> FireworkTiming.LaunchSeconds
                    4 -> if (side == -1) .195f else .39f
                    else -> 0f
                }
                val base = if (side < 0) 0 else b.capacity() / 2
                fun lit(t: Float): Boolean {
                    cue.write(b, t, 1f)
                    return (base until base + b.capacity() / 2 step stride).any { b.getInt(it + 12) ushr 24 > 0 }
                }
                assertEquals(start, cue.offset(side), .00001f)
                assertFalse(lit(start - .01f))
                assertTrue(lit(start + .07f))
                assertTrue(cue.activeAt(start + .07f))
                assertFalse(cue.activeAt(GroundCue.Duration))
                assertFalse(lit(GroundCue.Duration))
            }
        }
        assertTrue(GroundCue.Duration < 3f)
    }

    @Test fun lateCandleRetainsAttackOrSkipsTheBeatWithoutBunching() {
        assertEquals(0f, GroundSound.startAt(GroundStyle.Candle, .090f), 0f)
        assertEquals(-1f, GroundSound.startAt(GroundStyle.Candle, .182f), 0f)
        assertEquals(.090f, GroundSound.startAt(GroundStyle.Fountain, .090f), 0f)
        assertEquals(.182f, GroundSound.startAt(GroundStyle.Lance, .182f), 0f)
    }

    @Test fun audioFollowsEachCandleEvenAcrossSkippedFramesAndPause() {
        val cue = GroundCue(listOf(first), 1)
        assertEquals(GroundStyle.Candle, cue.style)
        for (side in listOf(-1, 1)) {
            val onset = cue.offset(side)
            fun beat(t: Float) = GroundSound.beat(cue.style, t - onset)
            assertEquals(-1, beat(onset - .001f))
            assertEquals(0, beat(onset + .01f))
            assertEquals(-1, beat(onset + .31f))
            assertEquals(2, beat(onset + .79f))
            assertEquals(-1, beat(onset + 1.18f))
            val takes = (0..2).map { GroundSound.take(cue, side, it) }
            assertEquals(setOf(0, 1, 2), takes.toSet())
            for (i in 0..2) assertNotEquals(takes[i], GroundSound.take(cue, -side, i))
        }
    }

    @Test fun allGroundSoundsDuckForTheFullVolleyAndFinishInTheirRound() {
        val rounds = FireworkProgram.showcase().shots.groupBy { it.seconds }.values +
            ShowDirector.tideShow.shots.groupBy { it.seconds }.values
        rounds.forEachIndexed { i, shots ->
            val cue = GroundCue(shots, i)
            assertEquals(1f, GroundSound.gain(cue, 0f), .0001f)
            for (shot in shots) {
                val report = shot.delaySeconds + FireworkTiming.LaunchSeconds
                assertEquals(.36f, GroundSound.gain(cue, report), .0001f)
            }
            assertEquals(1f, GroundSound.gain(cue, cue.lastBurst + .22f), .0001f)
            for (side in listOf(-1, 1)) {
                assertEquals(-1, GroundSound.beat(cue.style, 3f - cue.offset(side)))
                assertEquals(0, GroundSound.beat(cue.style, 0f))
                assertNotEquals(GroundSound.take(cue, side, 0), GroundSound.take(cue, -side, 0))
            }
        }
    }

    @Test fun allPaletteNamesRoundTripAndBasicColorsAreEditable() {
        val original = FireworkProgram.default()
        var current = ShotPalette.Gold
        val seen = mutableSetOf<ShotPalette>()
        repeat(ShotPalette.entries.size) {
            assertTrue(seen.add(current))
            val show = original.inPalette(current)
            assertEquals(show, ProgramCodec.decode(ProgramCodec.encodeProgram(show)).active.program)
            val edited = DirectorDraft(original, 0).applyCommand(
                """{"op":"改","发":1,"形":"环","色":"${current.token}"}""", null)
            assertEquals(current, edited.shot.palette)
            current = current.next()
        }
        assertEquals(ShotPalette.Gold, current)
        assertEquals(9, seen.map { it.spark }.distinct().size)
    }

    @Test fun namedFlameTintsKeepTheRequestedSalvoSize() {
        val labels = listOf("暖金", "冰蓝", "锶红", "钡绿", "铜蓝", "钠黄", "钙橙", "紫罗兰", "银白")
        for ((label, palette) in labels.zip(ShotPalette.entries)) {
            val plan = SpatialShow.parse("五发最后两发${label}扇形齐射")
            assertEquals(SpatialShow.Group(SalvoFormation.Fan, palette, 2), plan.finale)
        }
    }

    @Test fun curatedShowIncludesAllFlameTintsAcrossExamples() {
        val shots = FireworkProgram.showcase().shots + ShowDirector.tideShow.shots
        assertEquals(ShotPalette.entries.toSet(), shots.filter { it.recipe == null }.map { it.palette }.toSet())
        val draft = ShowDirector.arrangeV2("三发", "3|渐快|铜蓝环|白心|绿菊")
        assertEquals(listOf(ShotPalette.Copper, ShotPalette.Barium, ShotPalette.Silver),
            draft.program.shots.map { it.palette })
    }
}
