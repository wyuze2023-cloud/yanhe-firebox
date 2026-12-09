package app.yanhe.fireworks.data

import android.util.AtomicFile
import app.yanhe.fireworks.content.BurstShape
import app.yanhe.fireworks.content.FireworkProgram
import app.yanhe.fireworks.content.FireworkPattern
import app.yanhe.fireworks.content.FireworkRecipe
import app.yanhe.fireworks.content.LaunchPosition
import app.yanhe.fireworks.content.MaxProgramShots
import app.yanhe.fireworks.content.ProgramDurationSeconds
import app.yanhe.fireworks.content.ProgramShot
import app.yanhe.fireworks.content.ShotPalette
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException

/** Reads program formats 1–3 and writes the current recipe-capable format. */
internal class ProgramStore(private val file: File) {
    private val atomicFile = AtomicFile(file)

    @Synchronized
    fun read(): FireworkProgram? {
        val bytes = try {
            atomicFile.readFully()
        } catch (missing: FileNotFoundException) {
            if (file.exists() || File("${file.path}.bak").exists()) throw missing
            return null
        }
        val document = JSONObject(bytes.toString(Charsets.UTF_8))
        val version = document.integer("version")
        require(version in 1..3) { "Unsupported program version" }
        val entries = document.getJSONArray("shots")
        require(entries.length() in 1..MaxProgramShots) { "Invalid shot count" }
        if (version == 1) require(entries.length() == 3) { "Invalid version 1 shot count" }
        val program = FireworkProgram(List(entries.length()) { index ->
            val shot = entries.getJSONObject(index)
            ProgramShot(
                id = shot.integer("id"),
                seconds = shot.integer("seconds"),
                shape = BurstShape.valueOf(shot.getString("shape")),
                palette = ShotPalette.valueOf(shot.getString("palette")),
                position = LaunchPosition.valueOf(shot.getString("position")),
                seed = shot.integer("seed"),
                recipe = shot.optJSONObject("recipe")?.let { recipe ->
                    val patternId = recipe.getString("pattern")
                    val pattern = FireworkPattern.entries.firstOrNull { it.apiId == patternId }
                        ?: throw IllegalArgumentException("Unknown generated firework pattern")
                    FireworkRecipe(
                        pattern = pattern,
                        primaryColor = recipe.integer("primaryColor"),
                        secondaryColor = recipe.integer("secondaryColor"),
                        accentColor = recipe.integer("accentColor"),
                        spread = recipe.number("spread"),
                        depth = recipe.number("depth"),
                        twist = recipe.number("twist"),
                        gravity = recipe.number("gravity"),
                    )
                },
            )
        })
        validate(program)
        val duration = document.integer("durationSeconds")
        require(duration == if (version == 1) ProgramDurationSeconds else program.durationSeconds) { "Invalid duration" }
        if (version == 1) require(program.shots.last().seconds <= ProgramDurationSeconds - 3) { "Invalid version 1 timing" }
        return program
    }

    @Synchronized
    fun write(program: FireworkProgram) {
        validate(program)
        val entries = JSONArray()
        for (shot in program.shots) {
            val entry = JSONObject()
                .put("id", shot.id)
                .put("seconds", shot.seconds)
                .put("shape", shot.shape.name)
                .put("palette", shot.palette.name)
                .put("position", shot.position.name)
                .put("seed", shot.seed)
            shot.recipe?.let { recipe ->
                entry.put("recipe", JSONObject()
                    .put("pattern", recipe.pattern.apiId)
                    .put("primaryColor", recipe.primaryColor)
                    .put("secondaryColor", recipe.secondaryColor)
                    .put("accentColor", recipe.accentColor)
                    .put("spread", recipe.spread.toDouble())
                    .put("depth", recipe.depth.toDouble())
                    .put("twist", recipe.twist.toDouble())
                    .put("gravity", recipe.gravity.toDouble()))
            }
            entries.put(entry)
        }
        val bytes = JSONObject()
            .put("version", 3)
            .put("durationSeconds", program.durationSeconds)
            .put("shots", entries)
            .toString(2)
            .toByteArray(Charsets.UTF_8)
        val output = atomicFile.startWrite()
        try {
            output.write(bytes)
            atomicFile.finishWrite(output)
        } catch (error: Exception) {
            atomicFile.failWrite(output)
            throw error
        }
    }

    private fun validate(program: FireworkProgram) {
        require(program.shots.size in 1..MaxProgramShots) { "Invalid shot count" }
        require(program.shots.all { it.id > 0 } && program.shots.map { it.id }.distinct().size == program.shots.size) {
            "Shot IDs must be positive and unique"
        }
        require(program.shots.indices.all { program.canSchedule(it, program.shots[it].seconds) }) {
            "Invalid shot timing or spacing"
        }
    }

    private fun JSONObject.integer(key: String): Int {
        val value = get(key)
        require(value is Int || value is Long) { "$key must be an integer" }
        val number = (value as Number).toLong()
        require(number in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) { "$key is out of range" }
        return number.toInt()
    }

    private fun JSONObject.number(key: String): Float {
        val value = get(key)
        require(value is Number) { "$key must be a number" }
        val number = value.toFloat()
        require(number.isFinite()) { "$key must be finite" }
        return number
    }
}
