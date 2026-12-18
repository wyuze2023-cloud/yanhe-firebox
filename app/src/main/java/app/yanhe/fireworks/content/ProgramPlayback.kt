package app.yanhe.fireworks.content

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Modifier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.yanhe.fireworks.R
import com.pico.spatial.core.ecs.Component
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.DrawOrderGroup
import com.pico.spatial.core.ecs.EntityQueryCondition
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.ToggleButton
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem

private const val ProgramPointCount = 3400

internal enum class PlaybackPhase { Idle, Playing, Paused, Finished, Failed }

internal class ProgramPlayback {
    var soundEnabled by mutableStateOf(true)
    var run by mutableStateOf<ProgramClock?>(null)
        private set
    var phase by mutableStateOf(PlaybackPhase.Idle)
        private set
    var launched by mutableIntStateOf(0)
        private set
    var seconds by mutableIntStateOf(0)
        private set

    fun play(program: FireworkProgram) {
        run = ProgramClock(program)
        seconds = 0
        launched = 0
        phase = PlaybackPhase.Playing
    }

    fun togglePause() {
        phase = when (phase) {
            PlaybackPhase.Playing -> PlaybackPhase.Paused
            PlaybackPhase.Paused -> PlaybackPhase.Playing
            else -> return
        }
    }

    fun stop() {
        run = null
        phase = PlaybackPhase.Idle
        seconds = 0
        launched = 0
    }

    fun update(clock: ProgramClock) {
        if (clock !== run) return
        launched = clock.launched
        seconds = clock.seconds.toInt()
        if (clock.finished) phase = PlaybackPhase.Finished
    }

    fun fail() {
        stop()
        phase = PlaybackPhase.Failed
    }
}

internal class ProgramPlaybackSystem : System() {
    private val condition = EntityQueryCondition.hasComponent(ProgramRenderer::class.java)
    private val burstCondition = EntityQueryCondition.hasComponent(BurstFirework::class.java)

    override fun update(context: SceneUpdateContext) {
        for (entity in context.scene.queryEntity(condition)) {
            entity.components[ProgramRenderer::class.java]?.advance(context.deltaTime)
        }
        for (entity in context.scene.queryEntity(burstCondition)) {
            entity.components[BurstFirework::class.java]?.advance(context.deltaTime)
        }
    }
}

internal class BurstFirework(
    private val owner: Entity,
    private val drawOrderGroup: DrawOrderGroup? = null,
    private val deck: FireworkField? = null,
    private val audioRoot: Entity = owner,
) : Component(), AutoCloseable {
    private var shot = DefaultShot
    private var mesh = AnimatedFireworkMesh(owner, ProgramPointCount, shot, drawOrderGroup).apply { setVisible(false) }
    private var layout: ShowLayout? = null
    private var age = FireworkTiming.ShotSeconds
    private var awaitingFirstFrame = false
    private var soundEnabled = true
    private var audio: FireworkAudio? = null

    fun play(selectedShot: ProgramShot = DefaultShot, withSound: Boolean = true) {
        if (selectedShot != shot) {
            val nextMesh = AnimatedFireworkMesh(owner, ProgramPointCount, selectedShot, drawOrderGroup).apply {
                layout?.let(::setLayout)
            }
            mesh.close()
            shot = selectedShot
            mesh = nextMesh
        }
        age = 0f
        deck?.lightAtLaunch(this, shot)
        audio?.stop()
        if (withSound && soundEnabled) {
            val sound = audio ?: FireworkAudio(audioRoot, "single").also {
                it.setRise(layout?.extraRise ?: 0f)
                audio = it
            }
            sound.start(shot, true)
        }
        awaitingFirstFrame = mesh.update(age, 0) != MeshWrite.Updated
        mesh.setVisible(!awaitingFirstFrame)
        Log.i("YanheBurst", "launch shape=${shot.shape} palette=${shot.palette} seed=${shot.seed}")
    }

    fun stop() {
        age = FireworkTiming.ShotSeconds
        deck?.clearLight(this)
        mesh.setVisible(false)
        audio?.stop()
    }

    fun setSoundEnabled(enabled: Boolean) {
        soundEnabled = enabled
        if (!enabled) audio?.stop()
    }

    fun setLayout(value: ShowLayout) {
        layout = value
        mesh.setLayout(value)
        audio?.setRise(value.extraRise)
    }

    fun advance(deltaSeconds: Float) {
        audio?.update(deltaSeconds.coerceIn(0f, 0.1f), isPaused = false, soundEnabled = soundEnabled)
        if (age >= FireworkTiming.ShotSeconds) return
        age += deltaSeconds.coerceIn(0f, 0.1f)
        deck?.updateLight(this, age)
        val expired = age >= FireworkTiming.ShotSeconds
        val write = if (expired) null else mesh.update(age, 0)
        if (expired || write == MeshWrite.Failed) {
            deck?.clearLight(this)
            age = FireworkTiming.ShotSeconds
            mesh.setVisible(false)
        } else if (awaitingFirstFrame && write == MeshWrite.Updated) {
            awaitingFirstFrame = false
            mesh.setVisible(true)
        }
    }

    override fun close() {
        audio?.close()
        audio = null
        mesh.close()
    }

    private companion object {
        val DefaultShot = ProgramShot(0, 0, BurstShape.Sphere, ShotPalette.Gold, LaunchPosition.Center, 238)
    }
}

internal class ProgramRenderer(
    private val owner: Entity,
    private val playback: ProgramPlayback,
    private val surface: String,
    private val drawOrderGroup: DrawOrderGroup? = null,
    private val deck: FireworkField? = null,
    private val audioRoot: Entity = owner,
) : Component(), AutoCloseable {
    private var preparedRun: ProgramClock? = null
    private val meshes = mutableMapOf<Int, AnimatedFireworkMesh>()
    private var active = emptyList<ProgramShot>()
    private var currentRound = emptyList<ProgramShot>()
    private var ground: GroundMesh? = null
    private var groundCue: GroundCue? = null
    private var roundIndex = 0
    private val visible = mutableSetOf<Int>()
    private var layout: ShowLayout? = null
    private val audio = FireworkAudio(audioRoot, surface)
    private val groundAudio = GroundAudio(audioRoot, surface)

    fun setLayout(value: ShowLayout) {
        layout = value
        meshes.values.forEach { it.setLayout(value) }
        audio.setRise(value.extraRise)
    }

    fun advance(deltaSeconds: Float) {
        val run = playback.run
        try {
            if (run !== preparedRun) {
                reset()
                preparedRun = run
                if (run != null) {
                    run.upcoming?.forEach(::prepare)
                    Log.i(Tag, "$surface start duration=${run.durationSeconds}")
                }
            }
            audio.update(
                deltaSeconds = deltaSeconds,
                isPaused = playback.phase == PlaybackPhase.Paused,
                soundEnabled = playback.soundEnabled,
            )
            if (run == null) return
            if (playback.phase == PlaybackPhase.Paused) {
                groundCue?.let {
                    groundAudio.update(it, (run.seconds - currentRound.first().seconds).toFloat(), true, playback.soundEnabled)
                }
            }
            if (playback.phase != PlaybackPhase.Playing) return
            run.advanceTimed(deltaSeconds, { round ->
                // A legal 3 s gap leaves 526 ms of embers during the next lift.
                // Retain only still-live shots, even when one frame crosses several rounds.
                active = active.filter { old ->
                    val live = run.seconds - old.launchTime < FireworkTiming.ShotSeconds
                    if (!live) {
                        meshes.remove(old.id)?.close()
                        visible.remove(old.id)
                    }
                    live
                } + round
                currentRound = round
                val cue = GroundCue(round, roundIndex++)
                groundCue = cue
                if (ground == null) ground = GroundMesh(owner, drawOrderGroup, cue)
                Log.i(Tag, "$surface ground style=${cue.style} at=${round.first().seconds} left=+${cue.offset(-1)} right=+${cue.offset(1)}")
                deck?.lightRound(this, round)
            }) { shot ->
                // A late update can cross two lifts. An older live tail is visual only.
                val age = (run.seconds - shot.launchTime).toFloat()
                if (age < FireworkTiming.ShotSeconds && shot in active) {
                    prepare(shot)
                    if (shot in currentRound) audio.startCue(currentRound, shot, playback.soundEnabled, age)
                    Log.i(Tag, "$surface launch id=${shot.id} at=${shot.launchTime} shape=${shot.shape} " +
                        "palette=${shot.palette} position=${shot.position} seed=${shot.seed}")
                }
            }
            if (active.isNotEmpty()) {
                val elapsed = (run.seconds - currentRound.first().seconds).toFloat()
                val next = run.upcoming?.first()?.seconds ?: run.durationSeconds
                groundCue?.let {
                    groundAudio.update(it, elapsed, false, playback.soundEnabled)
                    ground?.update(it, elapsed, layout?.pointScale ?: 1f)
                }
                deck?.updateLight(this, elapsed, (next - run.seconds).toFloat())
                for (shot in active) {
                    val age = (run.seconds - shot.launchTime).toFloat()
                    if (age < 0f) continue
                    if (age >= FireworkTiming.ShotSeconds) {
                        meshes.remove(shot.id)?.close()
                        continue
                    }
                    val mesh = meshes.getValue(shot.id)
                    when (mesh.update(FireworkTiming.visualAge(age, shot.launchTime), 0)) {
                        MeshWrite.Updated -> if (visible.add(shot.id)) mesh.setVisible(true)
                        MeshWrite.Deferred -> Unit
                        MeshWrite.Failed -> error("Consecutive program mesh writes were rejected")
                    }
                }
                if (active.all { run.seconds - it.launchTime >= FireworkTiming.ShotSeconds }) hideActive()
            }
            // Prepare one future mesh per frame instead of allocating an entire long show.
            run.upcoming?.firstOrNull { it.id !in meshes }?.let(::prepare)
            deck?.updateSmoke(this, run.launchOrder, run.seconds.toFloat(), run.durationSeconds.toFloat())
            playback.update(run)
            if (run.finished) {
                deck?.clearLight(this)
                Log.i(Tag, "$surface complete duration=${run.durationSeconds}")
                hideActive()
                meshes.values.forEach { it.close() }
                meshes.clear()
                preparedRun = run
            }
        } catch (error: Exception) {
            Log.e(Tag, "$surface playback failed", error)
            reset()
            playback.fail()
        }
    }

    private fun prepare(shot: ProgramShot) {
        if (shot.id in meshes) return
        val mesh = AnimatedFireworkMesh(owner, ProgramPointCount, shot, drawOrderGroup,
            reflected = preparedRun?.reflectedIds?.contains(shot.id) == true)
        meshes[shot.id] = mesh
        layout?.let(mesh::setLayout)
        mesh.setVisible(false)
    }

    private fun hideActive() {
        groundAudio.stop()
        ground?.hide()
        groundCue = null
        for (shot in active) meshes.remove(shot.id)?.close()
        visible.clear()
        active = emptyList()
        currentRound = emptyList()
    }

    fun reset() {
        groundAudio.stop()
        ground?.close()
        ground = null
        groundCue = null
        roundIndex = 0
        deck?.clearLight(this)
        audio.stop()
        visible.clear()
        active = emptyList()
        currentRound = emptyList()
        preparedRun = null
        meshes.values.forEach { it.close() }
        meshes.clear()
    }

    override fun close() {
        groundAudio.close()
        audio.close()
        reset()
    }

    private companion object {
        const val Tag = "YanheProgram"
    }
}

// SDK 6.2.8 registers a System by class, across both window compositions.
// The volume can dispose *after* the Stage enters. Release only the last reference.
internal class PlaybackRegistration(private val start: () -> Unit, private val stop: () -> Unit) {
    private var owners = 0

    @Synchronized fun acquire() {
        if (owners == 0) start()
        owners++
    }

    @Synchronized fun release() {
        check(owners > 0)
        if (--owners == 0) stop()
    }
}

private val playbackRegistration = PlaybackRegistration(
    { registerSystem<ProgramPlaybackSystem>() },
    { unregisterSystem<ProgramPlaybackSystem>() },
)

@Composable
internal fun ProgramPlaybackEffect(enabled: Boolean) {
    if (enabled) {
        DisposableEffect(Unit) {
            playbackRegistration.acquire()
            onDispose { playbackRegistration.release() }
        }
    }
}

@Composable
internal fun PlaybackButton(playback: ProgramPlayback, enabled: Boolean, modifier: Modifier = Modifier,
    onPlay: () -> Unit) {
    val phase = playback.phase
    val action = when (phase) {
        PlaybackPhase.Playing -> R.string.program_pause
        PlaybackPhase.Paused -> R.string.program_resume
        PlaybackPhase.Finished -> R.string.program_replay
        else -> R.string.program_play
    }
    Button(
        modifier = modifier,
        enabled = enabled,
        onClick = {
            when (phase) {
                PlaybackPhase.Playing, PlaybackPhase.Paused -> playback.togglePause()
                else -> onPlay()
            }
        },
    ) {
        Text(stringResource(action))
    }
}

@Composable
internal fun ProgramPlaybackControls(
    playback: ProgramPlayback,
    program: FireworkProgram,
    enabled: Boolean = true,
    onPlay: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        PlaybackButton(playback, enabled, onPlay = onPlay)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(R.string.program_elapsed, playback.seconds, playback.run?.durationSeconds ?: program.durationSeconds),
                color = PicoTheme.colorScheme.labelPrimary,
                style = PicoTheme.typography.bodyMedium,
            )
            if (playback.phase == PlaybackPhase.Failed) {
                Text(stringResource(R.string.program_failed), color = PicoTheme.colorScheme.labelPrimary)
            }
        }
        ToggleButton(
            size = ButtonDefaults.Regular, checked = playback.soundEnabled,
            enabled = enabled,
            onCheckedChange = { playback.soundEnabled = it },
        ) {
            Text(stringResource(R.string.program_sound))
        }
    }
}
