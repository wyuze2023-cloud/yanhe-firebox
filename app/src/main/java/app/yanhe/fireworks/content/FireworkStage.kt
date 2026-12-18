package app.yanhe.fireworks.content

import android.util.Log
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.pico.spatial.core.ecs.resource.TextureMipmapMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.RectF
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.LinearEasing
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.animation.animateContentSize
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
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Slider
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.ToggleButton
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.setAccessibilityActions
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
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
// Bound native uploads across scene changes.
private val skyUpload = Mutex()

private enum class NightSky(val path: String, val title: Int) {
    Rogland("night/rogland_clear_night.jpg", R.string.sky_rogland),
    Satara("night/satara_night_no_lamps.jpg", R.string.sky_satara),
}

private const val LogTag = "YanheStage"
private const val HandTrackingPermission = "com.picovr.permission.HAND_TRACKING"
private const val HandTrackingRequestCode = 2408
private const val SpatialDataPermission = "com.picovr.permission.SPATIAL_DATA"
private const val SpatialDataRequestCode = 2409

@Composable
internal fun FireworkStage(
    mainWindowId: String,
    volumeId: String,
    initialProgram: FireworkProgram,
    navigationScope: CoroutineScope,
    onOpened: () -> Unit,
    onClosed: () -> Unit,
    hasEditor: () -> Boolean,
    programState: FireworkProgramState,
    previewShot: ProgramShot,
    showcase: Boolean = false,
    draftName: String? = null,
) {
    val navigator = LocalSpatialNavigator.current
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    val scene = remember { StageScene() }
    var sceneReady by remember { mutableStateOf(false) }
    var sky by remember { mutableStateOf(NightSky.Rogland) }
    var room by remember { mutableStateOf(false) }
    var appliedSky by remember { mutableStateOf<NightSky?>(null) }
    var loadingSky by remember { mutableStateOf(showcase) }
    var skyFailed by remember { mutableStateOf(false) }
    var skyRequest by remember { mutableIntStateOf(0) }
    val playback = remember { ProgramPlayback() }
    val tracking = remember { HandTrackingSession() }
    var skyReveal by remember { mutableFloatStateOf(0f) }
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
    var handStatus by remember { mutableStateOf(HandStatus.Starting) }
    var needsRelease by remember { mutableStateOf(false) }
    fun hasHandPermission() =
        ContextCompat.checkSelfPermission(context, HandTrackingPermission) == PackageManager.PERMISSION_GRANTED
    var transition by remember { mutableStateOf<Job?>(null) }
    var closing by remember { mutableStateOf(false) }
    val draftId = "session-draft"
    var tools by remember { mutableStateOf("") }
    var quiet by remember { mutableStateOf(false) }
    var pinned by remember { mutableStateOf(false) }
    val guide = programState.guide
    val guiding = showcase && guide.wants(GuideStop.Sky)
    var tipIndex by remember { mutableIntStateOf(0) }
    val simplify = StageEntrance.canSimplify(playback.phase, tools, !room && loadingSky, !room && skyFailed)
    // Collapse the controls, not the lesson. Expanding returns to the player's last tip.
    LaunchedEffect(simplify, pinned, playback.run, guiding, tipIndex) {
        quiet = false
        if (showcase && simplify && !pinned) {
            delay(if (guiding) 12000L else StageEntrance.QuietAfterMs)
            quiet = true
        }
    }
    var selectedProgramId by remember {
        mutableStateOf<String?>(if (draftName != null) draftId else programState.library.activeId)
    }
    val builtInProgram = remember { FireworkProgram.showcase() }
    val selectedProgram = programState.library.programs.firstOrNull { it.id == selectedProgramId }
    val program = if (selectedProgramId == null) builtInProgram else selectedProgram?.program ?: initialProgram
    var singleShot by remember { mutableStateOf(previewShot) }

    fun selectProgram(id: String?) {
        if (closing || selectedProgramId == id) return
        transition?.cancel()
        playback.stop()
        scene.programRenderer?.reset()
        scene.clearBurst()
        selectedProgramId = id
        if (id != null && id != draftId) programState.switchProgram(id)
        singleShot = when (id) {
            null -> builtInProgram
            draftId -> initialProgram
            else -> programState.program
        }.shots.first()
        Log.i(LogTag, "Selected program id=${id ?: "showcase"}")
    }

    fun selectHandheld(type: HandheldFireworkType) {
        val next = if (selectedHandheld == type) null else type
        selectedHandheld = next
        if (next != null && activity != null && !hasHandPermission()) {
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
                    if (scene.removeTable(anchor.anchorUUID)) {
                        tablePlacementMessage = R.string.stage_table_not_found
                    }
                }
                else -> Unit
            }
        }
        try {
            PlaneTrackingManager.start()
            try {
                awaitCancellation()
            } finally {
                PlaneTrackingManager.stop()
            }
        } finally {
            subscription.cancel()
        }
    }

    val lifecycle = (activity as? LifecycleOwner)?.lifecycle
    var resumed by remember(lifecycle) {
        mutableStateOf(lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) ?: true)
    }
    DisposableEffect(lifecycle, tracking) {
        val observer = LifecycleEventObserver { owner, _ ->
            resumed = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (!resumed) tracking.stop()
        }
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
            tracking.stop()
        }
    }
    // Start on Stage entry if permission was granted previously. Switching effects keeps the feed.
    LaunchedEffect(tracking, sceneReady, resumed, closing, selectedHandheld != null) {
        if (!sceneReady || !resumed || closing) {
            tracking.stop()
            return@LaunchedEffect
        }
        while (resumed && !closing) {
            val selected = selectedHandheld != null
            val status = tracking.poll(hasHandPermission(), selected)
            if (selected) handStatus = status
            needsRelease = selected && tracking.needsRelease
            delay(if (selected) 100L else 500L)
        }
    }

    SpatialView(
        initial = { content, attachments ->
            scene.initialize(tracking, singleShot, showcase, context)
            scene.field.components[ProgramRenderer::class.java] =
                ProgramRenderer(scene.field, playback, "stage", scene.drawOrderGroup, scene.deck, scene.audioRoot).also { scene.programRenderer = it }
            content.addEntity(scene.root)
            scene.field.components[AccessibilityComponent::class.java] =
                AccessibilityComponent(label = "烟花场地", value = "桌面比例").apply {
                    isAccessibilityElement = true
                }
            content.setAccessibilityActions(scene.field, "scene.firework_field") {}
            sceneReady = true
            Log.i(LogTag, "Stage scene ready")
        },
        update = { content, attachments ->
            scene.update(expansion, burstRequest, selectedHandheld, playback.soundEnabled, showcase, singleShot, skyReveal)
            attachments.entity(ControlsId)?.takeIf { it !== scene.controls }?.let { panel ->
                panel.components[AccessibilityComponent::class.java] =
                    AccessibilityComponent(label = "放映控制", value = "节目切换、指尖烟花、场地与返回首页").apply {
                        isAccessibilityElement = true
                    }
                content.setAccessibilityActions(panel, "scene.stage_controls") {}
                panel.components[TransformComponent::class.java]?.position = controlPosition(expansion)
                panel.components[TransformComponent::class.java]?.scaleVector = Vector3(2.22f, 2.22f, 2.22f)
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
                            .animateContentSize(tween(StageEntrance.PanelMs))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val compact = quiet && simplify && !pinned
                        if (guiding && !compact && tools.isEmpty()) {
                            val tips = GuideTips.sky
                            val tip = tips[tipIndex]
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text("${tipIndex + 1}/${tips.size}  ·  ${tip.title}",
                                    modifier = Modifier.weight(1f), style = PicoTheme.typography.titleSmall)
                                if (tipIndex > 0) Button(size = ButtonDefaults.Small, onClick = { tipIndex = (tipIndex - 1).coerceAtLeast(0) }) {
                                    Text("上一条")
                                }
                                if (tipIndex < tips.lastIndex) Button(size = ButtonDefaults.Small, onClick = { tipIndex = (tipIndex + 1).coerceAtMost(tips.lastIndex) }) {
                                    Text("下一条")
                                }
                                Button(size = ButtonDefaults.Small, onClick = { guide.finish(GuideStop.Sky) }) {
                                    Text(if (tipIndex == tips.lastIndex) "完成" else "收起")
                                }
                            }
                            Text(tip.detail, style = PicoTheme.typography.bodyMedium)
                        }
                        if (!compact) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    if (selectedProgramId == draftId) draftName.orEmpty() else selectedProgram?.name ?: stringResource(R.string.showcase_title),
                                    style = PicoTheme.typography.titleMedium, modifier = Modifier.weight(1f),
                                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                                Text(stringResource(R.string.program_elapsed, playback.seconds,
                                    playback.run?.durationSeconds ?: program.durationSeconds))
                            }
                            if (playback.phase == PlaybackPhase.Failed) {
                                Text(stringResource(R.string.program_failed))
                            }
                            if (showcase) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ToggleButton(
                                        modifier = Modifier.weight(1f), size = ButtonDefaults.Small,
                                        checked = room, enabled = !closing,
                                        onCheckedChange = { room = true },
                                    ) { Text(stringResource(R.string.sky_room)) }
                                    NightSky.entries.forEach { option ->
                                        ToggleButton(
                                            modifier = Modifier.weight(1f), size = ButtonDefaults.Small,
                                            checked = !room && sky == option, enabled = !closing,
                                            onCheckedChange = {
                                                room = false
                                                if (option != sky || skyFailed) {
                                                    sky = option
                                                    skyFailed = false
                                                    loadingSky = true
                                                    skyRequest++
                                                }
                                            },
                                        ) { Text(stringResource(option.title)) }
                                    }
                                }
                                if (!room && (loadingSky || skyFailed)) {
                                    Text(stringResource(if (loadingSky) R.string.sky_loading else R.string.sky_failed))
                                }
                            }
                        }
                        // Stable four columns before and after auto-collapse. Only the secondary rows change.
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PlaybackButton(playback, enabled = !closing, modifier = Modifier.weight(1.2f)) {
                                transition?.cancel()
                                scene.clearBurst()
                                playback.play(program)
                            }
                            ToggleButton(size = ButtonDefaults.Regular, checked = playback.soundEnabled, enabled = !closing,
                                modifier = Modifier.weight(.8f),
                                onCheckedChange = { playback.soundEnabled = it }) { Text("音效") }
                            if (showcase) {
                                ToggleButton(size = ButtonDefaults.Regular, checked = pinned, modifier = Modifier.weight(1f),
                                    enabled = !closing, onCheckedChange = {
                                        pinned = it
                                        quiet = false
                                    }) { Text(if (compact) "展开" else if (pinned) "已固定" else "固定") }
                            }
                            Button(
                                modifier = Modifier.weight(1.2f),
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
                        if (!compact) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (tool in listOf("节目", "指尖", "场地")) {
                                ToggleButton(size = ButtonDefaults.Small, checked = tools == tool, enabled = !closing, modifier = Modifier.weight(1f),
                                    onCheckedChange = {
                                        tools = if (it) tool else ""
                                    }) {
                                    Text(if (tool == "指尖" && selectedHandheld != null)
                                        stringResource(selectedHandheld!!.title) else tool)
                                }
                            }
                        }
                        if (tools == "节目") {
                            Text(if (guiding) "横滑选节目，再点「播放节目」。切换会停止当前放映。"
                                else stringResource(R.string.stage_program_select))
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                ToggleButton(
                                    checked = selectedProgramId == null,
                                    enabled = !closing,
                                    onCheckedChange = { if (it) selectProgram(null) },
                                ) { Text(stringResource(R.string.stage_builtin_program)) }
                                if (draftName != null) {
                                    ToggleButton(size = ButtonDefaults.Regular, checked = selectedProgramId == draftId, enabled = !closing,
                                        onCheckedChange = { if (it) selectProgram(draftId) }) { Text(draftName) }
                                }
                                for (entry in programState.library.programs) {
                                    ToggleButton(
                                        checked = selectedProgramId == entry.id,
                                        enabled = !closing,
                                        onCheckedChange = { if (it) selectProgram(entry.id) },
                                    ) { Text(entry.name) }
                                }
                            }
                        }
                        if (tools == "指尖") {
                            Text(if (guiding) "先选效果并允许手部追踪，再松开选中时的捏合。"
                                else stringResource(R.string.handheld_title))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()).selectableGroup(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                for (type in HandheldFireworkType.entries) {
                                    ToggleButton(
                                        size = ButtonDefaults.Small, checked = selectedHandheld == type,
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
                                selectedHandheld == null -> R.string.handheld_select
                                handStatus == HandStatus.Permission -> R.string.handheld_permission_required
                                handStatus == HandStatus.Unsupported -> R.string.handheld_tracking_unavailable
                                handStatus == HandStatus.OutsideStage -> R.string.handheld_requires_stage
                                handStatus == HandStatus.Starting -> R.string.handheld_starting
                                handStatus == HandStatus.Recovering -> R.string.handheld_recovering
                                handStatus == HandStatus.Retry -> R.string.handheld_retry
                                handStatus == HandStatus.NoHands -> R.string.handheld_no_hands
                                needsRelease -> R.string.handheld_release
                                else -> R.string.handheld_hint
                            }
                            Text(stringResource(trackingMessage))
                        }
                        if (tools == "场地") {
                            Text(stringResource(R.string.stage_scale_value, (expansion * 100f).roundToInt()))
                            if (guiding) Text("向左拖动缩回烟花盒，向右拖动展开。桌面放置需允许空间数据。",
                                style = PicoTheme.typography.bodyMedium)
                            Slider(
                                value = expansion,
                                onValueChange = { value ->
                                    transition?.cancel()
                                    expansion = value
                                },
                                modifier = Modifier.fillMaxWidth().semantics { contentDescription = sliderName },
                                enabled = !closing,
                            )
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
                                            animate(expansion, target, animationSpec = tween(StageEntrance.ResizeMs)) { value, _ ->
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
                            }
                        }
                    }
                }
            }
        },
    )
    LaunchedEffect(showcase, sceneReady, skyRequest, closing) {
        if (!showcase || !sceneReady || closing) return@LaunchedEffect
        val target = sky
        skyFailed = false
        for (sample in listOf(4, 1)) {
            var pending: TextureResource? = null
            val masks = mutableMapOf<LaunchPosition, TextureResource>()
            try {
                skyUpload.withLock {
                    withContext(Dispatchers.IO) {
                        fun upload(path: String, factor: Int): TextureResource {
                            val options = BitmapFactory.Options().apply { inSampleSize = factor }
                            val bitmap = context.assets.open(path).use {
                                checkNotNull(BitmapFactory.decodeStream(it, null, options))
                            }
                            try {
                                ensureActive()
                                return TextureResource.create(bitmap, TextureCreateOption().apply {
                                    name = path + "-$factor"
                                    textureEncoding = TextureEncoding.SRGB
                                    colorSpace = TextureColorSpace.RAW
                                    mipmapMode = TextureMipmapMode.NONE
                                })
                            } finally {
                                bitmap.recycle()
                            }
                        }
                        pending = upload(target.path, sample)
                        if (sample == 4 || appliedSky != target) for (position in LaunchPosition.entries) {
                            masks[position] = upload(target.path.removeSuffix(".jpg") + "_$position.jpg", 1)
                        }
                    }
                    ensureActive()
                    scene.applySky(checkNotNull(pending), masks)
                    masks.clear()
                    pending = null
                }
                appliedSky = target
                loadingSky = false
                skyFailed = false
                Log.i(LogTag, "Night sky ready: $target sample=$sample")
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                Log.e(LogTag, "Night sky failed: $target sample=$sample", error)
                if (sample == 1) {
                    skyFailed = appliedSky != target
                    if (skyFailed) sky = appliedSky ?: target
                    loadingSky = false
                }
            } finally {
                pending?.close()
                masks.values.forEach { it.close() }
            }
        }
    }
    // Keep the panorama cached in room mode. Late 8K uploads never change the user's choice.
    val skyTarget = StageEntrance.skyTarget(room, appliedSky != null)
    LaunchedEffect(showcase, skyTarget) {
        if (showcase && skyReveal != skyTarget) {
            val duration = if (skyTarget == 1f && playback.phase == PlaybackPhase.Idle && expansion < 1f)
                StageEntrance.SkyFadeMs else StageEntrance.SwitchMs
            animate(skyReveal, skyTarget, animationSpec = tween(duration, easing = LinearEasing)) {
                value, _ -> skyReveal = value
            }
        }
    }
    LaunchedEffect(showcase, sceneReady) {
        if (showcase && sceneReady && !closing && playback.phase == PlaybackPhase.Idle) {
            transition = scope.launch {
                // Run the first texture upload and the field motion concurrently.
                val ready = launch {
                    withTimeoutOrNull(StageEntrance.MaxWaitMs) {
                        snapshotFlow { room || skyFailed || skyReveal >= .9f }.first { it }
                    }
                }
                animate(0f, 1f, animationSpec = tween(StageEntrance.ExpandMs, easing = LinearEasing)) {
                    value, _ -> expansion = StageEntrance.entranceProgress(value)
                }
                ready.join()
                if (closing || playback.phase != PlaybackPhase.Idle) return@launch
                playback.play(program)
                Log.i(LogTag, "Showcase started duration=${program.durationSeconds} reveal=$skyReveal")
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
        guide.finish(GuideStop.Home)
        onOpened()
        navigator.closeWindowContainer(mainWindowId)
        navigator.closeWindowContainer(volumeId, tag = volumeId)
        onDispose {
            if (showcase) guide.finish(GuideStop.Sky)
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
    val deck = FireworkField()
    val field: Entity get() = deck.entity
    lateinit var audioRoot: Entity
        private set
    private lateinit var placementRoot: Entity
    @Volatile private var pendingTableAnchor: PlaneAnchor? = null
    @Volatile private var clearPlacementRequested = false
    @Volatile private var placedTableId: UUID? = null
    var programRenderer: ProgramRenderer? = null
    var controls: Entity? = null
    private lateinit var backdrop: UnlitMaterial
    private lateinit var sky: MeshResource
    private lateinit var skyLayer: Entity
    private var nightTexture: TextureResource? = null

    fun applySky(texture: TextureResource, masks: Map<LaunchPosition, TextureResource>) {
        check(!closed)
        backdrop.setBaseColorTexture(texture)
        backdrop.setBaseColor(Color4(1f, 1f, 1f, 1f))
        backdrop.setOpacity(appliedOpacity.coerceIn(0f, 1f))
        if (masks.isNotEmpty()) deck.bindReflections(masks)
        val previous = nightTexture
        nightTexture = texture
        previous?.close()
    }
    private var burst: BurstFirework? = null
    private var handheld: HandheldFirework? = null
    private var playedRequest = 0
    private var appliedOpacity = -1f
    private var appliedExpansion = -1f
    private var appliedShowcase: Boolean? = null
    private var closed = false

    fun initialize(tracking: HandTrackingSession, singleShot: ProgramShot, showcase: Boolean, context: Context) {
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
        audioRoot = Entity().apply { setName("firework_stage_sound") }
        check(field.addChild(audioRoot))
        field.components[BurstFirework::class.java] =
            BurstFirework(field, drawOrderGroup, deck, audioRoot).also { burst = it }
        root.components[HandheldFirework::class.java] =
            HandheldFirework(root, tracking, drawOrderGroup).also { handheld = it }

        backdrop = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.015f, 0.028f, 0.067f, 1f))
            setCullingMode(MaterialCullingMode.NONE)
            setDepthWrite(false)
            setOpacity(0f)
        }
        sky = if (showcase) createNightDome() else MeshResource.createSphere(12f)
        skyLayer = attachModel(root, sky, Vector3(0f, 1.5f, 0f), backdrop).apply {
            components[DrawOrderGroupComponent::class.java] = DrawOrderGroupComponent(drawOrderGroup, 0)
        }
        if (showcase) {
            deck.initializeReflection(root, drawOrderGroup)
            deck.initializeSmoke(context, drawOrderGroup)
        }
        update(0f, 0, null, true, showcase, singleShot)
    }

    fun update(
        expansion: Float,
        burstRequest: Int,
        handheldType: HandheldFireworkType?,
        soundEnabled: Boolean,
        showcase: Boolean,
        singleShot: ProgramShot,
        skyReveal: Float = 0f,
    ) {
        if (clearPlacementRequested) {
            placementRoot.components[TransformComponent::class.java]?.apply {
                position = computeStagePlacement(expansion)
                setQuaternion(Quat(0f, 0f, 0f, 1f))
            }
            placedTableId = null
            appliedExpansion = -1f
            clearPlacementRequested = false
        }
        pendingTableAnchor?.let { anchor ->
            placementRoot.components[TransformComponent::class.java]?.apply {
                position = root.convertPositionFrom(anchor.transform.position, null)
                setQuaternion(root.convertRotationFrom(anchor.transform.rotation.toQuat(), null))
            }
            placedTableId = anchor.anchorUUID
            appliedExpansion = -1f
            pendingTableAnchor = null
        }
        handheld?.setSoundEnabled(soundEnabled)
        burst?.setSoundEnabled(soundEnabled)
        handheld?.select(handheldType)
        val opacity = StageEntrance.skyOpacity(skyReveal, showcase, expansion)
        if (opacity != appliedOpacity) {
            skyLayer.enabled = opacity > 0f
            backdrop.setOpacity(opacity)
            deck.setReflectionVisibility(opacity)
            appliedOpacity = opacity
        }
        if (expansion != appliedExpansion || showcase != appliedShowcase) {
            val layout = showLayout(expansion, showcase, anchored = placedTableId != null)
            if (placedTableId == null) {
                placementRoot.components[TransformComponent::class.java]?.position = layout.origin
            }
            controls?.components?.get(TransformComponent::class.java)?.position = controlPosition(expansion)
            val scale = layout.fieldScale
            field.components[TransformComponent::class.java]?.apply {
                position = if (placedTableId == null) Vector3.ZERO else Vector3(0f, DisplayCase.tableLift(expansion), 0f)
                scaleVector = Vector3(scale, scale, scale)
            }
            audioRoot.components[TransformComponent::class.java]?.apply {
                position = layout.soundOffset
                val ratio = layout.soundScale
                scaleVector = Vector3(ratio, ratio, ratio)
            }
            burst?.setLayout(layout)
            programRenderer?.setLayout(layout)
            deck.setSmokeLift(layout.extraRise)
            deck.updateAppearance(expansion, showcase)
            appliedExpansion = expansion
            appliedShowcase = showcase
            field.components[AccessibilityComponent::class.java]?.value =
                "场地展开 ${(expansion * 100f).roundToInt()}%"
        }
        if (burstRequest != playedRequest) {
            burst?.play(singleShot)
            playedRequest = burstRequest
            Log.i(LogTag, "Stage burst $burstRequest")
        }
    }

    fun placeOnTable(anchor: PlaneAnchor): Boolean {
        val current = pendingTableAnchor?.anchorUUID ?: placedTableId
        if (current != null && current != anchor.anchorUUID) return false
        pendingTableAnchor = anchor
        return true
    }

    fun removeTable(id: UUID): Boolean {
        if ((pendingTableAnchor?.anchorUUID ?: placedTableId) != id) return false
        clearTablePlacement()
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
        nightTexture?.close()
        nightTexture = null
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

internal fun controlPosition(expansion: Float): Vector3 {
    val t = expansion.coerceIn(0f, 1f)
    // Leave the upper-left bloom clear without moving the panel beyond the left edge.
    return Vector3(-.74f, 1.30f - .31f * t, -1.75f)
}

internal fun computeStagePlacement(expansion: Float): Vector3 {
    val t = expansion.coerceIn(0f, 1f)
    // Keep the compact field within the near viewing area, then make room for the expanded show.
    return Vector3(.35f * DisplayCase.opacity(t), 1.15f - 0.23f * t, -1.8f - t)
}

internal const val ShowEyeHeight = 1.55f

internal data class ShowLayout(
    val origin: Vector3,
    val fieldScale: Float,
    val pointScale: Float,
    val bloomScale: Float,
    val soundScale: Float,
    val soundOffset: Vector3,
    val extraRise: Float,
    val facingWeight: Float,
)

internal fun showLayout(expansion: Float, showcase: Boolean, anchored: Boolean): ShowLayout {
    val base = computeStagePlacement(expansion)
    val original = DisplayCase.fieldScale(expansion, anchored)
    // Wait for the acrylic shell to disappear. Real tables retain their exact contact transform.
    val t = if (showcase && !anchored) StageEntrance.expansion((expansion - .38f) / .62f) else 0f
    // Widen the firing line and lift the secondary plumes while keeping the pad on
    // its original plane. Compensate the shell radius independently of the field.
    val previousScale = original + 2.3f * t
    val scale = previousScale + 2f * t
    val origin = Vector3(base.x, base.y + (.14f - 2f * DisplayCase.Pad) * t, base.z - 7.2f * t)
    val bloom = (1f + .32f * t) * previousScale / scale
    // Compress only acoustic distance about the nominal viewer. This preserves direction
    // at the central seat without letting inverse-square attenuation swallow the boom.
    val ratio = base.z / origin.z
    val offset = (Vector3(0f, ShowEyeHeight, 0f) - origin) * ((1f - ratio) / scale)
    return ShowLayout(origin, scale, (1f + .29f * t) / sqrt(original), bloom, ratio, offset, .31f * t, t)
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
    private var caseEntity: Entity? = null
    private var caseMaterial: UnlitMaterial? = null
    private var caseAlpha = -1f
    private var pool: Entity? = null
    private var poolMaterial: UnlitMaterial? = null
    private var poolOwner: Any? = null
    private var level = 0
    private var coreEntity: Entity? = null
    private var coreMaterial: UnlitMaterial? = null
    private var padMaterial: UnlitMaterial? = null
    private var markerMaterial: UnlitMaterial? = null
    private var closed = false

    fun initialize(drawOrderGroup: DrawOrderGroup? = null) {
        entity = Entity()
        val shell = createDisplayCaseMesh().also(meshes::add)
        val acrylic = translucentMaterial(Color4.WHITE, 1f).also { caseMaterial = it }
        caseEntity = attachModel(entity, shell, Vector3.ZERO, acrylic, drawOrderGroup = drawOrderGroup, order = 1)
            .apply { setName("yanhe-acrylic-display") }
        for (lane in LaunchPosition.entries) {
            val mesh = createDisplayCaseMesh(lane).also(meshes::add)
            val material = additiveMaterial(Color4.WHITE, 0f)
            val rim = attachModel(entity, mesh, Vector3.ZERO, material, drawOrderGroup = drawOrderGroup, order = 2)
                .apply { enabled = false }
            rims[lane] = Bounce(rim, material)
        }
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
            Vector3(0f, DisplayCase.Pad, 0f),
            pad,
            rotation = horizontalRotation,
            drawOrderGroup = drawOrderGroup,
        )

        val markerMesh = MeshResource.createPlane(0.112f, 0.112f, 0f).also(meshes::add)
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
        val accentMarker = MeshResource.createPlane(.066f, .066f, 0f).also(meshes::add)
        for (side in intArrayOf(-1, 1)) {
            attachModel(entity, accentMarker, Vector3(GroundCue.origin(side), -.156f, 0f),
                marker, rotation = horizontalRotation, drawOrderGroup = drawOrderGroup)
        }
        val poolMesh = MeshResource.createPlane(.79f, .54f, 0f).also(meshes::add)
        val glow = additiveMaterial(Color4.WHITE, 0f, markerTexture)
        poolMaterial = glow
        pool = attachModel(entity, poolMesh, Vector3(0f, -.155f, 0f), glow, horizontalRotation, drawOrderGroup)
            .apply { enabled = false }
        updateAppearance(0f, showcase = false)
    }

    // Keep the reflection aligned with the panorama when the field expands.
    private class Bounce(val entity: Entity, val material: UnlitMaterial)
    private val rims = mutableMapOf<LaunchPosition, Bounce>()
    private val rimLevels = IntArray(LaunchPosition.entries.size)

    private fun setRim(lane: LaunchPosition, light: Float) {
        val value = (light * 255f).roundToInt()
        val old = rimLevels[lane.ordinal]
        if (old == value) return
        val layer = rims[lane] ?: return
        if (old == 0 || value == 0) layer.entity.enabled = value > 0
        if (value > 0) layer.material.setOpacity(value / 255f)
        rimLevels[lane.ordinal] = value
    }

    private val reflections = mutableMapOf<LaunchPosition, Bounce>()
    private var masks = emptyMap<LaunchPosition, TextureResource>()
    private val energies = FloatArray(LaunchPosition.entries.size)
    private var litRound = emptyList<ProgramShot>()
    private var poolCue: ProgramShot? = null

    fun initializeReflection(root: Entity, group: DrawOrderGroup) {
        val patch = createNightDome(reflection = true).also(meshes::add)
        // SDK 6.2 releases the previous texture on replacement. Bind once per direction.
        for (position in LaunchPosition.entries) {
            val material = UnlitMaterial.create(BlendingMode.ADD).apply {
                setCullingMode(MaterialCullingMode.NONE)
                setDepthWrite(false)
                setApplyToneMapping(false)
                setOpacity(1f)
            }.also(materials::add)
            val layer = attachModel(root, patch, Vector3(0f, 1.5f, 0f), material,
                drawOrderGroup = group, order = 1).apply { enabled = false }
            reflections[position] = Bounce(layer, material)
        }
    }

    private var reflectionVisibility = 0f

    fun setReflectionVisibility(opacity: Float) {
        reflectionVisibility = opacity
        reflections.forEach { (position, layer) ->
            layer.material.setOpacity(opacity)
            layer.entity.enabled = opacity > 0f && energies[position.ordinal] > 0f && masks.isNotEmpty()
        }
    }

    fun bindReflections(next: Map<LaunchPosition, TextureResource>) {
        val previous = masks
        reflections.forEach { (position, layer) ->
            layer.material.setBaseColorTexture(next.getValue(position))
            layer.entity.enabled = reflectionVisibility > 0f && energies[position.ordinal] > 0f
        }
        masks = next.toMap()
        previous.values.forEach { it.close() }
    }

    private fun reflect(shot: ProgramShot, next: Float) {
        val direction = shot.position
        val lightRgb = shot.recipe?.primaryColor ?: shot.palette.spark
        val energy = energies[direction.ordinal]
        if (next == energy) return
        val layer = reflections[direction] ?: return
        if (next > 0f) {
            fun channel(shift: Int) = sqrt(next * NightLight.channel((lightRgb shr shift) and 255)) * 1.7f
            layer.material.setBaseColor(Color4(channel(16), channel(8), channel(0), 1f))
        }
        if (next == 0f || energy == 0f) layer.entity.enabled = reflectionVisibility > 0f && next > 0f && masks.isNotEmpty()
        energies[direction.ordinal] = next
    }

    private var smoke: Entity? = null
    private var smokeMesh: MeshResource? = null
    private var singleSmoke: List<ProgramShot> = emptyList()

    fun initializeSmoke(context: Context, group: DrawOrderGroup) {
        val mesh = createSmokeMesh().also(meshes::add)
        smokeMesh = mesh
        val atlas = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(atlas)
        canvas.drawColor(Color.BLACK)
        repeat(3) { tile ->
            val bitmap = context.assets.open("night/smoke_$tile.png").use {
                checkNotNull(BitmapFactory.decodeStream(it))
            }
            canvas.drawBitmap(bitmap, (tile % 2) * 256f, (tile / 2) * 256f, null)
            bitmap.recycle()
        }
        val glow = Paint().apply {
            shader = RadialGradient(384f, 384f, 122f, intArrayOf(Color.WHITE,
                Color.rgb(180, 180, 180), Color.rgb(70, 70, 70), Color.BLACK),
                floatArrayOf(0f, .22f, .56f, 1f), Shader.TileMode.CLAMP)
        }
        canvas.drawCircle(384f, 384f, 122f, glow)
        val material = additiveMaterial(Color4(.425f, .425f, .425f, 1f), 1f, texture(atlas, "yanhe-smoke-atlas"))
        smoke = attachModel(entity, mesh, Vector3.ZERO, material, drawOrderGroup = group, order = 2)
            .apply { enabled = false }
    }

    fun setSmokeLift(extraRise: Float) {
        smoke?.components?.get(TransformComponent::class.java)?.position = Vector3(0f, extraRise, 0f)
    }

    fun updateSmoke(owner: Any, shots: List<ProgramShot>, seconds: Float, duration: Float) {
        val layer = smoke ?: return
        if (closed || poolOwner !== owner) return
        val time = seconds - FireworkTiming.LaunchSeconds
        val previous = shots.lastOrNull { it.launchTime <= time }
        val visible = previous != null && time - previous.launchTime < FireworkSmoke.Lifetime && seconds < duration
        val drawn = visible && smokeMesh?.updateRawMeshVertexBuffer(0) { buffer ->
            SmokeGeometry.frame(buffer, shots, seconds, duration)
        } == true
        if (layer.enabled != drawn) layer.enabled = drawn
    }

    fun lightAtLaunch(owner: Any, shot: ProgramShot) = lightRound(owner, listOf(shot))

    fun lightRound(owner: Any, shots: List<ProgramShot>) {
        if (closed) return
        litRound.forEach { reflect(it, 0f); setRim(it.position, 0f) }
        litRound = shots
        for (cue in shots) {
            val color = cue.recipe?.primaryColor ?: cue.palette.spark
            fun channel(shift: Int) = NightLight.channel((color shr shift) and 255)
            rims[cue.position]?.material?.setBaseColor(Color4(channel(16), channel(8), channel(0), 1f))
        }
        val shot = shots.firstOrNull { it.position == LaunchPosition.Center } ?: shots.first()
        if (smoke != null && owner is BurstFirework) {
            smoke?.enabled = false
            singleSmoke = listOf(shot.copy(seconds = 0))
        }
        poolOwner = owner
        poolCue = null
        pool?.components?.get(TransformComponent::class.java)?.position = Vector3(shots.sumOf { it.position.x.toDouble() }.toFloat() / shots.size, -.155f, 0f)
        val rgb = shot.recipe?.primaryColor ?: shot.palette.spark
        poolMaterial?.setBaseColor(Color4(((rgb shr 16) and 255) / 255f, ((rgb shr 8) and 255) / 255f,
            (rgb and 255) / 255f, 1f))
        level = -1
        updateLight(owner, 0f)
    }

    fun updateLight(owner: Any, age: Float, remaining: Float = FireworkTiming.ShotSeconds - age) {
        if (closed || poolOwner !== owner) return
        if (owner is BurstFirework && smoke != null) {
            val delay = singleSmoke.first().delaySeconds
            updateSmoke(owner, singleSmoke, age + delay, FireworkTiming.ShotSeconds + delay)
        }
        if (owner !is BurstFirework && litRound.first().formation.chase) {
            // The strongest recent launch owns the single floor highlight.
            var cue: ProgramShot? = null
            for (candidate in litRound) {
                if (candidate.delaySeconds <= age && (cue == null || candidate.delaySeconds > cue.delaySeconds)) {
                    cue = candidate
                }
            }
            if (cue != null && cue !== poolCue) {
                poolCue = cue
                val rgb = cue.recipe?.primaryColor ?: cue.palette.spark
                poolMaterial?.setBaseColor(Color4(((rgb shr 16) and 255) / 255f,
                    ((rgb shr 8) and 255) / 255f, (rgb and 255) / 255f, 1f))
                pool?.components?.get(TransformComponent::class.java)?.position = Vector3(cue.position.x, -.155f, 0f)
            }
        }
        for (shot in litRound) {
            val cueAge = if (owner is BurstFirework) age else age - shot.delaySeconds
            if (caseAlpha > .005f) setRim(shot.position,
                caseAlpha * DisplayCase.rimIntensity(cueAge, shot.shape, litRound.size))
            if (reflections.isNotEmpty()) reflect(shot,
                NightLight.reflectedEnergy(cueAge, shot.shape, litRound.size, remaining))
        }
        fun poolAt(t: Float) = when {
            t < 0f -> 0f
            reflections.isNotEmpty() && caseAlpha <= .005f -> NightLight.floorLight(t)
            else -> DisplayCase.poolIntensity(t)
        }
        val intensity = if (owner is BurstFirework) poolAt(age) else litRound.maxOf { poolAt(age - it.delaySeconds) }
        val next = (intensity * 60f).roundToInt()
        if (next == level) return
        if (level <= 0 || next == 0) pool?.enabled = next > 0
        if (next > 0) poolMaterial?.setOpacity(next / 60f)
        level = next
    }

    fun clearLight(owner: Any) {
        if (closed || poolOwner !== owner) return
        litRound.forEach { reflect(it, 0f); setRim(it.position, 0f) }
        litRound = emptyList()
        poolCue = null
        smoke?.enabled = false
        poolOwner = null
        pool?.enabled = false
    }

    fun setCaseOpacity(alpha: Float) {
        if (closed || caseAlpha == alpha) return
        caseAlpha = alpha
        if (alpha <= .005f) rims.keys.forEach { setRim(it, 0f) }
        caseEntity?.enabled = alpha > .005f
        caseMaterial?.setOpacity(alpha)
    }

    fun updateAppearance(expansion: Float, showcase: Boolean) {
        setCaseOpacity(DisplayCase.opacity(expansion))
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
        reflections.values.forEach { if (it.entity.valid) it.entity.destroy() }
        reflections.clear()
        meshes.forEach { it.close() }
        materials.forEach { it.close() }
        masks.values.forEach { it.close() }
        textures.forEach { it.close() }
        meshes.clear()
        materials.clear()
        textures.clear()
        poolOwner = null
        pool = null
        poolMaterial = null
        rims.clear()
        caseEntity = null
        caseMaterial = null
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
        texture: TextureResource? = null,
    ): UnlitMaterial =
        UnlitMaterial.create(BlendingMode.ADD).also {
            it.setBaseColor(color)
            if (texture != null) it.setBaseColorTexture(texture)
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
    order: Int = 2,
): Entity {
    val entity = Entity().apply {
        components[TransformComponent::class.java]?.apply {
            this.position = position
            if (rotation != null) setQuaternion(rotation)
        }
        components[ModelComponent::class.java] = ModelComponent(mesh, material)
        if (drawOrderGroup != null) {
            components[DrawOrderGroupComponent::class.java] = DrawOrderGroupComponent(drawOrderGroup, order)
        }
    }
    check(parent.addChild(entity))
    return entity
}
