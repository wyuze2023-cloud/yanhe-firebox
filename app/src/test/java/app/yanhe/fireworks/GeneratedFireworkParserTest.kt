package app.yanhe.fireworks

import app.yanhe.fireworks.content.FireworkPattern
import app.yanhe.fireworks.data.GeneratedFireworkParser
import app.yanhe.fireworks.data.OfflineAiFireworkPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GeneratedFireworkParserTest {
    @Test
    fun parsesThreeOriginalRecipeShots() {
        val result = GeneratedFireworkParser.parse(validResponse)

        assertEquals("星涡破晓", result.title)
        assertEquals(3, result.program.shots.size)
        assertEquals(FireworkPattern.SpiralGalaxy, result.program.shots.first().recipe?.pattern)
        assertEquals(12, result.program.durationSeconds)
    }

    @Test
    fun rejectsOutOfRangeRecipeValues() {
        val response = validResponse.replace("\"spread\":0.9", "\"spread\":1.8")

        assertThrows(IllegalArgumentException::class.java) {
            GeneratedFireworkParser.parse(response)
        }
    }

    @Test
    fun rejectsShotsThatOverlapTheMinimumSpacing() {
        val response = validResponse.replace("\"seconds\":4", "\"seconds\":3")

        assertThrows(IllegalArgumentException::class.java) {
            GeneratedFireworkParser.parse(response)
        }
    }

    @Test
    fun rejectsShotTimesOutsideTheProgramWindow() {
        val response = validResponse.replace("\"seconds\":1", "\"seconds\":-1")

        assertThrows(IllegalArgumentException::class.java) {
            GeneratedFireworkParser.parse(response)
        }
    }

    @Test
    fun rejectsShotsThatAreOutOfOrder() {
        val response = validResponse.replace("\"seconds\":8", "\"seconds\":2")

        assertThrows(IllegalArgumentException::class.java) {
            GeneratedFireworkParser.parse(response)
        }
    }

    @Test
    fun offlineInspirationPresetsPassSchemaAndSpacingValidation() {
        val presets = OfflineAiFireworkPresets.all
        assertEquals(3, presets.size)
        assertEquals(3, presets.map { it.title }.distinct().size)
        for (preset in presets) {
            assertTrue(preset.program.shots.size in 3..6)
            preset.program.shots.forEachIndexed { index, shot ->
                assertTrue(preset.program.canSchedule(index, shot.seconds))
                assertTrue(shot.recipe != null)
            }
        }
    }

    private companion object {
        val validResponse = """
            {
              "title":"星涡破晓",
              "description":"螺旋星云、双螺旋与冠焰依次展开。",
              "shots":[
                {"seconds":1,"position":"LEFT","pattern":"SPIRAL_GALAXY","primaryColor":"#2563EB","secondaryColor":"#7C3AED","accentColor":"#FDE68A","spread":0.9,"depth":0.42,"twist":1.2,"gravity":0.04,"seed":12345},
                {"seconds":4,"position":"CENTER","pattern":"DOUBLE_HELIX","primaryColor":"#0EA5E9","secondaryColor":"#22D3EE","accentColor":"#F8FAFC","spread":0.88,"depth":0.56,"twist":-0.8,"gravity":0.03,"seed":45678},
                {"seconds":8,"position":"RIGHT","pattern":"CROWN","primaryColor":"#F97316","secondaryColor":"#FACC15","accentColor":"#FFF7ED","spread":0.96,"depth":0.35,"twist":0.4,"gravity":0.05,"seed":78901}
              ]
            }
        """.trimIndent()
    }
}
