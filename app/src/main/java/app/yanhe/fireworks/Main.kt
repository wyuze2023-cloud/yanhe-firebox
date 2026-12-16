package app.yanhe.fireworks

import android.util.Log
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.yanhe.fireworks.data.ProgramStore
import java.io.File
import app.yanhe.fireworks.content.FireworkStage
import app.yanhe.fireworks.content.FireworkVolume
import app.yanhe.fireworks.content.FireworkPreviewState
import app.yanhe.fireworks.content.FireworkProgramState
import app.yanhe.fireworks.content.FireworkProgram
import app.yanhe.fireworks.content.HomePage
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.Placement
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import com.pico.spatial.ui.foundation.dsl.WorldScale
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.OpenStageResult
import com.pico.spatial.ui.foundation.dsl.Immersion
import com.pico.spatial.ui.platform.containers.StageStyle
import com.pico.spatial.ui.foundation.dsl.Stage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val MainWindowId = "YourPlanarWindowContainer" // Declared in AndroidManifest.xml.
private const val FireworkVolumeId = "firework-volume"
private const val FireworkStageId = "firework-stage"

fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        val burstRequest = mutableIntStateOf(0)
        val previewWhole = mutableStateOf(false)
        val stageDraftName = mutableStateOf<String?>(null)
        val stageVisible = mutableStateOf(false)
        val preview = FireworkPreviewState()
        val program = FireworkProgramState()
        val stageProgram = mutableStateOf<FireworkProgram?>(null)
        val stageShowcase = mutableStateOf(false)
        var editorCount = 0
        // Return navigation must outlive the Stage composition.
        val navigationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var opening by mutableStateOf(false)
        var showError by mutableStateOf(false)
        // Both windows can request a show. The navigator may dispose the source window
        // before openStage returns, so keep the request and its lock at application scope.
        fun enterStage(showcase: Boolean, open: suspend () -> OpenStageResult) {
            if (!opening && !stageVisible.value) {
                opening = true
                showError = false
                stageShowcase.value = showcase
                stageDraftName.value = if (showcase && program.draftPreview != null) program.draftTitle else null
                stageProgram.value = if (showcase) program.viewingProgram else program.program
                navigationScope.launch {
                    try {
                        val result = open()
                        showError = result != OpenStageResult.Allowed
                        if (showError) stageVisible.value = false
                        if (showError) Log.w("YanheStage", "Opening Stage was rejected: $result")
                    } catch (cancelled: CancellationException) {
                        stageVisible.value = false
                        throw cancelled
                    } catch (error: Exception) {
                        stageVisible.value = false
                        showError = true
                        Log.e("YanheStage", "Opening Stage failed", error)
                    } finally {
                        opening = false
                    }
                }
            }
        }
        DefaultWindowContainer {
            DisposableEffect(Unit) {
                editorCount++
                onDispose { editorCount-- }
            }
            val context = LocalContext.current.applicationContext
            LaunchedEffect(program) {
                program.guide.connect(context)
                program.initialize(ProgramStore(File(context.filesDir, "program.json")), navigationScope)
            }
            val navigator = LocalSpatialNavigator.current
            val scope = rememberCoroutineScope()
            var volumeOpenFailed by remember { mutableStateOf(false) }
            PicoTheme {
                HomePage(
                    preview = preview,
                    program = program,
                    onLaunch3d = { whole ->
                        if (!opening) {
                            opening = true
                            volumeOpenFailed = false
                            scope.launch {
                                try {
                                    // Relaunching from the system can open the editor while Stage is still alive.
                                    if (stageVisible.value) {
                                        navigator.closeStage()
                                        stageVisible.value = false
                                    }
                                    previewWhole.value = whole
                                    burstRequest.intValue++
                                    navigator.openWindowContainer(FireworkVolumeId, tag = FireworkVolumeId)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    volumeOpenFailed = true
                                    Log.e("YanheStage", "Opening 3D preview failed", error)
                                } finally {
                                    opening = false
                                }
                            }
                        }
                    },
                    onOpenStage = { showcase ->
                        enterStage(showcase) {
                            navigator.openStage(FireworkStageId,
                                if (showcase) StageStyle.Progressive else StageStyle.Mixed)
                        }
                    },
                    openingStage = opening,
                    stageOpenFailed = showError,
                    volumeOpenFailed = volumeOpenFailed,
                )
            }
        }
        WindowContainer(
            id = FireworkVolumeId,
            form = Form.Volumetric,
            defaultSize = WindowContainerSize(0.9f, 0.9f, 0.9f, LengthUnit.Meters),
            // Keep preview controls readable when the system places this window farther away.
            worldScale = WorldScale.Dynamic,
            enableMaterialBackground = false,
            placement = {
                containers.firstOrNull { it.state.isFocused }?.let { anchor ->
                    Placement.placement(anchor, Placement.Orientation.Right)
                } ?: Placement.none()
            },
        ) {
            val navigator = LocalSpatialNavigator.current
            val volumePreviewShot = program.volumePreviewShot(preview.snapshot())
            PicoTheme {
                FireworkVolume(
                    burstRequest,
                    program.viewingProgram,
                    volumePreviewShot,
                    guide = program.guide,
                    onReturn = { navigator.closeWindowContainer(FireworkVolumeId, tag = FireworkVolumeId) },
                    paused = stageVisible.value,
                    previewWhole = previewWhole.value,
                    stageError = showError,
                    canEnter = program.ready && !opening && !stageVisible.value,
                    onEnter = {
                        enterStage(true) {
                            navigator.openStage(FireworkStageId, StageStyle.Progressive)
                        }
                    },
                )
            }
        }
        // At zero the system hides the exit panel along with the scene.
        Stage(id = FireworkStageId, immersion = Immersion(default = 100, min = 10, max = 100)) {
            PicoTheme {
                FireworkStage(
                    MainWindowId,
                    FireworkVolumeId,
                    stageProgram.value ?: program.program,
                    navigationScope,
                    // A rejected request must leave the volume's clock and renderer intact.
                    onOpened = { stageVisible.value = true },
                    onClosed = { stageVisible.value = false },
                    hasEditor = { editorCount > 0 },
                    programState = program,
                    previewShot = program.volumePreviewShot(preview.snapshot()),
                    showcase = stageShowcase.value,
                    draftName = stageDraftName.value,
                )
            }
        }
    }
