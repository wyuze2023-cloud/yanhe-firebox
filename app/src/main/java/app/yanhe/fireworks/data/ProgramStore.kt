package app.yanhe.fireworks.data

import android.util.AtomicFile
import app.yanhe.fireworks.content.BurstShape
import app.yanhe.fireworks.content.FireworkProgram
import app.yanhe.fireworks.content.LaunchPosition
import app.yanhe.fireworks.content.MaxProgramShots
import app.yanhe.fireworks.content.ProgramDurationSeconds
import app.yanhe.fireworks.content.ProgramShot
import app.yanhe.fireworks.content.ShotPalette
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException

/** Reads the original three-shot format and writes variable-length version 2. */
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
        require(version == 1 || version == 2) { "Unsupported program version" }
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
            entries.put(JSONObject()
                .put("id", shot.id)
                .put("seconds", shot.seconds)
                .put("shape", shot.shape.name)
                .put("palette", shot.palette.name)
                .put("position", shot.position.name)
                .put("seed", shot.seed))
        }
        val bytes = JSONObject()
            .put("version", 2)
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
}
