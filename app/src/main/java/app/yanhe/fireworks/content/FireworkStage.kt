package app.yanhe.fireworks.content

import android.util.Log
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.yanhe.fireworks.R
import com.pico.spatial.core.ecs.AccessibilityComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.DrawOrderGroup
import com.pico.spatial.core.ecs.DrawOrderGroupComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Slider
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.setAccessibilityActions
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val ControlsId = "stage-controls"
private const val LogTag = "YanheStage"

@Composable
internal fun FireworkStage(
    mainWindowId: String,
    volumeId: String,
    program: FireworkProgram,
    navigationScope: CoroutineScope,
    onClosed: () -> Unit,
) {
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    val scene = remember { StageScene() }
    val playback = remember { ProgramPlayback() }
    var expansion by remember { mutableFloatStateOf(0f) }
    var burstRequest by remember { mutableIntStateOf(0) }
    var transition by remember { mutableStateOf<Job?>(null) }
    var closing by remember { mutableStateOf(false) }

    SpatialView(
        initial = { content, attachments ->
            scene.initialize()
            scene.field.components[ProgramRenderer::class.java] =
                ProgramRenderer(scene.field, playback, "stage", scene.drawOrderGroup).also { scene.programRenderer = it }
            content.addEntity(scene.root)
            scene.field.components[AccessibilityComponent::class.java] =
                AccessibilityComponent(label = "烟花场地", value = "桌面比例").apply {
                    isAccessibilityElement = true
                }
            content.setAccessibilityActions(scene.field, "scene.firework_field") {}
            attachments.entity("stage-controls")?.let { panel ->
                panel.components[AccessibilityComponent::class.java] =
                    AccessibilityComponent(label = "放映控制", value = "场地展开、发射与返回编辑").apply {
                        isAccessibilityElement = true
                    }
                content.setAccessibilityActions(panel, "scene.stage_controls") {}
                panel.components[TransformComponent::class.java]?.position = Vector3(-0.95f, 1.30f, -1.6f)
                panel.components[TransformComponent::class.java]?.scaleVector = Vector3(2.6f, 2.6f, 2.6f)
                content.addEntity(panel)
            }
            Log.i(LogTag, "Stage scene ready")
        },
        update = { _, _ -> scene.update(expansion, burstRequest) },
        attachments = {
            AttachmentPanel(id = ControlsId) {
                val sliderName = stringResource(R.string.stage_scale)
                PicoTheme {
                    Column(
                        modifier = Modifier.width(450.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .backgroundMaterial()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(stringResource(R.string.stage_scale_value, (expansion * 100f).roundToInt()))
                        Slider(
                            value = expansion,
                            onValueChange = { value ->
                                transition?.cancel()
                                expansion = value
                            },
                            modifier = Modifier.fillMaxWidth().semantics { contentDescription = sliderName },
                            enabled = !closing,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val expanded = expansion >= 0.99f
                            Button(
                                enabled = !closing,
                                onClick = {
                                    val target = if (expanded) 0f else 1f
                                    transition?.cancel()
                                    transition = scope.launch {
                                        animate(expansion, target, animationSpec = tween(1350)) { value, _ ->
                                            expansion = value
                                        }
                                    }
                                },
                            ) {
                                Text(stringResource(if (expanded) R.string.stage_recenter_scale else R.string.stage_expand_scale))
                            }
                            Button(enabled = !closing, onClick = {
                                playback.stop()
                                burstRequest++
                            }) {
                                Text(stringResource(R.string.launch_firework))
                            }
                            Button(
                                enabled = !closing,
                                onClick = {
                                    closing = true
                                    Log.i(LogTag, "Returning to editor")
                                    navigationScope.launch {
                                        try {
                                            navigator.closeStage()
                                            navigator.openWindowContainer(mainWindowId, tag = "editor")
                                            Log.i(LogTag, "Editor reopened after Stage close")
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (error: Exception) {
                                            Log.e(LogTag, "Returning to editor failed", error)
                                            closing = false
                                        }
                                    }
                                },
                            ) {
                                Text(stringResource(R.string.stage_return))
                            }
                        }
                        ProgramPlaybackControls(playback, enabled = !closing) {
                            scene.clearBurst()
                            playback.play(program)
                        }
                    }
                }
            }
        },
    )
    ProgramPlaybackEffect(enabled = !closing)
    DisposableEffect(scene) {
        navigator.closeWindowContainer(mainWindowId)
        navigator.closeWindowContainer(volumeId, tag = volumeId)
        onDispose {
            onClosed()
            if (!closing) navigator.openWindowContainer(mainWindowId, tag = "editor")
            scene.close()
            Log.i(LogTag, "Stage scene disposed")
        }
    }
    val endpoint = when (expansion) {
        0f -> 0
        1f -> 100
        else -> null
    }
    LaunchedEffect(endpoint) {
        if (endpoint != null) Log.i(LogTag, "Expansion reached $endpoint")
    }
}

private class StageScene {
    val drawOrderGroup = DrawOrderGroup.create()
    lateinit var root: Entity
        private set
    private val deck = FireworkField()
    val field: Entity get() = deck.entity
    var programRenderer: ProgramRenderer? = null
    private lateinit var backdrop: UnlitMaterial
    private lateinit var sky: MeshResource
    private var burst: BurstFirework? = null
    private var playedRequest = 0
    private var appliedExpansion = -1f

    fun initialize() {
        root = Entity().apply { setName("firework_stage_root") }
        deck.initialize()
        field.apply {
            setName("firework_stage_field")
            components[TransformComponent::class.java]?.position = Vector3(0f, 0.92f, -2.8f)
        }
        check(root.addChild(field))
        field.components[BurstFirework::class.java] =
            BurstFirework(field, drawOrderGroup).also { burst = it }

        backdrop = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.015f, 0.028f, 0.067f, 1f))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setOpacity(0f)
        }
        sky = MeshResource.createSphere(12f)
        attachModel(root, sky, Vector3(0f, 1.5f, 0f), backdrop).apply {
            components[DrawOrderGroupComponent::class.java] = DrawOrderGroupComponent(drawOrderGroup, 0)
        }
        update(0f, 0)
    }

    fun update(expansion: Float, burstRequest: Int) {
        if (expansion != appliedExpansion) {
            val scale = 1f + 3.6f * expansion
            field.components[TransformComponent::class.java]?.scaleVector = Vector3(scale, scale, scale)
            val inverseScale = 1f / scale
            burst?.setPointSizeScale(inverseScale)
            programRenderer?.setPointSizeScale(inverseScale)
            backdrop.setOpacity(0.92f * expansion)
            appliedExpansion = expansion
            field.components[AccessibilityComponent::class.java]?.value =
                "场地展开 ${(expansion * 100f).roundToInt()}%"
        }
        if (burstRequest != playedRequest) {
            burst?.play()
            playedRequest = burstRequest
            Log.i(LogTag, "Stage burst $burstRequest")
        }
    }

    fun close() {
        programRenderer?.close()
        burst?.close()
        deck.close()
        if (::root.isInitialized && root.valid) root.destroy()
        if (::sky.isInitialized) sky.close()
        if (::backdrop.isInitialized) backdrop.close()
    }

    fun clearBurst() {
        burst?.stop()
    }
}

internal class FireworkField : AutoCloseable {
    lateinit var entity: Entity
        private set
    private val meshes = mutableListOf<MeshResource>()
    private val materials = mutableListOf<UnlitMaterial>()

    fun initialize() {
        entity = Entity()
        val deck = material(Color4(0.033f, 0.064f, 0.13f, 1f))
        val edge = material(Color4(0.15f, 0.34f, 0.56f, 1f))
        val marker = material(Color4(0.88f, 0.58f, 0.26f, 1f))
        attachModel(entity, box(Vector3(0.88f, 0.035f, 0.55f)), Vector3(0f, -0.18f, 0f), deck)
        val edgeMesh = box(Vector3(0.89f, 0.009f, 0.012f))
        for (z in listOf(-0.27f, 0.27f)) {
            attachModel(entity, edgeMesh, Vector3(0f, -0.157f, z), edge)
        }
        val markerMesh = box(Vector3(0.038f, 0.012f, 0.038f))
        for (position in LaunchPosition.entries) {
            attachModel(entity, markerMesh, Vector3(position.x, -0.151f, 0f), marker)
        }
    }

    override fun close() {
        if (::entity.isInitialized && entity.valid) entity.destroy()
        meshes.forEach { it.close() }
        materials.forEach { it.close() }
    }

    private fun material(color: Color4): UnlitMaterial =
        UnlitMaterial.create(BlendingMode.OPAQUE).also {
            it.setBaseColor(color)
            materials.add(it)
        }

    private fun box(size: Vector3): MeshResource = MeshResource.createBox(size).also { meshes.add(it) }

}

private fun attachModel(parent: Entity, mesh: MeshResource, position: Vector3, material: UnlitMaterial): Entity {
    val entity = Entity().apply {
        components[TransformComponent::class.java]?.position = position
        components[ModelComponent::class.java] = ModelComponent(mesh, material)
    }
    check(parent.addChild(entity))
    return entity
}
