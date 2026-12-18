package app.yanhe.fireworks.content

import com.pico.spatial.core.ecs.AccessibilityComponent
import com.pico.spatial.ui.foundation.content.setAccessibilityActions
import android.content.pm.ApplicationInfo
import android.os.Trace
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.yanhe.fireworks.R
import com.pico.spatial.core.ecs.DrawOrderGroup
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.ToggleButton
import com.pico.spatial.ui.design.windows.Toolbar
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem

private const val CaseHintId = "case-guide"

private enum class VolumeMode {
    Burst,
    SingleRing,
    DoubleRing,
    Continuous,
    Benchmark,
    Program,
}

private val VolumeFireworkScale = DisplayCase.PreviewScale
private val VolumeFireworkOffset = Vector3(0f, DisplayCase.PreviewY, 0f)

private class VolumeScene {
    lateinit var owner: Entity
    var hint: Entity? = null
    var burst: BurstFirework? = null
    var pointRing: PointRing? = null
    var continuousFirework: ContinuousFirework? = null
    var programRoot: Entity? = null
    val field = FireworkField()
    var programRenderer: ProgramRenderer? = null
    var playedRequest = 0
    var playedShot: ProgramShot? = null
    private var disposed = false

    fun dispose() {
        if (disposed) return
        disposed = true
        burst?.close()
        burst = null
        programRenderer?.close()
        programRenderer = null
        field.close()
        continuousFirework?.close()
        continuousFirework = null
        pointRing?.close()
        pointRing = null
        if (::owner.isInitialized && owner.valid) owner.destroy()
    }
}

@Composable
internal fun FireworkVolume(
    burstRequest: IntState,
    program: FireworkProgram,
    previewShot: ProgramShot,
    guide: SpatialGuide,
    onReturn: () -> Unit,
    paused: Boolean = false,
    previewWhole: Boolean,
    canEnter: Boolean,
    stageError: Boolean,
    onEnter: () -> Unit,
) {
    DisposableEffect(guide) {
        guide.finish(GuideStop.Home)
        onDispose { guide.finish(GuideStop.Case) }
    }
    val replay = remember { mutableIntStateOf(0) }
    val launch = burstRequest.intValue
    var mode by remember(launch) { mutableStateOf(if (previewWhole) VolumeMode.Program else VolumeMode.Burst) }
    // The ECS renderer keeps this object for the entire window lifetime.
    val playback = remember { ProgramPlayback() }
    androidx.compose.runtime.LaunchedEffect(launch) {
        if (previewWhole && !paused) playback.play(program) else playback.stop()
    }
    val debuggable = LocalContext.current.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    var experimentsOpen by remember { mutableStateOf(false) }
    var caseVisible by remember { mutableStateOf(true) }
    val status = when (mode) {
        VolumeMode.Program -> {
            val shots = playback.run?.shots ?: program.shots
            stringResource(R.string.volume_program_progress, playback.launched, shots.size)
        }
        VolumeMode.Burst -> stringResource(
            R.string.volume_shot_caption,
            stringResource(previewShot.recipe?.pattern?.title ?: previewShot.shape.title),
            stringResource(if (previewShot.recipe != null) R.string.ai_firework else previewShot.palette.title),
            stringResource(previewShot.position.title),
        )
        else -> stringResource(R.string.firework_experiments)
    }
    val changed = mode == VolumeMode.Program && playback.run?.shots?.let { it != program.shots } == true
    FireworkScene(launch + replay.intValue, previewShot, mode, playback, paused, caseVisible, status, guide, changed)
    Toolbar {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                status,
                style = PicoTheme.typography.titleSmall,
                color = PicoTheme.colorScheme.labelPrimary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                ProgramPlaybackControls(playback, program, enabled = !paused) {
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
                Button(enabled = canEnter, onClick = onEnter) {
                    Text(if (changed)
                        "放映最新节目" else "沉浸放映")
                }
                if (!previewWhole) Button(enabled = !paused, onClick = {
                    mode = VolumeMode.Burst
                    replay.intValue++
                }) {
                    Text(stringResource(R.string.replay_3d_firework))
                }
                ToggleButton(size = ButtonDefaults.Regular, checked = caseVisible, enabled = !paused, onCheckedChange = {
                    caseVisible = it
                }) {
                    Text(stringResource(R.string.volume_case))
                }
                if (debuggable && !previewWhole) {
                    ToggleButton(size = ButtonDefaults.Regular, checked = experimentsOpen, onCheckedChange = { experimentsOpen = it }) {
                        Text(stringResource(R.string.firework_experiments))
                    }
                }
            }
            if (stageError) Text(stringResource(R.string.stage_open_failed))
            if (experimentsOpen && !previewWhole) Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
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
                if (debuggable && !previewWhole) {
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
private fun FireworkScene(
    burstRequest: Int,
    previewShot: ProgramShot,
    mode: VolumeMode,
    playback: ProgramPlayback,
    paused: Boolean,
    caseVisible: Boolean,
    status: String,
    guide: SpatialGuide,
    changed: Boolean,
) {
    val guiding = !paused && guide.wants(GuideStop.Case)
    val scene = remember { VolumeScene() }
    val animated = !paused && (mode == VolumeMode.Continuous || mode == VolumeMode.Benchmark)
    val showProgram = !paused && mode == VolumeMode.Program
    SpatialView(
        modifier = Modifier.fillMaxSize(),
        initial = { content, _ ->
            val order = DrawOrderGroup.create()
            scene.owner = Entity().apply { setName("firework-volume-root") }
            content.addEntity(scene.owner)
            val burstRoot = Entity().apply {
                components[TransformComponent::class.java]?.apply {
                    scaleVector = Vector3(VolumeFireworkScale, VolumeFireworkScale, VolumeFireworkScale)
                    position = VolumeFireworkOffset
                }
            }
            check(scene.owner.addChild(burstRoot))
            burstRoot.components[BurstFirework::class.java] =
                BurstFirework(burstRoot, order, scene.field).also { scene.burst = it }
            val programRoot = Entity().apply {
                setName("firework-volume-program-root")
                components[TransformComponent::class.java]?.apply {
                    scaleVector = Vector3(VolumeFireworkScale, VolumeFireworkScale, VolumeFireworkScale)
                    position = VolumeFireworkOffset
                }
                enabled = false
            }
            check(scene.owner.addChild(programRoot))
            programRoot.components[ProgramRenderer::class.java] =
                ProgramRenderer(programRoot, playback, "volume", order, scene.field).also { scene.programRenderer = it }
            scene.programRoot = programRoot
            scene.field.initialize(order)
            scene.field.entity.apply {
                setName("firework-volume-field")
                components[TransformComponent::class.java]?.apply {
                    scaleVector = Vector3(VolumeFireworkScale, VolumeFireworkScale, VolumeFireworkScale)
                    position = VolumeFireworkOffset
                }
                enabled = false
            }
            scene.field.entity.components[AccessibilityComponent::class.java] =
                AccessibilityComponent(label = "桌面烟花场地", value = "烟花节目预演").apply {
                    isAccessibilityElement = true
                }
            content.setAccessibilityActions(scene.field.entity, "scene.volume_field") {}
            check(scene.owner.addChild(scene.field.entity))
        },
        update = { content, attachments ->
            // In the same dynamic world scale as the case, above its front bevel.
            if (guiding) {
                attachments.entity(CaseHintId)?.takeIf { it !== scene.hint }?.let { panel ->
                    panel.components[AccessibilityComponent::class.java] =
                        AccessibilityComponent(label = "亚克力盒指引", value = "侧身观察、隐藏外壳和沉浸放映").apply {
                            isAccessibilityElement = true
                        }
                    content.setAccessibilityActions(panel, "scene.case_guide") {}
                    panel.components[TransformComponent::class.java]?.apply {
                        position = Vector3(0f, VolumeFireworkOffset.y + DisplayCase.Top * VolumeFireworkScale + .070f,
                            DisplayCase.HalfDepth * VolumeFireworkScale)
                        scaleVector = Vector3(1.60f, 1.60f, 1.60f)
                    }
                    content.addEntity(panel)
                    scene.hint = panel
                }
            } else scene.hint = null
            scene.owner.enabled = !paused
            scene.burst?.setSoundEnabled(playback.soundEnabled)
            scene.field.entity.enabled = showProgram || (!paused && mode == VolumeMode.Burst)
            scene.field.setCaseOpacity(if (caseVisible) 1f else 0f)
            scene.field.entity.components[AccessibilityComponent::class.java]?.value = status
            scene.programRoot?.enabled = showProgram
            if (paused) {
                scene.burst?.stop()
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
                    val firework = scene.continuousFirework ?: run {
                        val root = Entity().apply {
                            setName("firework-volume-continuous-root")
                            components[TransformComponent::class.java]?.apply {
                                scaleVector = Vector3(VolumeFireworkScale, VolumeFireworkScale, VolumeFireworkScale)
                                position = VolumeFireworkOffset
                            }
                        }
                        check(scene.owner.addChild(root))
                        ContinuousFirework(root).also {
                            root.components[ContinuousFirework::class.java] = it
                            scene.continuousFirework = it
                        }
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
                    if (burstRequest != scene.playedRequest || previewShot != scene.playedShot) {
                        scene.burst?.let { burst ->
                            Trace.beginSection("Yanhe: attach 3D burst")
                            try {
                                // Editing the preview stays quiet. Explicit replay has sound.
                                burst.play(previewShot, withSound = burstRequest != scene.playedRequest)
                                scene.playedRequest = burstRequest
                                scene.playedShot = previewShot
                            } finally {
                                Trace.endSection()
                            }
                        }
                    }
                }
            }
        },
        attachments = {
            if (guiding) AttachmentPanel(id = CaseHintId) {
                PicoTheme {
                    Row(Modifier.background(Color(0xEF142039), RoundedCornerShape(22.dp))
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.width(340.dp)) {
                            val tip = GuideTips.caseTip(caseVisible, playback.phase, changed)
                            Text(tip.title, color = Color(0xFFFFE5AB),
                                style = PicoTheme.typography.titleSmall)
                            Text(tip.detail,
                                style = PicoTheme.typography.bodyMedium, color = Color.White)
                        }
                        Button(size = ButtonDefaults.Small, onClick = { guide.finish(GuideStop.Case) }) { Text("收起提示") }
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
                scene.programRenderer?.reset()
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
