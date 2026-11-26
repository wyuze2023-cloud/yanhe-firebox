package app.yanhe.fireworks.content

import com.pico.spatial.core.ecs.AccessibilityComponent
import com.pico.spatial.ui.foundation.content.setAccessibilityActions
import android.content.pm.ApplicationInfo
import android.graphics.BitmapFactory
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
import com.pico.spatial.core.ecs.ParticleComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.particle.ParticleBlendingMode
import com.pico.spatial.core.ecs.particle.ParticleColorGradient
import com.pico.spatial.core.ecs.particle.ParticleColorMode
import com.pico.spatial.core.ecs.particle.ParticleColorType
import com.pico.spatial.core.ecs.particle.ParticleEmitterShape
import com.pico.spatial.core.ecs.particle.ParticleEmitterShapeType
import com.pico.spatial.core.ecs.particle.ParticleFloatProperty
import com.pico.spatial.core.ecs.particle.ParticleFloatVaryingProperty
import com.pico.spatial.core.ecs.particle.ParticleIntVaryingProperty
import com.pico.spatial.core.ecs.particle.ParticleMaterialType
import com.pico.spatial.core.ecs.particle.ParticleSpace
import com.pico.spatial.core.ecs.particle.ParticleVaryingPropertyType
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.ToggleButton
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem

private const val SparkCount = 180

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
    lateinit var glow: TextureResource
    var emitter: Entity? = null
    var pointRing: PointRing? = null
    var continuousFirework: ContinuousFirework? = null
    val field = FireworkField()
    var programRenderer: ProgramRenderer? = null
    var playedRequest = 0

    fun dispose() {
        programRenderer?.close()
        field.close()
        continuousFirework?.close()
        pointRing?.close()
        if (::owner.isInitialized && owner.valid) owner.destroy()
        if (::glow.isInitialized) glow.close()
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
    val assets = LocalContext.current.assets
    val animated = !paused && (mode == VolumeMode.Continuous || mode == VolumeMode.Benchmark)
    val showProgram = !paused && mode == VolumeMode.Program
    SpatialView(
        modifier = Modifier.fillMaxSize(),
        initial = { content, _ ->
            val bitmap = assets.open("firework_glow.png").use { BitmapFactory.decodeStream(it) }
            scene.glow = TextureResource.create(bitmap).apply { toGlobal() }
            scene.owner = Entity().apply { setName("firework-volume-root") }
            content.addEntity(scene.owner)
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
                scene.emitter?.destroy()
                scene.emitter = null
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
                            scene.emitter?.destroy()
                            scene.emitter = createEmitter(scene.glow).also { scene.owner.addChild(it) }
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
    ProgramPlaybackEffect(enabled = showProgram)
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

internal fun createEmitter(glow: TextureResource): Entity = Entity().apply {
    setName("firework-burst")
    components[TransformComponent::class.java] = TransformComponent().apply {
        // A little above the SpatialView center leaves room for the sparks to fall.
        position = Vector3(0f, 0.08f, 0f)
    }
    components[ParticleComponent::class.java] = ParticleComponent().apply {
        isLoop = false
        isMainSimulationEnabled = true
        isSubSimulationEnabled = false
        emitterShape = ParticleEmitterShape(
            type = ParticleEmitterShapeType.SPHERE,
            size = Vector3(0.016f, 0.016f, 0.016f),
        )
        birthRateFull = ParticleFloatVaryingProperty(value = 0f)
        emissionDuration = ParticleFloatProperty(value = 1f)
        mainBurstCount = ParticleIntVaryingProperty(value = SparkCount)
        mainBurstStartTime = 0.55f
        mainBurstTime = -1f
        mainBurstCycles = 1
        mainBurstProbability = 1f

        mainSimulation.apply {
            isVisible = true
            maxParticleCount = SparkCount
            simulationSpace = ParticleSpace.LOCAL
            startSize = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.019f, 0.034f)
            startSpeed = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 0.23f, 0.34f)
            lifetime = ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM, 1.15f, 1.65f)
            emitSpreadingAngle = 0f
            isMotionEnabled = true
            acceleration = Vector3(0f, -0.18f, 0f)
            drag = ParticleFloatVaryingProperty(value = 0.85f)
            isColorGradientEnabled = true
            colorGradient = ParticleColorGradient(
                colorType = ParticleColorType.LINEAR,
                startColor = Color4(1f, 0.84f, 0.45f, 1f),
                endColor = Color4(0.95f, 0.17f, 0.015f, 0f),
            )
            material.apply {
                materialType = ParticleMaterialType.DEFAULT_UNLIT
                blendingMode = ParticleBlendingMode.ADDITIVE
                colorMode = ParticleColorMode.COLOR
                baseColorMap = glow
            }
        }
        isEmitting = true
    }
}
