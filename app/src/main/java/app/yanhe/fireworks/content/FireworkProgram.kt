package app.yanhe.fireworks.content

import android.util.Log
import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.yanhe.fireworks.R
import app.yanhe.fireworks.data.ProgramStore
import app.yanhe.fireworks.data.exportProgram
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val ProgramDurationSeconds = 12
private const val ShotSpacingSeconds = 3
internal const val MaxProgramShots = 6
internal const val MaxProgramDurationSeconds = 60

internal enum class ShotPalette(@StringRes val title: Int, val core: Int, val spark: Int) {
    Gold(R.string.palette_gold, 0x71DFFF, 0x2FADFF),
    Blue(R.string.palette_blue, 0xFFDB71, 0xFF8C25);
}

internal enum class LaunchPosition(@StringRes val title: Int, val x: Float) {
    Left(R.string.position_left, -0.28f),
    Center(R.string.position_center, 0f),
    Right(R.string.position_right, 0.28f);
}

internal data class ProgramShot(
    val id: Int,
    val seconds: Int,
    val shape: BurstShape,
    val palette: ShotPalette,
    val position: LaunchPosition,
    val seed: Int,
    val recipe: FireworkRecipe? = null,
)

internal data class FireworkProgram(val shots: List<ProgramShot>) {
    val durationSeconds: Int
        get() = maxOf(ProgramDurationSeconds, (shots.lastOrNull()?.seconds ?: 0) + ShotSpacingSeconds)

    fun canSchedule(index: Int, seconds: Int): Boolean {
        val first = shots.getOrNull(index - 1)?.seconds?.plus(ShotSpacingSeconds) ?: 0
        val last = (shots.getOrNull(index + 1)?.seconds ?: MaxProgramDurationSeconds) - ShotSpacingSeconds
        return seconds in first..last
    }

    companion object {
        fun showcase() = FireworkProgram(
            listOf(
                ProgramShot(1, 1, BurstShape.Sphere, ShotPalette.Gold, LaunchPosition.Left, 1823),
                ProgramShot(2, 6, BurstShape.Ring, ShotPalette.Blue, LaunchPosition.Right, 2909),
                ProgramShot(3, 11, BurstShape.Heart, ShotPalette.Gold, LaunchPosition.Center, 3917),
                ProgramShot(4, 15, BurstShape.Sphere, ShotPalette.Blue, LaunchPosition.Right, 4513),
                ProgramShot(5, 18, BurstShape.Ring, ShotPalette.Gold, LaunchPosition.Left, 5741),
                ProgramShot(6, 21, BurstShape.Heart, ShotPalette.Blue, LaunchPosition.Center, 6701),
            ),
        )

        fun default() = FireworkProgram(
            listOf(
                ProgramShot(1, 1, BurstShape.Sphere, ShotPalette.Gold, LaunchPosition.Left, 238),
                ProgramShot(2, 4, BurstShape.Ring, ShotPalette.Blue, LaunchPosition.Center, 617),
                ProgramShot(3, 8, BurstShape.Heart, ShotPalette.Gold, LaunchPosition.Right, 937),
            ),
        )
    }
}

internal enum class ProgramStorageStatus(@StringRes val title: Int) {
    Loading(R.string.program_loading),
    Saving(R.string.program_saving),
    Saved(R.string.program_saved),
    ReadFailed(R.string.program_read_failed),
    SaveFailed(R.string.program_save_failed);
}

internal class FireworkProgramState {
    var program by mutableStateOf(FireworkProgram.default())
        private set
    var selected by mutableStateOf(0)
    var editorOpen by mutableStateOf(false)
    fun volumePreviewShot(fallback: ProgramShot): ProgramShot =
        if (editorOpen) program.shots.getOrNull(selected) ?: fallback else fallback

    var storageStatus by mutableStateOf(ProgramStorageStatus.Loading)
        private set
    val ready: Boolean get() = storageStatus != ProgramStorageStatus.Loading
    var exporting by mutableStateOf(false)
        private set
    var exportResult by mutableStateOf<String?>(null)
        private set
    private var store: ProgramStore? = null
    private var applicationScope: CoroutineScope? = null
    private val saves = Channel<FireworkProgram>(Channel.CONFLATED)

    fun initialize(programStore: ProgramStore, scope: CoroutineScope) {
        if (store != null) return
        store = programStore
        applicationScope = scope
        scope.launch {
            readSavedProgram(programStore)
            // One writer survives window/Stage disposal and coalesces rapid edits.
            for (snapshot in saves) {
                try {
                    withContext(Dispatchers.IO) { programStore.write(snapshot) }
                    if (program == snapshot) storageStatus = ProgramStorageStatus.Saved
                    Log.i("YanheStorage", "Saved program times=${snapshot.shots.map { it.seconds }}")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    if (program == snapshot) storageStatus = ProgramStorageStatus.SaveFailed
                    Log.e("YanheStorage", "Saving program failed", error)
                }
            }
        }
    }

    fun save() {
        storageStatus = ProgramStorageStatus.Saving
        saves.trySend(program)
    }

    fun retryRead() {
        if (storageStatus != ProgramStorageStatus.ReadFailed) return
        val programStore = store ?: return
        storageStatus = ProgramStorageStatus.Loading
        applicationScope?.launch { readSavedProgram(programStore) }
    }

    private suspend fun readSavedProgram(programStore: ProgramStore) {
        try {
            val restored = withContext(Dispatchers.IO) { programStore.read() }
            program = restored ?: FireworkProgram.default()
            storageStatus = ProgramStorageStatus.Saved
            if (restored == null) save()
            Log.i("YanheStorage", "Loaded program times=${program.shots.map { it.seconds }} new=${restored == null}")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            storageStatus = ProgramStorageStatus.ReadFailed
            Log.e("YanheStorage", "Reading program failed; using default program", error)
        }
    }

    fun edit(change: (ProgramShot) -> ProgramShot) {
        val shots = program.shots.toMutableList()
        val updated = change(shots[selected])
        if (!program.canSchedule(selected, updated.seconds)) return
        if (updated == shots[selected]) return
        shots[selected] = updated
        program = FireworkProgram(shots.toList())
        save()
    }

    fun addShot() {
        if (program.shots.size >= MaxProgramShots) return
        val previous = program.shots.last()
        val seconds = previous.seconds + ShotSpacingSeconds
        if (seconds > MaxProgramDurationSeconds - ShotSpacingSeconds) return
        val usedIds = program.shots.map { it.id }.toSet()
        val id = (1..MaxProgramShots + 1).first { it !in usedIds }
        val shot = ProgramShot(id, seconds, previous.shape, previous.palette, previous.position, kotlin.random.Random.nextInt())
        program = FireworkProgram(program.shots + shot)
        selected = program.shots.lastIndex
        editorOpen = true
        save()
    }

    fun removeSelected() {
        if (program.shots.size <= 1) return
        program = FireworkProgram(program.shots.filterIndexed { index, _ -> index != selected })
        selected = selected.coerceAtMost(program.shots.lastIndex)
        save()
    }

    fun replaceWithGenerated(program: FireworkProgram) {
        this.program = program
        selected = 0
        editorOpen = true
        save()
    }

    fun export(context: Context) {
        val scope = applicationScope ?: return
        if (exporting) return
        val snapshot = program
        exporting = true
        exportResult = null
        scope.launch {
            try {
                val filename = withContext(Dispatchers.IO) { exportProgram(context, snapshot) }
                exportResult = context.getString(R.string.program_export_success, filename)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e("YanheStorage", "Export failed", error)
                exportResult = context.getString(R.string.program_export_failed)
            } finally {
                exporting = false
            }
        }
    }
}

/** A snapshot's launch times stay fixed across pauses and delayed update frames. */
internal class ProgramClock(program: FireworkProgram) {
    val shots = program.shots
    val durationSeconds = program.durationSeconds
    private var next = 0
    var seconds = 0.0
        private set
    val finished: Boolean get() = seconds >= durationSeconds

    fun advance(deltaSeconds: Float, launch: (ProgramShot) -> Unit) {
        seconds = (seconds + deltaSeconds.coerceAtLeast(0f)).coerceAtMost(durationSeconds.toDouble())
        while (next < shots.size && shots[next].seconds <= seconds) {
            launch(shots[next++])
        }
    }
}
