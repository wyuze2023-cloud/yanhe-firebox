package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class ShowPlanV2Test {
    @Test fun honorsCorrectionsAndPlacesFinaleLast() {
        val p = ShowDirector.arrangeV2("原来五发改成四朵，开头别放金雨它留到最后，先上星河",
            "4|渐快|星河|金雨|金心|蓝环").program
        assertEquals(listOf(1,6,10,13),p.shots.map { it.seconds })
        assertEquals(FireworkPattern.SpiralGalaxy,p.shots.first().recipe?.pattern)
        assertEquals(BurstShape.Heart,p.shots[1].shape)
        assertEquals(BurstShape.Ring,p.shots[2].shape)
        assertEquals(FireworkPattern.WillowRain,p.shots.last().recipe?.pattern)
        assertEquals(LaunchPosition.Center,p.shots.last().position)
    }

    @Test fun ignoresOrdinalAndRelativeCounts() {
        val draft = ShowDirector.arrangeV2("共三发，先来一朵蓝心，后一发比前一发快，第 三发金雨",
            "3|渐快|蓝心|金雨|星河")
        assertEquals(3,draft.program.shots.size)
    }

    @Test fun rejectsInconsistentOrUnsupportedPlans() {
        val plan = "3|舒缓|星河|金雨|蓝心"
        for (text in listOf("把第二发换成蓝心","四个烟花","六连发","八朵","删除节目","三发改成五发"))
            assertThrows(IllegalArgumentException::class.java) { ShowDirector.arrangeV2(text,plan) }
        for (bad in listOf(plan+"|蓝环", "3|舒缓|金环|蓝环|潮汐","3|舒缓|星河|金雨|白心",
            "3|飞快|星河|金雨|蓝心","3|渐快|金雨|蓝心","", "舒缓|星河|金雨|蓝心"))
            assertThrows(IllegalArgumentException::class.java) { ShowDirector.arrangeV2("三发",bad) }
    }

    private fun cueName(shot: ProgramShot): String {
        shot.recipe?.let {
            return when (it.pattern) {
                FireworkPattern.SpiralGalaxy -> "星河"
                FireworkPattern.DoubleHelix -> "双螺旋"
                FireworkPattern.Crown -> "皇冠"
                FireworkPattern.TidalWave -> "潮汐"
                FireworkPattern.WillowRain -> "金雨"
                FireworkPattern.PrismOrbit -> "棱镜"
            }
        }
        val color = if (shot.palette == ShotPalette.Blue) "蓝" else "金"
        return color + when (shot.shape) {
            BurstShape.Sphere -> "球"
            BurstShape.Ring -> "环"
            BurstShape.Heart -> "心"
            BurstShape.Chrysanthemum -> "菊"
            BurstShape.Willow -> "柳"
            BurstShape.Palm -> "棕榈"
            BurstShape.Saturn -> "土星"
            BurstShape.DoublePeony -> "牡丹"
            BurstShape.Crossette -> "分裂"
            BurstShape.Crackling -> "千轮"
        }
    }

    @Test fun replayDesktopOutputs() {
        val root = System.getenv("YANHE_PLAN_REPLAY")
        assumeTrue(root != null)
        val suites = mutableMapOf("oral2" to 128,"test" to 100,"legacy" to 12)
        if (System.getenv("YANHE_ART_REPLAY") == "1") {
            suites.putAll(mapOf("art" to 128, "correction" to 32, "free" to 12))
        }
        for ((file,size) in suites) {
            val lines = File(root!!,"$file-scores.jsonl").readLines()
            assertEquals(size,lines.size)
            var compiled = 0
            for (line in lines) {
                val x = JSONObject(line)
                val score = x.getJSONObject("score")
                val draft = runCatching { ShowDirector.arrangeV2(x.getString("text"),x.getString("raw")) }
                val expected = x.getString("target").substringBefore('|').toIntOrNull()
                val stated = x.getString("raw").substringBefore('|').toIntOrNull()
                if (file == "free") {
                    // Open prompts have no reference plan. They must still reject malformed output.
                    if (!score.getBoolean("valid")) assertTrue(draft.isFailure)
                } else {
                    assertEquals(x.getString("text"),score.getBoolean("valid") && score.getBoolean("count"),draft.isSuccess)
                }
                draft.exceptionOrNull()?.let { assertTrue(it is IllegalArgumentException) }
                draft.getOrNull()?.let {
                    val shots = it.program.shots
                    assertEquals(expected ?: requireNotNull(stated),shots.size)
                    val plan = x.getString("program").split('|')
                    assertEquals(plan.drop(1),shots.map(::cueName))
                    val gaps = shots.zipWithNext { a,b -> b.seconds - a.seconds }
                    when (plan.first()) {
                        "舒缓" -> assertTrue(gaps.all { it == 6 })
                        "紧凑" -> assertTrue(gaps.all { it == 3 })
                        "渐快" -> assertTrue(gaps.first() > gaps.last() && gaps.zipWithNext().all { (a,b) -> a >= b })
                        else -> fail("Unknown tempo")
                    }
                    assertTrue(shots.zipWithNext().all { (a,b) -> b.seconds-a.seconds >= 3 })
                    assertEquals(LaunchPosition.Center,shots.last().position)
                    compiled++
                }
            }
            println("$file compiled=$compiled/$size")
        }
    }
}
