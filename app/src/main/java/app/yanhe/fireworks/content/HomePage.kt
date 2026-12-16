package app.yanhe.fireworks.content

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.yanhe.fireworks.R
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.design.ToggleButton
import kotlin.math.exp
import kotlin.math.pow
import kotlin.random.Random

private const val FlightSeconds = 0.58f

internal data class Shot(val color: Color, val sparks: List<Spark>)

internal class FireworkPreviewState {
    var shape by mutableStateOf(BurstShape.Sphere)
    var warm by mutableStateOf(true)

    fun snapshot() = ProgramShot(
        id = 0,
        seconds = 0,
        shape = shape,
        palette = if (warm) ShotPalette.Gold else ShotPalette.Blue,
        position = LaunchPosition.Center,
        seed = 238,
    )
}

@Composable
internal fun HomePage(
    preview: FireworkPreviewState,
    program: FireworkProgramState,
    onLaunch3d: (Boolean) -> Unit,
    onOpenStage: (showcase: Boolean) -> Unit,
    openingStage: Boolean,
    stageOpenFailed: Boolean,
    volumeOpenFailed: Boolean,
) {
    var detail by remember { mutableStateOf(false) }
    if (!detail) {
        DirectorPanel(program, preview = { onLaunch3d(true) }, watch = { onOpenStage(true) },
            edit = { program.editorOpen = true; detail = true }, opening = openingStage,
            stageError = stageOpenFailed, volumeError = volumeOpenFailed)
        return
    }
    val selected = program.volumePreviewShot(preview.snapshot())
    val shape = selected.shape
    val warm = selected.palette == ShotPalette.Gold
    var shot by remember { mutableStateOf<Shot?>(null) }

    val launchColor = selected.recipe?.let { Color(0xff000000.toInt() or it.primaryColor) }
        ?: colorResource(if (warm) R.color.firework_gold else R.color.firework_blue)
    // Moving a cue or changing its time should not restart the preview.
    LaunchedEffect(selected.id, shape, launchColor, selected.seed, selected.recipe) {
        shot = Shot(launchColor, shape.sparks(selected.seed))
    }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 26.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.app_name),
                style = PicoTheme.typography.titleMedium,
                color = PicoTheme.colorScheme.labelPrimary,
            )
            if (program.storageStatus == ProgramStorageStatus.Saved || program.storageStatus == ProgramStorageStatus.Saving) {
                Text(stringResource(program.storageStatus.title), style = PicoTheme.typography.bodyMedium)
            }
            Spacer(Modifier.weight(1f))
            Button(onClick = { detail = false }, enabled = !openingStage) { Text("完成") }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FireworkPreview(shot, Modifier.weight(1f).height(228.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ToggleButton(checked = !program.editorOpen, onCheckedChange = { if (it) program.editorOpen = false }) {
                        Text("单发试放")
                    }
                    ToggleButton(checked = program.editorOpen, enabled = program.ready,
                        onCheckedChange = { if (it) program.editorOpen = true }) {
                        Text(stringResource(R.string.program_edit))
                    }
                    val prefix = if (program.editorOpen) "第 ${program.selected + 1} 发 · " else ""
                    Text(prefix + stringResource(selected.recipe?.pattern?.title ?: shape.title))
                }
                for (options in listOf(BurstShape.entries.take(4), BurstShape.entries.slice(4..6), BurstShape.entries.drop(7))) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (option in options) {
                            ToggleButton(
                                checked = selected.recipe == null && shape == option,
                                onCheckedChange = {
                                    if (program.editorOpen) {
                                        program.edit { it.copy(shape = option, recipe = null) }
                                    } else preview.shape = option
                                },
                            ) { Text(stringResource(option.title)) }
                        }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = {
                        if (program.editorOpen) program.togglePalette() else preview.warm = !warm
                    }) {
                        Text(stringResource(if (warm) R.string.color_gold else R.string.color_blue))
                    }
                    Button(onClick = { shot = Shot(launchColor, shape.sparks(Random.nextInt())) }) {
                        Text(stringResource(R.string.launch_firework))
                    }
                    Button(onClick = { onLaunch3d(false) }, enabled = program.ready && !openingStage) {
                        Text(stringResource(R.string.launch_3d_firework))
                    }
                }
            }
        }
        ProgramEditor(program, !openingStage) { onOpenStage(false) }
        if (stageOpenFailed) Text(stringResource(R.string.stage_open_failed))
        if (volumeOpenFailed) Text(stringResource(R.string.volume_open_failed))
    }
}

@Composable
private fun ProgramEditor(state: FireworkProgramState, canOpen: Boolean, onPlay: () -> Unit) {
    StorageNotice(state)
    if (!state.ready) return
    ProgramLibraryEditor(state, canOpen, onPlay)
    val program = state.program
    val index = state.selected
    val shot = program.shots[index]
    state.exportResult?.let { Text(it) }
    val group = program.roundAt(index)
    ProgramTimeline(state)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Button(enabled = program.canAppend, onClick = state::addShot) { Text("末尾加一发") }
        Button(enabled = group.size < 3 && program.shots.size < MaxProgramShots,
            onClick = state::addSalvo) { Text("同轮加一发") }
        Button(enabled = state.editorOpen && program.shots.size > 1, onClick = state::removeSelected) {
            Text(stringResource(R.string.program_remove))
        }
        val time = if (shot.delaySeconds == 0f) shot.seconds.toString()
            else "%.2f".format(java.util.Locale.ROOT, shot.launchTime)
        Text("第 ${index + 1} 发 · $time 秒 · " +
            if (group.size == 1) "单发" else "${group.size} 发 · ${shot.formation.label} · 整组调时")
    }
    if (state.editorOpen && group.size > 1) {
        val canChase = program.withFormation(index, SalvoFormation.Rightward) != null
        Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            for (mode in SalvoFormation.entries) {
                ToggleButton(checked = shot.formation == mode, enabled = !mode.chase || canChase,
                    onCheckedChange = { if (it) state.setFormation(mode) }) { Text(mode.label) }
            }
            Text(if (canChase) "追逐 · 每个位置错开 0.20 秒" else "追逐需预留 4 秒")
        }
    }
    if (state.editorOpen) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Button(enabled = program.canShift(index, -5), onClick = { state.shiftRound(-5) }) { Text("提前 5 秒") }
            Button(enabled = program.canShift(index, -1), onClick = { state.shiftRound(-1) }) {
                Text(stringResource(R.string.program_earlier))
            }
            Button(enabled = program.canShift(index, 1), onClick = { state.shiftRound(1) }) {
                Text(stringResource(R.string.program_later))
            }
            Button(enabled = program.canShift(index, 5), onClick = { state.shiftRound(5) }) { Text("延后 5 秒") }
            Button(enabled = group.size != 2 || shot.formation.chase, onClick = state::cyclePosition) {
                val position = stringResource(shot.position.title)
                Text(if (group.size == 3) "换位 · $position" else stringResource(R.string.program_position, position))
            }
        }
    }
}

private fun FireworkProgramState.togglePalette() {
    edit { shot ->
        val palette = if (shot.palette == ShotPalette.Gold) ShotPalette.Blue else ShotPalette.Gold
        shot.copy(
            palette = palette,
            recipe = shot.recipe?.copy(
                primaryColor = palette.spark,
                secondaryColor = palette.core,
                accentColor = 0xF4F7FF,
            ),
        )
    }
}

@Composable
internal fun ProgramLibraryEditor(state: FireworkProgramState, canOpen: Boolean, onPlay: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val library = state.library
    val active = library.active
    var managing by remember { mutableStateOf(false) }
    var renaming by remember(active.id) { mutableStateOf(false) }
    var name by remember(active.id, active.name) { mutableStateOf(active.name) }
    var deletingId by remember(active.id) { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.program_library, library.programs.size), style = PicoTheme.typography.titleMedium)
            val activeIndex = library.programs.indexOfFirst { it.id == active.id }
            val tabs = rememberLazyListState(initialFirstVisibleItemIndex = activeIndex)
            LaunchedEffect(active.id, active.name, activeIndex) {
                // Wait for insertions and renames to be measured before checking clipping.
                withFrameNanos { }
                val layout = tabs.layoutInfo
                val tab = layout.visibleItemsInfo.firstOrNull { it.key == active.id }
                if (tab == null || tab.offset < layout.viewportStartOffset ||
                    tab.offset + tab.size > layout.viewportEndOffset) {
                    tabs.animateScrollToItem(activeIndex)
                }
            }
            LazyRow(
                state = tabs,
                modifier = Modifier.weight(1f).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(library.programs, key = { it.id }) { entry ->
                    ToggleButton(
                        checked = entry.id == active.id,
                        onCheckedChange = { if (it) state.switchProgram(entry.id) },
                    ) { Text(entry.name) }
                }
            }
            ToggleButton(checked = managing, onCheckedChange = { managing = it; renaming = false; deletingId = null }) { Text("管理") }
            Button(enabled = !state.exporting, onClick = { state.export(context) }) {
                Text(stringResource(R.string.program_export))
            }
            Button(onClick = onPlay, enabled = canOpen) { Text(stringResource(R.string.open_firework_stage)) }
        }
        if (!managing) return@Column
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(onClick = { state.createProgram() }) { Text(stringResource(R.string.program_new)) }
            Button(onClick = { state.createProgram(copyCurrent = true) }) { Text(stringResource(R.string.program_duplicate)) }
            Button(onClick = { renaming = !renaming; deletingId = null }) { Text(stringResource(R.string.program_rename)) }
            Button(enabled = library.programs.size > 1, onClick = { deletingId = active.id; renaming = false }) {
                Text(stringResource(R.string.program_delete))
            }
        }
        if (renaming) {
            val nameLabel = stringResource(R.string.program_name)
            Text(nameLabel)
            TextField(value = name, onValueChange = { name = it.take(40) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = nameLabel })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = name.isNotBlank(), onClick = { state.renameProgram(name); renaming = false }) {
                    Text(stringResource(R.string.program_confirm_rename))
                }
                Button(onClick = { name = active.name; renaming = false }) { Text(stringResource(R.string.program_cancel)) }
            }
        }
        if (deletingId != null) {
            Text(stringResource(R.string.program_delete_question, active.name))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { deletingId?.let(state::deleteProgram); deletingId = null }) {
                    Text(stringResource(R.string.program_confirm_delete))
                }
                Button(onClick = { deletingId = null }) { Text(stringResource(R.string.program_cancel)) }
            }
        }
    }
}

@Composable
internal fun FireworkPreview(shot: Shot?, modifier: Modifier) {
    val night = colorResource(R.color.firework_night)
    val horizon = colorResource(R.color.firework_horizon)
    val ember = colorResource(R.color.firework_ember)
    val rose = colorResource(R.color.firework_rose)
    val ice = colorResource(R.color.firework_ice)
    val sky = remember(night, horizon) { Brush.verticalGradient(listOf(night, horizon)) }
    var elapsed by remember(shot) { mutableFloatStateOf(0f) }
    LaunchedEffect(shot) {
        if (shot == null) return@LaunchedEffect
        val start = withFrameNanos { it }
        while (elapsed < FlightSeconds + .78f) {
            withFrameNanos { elapsed = (it - start) / 1_000_000_000f }
        }
    }
    val centerX = .5f
    Canvas(modifier.clip(RoundedCornerShape(24.dp))) {
        drawRect(sky)
        val glowCenter = Offset(size.width * centerX, size.height * .49f)
        val aura = Brush.radialGradient(
            listOf((shot?.color ?: ice).copy(alpha = .13f), Color.Transparent),
            center = glowCenter, radius = size.height * .64f,
        )
        drawCircle(aura, size.height * .64f, glowCenter)
        for (i in 0 until 48) {
            val x = ((i * 79 + 13) % 503) / 503f * size.width
            val y = ((i * 37 + 19) % 317) / 317f * size.height * 0.85f
            val bright = i % 7 == 0
            drawCircle(ember.copy(alpha = if (bright) 0.52f else 0.2f),
                if (bright) 1.3.dp.toPx() else 0.65.dp.toPx(), Offset(x, y))
        }
        if (shot != null) {
            val displayElapsed = elapsed.coerceAtMost(FlightSeconds + 0.78f)
            drawShot(shot, displayElapsed, ember, rose, ice, centerX)
        }
    }
}

private fun DrawScope.drawShot(shot: Shot, elapsed: Float, ember: Color, rose: Color, ice: Color, centerX: Float) {
    val scale = size.minDimension
    val origin = Offset(size.width * centerX, size.height * 0.44f)
    if (elapsed < FlightSeconds) {
        val remaining = 1f - elapsed / FlightSeconds
        val position = origin + Offset(0f, size.height * 0.54f * remaining * remaining)
        drawLine(shot.color.copy(alpha = 0.58f), position + Offset(0f, scale * 0.08f),
            position, 1.4.dp.toPx())
        drawCircle(ember, 2.5.dp.toPx(), position)
        return
    }

    val age = elapsed - FlightSeconds
    if (age < 0.32f) {
        val strength = 1f - age / 0.32f
        val radius = scale * (0.06f + age * 0.42f)
        val glow = Brush.radialGradient(
            listOf(ember.copy(alpha = 0.65f * strength), shot.color.copy(alpha = 0f)),
            center = origin,
            radius = radius,
        )
        drawCircle(glow, radius, origin)
    }
    val travel = 1f - exp(-age * 2.9f)
    val tailAge = (age - 0.14f).coerceAtLeast(0f)
    val tailTravel = 1f - exp(-tailAge * 2.9f)
    val drop = Offset(0f, scale * 0.080f * age * age)
    val tailDrop = Offset(0f, scale * 0.080f * tailAge * tailAge)
    for ((index, spark) in shot.sparks.withIndex()) {
        if (age >= spark.lifetime) continue
        val fade = (1f - age / spark.lifetime).pow(0.9f)
        val position = origin + spark.displacement * (scale * 1.2f * travel) + drop
        val tail = origin + spark.displacement * (scale * 1.2f * tailTravel) + tailDrop
        val width = spark.thickness.dp.toPx() * 1.3f
        val color = when (index % 7) {
            0 -> rose
            1 -> ice
            else -> shot.color
        }
        val glowRadius = width * 5.5f
        val glow = Brush.radialGradient(
            listOf(color.copy(alpha = fade * 0.48f), color.copy(alpha = 0f)),
            center = position,
            radius = glowRadius,
        )
        drawLine(color.copy(alpha = fade * 0.22f), tail, position, width * 3f)
        drawLine(color.copy(alpha = fade * 0.85f), tail, position, width)
        drawCircle(glow, glowRadius, position)
        if (index % 9 == 0) {
            val glint = ember.copy(alpha = fade * .80f)
            val horizontal = Offset(width * 2.2f, 0f)
            val vertical = Offset(0f, width * 3f)
            drawLine(glint, position - horizontal, position + horizontal, width * .36f)
            drawLine(glint, position - vertical, position + vertical, width * .36f)
        }
        drawCircle(ember.copy(alpha = fade), width * 0.65f, position)
    }
}

@Composable
internal fun StorageNotice(state: FireworkProgramState) {
    if (state.storageStatus != ProgramStorageStatus.Saved && state.storageStatus != ProgramStorageStatus.Saving) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(state.storageStatus.title))
        when (state.storageStatus) {
            ProgramStorageStatus.SaveFailed -> Button(onClick = state::save) {
                Text(stringResource(R.string.program_retry_save))
            }
            ProgramStorageStatus.ReadFailed -> {
                Button(onClick = state::retryRead) { Text(stringResource(R.string.program_retry_read)) }
                Button(onClick = state::save) { Text(stringResource(R.string.program_save_current)) }
            }
            else -> Unit
        }
    }
}
