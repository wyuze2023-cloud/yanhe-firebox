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
import app.yanhe.fireworks.content.ProgramLibrary
import app.yanhe.fireworks.content.SavedProgram
import app.yanhe.fireworks.content.ShotPalette
import app.yanhe.fireworks.content.SalvoFormation
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException

/** Keeps legacy single-program formats readable alongside the atomic version 4 library. */
internal class ProgramStore(private val file: File) {
    private val atomicFile = AtomicFile(file)

    @Synchronized
    fun read(): FireworkProgram? = readLibrary()?.active?.program

    @Synchronized
    fun readLibrary(): ProgramLibrary? {
        val bytes = try {
            atomicFile.readFully()
        } catch (missing: FileNotFoundException) {
            if (file.exists() || File("${file.path}.bak").exists()) throw missing
            return null
        }
        return ProgramCodec.decode(JSONObject(bytes.toString(Charsets.UTF_8)))
    }

    @Synchronized
    fun write(program: FireworkProgram) {
        writeDocument(ProgramCodec.encodeProgram(program))
    }

    @Synchronized
    fun writeLibrary(library: ProgramLibrary) {
        writeDocument(ProgramCodec.encode(library))
    }

    private fun writeDocument(document: JSONObject) {
        val bytes = document.toString(2).toByteArray(Charsets.UTF_8)
        val output = atomicFile.startWrite()
        try {
            output.write(bytes)
            atomicFile.finishWrite(output)
        } catch (error: Exception) {
            atomicFile.failWrite(output)
            throw error
        }
    }

}

internal object ProgramCodec {
    fun decode(document: JSONObject): ProgramLibrary {
        if (document.integer("version") != 4) {
            return ProgramLibrary.single(decodeProgram(document))
        }
        val entries = document.getJSONArray("programs")
        val library = ProgramLibrary(
            programs = List(entries.length()) { index ->
                val entry = entries.getJSONObject(index)
                SavedProgram(
                    id = entry.getString("id"),
                    name = entry.getString("name"),
                    program = decodeProgram(entry.getJSONObject("program")),
                )
            },
            activeId = document.getString("activeId"),
        )
        validateLibrary(library)
        return library
    }

    private fun decodeProgram(document: JSONObject): FireworkProgram {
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
                formation = if (shot.has("formation")) SalvoFormation.valueOf(shot.getString("formation")) else SalvoFormation.Flat,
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
        // Earlier exports reserved three seconds after a flat finale. Preserve
        // their exact cues while allowing the new player to finish its longer tail.
        val last = program.shots.last()
        val legacy = maxOf(ProgramDurationSeconds, last.seconds + last.interval)
        require(when (version) {
            1 -> duration == ProgramDurationSeconds
            else -> duration == program.durationSeconds || duration == legacy
        }) { "Invalid duration" }
        if (version == 1) require(program.shots.last().seconds <= ProgramDurationSeconds - 3) { "Invalid version 1 timing" }
        return program
    }

    fun encode(library: ProgramLibrary): JSONObject {
        validateLibrary(library)
        val entries = JSONArray()
        for (entry in library.programs) {
            entries.put(JSONObject()
                .put("id", entry.id)
                .put("name", entry.name)
                .put("program", encodeProgram(entry.program)))
        }
        return JSONObject()
            .put("version", 4)
            .put("activeId", library.activeId)
            .put("programs", entries)
    }

    private fun validateLibrary(library: ProgramLibrary) {
        require(library.programs.isNotEmpty()) { "Program library is empty" }
        val ids = library.programs.map { it.id }
        require(ids.all { it.isNotBlank() } && ids.distinct().size == ids.size) { "Invalid program IDs" }
        require(library.activeId in ids) { "Missing active program" }
        require(library.programs.all { it.name.isNotBlank() && it.name.length <= 40 }) { "Invalid program name" }
    }

    fun encodeProgram(program: FireworkProgram): JSONObject {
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
            if (shot.formation != SalvoFormation.Flat) entry.put("formation", shot.formation.name)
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
        return JSONObject()
            .put("version", 3)
            .put("durationSeconds", program.durationSeconds)
            .put("shots", entries)
    }

    private fun validate(program: FireworkProgram) {
        require(program.valid()) { "Invalid shot count, ID, timing or launch position" }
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
