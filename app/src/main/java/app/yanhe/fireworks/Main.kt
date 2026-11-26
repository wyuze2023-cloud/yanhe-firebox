package app.yanhe.fireworks

import android.util.Log
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import app.yanhe.fireworks.data.ProgramStore
import java.io.File
import app.yanhe.fireworks.content.FireworkStage
import app.yanhe.fireworks.content.FireworkVolume
import app.yanhe.fireworks.content.FireworkPreviewState
import app.yanhe.fireworks.content.FireworkProgramState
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
        val stageVisible = mutableStateOf(false)
        val preview = FireworkPreviewState()
        val program = FireworkProgramState()
        // Return navigation must outlive the Stage composition.
        val navigationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        DefaultWindowContainer {
            val context = LocalContext.current.applicationContext
            LaunchedEffect(program) {
                program.initialize(ProgramStore(File(context.filesDir, "program.json")), navigationScope)
            }
            val navigator = LocalSpatialNavigator.current
            val scope = rememberCoroutineScope()
            var opening by remember { mutableStateOf(false) }
            var showError by remember { mutableStateOf(false) }
            PicoTheme {
                HomePage(
                    preview = preview,
                    program = program,
                    onLaunch3d = {
                        burstRequest.intValue++
                        navigator.openWindowContainer(FireworkVolumeId, tag = FireworkVolumeId)
                    },
                    onOpenStage = {
                        if (!opening) {
                            opening = true
                            showError = false
                            stageVisible.value = true
                            scope.launch {
                                try {
                                    val result = navigator.openStage(FireworkStageId, StageStyle.Mixed)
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
                    },
                    openingStage = opening,
                    stageOpenFailed = showError,
                )
            }
        }
        WindowContainer(
            id = FireworkVolumeId,
            form = Form.Volumetric,
            defaultSize = WindowContainerSize(0.9f, 0.9f, 0.9f, LengthUnit.Meters),
            worldScale = WorldScale.Fixed,
            enableMaterialBackground = false,
            placement = {
                val anchor = containers.firstOrNull { it.id == MainWindowId }
                if (anchor == null) Placement.none()
                else Placement.placement(anchor, Placement.Orientation.Right, 32.dp)
            },
        ) {
            val navigator = LocalSpatialNavigator.current
            PicoTheme {
                FireworkVolume(
                    burstRequest,
                    program.program,
                    onReturn = { navigator.closeWindowContainer(FireworkVolumeId, tag = FireworkVolumeId) },
                    paused = stageVisible.value,
                )
            }
        }
        Stage(id = FireworkStageId) {
            PicoTheme {
                FireworkStage(
                    MainWindowId,
                    FireworkVolumeId,
                    program.program,
                    navigationScope,
                    onClosed = { stageVisible.value = false },
                )
            }
        }
    }
