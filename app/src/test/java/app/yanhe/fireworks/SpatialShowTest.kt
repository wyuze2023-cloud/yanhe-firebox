package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import app.yanhe.fireworks.data.ProgramCodec
import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue
import java.io.File
import org.json.JSONObject

class SpatialShowTest {
    private val six = "6|渐快|星河|潮汐|蓝环|蓝土星|蓝菊|蓝球"

    @Test fun replayQuantizedModelThroughAppCompiler() {
        val root = System.getenv("YANHE_GGUF_REPLAY")
        assumeTrue(root != null)
        var compiled = 0
        for ((split,size) in mapOf("legacy" to 12,"art" to 16,"correction" to 8,"oral2" to 12,"free" to 12)) {
            val rows = File(root!!,"gguf3-$split.jsonl").readLines()
            assertEquals(size, rows.size)
            for (line in rows) {
                val row = JSONObject(line)
                val text = row.getString("text")
                val result = runCatching { SpatialShow.parse(text).arrange(row.getString("raw"),true) }
                val checks = row.getJSONObject("score")
                val expected = checks.getBoolean("valid") && checks.optBoolean("count",true)
                assertEquals("$text ${result.exceptionOrNull()}",expected,result.isSuccess)
                result.getOrNull()?.let {
                    assertTrue(it.program.valid())
                    assertEquals(it.program,ProgramCodec.decode(ProgramCodec.encodeProgram(it.program)).active.program)
                    compiled++
                }
            }
        }
        println("Q4_0 compiled=$compiled/60")
    }

    @Test fun spokenSweepAndFinaleCompileIntoTwoSeparateRounds() {
        val plan = SpatialShow.parse("海上日出，六发，先从左到右依次放，最后三发金色齐射")
        assertEquals("海上日出，六发",plan.prompt)
        val show = plan.arrange(six,true).program
        assertTrue(show.valid())
        assertEquals(listOf(1,1,1,5,5,5),show.shots.map { it.seconds })
        val rounds = ProgramClock(show).rounds
        assertEquals(LaunchPosition.entries,rounds.first().map { it.position })
        assertTrue(rounds.first().all { it.formation == SalvoFormation.Rightward })
        assertTrue(rounds.last().all { it.formation == SalvoFormation.Flat && it.palette == ShotPalette.Gold })
        assertEquals(ShotPalette.Gold.spark,rounds.last().last().recipe?.primaryColor)
        assertEquals(LaunchPosition.Center,rounds.last().last().position)
        assertEquals(show,ProgramCodec.decode(ProgramCodec.encodeProgram(show)).active.program)
    }

    @Test fun deployedModelExampleKeepsMotifsAndCorrectsDawnColors() {
        val raw = "6|渐快|金菊|金雨|蓝球|金棕榈|皇冠|金分裂"
        val example = SpatialShow.parse("海上日出，六发，先从左到右依次放，最后三发金色齐射")
        val shots = example.arrange(raw,true).program.shots
        assertTrue(shots.take(3).all { it.palette == ShotPalette.Blue })
        assertTrue(shots.takeLast(3).all { it.palette == ShotPalette.Gold })
        assertEquals(FireworkPattern.Crown, shots[3].recipe?.pattern)
        assertEquals(FireworkPattern.WillowRain,shots.last().recipe?.pattern)
        val override = SpatialShow.parse("日出，六发，金菊开场")
        assertEquals(ShotPalette.Gold,override.arrange(raw,true).program.shots.first().palette)
    }

    @Test fun preserveUnstructuredPromptsAndLegacyFallback() {
        val plain="月夜，三发，慢慢放"
        assertEquals(plain,SpatialShow.parse(plain).prompt)
        val plan=SpatialShow.parse("新年，先从右到左依次绽放，最后三发金色烟花同时压轴")
        assertEquals(6,plan.count)
        val shots=plan.arrange("紧凑|蓝球|蓝环|蓝菊|金柳|金心|星河",false).program.shots
        assertEquals(LaunchPosition.Right,shots.first().position)
        assertEquals(SalvoFormation.Leftward,shots.first().formation)
        assertEquals(ShotPalette.Gold,shots.last().palette)
    }

    @Test fun twoLaneFanAndInvalidConstraints() {
        val request=SpatialShow.parse("五发最后两发蓝色扇形齐射")
        assertEquals(5,request.count)
        val shots=request.arrange("5|舒缓|星河|金雨|金柳|金环|金菊",true).program.shots
        assertEquals(listOf(1,7,13,19,19),shots.map { it.seconds })
        assertTrue(shots.takeLast(2).all { it.formation==SalvoFormation.Fan && it.palette==ShotPalette.Blue })
        assertEquals(listOf(LaunchPosition.Left,LaunchPosition.Right),shots.takeLast(2).map { it.position })
        for (bad in listOf("四发，先从左到右，最后三发齐射","不要齐射","六发齐射","删除节目","七发，最后三发齐射")) {
            assertThrows(bad, IllegalArgumentException::class.java) { SpatialShow.parse(bad) }
        }
    }
}
