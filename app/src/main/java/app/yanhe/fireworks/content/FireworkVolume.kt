package app.yanhe.fireworks.content

import com.pico.spatial.core.ecs.AccessibilityComponent
import com.pico.spatial.ui.foundation.content.setAccessibilityActions
import android.content.pm.ApplicationInfo
import android.os.Trace
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.IntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.yanhe.fireworks.R
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.ToggleButton
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem

private enum class VolumeMode {
    Burst,
    SingleRing,
    DoubleRing,
    Continuous,
    Benchmark,
    Program,
}

private class VolumeScene {
    lateinit var owner: Entity
    var burst: BurstFirework? = null
    var pointRing: PointRing? = null
    var continuousFirework: ContinuousFirework? = null
    val field = FireworkField()
    var programRenderer: ProgramRenderer? = null
    var playedRequest = 0

    fun dispose() {
        burst?.close()
        programRenderer?.close()
        field.close()
        continuousFirework?.close()
        pointRing?.close()
        if (::owner.isInitialized && owner.valid) owner.destroy()
    }
}

@Composable
internal fun FireworkVolume(
    burstRequest: IntState,
    program: FireworkProgram,
    onReturn: () -> Unit,
    paused: Boolean = false,
) {
    val replay = remember { mutableIntStateOf(0) }
    val launch = burstRequest.intValue
    var mode by remember(launch) { mutableStateOf(VolumeMode.Burst) }
    val playback = remember { ProgramPlayback() }
    val debuggable = LocalContext.current.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    Box(Modifier.fillMaxSize()) {
        FireworkScene(launch + replay.intValue, mode, playback, paused)
        Column(
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp)
                .clip(RoundedCornerShape(16.dp)).backgroundMaterial().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                ProgramPlaybackControls(playback, enabled = !paused) {
                    mode = VolumeMode.Program
                    playback.play(program)
                }
                Button(enabled = !paused, onClick = onReturn) {
                    Text(stringResource(R.string.stage_return))
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(onClick = {
                    mode = VolumeMode.Burst
                    replay.intValue++
                }) {
                    Text(stringResource(R.string.replay_3d_firework))
                }
                ToggleButton(
                    checked = mode == VolumeMode.SingleRing,
                    onCheckedChange = { if (it) mode = VolumeMode.SingleRing },
                ) {
                    Text(stringResource(R.string.point_ring_single))
                }
                ToggleButton(
                    checked = mode == VolumeMode.DoubleRing,
                    onCheckedChange = { if (it) mode = VolumeMode.DoubleRing },
                ) {
                    Text(stringResource(R.string.point_ring_double))
                }
                ToggleButton(
                    checked = mode == VolumeMode.Continuous,
                    onCheckedChange = { mode = if (it) VolumeMode.Continuous else VolumeMode.Burst },
                ) {
                    Text(stringResource(R.string.continuous_firework))
                }
                if (debuggable) {
                    ToggleButton(
                        checked = mode == VolumeMode.Benchmark,
                        onCheckedChange = { mode = if (it) VolumeMode.Benchmark else VolumeMode.Burst },
                    ) {
                        Text(stringResource(R.string.firework_benchmark))
                    }
                }
            }
        }
    }
}

@Composable
private fun FireworkScene(burstRequest: Int, mode: VolumeMode, playback: ProgramPlayback, paused: Boolean) {
    val scene = remember { VolumeScene() }
    val animated = !paused && (mode == VolumeMode.Continuous || mode == VolumeMode.Benchmark)
    val showProgram = !paused && mode == VolumeMode.Program
    SpatialView(
        modifier = Modifier.fillMaxSize(),
        initial = { content, _ ->
            scene.owner = Entity().apply { setName("firework-volume-root") }
            content.addEntity(scene.owner)
            val burstRoot = Entity().apply {
                components[TransformComponent::class.java]?.scaleVector = Vector3(0.8f, 0.8f, 0.8f)
            }
            check(scene.owner.addChild(burstRoot))
            burstRoot.components[BurstFirework::class.java] =
                BurstFirework(burstRoot).also { scene.burst = it }
            scene.field.initialize()
            scene.field.entity.apply {
                setName("firework-volume-field")
                components[TransformComponent::class.java]?.scaleVector = Vector3(0.8f, 0.8f, 0.8f)
                components[ProgramRenderer::class.java] =
                    ProgramRenderer(this, playback, "volume").also { scene.programRenderer = it }
                enabled = false
            }
            scene.field.entity.components[AccessibilityComponent::class.java] =
                AccessibilityComponent(label = "桌面烟花场地", value = "三发节目预演").apply {
                    isAccessibilityElement = true
                }
            content.setAccessibilityActions(scene.field.entity, "scene.volume_field") {}
            check(scene.owner.addChild(scene.field.entity))
        },
        update = { _, _ ->
            scene.owner.enabled = !paused
            scene.field.entity.enabled = showProgram
            if (paused) {
                scene.continuousFirework?.stop()
                return@SpatialView
            }
            if (mode != VolumeMode.Burst) {
                scene.burst?.stop()
            }
            if (!animated) scene.continuousFirework?.stop()
            when (mode) {
                VolumeMode.Program -> scene.pointRing?.hide()
                VolumeMode.Continuous, VolumeMode.Benchmark -> {
                    scene.pointRing?.hide()
                    val firework = scene.continuousFirework ?: ContinuousFirework(scene.owner).also {
                        scene.owner.components[ContinuousFirework::class.java] = it
                        scene.continuousFirework = it
                    }
                    firework.start(measure = mode == VolumeMode.Benchmark)
                }
                VolumeMode.SingleRing, VolumeMode.DoubleRing -> {
                    val layout = if (mode == VolumeMode.SingleRing) RingLayout.Single else RingLayout.Double
                    val ring = scene.pointRing ?: PointRing.attach(scene.owner, layout).also {
                        scene.pointRing = it
                    }
                    ring.show(layout)
                }
                VolumeMode.Burst -> {
                    scene.pointRing?.hide()
                    if (burstRequest != scene.playedRequest) {
                        Trace.beginSection("Yanhe: attach 3D burst")
                        try {
                            scene.burst?.play()
                            scene.playedRequest = burstRequest
                        } finally {
                            Trace.endSection()
                        }
                    }
                }
            }
        },
    )
    DisposableEffect(scene) {
        onDispose { scene.dispose() }
    }
    ProgramPlaybackEffect(enabled = !paused && (showProgram || mode == VolumeMode.Burst))
    if (showProgram) {
        DisposableEffect(scene) {
            onDispose {
                playback.stop()
                scene.programRenderer?.close()
            }
        }
    }
    if (animated) {
        DisposableEffect(scene) {
            registerSystem<ContinuousFireworkSystem>()
            onDispose { unregisterSystem<ContinuousFireworkSystem>() }
        }
    }
}
