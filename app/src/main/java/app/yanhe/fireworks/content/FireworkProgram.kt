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
import java.util.UUID

internal const val ProgramDurationSeconds = 12
private const val ShotSpacingSeconds = 3
internal const val MaxProgramShots = 60
internal const val MaxDirectorShots = 6
internal const val MaxProgramDurationSeconds = 180

// Display-referred approximations for additive RGB fans, not measured spectra.
// Keep Gold and Blue stable for saved scores. Tint only the hot centre towards white.
internal enum class ShotPalette(
    @StringRes val title: Int, val token: String, val core: Int, val spark: Int, val cooling: Int,
) {
    Gold(R.string.palette_gold, "金", 0xFFE698, 0xFFAD2F, 0xDC5415),
    Blue(R.string.palette_blue, "蓝", 0xA8EFFF, 0x258CFF, 0x305CCE),
    Strontium(R.string.palette_strontium, "红", 0xFF9980, 0xFF2435, 0xB60924),
    Barium(R.string.palette_barium, "绿", 0xC3FFA0, 0x62ED42, 0x159E51),
    Copper(R.string.palette_copper, "铜蓝", 0x88BEFF, 0x2562FF, 0x2827B5),
    Sodium(R.string.palette_sodium, "黄", 0xFFF6AC, 0xFFDA17, 0xF78C0B),
    Calcium(R.string.palette_calcium, "橙", 0xFFC584, 0xFF641E, 0xCE2D0A),
    Violet(R.string.palette_violet, "紫", 0xE6B9FF, 0xA354FF, 0x5D20BF),
    Silver(R.string.palette_silver, "白", 0xFFFAF0, 0xDFEDFF, 0x8996BB);

    fun next() = entries[(ordinal + 1) % entries.size]
}

// The two secondary ports always bisect the main lanes, including in the preview.
internal const val MainLaneSpacing = .35f

internal enum class LaunchPosition(@StringRes val title: Int, val x: Float) {
    Left(R.string.position_left, -MainLaneSpacing),
    Center(R.string.position_center, 0f),
    Right(R.string.position_right, MainLaneSpacing);
}

internal data class ProgramShot(
    val id: Int,
    val seconds: Int,
    val shape: BurstShape,
    val palette: ShotPalette,
    val position: LaunchPosition,
    val seed: Int,
    val recipe: FireworkRecipe? = null,
    val formation: SalvoFormation = SalvoFormation.Flat,
) {
    val interval get() = if (formation.chase) 4 else ShotSpacingSeconds
    val delaySeconds get() = formation.delay(position)
    val launchTime get() = seconds + delaySeconds
    val burstX get() = formation.x(position, 1f)
    val burstY get() = formation.y(position, 1f)
}

internal data class FireworkProgram(val shots: List<ProgramShot>) {
    val durationSeconds: Int
        get() = ((shots.lastOrNull()?.seconds ?: 0) + 4)
            .coerceIn(ProgramDurationSeconds, MaxProgramDurationSeconds)

    // Only call when arranging a new simultaneous round. Never rewrite loaded
    // scores or turn a timed sweep into a duplicated pair.
    fun balanceRound(index: Int): FireworkProgram {
        val group = roundAt(index)
        if (group.size < 2 || shots[index].formation.chase) return this
        val next = shots.toMutableList()
        val left = group.firstOrNull { shots[it].position == LaunchPosition.Left }
            ?: group.first { shots[it].position == LaunchPosition.Center }
        val right = group.firstOrNull { shots[it].position == LaunchPosition.Right }
            ?: group.first { shots[it].position == LaunchPosition.Center }
        val wing = if (index == right) shots[right] else shots[left]
        next[left] = wing.copy(id = shots[left].id, position = LaunchPosition.Left)
        next[right] = wing.copy(id = shots[right].id, position = LaunchPosition.Right)
        return FireworkProgram(next.toList())
    }

    fun canSchedule(index: Int, seconds: Int, position: LaunchPosition? = shots.getOrNull(index)?.position): Boolean {
        if (index !in shots.indices || position == null) return false
        val shot = shots[index]
        if (seconds !in 0..MaxProgramDurationSeconds - shot.interval) return false
        if (index > 0 && seconds < shots[index-1].seconds) return false
        if (index < shots.lastIndex && seconds > shots[index+1].seconds) return false
        return shots.indices.all { i ->
            val other = shots[i]
            when {
                i == index -> true
                other.seconds == seconds -> other.position != position && other.formation == shot.formation
                other.seconds < seconds -> seconds.toLong() - other.seconds >= other.interval
                else -> other.seconds.toLong() - seconds >= shot.interval
            }
        }
    }

    fun roundAt(index: Int) = shots.indices.filter { shots[it].seconds == shots[index].seconds }

    fun freePositions(index: Int): List<LaunchPosition> {
        val occupied = roundAt(index).map { shots[it].position }
        return LaunchPosition.entries.filterNot { it in occupied }
    }

    fun canShift(index: Int, delta: Int): Boolean {
        val group = roundAt(index)
        val time = shots[index].seconds.toLong() + delta
        val earliest = shots.getOrNull(group.first()-1)?.let { it.seconds + it.interval } ?: 0
        val after = shots.getOrNull(group.last()+1)?.seconds ?: MaxProgramDurationSeconds
        return time >= earliest && time <= after - shots[index].interval
    }

    fun withFormation(index: Int, mode: SalvoFormation): FireworkProgram? {
        val group = roundAt(index)
        if (group.size < 2) return null
        val next = shots.toMutableList()
        group.forEach { next[it] = next[it].copy(formation = mode) }
        return FireworkProgram(next.toList()).balanceRound(index).takeIf { it.valid() }
    }

    val canAppend get() = shots.size < MaxProgramShots &&
        shots.last().seconds + shots.last().interval + ShotSpacingSeconds <= MaxProgramDurationSeconds

    fun inPalette(color: ShotPalette) = FireworkProgram(shots.map { shot ->
        shot.copy(palette = color, recipe = shot.recipe?.copy(
            primaryColor = color.spark, secondaryColor = color.core, accentColor = 0xF4F7FF))
    })

    fun mirrored() = FireworkProgram(shots.map { shot ->
        shot.copy(position = when (shot.position) {
            LaunchPosition.Left -> LaunchPosition.Right
            LaunchPosition.Right -> LaunchPosition.Left
            LaunchPosition.Center -> LaunchPosition.Center
        }, formation = when (shot.formation) {
            SalvoFormation.Leftward -> SalvoFormation.Rightward
            SalvoFormation.Rightward -> SalvoFormation.Leftward
            else -> shot.formation
        })
    })

    fun withFinalSalvo(): FireworkProgram? {
        val tail = shots.takeLast(3)
        if (tail.size != 3 || tail.distinctBy { it.seconds }.size != 3 ||
            shots.dropLast(3).lastOrNull()?.seconds == tail.first().seconds) return null
        val positions = listOf(LaunchPosition.Left, LaunchPosition.Right, LaunchPosition.Center)
        return FireworkProgram(shots.dropLast(3) + tail.mapIndexed { i, shot ->
            shot.copy(seconds = tail.first().seconds, position = positions[i], formation = SalvoFormation.Crown)
        }).balanceRound(shots.size - 3).takeIf { it.valid() }
    }

    fun followedBy(segment: FireworkProgram): FireworkProgram? {
        if (!valid() || !segment.valid() || shots.size + segment.shots.size > MaxProgramShots) return null
        val offset = shots.last().seconds + shots.last().interval - segment.shots.first().seconds
        val used = shots.map { it.id }.toSet()
        val ids = (1..MaxProgramShots).filterNot { it in used }.iterator()
        val combined = shots + segment.shots.map { it.copy(id = ids.next(), seconds = offset + it.seconds) }
        return FireworkProgram(combined).takeIf { it.valid() }
    }

    fun valid() = shots.size in 1..MaxProgramShots &&
        shots.all { it.id > 0 } && shots.distinctBy { it.id }.size == shots.size &&
        shots.indices.all { i ->
            canSchedule(i, shots[i].seconds) &&
                (shots[i].formation == SalvoFormation.Flat || roundAt(i).size > 1)
        }

    companion object {
        fun showcase() = FireworkProgram(
            listOf(
                ProgramShot(1, 1, BurstShape.Sphere, ShotPalette.Gold, LaunchPosition.Left, 1823),
                ProgramShot(2, 6, BurstShape.Ring, ShotPalette.Copper, LaunchPosition.Center, 2909),
                ProgramShot(3, 11, BurstShape.DoublePeony, ShotPalette.Strontium, LaunchPosition.Right, 3917),
                ProgramShot(4, 16, BurstShape.Chrysanthemum, ShotPalette.Barium, LaunchPosition.Center, 4513),
                ProgramShot(5, 21, BurstShape.Saturn, ShotPalette.Violet, LaunchPosition.Left, 5741),
                ProgramShot(6, 26, BurstShape.Willow, ShotPalette.Sodium, LaunchPosition.Left, 6701, formation = SalvoFormation.Crown),
                ProgramShot(7, 26, BurstShape.Heart, ShotPalette.Strontium, LaunchPosition.Center, 7177, formation = SalvoFormation.Crown),
                ProgramShot(8, 26, BurstShape.Willow, ShotPalette.Sodium, LaunchPosition.Right, 6701, formation = SalvoFormation.Crown),
            ),
        )

        fun default() = FireworkProgram(
            listOf(
                ProgramShot(1, 1, BurstShape.Sphere, ShotPalette.Gold, LaunchPosition.Left, 238),
                ProgramShot(2, 5, BurstShape.Ring, ShotPalette.Blue, LaunchPosition.Center, 617),
                ProgramShot(3, 9, BurstShape.Heart, ShotPalette.Gold, LaunchPosition.Right, 937),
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

internal data class SavedProgram(val id: String, val name: String, val program: FireworkProgram)

internal data class ProgramLibrary(val programs: List<SavedProgram>, val activeId: String) {
    val active: SavedProgram get() = programs.first { it.id == activeId }

    companion object {
        fun single(program: FireworkProgram) = ProgramLibrary(
            listOf(SavedProgram("original", "我的节目", program)), "original",
        )
    }
}

internal class FireworkProgramState {
    val guide = SpatialGuide()
    var library by mutableStateOf(ProgramLibrary.single(FireworkProgram.default()))
        private set
    val program: FireworkProgram get() = library.active.program
    var selected by mutableStateOf(0)
    var editorOpen by mutableStateOf(false)
    var draftPreview by mutableStateOf<DirectorDraft?>(null)
    // Session-only. Spatial windows can be destroyed and reopened during a show.
    var wish by mutableStateOf("")
    var draftTitle by mutableStateOf("")
        private set
    private var priorDrafts by mutableStateOf(listOf<Pair<String, DirectorDraft>>())
    val hasPreviousDraft get() = priorDrafts.isNotEmpty()
    fun offerShow(title: String, next: DirectorDraft) {
        draftPreview?.let { priorDrafts = priorDrafts.takeLast(18) + (draftTitle to it) }
        draftPreview = next
        draftTitle = title
    }
    fun previousShow() {
        val previous = priorDrafts.lastOrNull() ?: return
        priorDrafts = priorDrafts.dropLast(1)
        draftTitle = previous.first
        draftPreview = previous.second
    }
    fun dismissShow() {
        priorDrafts = emptyList()
        draftPreview = null
        draftTitle = ""
    }
    fun keepShow() {
        val draft = draftPreview ?: return
        replaceWithGenerated(draft.program, draftTitle)
        selected = draft.index
        dismissShow()
    }
    val viewingProgram get() = draftPreview?.program ?: program
    fun volumePreviewShot(fallback: ProgramShot): ProgramShot =
        draftPreview?.shot ?: if (editorOpen) program.shots.getOrNull(selected) ?: fallback else fallback

    var storageStatus by mutableStateOf(ProgramStorageStatus.Loading)
        private set
    val ready: Boolean get() = storageStatus != ProgramStorageStatus.Loading
    var exporting by mutableStateOf(false)
        private set
    var exportResult by mutableStateOf<String?>(null)
        private set
    private var store: ProgramStore? = null
    private var applicationScope: CoroutineScope? = null
    private val saves = Channel<ProgramLibrary>(Channel.CONFLATED)

    fun initialize(programStore: ProgramStore, scope: CoroutineScope) {
        if (store != null) return
        store = programStore
        applicationScope = scope
        scope.launch {
            readSavedProgram(programStore)
            // One writer survives window/Stage disposal and coalesces rapid edits.
            for (snapshot in saves) {
                try {
                    withContext(Dispatchers.IO) { programStore.writeLibrary(snapshot) }
                    if (library == snapshot) storageStatus = ProgramStorageStatus.Saved
                    Log.i("YanheStorage", "Saved library count=${snapshot.programs.size} active=${snapshot.activeId}")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    if (library == snapshot) storageStatus = ProgramStorageStatus.SaveFailed
                    Log.e("YanheStorage", "Saving program failed", error)
                }
            }
        }
    }

    fun save() {
        storageStatus = ProgramStorageStatus.Saving
        saves.trySend(library)
    }

    fun retryRead() {
        if (storageStatus != ProgramStorageStatus.ReadFailed) return
        val programStore = store ?: return
        storageStatus = ProgramStorageStatus.Loading
        applicationScope?.launch { readSavedProgram(programStore) }
    }

    private suspend fun readSavedProgram(programStore: ProgramStore) {
        try {
            val restored = withContext(Dispatchers.IO) { programStore.readLibrary() }
            clearHistory()
            library = restored ?: ProgramLibrary.single(FireworkProgram.default())
            selected = 0
            // Persist migration and the selected program together through the same writer.
            save()
            Log.i("YanheStorage", "Loaded library count=${library.programs.size} active=${library.activeId}")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            storageStatus = ProgramStorageStatus.ReadFailed
            Log.e("YanheStorage", "Reading program failed; using default program", error)
        }
    }

    fun switchProgram(id: String) {
        if (id == library.activeId || library.programs.none { it.id == id }) return
        clearHistory()
        library = library.copy(activeId = id)
        selected = 0
        exportResult = null
        save()
    }

    fun createProgram(copyCurrent: Boolean = false) {
        addProgram(if (copyCurrent) program else FireworkProgram.default(),
            if (copyCurrent) "${library.active.name.take(35)} · 副本" else "新节目 ${library.programs.size + 1}")
    }

    private fun addProgram(program: FireworkProgram, name: String) {
        val entry = SavedProgram(UUID.randomUUID().toString(), name.trim().take(40), program)
        clearHistory()
        library = ProgramLibrary(library.programs + entry, entry.id)
        selected = 0
        editorOpen = true
        exportResult = null
        save()
    }

    fun renameProgram(name: String) {
        val trimmed = name.trim().take(40)
        if (trimmed.isEmpty() || trimmed == library.active.name) return
        library = library.copy(programs = library.programs.map {
            if (it.id == library.activeId) it.copy(name = trimmed) else it
        })
        save()
    }

    fun deleteProgram(id: String) {
        if (library.programs.size <= 1 || library.programs.none { it.id == id }) return
        val index = library.programs.indexOfFirst { it.id == id }
        val remaining = library.programs.filter { it.id != id }
        val activeId = if (library.activeId == id) remaining[index.coerceAtMost(remaining.lastIndex)].id
            else library.activeId
        clearHistory()
        library = ProgramLibrary(remaining, activeId)
        selected = selected.coerceAtMost(program.shots.lastIndex)
        exportResult = null
        save()
    }

    // History belongs to one active program and never rolls back library operations.
    private data class Revision(val program: FireworkProgram, val selection: Int)
    private var past by mutableStateOf(listOf<Revision>())
    private var future by mutableStateOf(listOf<Revision>())
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    private fun clearHistory() {
        past = emptyList()
        future = emptyList()
    }

    fun undo() = restoreRevision(true)
    fun redo() = restoreRevision(false)

    private fun restoreRevision(back: Boolean) {
        val target = (if (back) past else future).lastOrNull() ?: return
        val current = Revision(program, selected)
        past = if (back) past.dropLast(1) else past + current
        future = if (back) future + current else future.dropLast(1)
        persistCurrent(target.program)
        selected = target.selection
        editorOpen = true
    }

    private fun updateCurrent(program: FireworkProgram) {
        if (program == this.program) return
        past = past.takeLast(31) + Revision(this.program, selected)
        future = emptyList()
        persistCurrent(program)
    }

    private fun persistCurrent(program: FireworkProgram) {
        library = library.copy(programs = library.programs.map {
            if (it.id == library.activeId) it.copy(program = program) else it
        })
        save()
    }

    fun edit(change: (ProgramShot) -> ProgramShot) {
        val shots = program.shots.toMutableList()
        val updated = change(shots[selected])
        if (!program.canSchedule(selected, updated.seconds, updated.position)) return
        if (updated == shots[selected]) return
        shots[selected] = updated
        val next = FireworkProgram(shots.toList())
        if (next.valid()) updateCurrent(next.balanceRound(selected))
    }

    fun shiftRound(delta: Int) {
        if (!program.canShift(selected, delta)) return
        val time = program.shots[selected].seconds
        updateCurrent(FireworkProgram(program.shots.map {
            if (it.seconds == time) it.copy(seconds = time + delta) else it
        }))
    }

    fun setFormation(mode: SalvoFormation) {
        program.withFormation(selected, mode)?.let(::updateCurrent)
    }

    fun cyclePosition() {
        val free = program.freePositions(selected)
        if (free.isEmpty()) {
            val current = program.shots[selected].position
            val next = LaunchPosition.entries[(current.ordinal + 1) % LaunchPosition.entries.size]
            val swap = program.roundAt(selected).first { program.shots[it].position == next }
            val swapped = FireworkProgram(program.shots.mapIndexed { i, shot ->
                when (i) {
                    selected -> shot.copy(position = next)
                    swap -> shot.copy(position = current)
                    else -> shot
                }
            })
            updateCurrent(swapped.balanceRound(if (next == LaunchPosition.Center) swap else selected))
            return
        }
        if (program.roundAt(selected).size == 2 && !program.shots[selected].formation.chase) return
        edit { shot ->
            val next = free.firstOrNull { it.ordinal > shot.position.ordinal } ?: free.first()
            shot.copy(position = next)
        }
    }

    fun addShot() = append(false)

    fun addSalvo() = append(true)

    private fun append(simultaneous: Boolean) {
        if (program.shots.size >= MaxProgramShots) return
        val index = if (simultaneous) selected else program.shots.lastIndex
        val previous = program.shots[index]
        val seconds = previous.seconds + if (simultaneous) 0 else previous.interval
        if (seconds > MaxProgramDurationSeconds - ShotSpacingSeconds) return
        val position = if (simultaneous) {
            val free = program.freePositions(index)
            // Prefer a wide left/right duet before filling the center.
            free.firstOrNull { it != LaunchPosition.Center } ?: free.firstOrNull() ?: return
        } else previous.position
        val usedIds = program.shots.map { it.id }.toSet()
        val id = (1..MaxProgramShots).first { it !in usedIds }
        val shot = previous.copy(id = id, seconds = seconds, position = position,
            formation = if (simultaneous) previous.formation else SalvoFormation.Flat,
            seed = kotlin.random.Random.nextInt())
        val insertion = program.roundAt(index).last() + 1
        val next = program.shots.toMutableList().apply { add(insertion, shot) }
        updateCurrent(FireworkProgram(next.toList()).balanceRound(insertion))
        selected = insertion
        editorOpen = true
    }

    fun removeSelected() {
        if (program.shots.size <= 1) return
        val group = program.roundAt(selected)
        val remaining = program.shots.toMutableList()
        if (group.size == 2) {
            val sibling = group.first { it != selected }
            remaining[sibling] = remaining[sibling].copy(formation = SalvoFormation.Flat)
        }
        remaining.removeAt(selected)
        val result = FireworkProgram(remaining.toList())
        updateCurrent(if (group.size == 3) result.balanceRound(group.first()) else result)
        selected = selected.coerceAtMost(program.shots.lastIndex)
    }

    fun replaceWithGenerated(program: FireworkProgram, name: String = "AI 创作 ${library.programs.size + 1}") {
        addProgram(program, name.ifBlank { "AI 创作" })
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
    init { require(program.valid()) { "Invalid program schedule" } }
    val shots = program.shots.toList()
    val launchOrder = shots.sortedBy { it.launchTime }
    val rounds = shots.groupBy { it.seconds }.values.toList()
    val reflectedIds = rounds.mapNotNull { round ->
        val left = round.firstOrNull { it.position == LaunchPosition.Left } ?: return@mapNotNull null
        val right = round.firstOrNull { it.position == LaunchPosition.Right } ?: return@mapNotNull null
        right.id.takeIf { !left.formation.chase && right == left.copy(id = it, position = LaunchPosition.Right) }
    }.toSet()
    private var roundIndex = 0
    private var cueIndex = 0
    val launched get() = cueIndex

    // The renderer prepares only the current and next rounds, independent of show length.
    fun advanceRounds(deltaSeconds: Float, launch: (List<ProgramShot>) -> Unit) =
        advanceTimed(deltaSeconds, launch) {}

    fun advanceTimed(deltaSeconds: Float, onRound: (List<ProgramShot>) -> Unit, onCue: (ProgramShot) -> Unit) {
        seconds = (seconds + deltaSeconds.coerceAtLeast(0f)).coerceAtMost(durationSeconds.toDouble())
        while (roundIndex < rounds.size && rounds[roundIndex].first().seconds <= seconds) {
            onRound(rounds[roundIndex++])
        }
        while (cueIndex < launchOrder.size && launchOrder[cueIndex].launchTime <= seconds) {
            onCue(launchOrder[cueIndex++])
        }
    }

    val upcoming get() = rounds.getOrNull(roundIndex)
    val durationSeconds = program.durationSeconds

    var seconds = 0.0
        private set
    val finished: Boolean get() = seconds >= durationSeconds

    fun advance(deltaSeconds: Float, launch: (ProgramShot) -> Unit) {
        advanceTimed(deltaSeconds, {}, launch)
    }
}
