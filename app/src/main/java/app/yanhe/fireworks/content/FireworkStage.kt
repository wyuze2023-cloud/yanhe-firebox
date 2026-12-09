package app.yanhe.fireworks.content

import android.util.Log
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.RectF
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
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
import com.pico.spatial.core.ecs.resource.TextureColorSpace
import com.pico.spatial.core.ecs.resource.TextureCreateOption
import com.pico.spatial.core.ecs.resource.TextureEncoding
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.plane.PlaneAnchor
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.base.SemanticLabelType
import com.pico.spatial.sense.base.TrackingState
import com.pico.spatial.sense.plane.PlaneOrientation
import com.pico.spatial.sense.plane.PlaneTrackingManager
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Slider
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.ToggleButton
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.setAccessibilityActions
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.hand.HandTrackingProvider
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.awaitCancellation
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val ControlsId = "stage-controls"
private const val LogTag = "YanheStage"
private const val HandTrackingPermission = "com.picovr.permission.HAND_TRACKING"
private const val HandTrackingRequestCode = 2408
private const val SpatialDataPermission = "com.picovr.permission.SPATIAL_DATA"
private const val SpatialDataRequestCode = 2409

@Composable
internal fun FireworkStage(
    mainWindowId: String,
    volumeId: String,
    program: FireworkProgram,
    navigationScope: CoroutineScope,
    onClosed: () -> Unit,
    hasEditor: () -> Boolean,
    showcase: Boolean = false,
) {
    val navigator = LocalSpatialNavigator.current
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    val scene = remember { StageScene() }
    val playback = remember { ProgramPlayback() }
    val handTrackingProvider = remember { HandTrackingProvider() }
    var expansion by remember { mutableFloatStateOf(0f) }
    var burstRequest by remember { mutableIntStateOf(0) }
    var selectedHandheld by remember { mutableStateOf<HandheldFireworkType?>(null) }
    var tablePlacementRequested by remember { mutableStateOf(false) }
    var tablePlacementMessage by remember { mutableIntStateOf(R.string.stage_table_hint) }
    var hasSpatialDataPermission by remember(activity) {
        mutableStateOf(
            activity != null && ContextCompat.checkSelfPermission(activity, SpatialDataPermission) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var trackingSupport by remember { mutableStateOf(handTrackingProvider.supportState) }
    var hasHandTrackingPermission by remember(activity) {
        mutableStateOf(
            activity != null && ContextCompat.checkSelfPermission(activity, HandTrackingPermission) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var permissionRequestAttempted by remember { mutableStateOf(false) }
    var transition by remember { mutableStateOf<Job?>(null) }
    var closing by remember { mutableStateOf(false) }

    fun selectHandheld(type: HandheldFireworkType) {
        val next = if (selectedHandheld == type) null else type
        if (next != selectedHandheld) permissionRequestAttempted = false
        selectedHandheld = next
        if (
            next != null && !permissionRequestAttempted && activity != null &&
            !hasHandTrackingPermission
        ) {
            permissionRequestAttempted = true
            ActivityCompat.requestPermissions(activity, arrayOf(HandTrackingPermission), HandTrackingRequestCode)
        }
    }

    fun findTable() {
        if (activity == null) return
        hasSpatialDataPermission = ContextCompat.checkSelfPermission(activity, SpatialDataPermission) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasSpatialDataPermission) {
            ActivityCompat.requestPermissions(activity, arrayOf(SpatialDataPermission), SpatialDataRequestCode)
            tablePlacementMessage = R.string.stage_table_permission_required
            return
        }
        scene.clearTablePlacement()
        tablePlacementMessage = R.string.stage_table_searching
        tablePlacementRequested = true
    }

    LaunchedEffect(tablePlacementRequested, hasSpatialDataPermission) {
        if (!tablePlacementRequested || !hasSpatialDataPermission) return@LaunchedEffect
        val subscription = PlaneTrackingManager.subscribeAnchorUpdate { update ->
            if (PlaneTrackingManager.state != TrackingState.RUNNING) return@subscribeAnchorUpdate
            val anchor = update.anchor
            if (anchor.semantics != SemanticLabelType.TABLE ||
                anchor.planeOrientation != PlaneOrientation.HORIZONTAL_UPWARD
            ) return@subscribeAnchorUpdate
            when (update.event) {
                AnchorUpdate.Event.ADDED, AnchorUpdate.Event.UPDATED, AnchorUpdate.Event.LOADED -> {
                    if (scene.placeOnTable(anchor)) tablePlacementMessage = R.string.stage_table_placed
                }
                AnchorUpdate.Event.REMOVED -> {
                    scene.clearTablePlacement()
                    tablePlacementMessage = R.string.stage_table_not_found
                }
                else -> Unit
            }
        }
        PlaneTrackingManager.start()
        try {
            awaitCancellation()
        } finally {
            PlaneTrackingManager.stop()
            subscription.cancel()
        }
    }

    LaunchedEffect(handTrackingProvider, selectedHandheld != null) {
        if (selectedHandheld == null) return@LaunchedEffect
        while (true) {
            trackingSupport = handTrackingProvider.supportState
            hasHandTrackingPermission = activity != null &&
                ContextCompat.checkSelfPermission(activity, HandTrackingPermission) == PackageManager.PERMISSION_GRANTED
            delay(350)
        }
    }

    DisposableEffect(handTrackingProvider, selectedHandheld != null, hasHandTrackingPermission) {
        if (selectedHandheld != null) {
            val result = handTrackingProvider.start()
            Log.i(LogTag, "Hand tracking start=$result support=${handTrackingProvider.supportState}")
        } else {
            handTrackingProvider.stop()
        }
        onDispose { handTrackingProvider.stop() }
    }

    SpatialView(
        initial = { content, attachments ->
            scene.initialize(handTrackingProvider)
            scene.field.components[ProgramRenderer::class.java] =
                ProgramRenderer(scene.field, playback, "stage", scene.drawOrderGroup).also { scene.programRenderer = it }
            content.addEntity(scene.root)
            scene.field.components[AccessibilityComponent::class.java] =
                AccessibilityComponent(label = "烟花场地", value = "桌面比例").apply {
                    isAccessibilityElement = true
                }
            content.setAccessibilityActions(scene.field, "scene.firework_field") {}
            Log.i(LogTag, "Stage scene ready")
        },
        update = { content, attachments ->
            scene.update(expansion, burstRequest, selectedHandheld, playback.soundEnabled, showcase)
            attachments.entity(ControlsId)?.takeIf { it !== scene.controls }?.let { panel ->
                panel.components[AccessibilityComponent::class.java] =
                    AccessibilityComponent(label = "放映控制", value = "场地展开、手持烟花、发射与返回编辑").apply {
                        isAccessibilityElement = true
                    }
                content.setAccessibilityActions(panel, "scene.stage_controls") {}
                panel.components[TransformComponent::class.java]?.position = Vector3(-0.95f, 1.30f, -1.6f)
                panel.components[TransformComponent::class.java]?.scaleVector = Vector3(2.6f, 2.6f, 2.6f)
                content.addEntity(panel)
                scene.controls = panel
            }
        },
        attachments = panels@{
            if (closing) return@panels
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
                        if (showcase) {
                            Text(stringResource(R.string.showcase_title), style = PicoTheme.typography.titleMedium)
                        }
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
                        Text(stringResource(R.string.handheld_title))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()).selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for (type in HandheldFireworkType.entries) {
                                ToggleButton(
                                    checked = selectedHandheld == type,
                                    enabled = !closing,
                                    onCheckedChange = { checked ->
                                        if (checked) selectHandheld(type)
                                        else if (selectedHandheld == type) selectedHandheld = null
                                    },
                                ) {
                                    Text(stringResource(type.title))
                                }
                            }
                        }
                        val trackingMessage = when {
                            !hasHandTrackingPermission -> R.string.handheld_permission_required
                            trackingSupport == DataProvider.SupportState.WITHOUT_PERMISSION -> R.string.handheld_permission_required
                            trackingSupport == DataProvider.SupportState.DEVICE_NOT_SUPPORTED -> R.string.handheld_tracking_unavailable
                            trackingSupport == DataProvider.SupportState.NOT_IN_FULL_SPACE -> R.string.handheld_requires_stage
                            else -> R.string.handheld_hint
                        }
                        Text(stringResource(trackingMessage))
                        Text(stringResource(tablePlacementMessage))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !closing, onClick = ::findTable) {
                                Text(stringResource(R.string.stage_place_on_table))
                            }
                            Button(enabled = !closing, onClick = {
                                tablePlacementRequested = false
                                scene.clearTablePlacement()
                                tablePlacementMessage = R.string.stage_table_hint
                            }) {
                                Text(stringResource(R.string.stage_clear_table_placement))
                            }
                        }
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
                                transition?.cancel()
                                playback.stop()
                                burstRequest++
                            }) {
                                Text(stringResource(R.string.launch_firework))
                            }
                            Button(
                                enabled = !closing,
                                onClick = {
                                    closing = true
                                    transition?.cancel()
                                    playback.stop()
                                    scene.programRenderer?.reset()
                                    scene.clearBurst()
                                    Log.i(LogTag, "Returning to editor")
                                },
                            ) {
                                Text(stringResource(R.string.stage_return))
                            }
                        }
                        ProgramPlaybackControls(playback, program, enabled = !closing) {
                            transition?.cancel()
                            scene.clearBurst()
                            playback.play(program)
                        }
                    }
                }
            }
        },
    )
    LaunchedEffect(showcase) {
        if (showcase) {
            transition = scope.launch {
                animate(0f, 1f, animationSpec = tween(1350)) { value, _ -> expansion = value }
                playback.play(program)
                Log.i(LogTag, "Showcase started duration=${program.durationSeconds}")
            }
        }
    }
    LaunchedEffect(closing) {
        if (!closing) return@LaunchedEffect
        // Remove the attachment and let its pending frame finish before destroying the Stage activity.
        withFrameNanos { }
        withFrameNanos { }
        navigationScope.launch {
            try {
                navigator.closeStage()
                onClosed()
                if (!hasEditor()) {
                    navigator.openWindowContainer(mainWindowId, tag = "editor")
                    Log.i(LogTag, "Editor reopened after Stage close")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e(LogTag, "Returning to editor failed", error)
                closing = false
            }
        }
    }
    ProgramPlaybackEffect(enabled = !closing)
    HandheldFireworkEffect(enabled = !closing)
    DisposableEffect(scene) {
        navigator.closeWindowContainer(mainWindowId)
        navigator.closeWindowContainer(volumeId, tag = volumeId)
        onDispose {
            onClosed()
            if (!closing && !hasEditor()) navigator.openWindowContainer(mainWindowId, tag = "editor")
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
    private lateinit var placementRoot: Entity
    @Volatile private var pendingTableAnchor: PlaneAnchor? = null
    @Volatile private var clearPlacementRequested = false
    private var placedTableId: UUID? = null
    var programRenderer: ProgramRenderer? = null
    var controls: Entity? = null
    private lateinit var backdrop: UnlitMaterial
    private lateinit var sky: MeshResource
    private var burst: BurstFirework? = null
    private var handheld: HandheldFirework? = null
    private var playedRequest = 0
    private var appliedExpansion = -1f
    private var appliedShowcase: Boolean? = null
    private var closed = false

    fun initialize(handTrackingProvider: HandTrackingProvider) {
        root = Entity().apply { setName("firework_stage_root") }
        deck.initialize(drawOrderGroup)
        field.apply {
            setName("firework_stage_field")
        }
        placementRoot = Entity().apply {
            setName("firework_placement_root")
            components[TransformComponent::class.java]?.position = computeStagePlacement(0f)
        }
        check(placementRoot.addChild(field))
        check(root.addChild(placementRoot))
        field.components[BurstFirework::class.java] =
            BurstFirework(field, drawOrderGroup).also { burst = it }
        root.components[HandheldFirework::class.java] =
            HandheldFirework(root, handTrackingProvider, drawOrderGroup).also { handheld = it }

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
        update(0f, 0, null, true, false)
    }

    fun update(
        expansion: Float,
        burstRequest: Int,
        handheldType: HandheldFireworkType?,
        soundEnabled: Boolean,
        showcase: Boolean,
    ) {
        if (clearPlacementRequested) {
            placementRoot.components[TransformComponent::class.java]?.apply {
                position = computeStagePlacement(expansion)
                setQuaternion(Quat(0f, 0f, 0f, 1f))
            }
            placedTableId = null
            clearPlacementRequested = false
        }
        pendingTableAnchor?.let { anchor ->
            placementRoot.components[TransformComponent::class.java]?.apply {
                position = root.convertPositionFrom(anchor.transform.position, null) + Vector3(0f, 0.20f, 0f)
                setQuaternion(root.convertRotationFrom(anchor.transform.rotation.toQuat(), null))
            }
            placedTableId = anchor.anchorUUID
            pendingTableAnchor = null
        }
        handheld?.setSoundEnabled(soundEnabled)
        handheld?.select(handheldType)
        if (expansion != appliedExpansion || showcase != appliedShowcase) {
            if (placedTableId == null) {
                placementRoot.components[TransformComponent::class.java]?.position = computeStagePlacement(expansion)
            }
            val scale = 1f + 2.2f * expansion
            field.components[TransformComponent::class.java]?.scaleVector = Vector3(scale, scale, scale)
            // Grow spark radii by sqrt(scale) as the field expands, preserving small bright cores.
            val pointSizeScale = 1f / sqrt(scale)
            burst?.setPointSizeScale(pointSizeScale)
            programRenderer?.setPointSizeScale(pointSizeScale)
            backdrop.setOpacity(0.92f * expansion)
            deck.updateAppearance(expansion, showcase)
            appliedExpansion = expansion
            appliedShowcase = showcase
            field.components[AccessibilityComponent::class.java]?.value =
                "场地展开 ${(expansion * 100f).roundToInt()}%"
        }
        if (burstRequest != playedRequest) {
            burst?.play()
            playedRequest = burstRequest
            Log.i(LogTag, "Stage burst $burstRequest")
        }
    }

    fun placeOnTable(anchor: PlaneAnchor): Boolean {
        if (placedTableId != null && placedTableId != anchor.anchorUUID) return false
        pendingTableAnchor = anchor
        return true
    }

    fun clearTablePlacement() {
        pendingTableAnchor = null
        clearPlacementRequested = true
    }

    fun close() {
        if (closed) return
        closed = true
        programRenderer?.close()
        programRenderer = null
        burst?.close()
        burst = null
        handheld?.close()
        handheld = null
        deck.close()
        if (::root.isInitialized && root.valid) root.destroy()
        if (::sky.isInitialized) sky.close()
        if (::backdrop.isInitialized) backdrop.close()
    }

    fun clearBurst() {
        burst?.stop()
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

internal fun computeStagePlacement(expansion: Float): Vector3 {
    val t = expansion.coerceIn(0f, 1f)
    // Keep the compact field within the near viewing area, then make room for the expanded show.
    return Vector3(0f, 1.15f - 0.23f * t, -1.8f - t)
}

internal data class FireworkFieldAppearance(
    val coreOpacity: Float,
    val padOpacity: Float,
    val markerOpacity: Float,
    val coreVisible: Boolean,
)

internal fun computeFieldAppearance(expansion: Float, showcase: Boolean): FireworkFieldAppearance {
    val t = expansion.coerceIn(0f, 1f)
    val coreFade = (1f - t / 0.45f).coerceIn(0f, 1f)
    val coreOpacity = (if (showcase) 0.56f else 0.82f) * coreFade * coreFade
    val padTarget = if (showcase) 0.24f else 0.36f
    val padOpacity = 0.88f + (padTarget - 0.88f) * t
    val markerTarget = if (showcase) 0.22f else 0.38f
    val markerOpacity = 0.88f + (markerTarget - 0.88f) * t
    return FireworkFieldAppearance(
        coreOpacity = coreOpacity,
        padOpacity = padOpacity,
        markerOpacity = markerOpacity,
        coreVisible = coreOpacity >= 0.01f,
    )
}

internal class FireworkField : AutoCloseable {
    lateinit var entity: Entity
        private set
    private val meshes = mutableListOf<MeshResource>()
    private val materials = mutableListOf<UnlitMaterial>()
    private val textures = mutableListOf<TextureResource>()
    private var coreEntity: Entity? = null
    private var coreMaterial: UnlitMaterial? = null
    private var padMaterial: UnlitMaterial? = null
    private var markerMaterial: UnlitMaterial? = null
    private var closed = false

    fun initialize(drawOrderGroup: DrawOrderGroup? = null) {
        entity = Entity()
        val horizontalRotation = Quat(-0.70710677f, 0f, 0f, 0.70710677f)
        val coreTexture = texture(createDesktopCoreBitmap(), "yanhe_field_core")
        val core = translucentMaterial(Color4.WHITE, opacity = 0.70f, texture = coreTexture).also {
            coreMaterial = it
        }
        val padTexture = texture(createFieldPadBitmap(), "yanhe_field_pad")
        val pad = translucentMaterial(Color4.WHITE, opacity = 0.88f, texture = padTexture).also {
            padMaterial = it
        }
        val markerTexture = texture(createLaunchMarkerBitmap(), "yanhe_field_marker")
        val marker = additiveMaterial(Color4(0.86f, 0.91f, 1f, 1f), opacity = 0.78f, texture = markerTexture).also {
            markerMaterial = it
        }

        val coreMesh = MeshResource.createPlane(0.86f, 0.50f, 0f).also(meshes::add)
        coreEntity = attachModel(
            entity,
            coreMesh,
            Vector3(0f, -0.168f, 0f),
            core,
            rotation = horizontalRotation,
            drawOrderGroup = drawOrderGroup,
        )

        val padMesh = MeshResource.createPlane(1.18f, 0.78f, 0f).also(meshes::add)
        attachModel(
            entity,
            padMesh,
            Vector3(0f, -0.162f, 0f),
            pad,
            rotation = horizontalRotation,
            drawOrderGroup = drawOrderGroup,
        )

        val markerMesh = MeshResource.createPlane(0.095f, 0.095f, 0f).also(meshes::add)
        for (position in LaunchPosition.entries) {
            attachModel(
                entity,
                markerMesh,
                Vector3(position.x, -0.156f, 0f),
                marker,
                rotation = horizontalRotation,
                drawOrderGroup = drawOrderGroup,
            )
        }
        updateAppearance(0f, showcase = false)
    }

    fun updateAppearance(expansion: Float, showcase: Boolean) {
        if (closed) return
        val appearance = computeFieldAppearance(expansion, showcase)
        coreMaterial?.setOpacity(appearance.coreOpacity)
        coreEntity?.enabled = appearance.coreVisible
        padMaterial?.setOpacity(appearance.padOpacity)
        markerMaterial?.setOpacity(appearance.markerOpacity)
    }

    override fun close() {
        if (closed) return
        closed = true
        if (::entity.isInitialized && entity.valid) entity.destroy()
        meshes.forEach { it.close() }
        materials.forEach { it.close() }
        textures.forEach { it.close() }
        meshes.clear()
        materials.clear()
        textures.clear()
        coreEntity = null
        coreMaterial = null
        padMaterial = null
        markerMaterial = null
    }

    private fun translucentMaterial(
        color: Color4,
        opacity: Float,
        texture: TextureResource? = null,
    ): UnlitMaterial =
        UnlitMaterial.create(BlendingMode.FADE).also {
            it.setBaseColor(color)
            if (texture != null) it.setBaseColorTexture(texture)
            it.setCullingMode(MaterialCullingMode.NONE)
            it.setDepthWrite(false)
            it.setApplyToneMapping(false)
            it.setOpacity(opacity)
            materials.add(it)
        }

    private fun additiveMaterial(
        color: Color4,
        opacity: Float,
        texture: TextureResource,
    ): UnlitMaterial =
        UnlitMaterial.create(BlendingMode.ADD).also {
            it.setBaseColor(color)
            it.setBaseColorTexture(texture)
            it.setCullingMode(MaterialCullingMode.NONE)
            it.setDepthWrite(false)
            it.setApplyToneMapping(false)
            it.setOpacity(opacity)
            materials.add(it)
        }

    private fun texture(bitmap: Bitmap, name: String): TextureResource = try {
        val option = TextureCreateOption().apply {
            this.name = name
            textureEncoding = TextureEncoding.SRGB
            colorSpace = TextureColorSpace.SRGB
        }
        TextureResource.create(bitmap, option).also(textures::add)
    } finally {
        bitmap.recycle()
    }
}

private fun createDesktopCoreBitmap(width: Int = 512, height: Int = 320): Bitmap {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val rect = RectF(width * 0.04f, height * 0.06f, width * 0.96f, height * 0.94f)
    val radius = height * 0.24f
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            width * 0.5f,
            height * 0.5f,
            width * 0.52f,
            intArrayOf(
                Color.argb(216, 12, 20, 38),
                Color.argb(176, 16, 28, 52),
                Color.argb(96, 22, 38, 68),
                Color.argb(0, 12, 20, 38),
            ),
            floatArrayOf(0f, 0.55f, 0.85f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRoundRect(rect, radius, radius, fillPaint)
    val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = height * 0.016f
        color = Color.argb(118, 162, 196, 240)
    }
    canvas.drawRoundRect(rect, radius, radius, rimPaint)
    return bitmap
}

private fun createFieldPadBitmap(size: Int = 512): Bitmap {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val center = size * 0.5f
    val radius = size * 0.49f
    val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            center,
            center,
            radius,
            intArrayOf(
                Color.argb(176, 12, 20, 38),
                Color.argb(118, 15, 25, 48),
                Color.argb(44, 20, 34, 62),
                Color.argb(0, 12, 20, 38),
            ),
            floatArrayOf(0f, 0.46f, 0.78f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawCircle(center, center, radius, basePaint)

    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = size * 0.005f
        color = Color.argb(66, 158, 190, 232)
    }
    canvas.drawCircle(center, center, radius * 0.76f, ringPaint)
    ringPaint.color = Color.argb(40, 184, 208, 240)
    ringPaint.strokeWidth = size * 0.0034f
    canvas.drawCircle(center, center, radius * 0.48f, ringPaint)
    return bitmap
}

private fun createLaunchMarkerBitmap(size: Int = 128): Bitmap {
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val center = size * 0.5f
    val radius = size * 0.48f
    val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            center,
            center,
            radius,
            intArrayOf(
                Color.argb(235, 245, 236, 218),
                Color.argb(120, 176, 206, 248),
                Color.argb(38, 118, 158, 224),
                Color.argb(0, 70, 110, 180),
            ),
            floatArrayOf(0f, 0.22f, 0.62f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawCircle(center, center, radius, glowPaint)

    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = size * 0.036f
        color = Color.argb(168, 206, 226, 252)
    }
    canvas.drawCircle(center, center, radius * 0.58f, ringPaint)
    return bitmap
}

private fun attachModel(
    parent: Entity,
    mesh: MeshResource,
    position: Vector3,
    material: UnlitMaterial,
    rotation: Quat? = null,
    drawOrderGroup: DrawOrderGroup? = null,
): Entity {
    val entity = Entity().apply {
        components[TransformComponent::class.java]?.apply {
            this.position = position
            if (rotation != null) setQuaternion(rotation)
        }
        components[ModelComponent::class.java] = ModelComponent(mesh, material)
        if (drawOrderGroup != null) {
            components[DrawOrderGroupComponent::class.java] = DrawOrderGroupComponent(drawOrderGroup, 1)
        }
    }
    check(parent.addChild(entity))
    return entity
}
