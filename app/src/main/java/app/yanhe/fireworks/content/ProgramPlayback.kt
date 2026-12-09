package app.yanhe.fireworks.content

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.ToggleButton
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem

private const val ProgramPointCount = 1200

internal enum class PlaybackPhase { Idle, Playing, Paused, Finished, Failed }

internal class ProgramPlayback {
    var soundEnabled by mutableStateOf(true)
    var run by mutableStateOf<ProgramClock?>(null)
        private set
    var phase by mutableStateOf(PlaybackPhase.Idle)
        private set
    var seconds by mutableIntStateOf(0)
        private set

    fun play(program: FireworkProgram) {
        run = ProgramClock(program)
        seconds = 0
        phase = PlaybackPhase.Playing
    }

    fun togglePause() {
        phase = if (phase == PlaybackPhase.Playing) PlaybackPhase.Paused else PlaybackPhase.Playing
    }

    fun stop() {
        run = null
        phase = PlaybackPhase.Idle
        seconds = 0
    }

    fun update(clock: ProgramClock) {
        seconds = clock.seconds.toInt()
        if (clock.finished) phase = PlaybackPhase.Finished
    }

    fun fail() {
        run = null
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
) : Component(), AutoCloseable {
    private var shot = DefaultShot
    private var mesh = AnimatedFireworkMesh(owner, ProgramPointCount, shot, drawOrderGroup).apply { setVisible(false) }
    private var pointSizeScale = 1f
    private var age = FireworkTiming.ShotSeconds

    fun play(selectedShot: ProgramShot = DefaultShot) {
        if (selectedShot != shot) {
            val nextMesh = AnimatedFireworkMesh(owner, ProgramPointCount, selectedShot, drawOrderGroup).apply {
                setPointSizeScale(pointSizeScale)
            }
            mesh.close()
            shot = selectedShot
            mesh = nextMesh
        }
        age = 0f
        mesh.setVisible(mesh.update(age, 0))
        Log.i("YanheBurst", "launch shape=${shot.shape} palette=${shot.palette} seed=${shot.seed}")
    }

    fun stop() {
        age = FireworkTiming.ShotSeconds
        mesh.setVisible(false)
    }

    fun setPointSizeScale(scale: Float) {
        pointSizeScale = scale
        mesh.setPointSizeScale(scale)
    }

    fun advance(deltaSeconds: Float) {
        if (age >= FireworkTiming.ShotSeconds) return
        age += deltaSeconds.coerceIn(0f, 0.1f)
        if (age >= FireworkTiming.ShotSeconds || !mesh.update(age, 0)) stop()
    }

    override fun close() = mesh.close()

    private companion object {
        val DefaultShot = ProgramShot(0, 0, BurstShape.Sphere, ShotPalette.Gold, LaunchPosition.Center, 238)
    }
}

internal class ProgramRenderer(
    private val owner: Entity,
    private val playback: ProgramPlayback,
    private val surface: String,
    private val drawOrderGroup: DrawOrderGroup? = null,
) : Component(), AutoCloseable {
    private var preparedRun: ProgramClock? = null
    private val meshes = mutableMapOf<Int, AnimatedFireworkMesh>()
    private var active: ProgramShot? = null
    private var pointSizeScale = 1f
    private val audio = FireworkAudio(owner, surface)

    fun setPointSizeScale(scale: Float) {
        pointSizeScale = scale.coerceIn(0.20f, 1f)
        meshes.values.forEach { it.setPointSizeScale(pointSizeScale) }
    }

    fun advance(deltaSeconds: Float) {
        val run = playback.run
        try {
            if (run !== preparedRun) {
                reset()
                if (run != null) {
                    for (shot in run.shots) {
                        meshes[shot.id] = AnimatedFireworkMesh(owner, ProgramPointCount, shot, drawOrderGroup).apply {
                            setPointSizeScale(pointSizeScale)
                            setVisible(false)
                        }
                    }
                    Log.i(Tag, "$surface start duration=${run.durationSeconds}")
                }
                preparedRun = run
            }
            active?.let { shot ->
                audio.update(
                    age = ((run?.seconds ?: 0.0) - shot.seconds).toFloat(),
                    isPaused = playback.phase == PlaybackPhase.Paused,
                    soundEnabled = playback.soundEnabled,
                )
            }
            if (run == null || playback.phase != PlaybackPhase.Playing) return
            run.advance(deltaSeconds) { shot ->
                hideActive()
                active = shot
                meshes.getValue(shot.id).setVisible(true)
                audio.start(shot, playback.soundEnabled)
                Log.i(Tag, "$surface launch id=${shot.id} at=${shot.seconds} shape=${shot.shape} " +
                    "palette=${shot.palette} position=${shot.position} seed=${shot.seed}")
            }
            active?.let { shot ->
                val age = (run.seconds - shot.seconds).toFloat()
                if (age >= FireworkTiming.ShotSeconds) {
                    hideActive()
                } else {
                    val mesh = meshes.getValue(shot.id)
                    check(mesh.update(age, 0)) { "Program mesh update was rejected" }
                }
            }
            playback.update(run)
            if (run.finished) {
                Log.i(Tag, "$surface complete duration=${run.durationSeconds}")
                reset()
                preparedRun = run
            }
        } catch (error: Exception) {
            Log.e(Tag, "$surface playback failed", error)
            reset()
            playback.fail()
        }
    }

    private fun hideActive() {
        audio.stop()
        active?.let { meshes.getValue(it.id).setVisible(false) }
        active = null
    }

    fun reset() {
        audio.stop()
        active = null
        preparedRun = null
        meshes.values.forEach { it.close() }
        meshes.clear()
    }

    override fun close() {
        audio.close()
        reset()
    }

    private companion object {
        const val Tag = "YanheProgram"
    }
}

@Composable
internal fun ProgramPlaybackEffect(enabled: Boolean) {
    if (enabled) {
        DisposableEffect(Unit) {
            registerSystem<ProgramPlaybackSystem>()
            onDispose { unregisterSystem<ProgramPlaybackSystem>() }
        }
    }
}

@Composable
internal fun ProgramPlaybackControls(
    playback: ProgramPlayback,
    program: FireworkProgram,
    enabled: Boolean = true,
    onPlay: () -> Unit,
) {
    val phase = playback.phase
    val action = when (phase) {
        PlaybackPhase.Playing -> R.string.program_pause
        PlaybackPhase.Paused -> R.string.program_resume
        PlaybackPhase.Finished -> R.string.program_replay
        else -> R.string.program_play
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(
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
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(R.string.program_elapsed, playback.seconds, playback.run?.durationSeconds ?: program.durationSeconds),
                color = PicoTheme.colorScheme.labelPrimary,
                style = PicoTheme.typography.bodyMedium,
            )
            if (phase == PlaybackPhase.Failed) {
                Text(stringResource(R.string.program_failed), color = PicoTheme.colorScheme.labelPrimary)
            }
        }
        ToggleButton(
            checked = playback.soundEnabled,
            enabled = enabled,
            onCheckedChange = { playback.soundEnabled = it },
        ) {
            Text(stringResource(R.string.program_sound))
        }
    }
}
