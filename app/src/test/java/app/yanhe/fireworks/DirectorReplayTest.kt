package app.yanhe.fireworks

import app.yanhe.fireworks.content.*
import java.io.File
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.Assert.*

/** Optional end-to-end replay of the desktop outputs, never invokes a model in CI. */
class DirectorReplayTest {
    @Test fun replayGeneratedCommands() {
        val path = System.getenv("YANHE_DIRECTOR_REPLAY")
        assumeTrue(path != null)
        val dir = File(path!!)
        val source = DirectorDraft(FireworkProgram(List(4) { i ->
            ProgramShot(i+1,1+5*i,BurstShape.Sphere, ShotPalette.Gold,LaunchPosition.Center, i,
                FireworkRecipe(FireworkPattern.Crown,0xffffff,0xff88cc,0xffcc66,1f,0.5f,0.7f,0.05f))
        }),2)
        for ((group,count) in listOf("dev" to 20,"edit" to 20,"creative" to 20,"context" to 10,"invalid" to 10)) {
            val cases = File(dir,"$group.jsonl").readLines()
            assertEquals(count,cases.size)
            var hits = 0
            for (line in cases) {
                val item = JSONObject(line)
                val text = item.getString("question")
                val model = item.getString("raw")
                val expected = item.getString("expected").split(" ")
                val result = runCatching {
                    val command = DirectorIntent.direct(text,source) ?: DirectorIntent.constrain(text,model,source)
                    val draft = source.applyCommand(command,source.copy(index=1))
                    val obj = JSONObject(command)
                    if (obj.getString("op") == "改") {
                        source.program.shots.indices.filter { it != draft.index }.forEach {
                            assertEquals(source.program.shots[it],draft.program.shots[it])
                        }
                    }
                    obj
                }
                val obj = result.getOrNull()
                val ok = when {
                    result.exceptionOrNull() is AssertionError -> throw result.exceptionOrNull()!!
                    expected[0] == "拒绝" || expected[0] == "询问" -> result.isFailure
                    obj == null || obj.getString("op") != expected[0] -> false
                    expected[0] == "改" -> {
                        val edits = expected.drop(2).filterNot { it.startsWith("!") }
                        obj.getInt("发") == expected[1].toInt() && obj.length() == edits.size+2 &&
                            edits.all { e -> obj.keys().asSequence().any { k -> k + obj.get(k) == e } }
                    }
                    expected[0] == "新" -> {
                        val shots = obj.getJSONArray("节目")
                        expected.drop(1).all { e ->
                            shots.getJSONObject(if (e.startsWith("首")) 0 else shots.length()-1).getString("形") == e.drop(1)
                        }
                    }
                    else -> true
                }
                if (ok) hits++ else println("MISS $text -> $result")
            }
            println("DIRECTOR $group $hits/$count")
            if (group == "invalid") assertEquals(count,hits)
        }
    }
}
