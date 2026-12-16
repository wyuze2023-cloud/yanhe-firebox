package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import org.junit.Assert.*
import org.junit.Test

class ShowDirectorTest {
    @Test fun explicitCuesOverrideModel() {
        val p = ShowDirector.arrange("深海主题，五发，渐快，潮汐开场，金雨收尾","舒缓|蓝球|蓝球|蓝球").program
        assertEquals(listOf(1,7,12,16,19),p.shots.map { it.seconds })
        assertEquals(FireworkPattern.TidalWave,p.shots.first().recipe?.pattern)
        assertEquals(FireworkPattern.WillowRain,p.shots.last().recipe?.pattern)
        assertEquals(LaunchPosition.Center,p.shots.last().position)
    }
    @Test fun repetitiveShowKeepsFinale() {
        val p = ShowDirector.arrange("六发紧凑的庆典，金千轮压轴","舒缓"+"|金千轮".repeat(6)).program
        assertEquals(BurstShape.Crackling,p.shots.last().shape)
        assertEquals(16,p.shots.last().seconds)
        assertTrue(p.shots.zipWithNext().none { (a,b) -> a.shape == b.shape && a.recipe == b.recipe })
    }
    @Test fun rejectsEditsAndInvalidScores() {
        for (text in listOf("把第二发换成蓝球","撤销","七发节目","两发"))
            assertTrue(runCatching { ShowDirector.validate(text) }.isFailure)
        for (raw in listOf("舒缓|蓝环|金雨","紧凑|金球|星河|未知","""{"op":"改","发":1}"""))
            assertTrue(runCatching { ShowDirector.arrange("晚霞",raw) }.isFailure)
    }
    @Test fun basicAndExistingRecipesCanMix() {
        val p = ShowDirector.arrange("月夜","舒缓|蓝环|星河|蓝柳").program
        assertEquals(ShotPalette.Blue,p.shots.first().palette)
        assertEquals(FireworkPattern.SpiralGalaxy,p.shots[1].recipe?.pattern)
        assertEquals(13,p.shots.last().seconds)
    }
    @Test fun desktopModelOutputsReserveRequestedMotifs() {
        val sea = ShowDirector.arrange("深海主题，渐快，潮汐开场，金雨收尾，五发",
            "舒缓|蓝柳|潮汐|金雨|金千轮").program.shots
        assertEquals(5,sea.size)
        assertEquals(FireworkPattern.TidalWave,sea.first().recipe?.pattern)
        assertEquals(BurstShape.Willow,sea[1].shape)
        assertEquals(FireworkPattern.WillowRain,sea.last().recipe?.pattern)
        assertEquals(1,sea.count { it.recipe?.pattern == FireworkPattern.WillowRain })
        val love = ShowDirector.arrange("四发，浪漫告白，以金心结束",
            "舒缓|金心|蓝心|金心|金心").program.shots
        assertEquals(1,love.count { it.shape == BurstShape.Heart })
        assertEquals(BurstShape.Heart,love.last().shape)
    }
}
