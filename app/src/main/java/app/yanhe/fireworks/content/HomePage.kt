package app.yanhe.fireworks.content

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.PasswordVisualTransformation
import app.yanhe.fireworks.R
import app.yanhe.fireworks.data.AiFireworkStudio
import app.yanhe.fireworks.data.GeneratedFireworkPlan
import app.yanhe.fireworks.data.OfflineAiFireworkPresets
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.design.ToggleButton
import kotlinx.coroutines.launch
import kotlin.math.exp
import kotlin.math.pow
import kotlin.random.Random

private const val FlightSeconds = 0.58f
private const val ShowSeconds = FlightSeconds + 2f

private data class Shot(val color: Color, val sparks: List<Spark>)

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
    onLaunch3d: () -> Unit,
    onOpenStage: (showcase: Boolean) -> Unit,
    openingStage: Boolean,
    stageOpenFailed: Boolean,
    volumeOpenFailed: Boolean,
) {
    val shape = preview.shape
    val warm = preview.warm
    var shot by remember { mutableStateOf<Shot?>(null) }
    var aiEditorVisible by remember { mutableStateOf(false) }
    val context = LocalContext.current.applicationContext
    val aiStudio = remember(context) { AiFireworkStudio(context) }
    val coroutineScope = rememberCoroutineScope()
    val launchColor = colorResource(if (warm) R.color.firework_gold else R.color.firework_blue)
    LaunchedEffect(aiStudio) { aiStudio.load() }
    LaunchedEffect(shape, warm) {
        shot = Shot(launchColor, shape.sparks(Random.nextInt()))
    }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.app_name),
                style = PicoTheme.typography.titleMedium,
                color = PicoTheme.colorScheme.labelPrimary,
            )
            Spacer(Modifier.weight(1f))
            Button(onClick = { aiEditorVisible = !aiEditorVisible }) {
                Text(stringResource(R.string.ai_firework))
            }
            Button(onClick = { onOpenStage(true) }, enabled = program.ready && !openingStage) {
                Text(stringResource(R.string.showcase_open))
            }
        }
        FireworkPreview(shot, Modifier.fillMaxWidth().height(if (aiEditorVisible) 150.dp else 220.dp))
        ProgramEditor(program)
        if (aiEditorVisible) {
            AiFireworkPanel(
                studio = aiStudio,
                onSave = { coroutineScope.launch { aiStudio.saveSettings() } },
                onClearKey = { coroutineScope.launch { aiStudio.clearSavedKey() } },
                onApplyPreset = { preset ->
                    val applied = aiStudio.applyPreset(preset)
                    program.replaceWithGenerated(applied.program)
                },
                onGenerate = {
                    coroutineScope.launch {
                        aiStudio.generate()?.let { generated ->
                            program.replaceWithGenerated(generated.program)
                        }
                    }
                },
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (option in BurstShape.entries) {
                    ToggleButton(
                        checked = shape == option,
                        onCheckedChange = { if (it) preview.shape = option },
                    ) {
                        Text(stringResource(option.title))
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Button(onClick = { preview.warm = !warm }) {
                Text(stringResource(if (warm) R.string.color_gold else R.string.color_blue))
            }
            Button(onClick = {
                shot = Shot(launchColor, shape.sparks(Random.nextInt()))
            }) {
                Text(stringResource(R.string.launch_firework))
            }
            Button(onClick = onLaunch3d, enabled = program.ready && !openingStage) {
                Text(stringResource(R.string.launch_3d_firework))
            }
            Button(onClick = { onOpenStage(false) }, enabled = program.ready && !openingStage) {
                Text(stringResource(R.string.open_firework_stage))
            }
        }
        if (stageOpenFailed) Text(stringResource(R.string.stage_open_failed))
        if (volumeOpenFailed) Text(stringResource(R.string.volume_open_failed))
    }
}

@Composable
private fun AiFireworkPanel(
    studio: AiFireworkStudio,
    onSave: () -> Unit,
    onClearKey: () -> Unit,
    onApplyPreset: (GeneratedFireworkPlan) -> Unit,
    onGenerate: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.ai_firework_settings_title), style = PicoTheme.typography.titleMedium)
        Text(stringResource(R.string.ai_offline_presets_label))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (preset in OfflineAiFireworkPresets.all) {
                Button(enabled = !studio.generating, onClick = { onApplyPreset(preset) }) {
                    Text(preset.title)
                }
            }
        }
        Text(stringResource(R.string.ai_endpoint_label))
        TextField(
            value = studio.endpoint,
            onValueChange = { studio.endpoint = it.take(512) },
            placeholder = { Text(stringResource(R.string.ai_endpoint_placeholder)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.ai_model_label))
        TextField(
            value = studio.model,
            onValueChange = { studio.model = it.take(128) },
            placeholder = { Text(stringResource(R.string.ai_model_placeholder)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.ai_key_label))
        TextField(
            value = studio.apiKeyInput,
            onValueChange = { studio.apiKeyInput = it.take(512) },
            placeholder = { Text(stringResource(R.string.ai_key_placeholder)) },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (studio.hasSavedKey) Text(stringResource(R.string.ai_key_saved))
        Text(stringResource(R.string.ai_prompt_label))
        TextField(
            value = studio.prompt,
            onValueChange = { studio.prompt = it.take(2000) },
            singleLine = false,
            minLines = 3,
            maxLines = 5,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = studio.loaded && !studio.generating, onClick = onSave) {
                Text(stringResource(R.string.ai_save_settings))
            }
            if (studio.hasSavedKey) {
                Button(enabled = !studio.generating, onClick = onClearKey) {
                    Text(stringResource(R.string.ai_clear_key))
                }
            }
            Button(enabled = studio.loaded && !studio.generating, onClick = onGenerate) {
                Text(stringResource(R.string.ai_generate))
            }
        }
        studio.status?.let { Text(it) }
        studio.generatedTitle?.let { title ->
            Text(stringResource(R.string.ai_generated_title, title))
            studio.generatedDescription?.let { Text(it) }
        }
    }
}

@Composable
private fun ProgramEditor(state: FireworkProgramState) {
    val context = LocalContext.current.applicationContext
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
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
    if (!state.ready) return
    val program = state.program
    val index = state.selected
    val shot = program.shots[index]
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.program_duration, program.durationSeconds))
        Button(enabled = !state.exporting, onClick = { state.export(context) }) {
            Text(stringResource(R.string.program_export))
        }
        state.exportResult?.let { Text(it) }
    }
    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        ToggleButton(checked = state.editorOpen, onCheckedChange = { state.editorOpen = it }) {
            Text(stringResource(R.string.program_edit))
        }
        for ((entryIndex, entry) in program.shots.withIndex()) {
            ToggleButton(
                checked = state.editorOpen && state.selected == entryIndex,
                onCheckedChange = {
                    if (it) {
                        state.selected = entryIndex
                        state.editorOpen = true
                    }
                },
            ) {
                Text(stringResource(R.string.program_shot_time, entryIndex + 1, entry.seconds))
            }
        }
        Button(
            enabled = program.shots.size < MaxProgramShots &&
                program.shots.last().seconds <= MaxProgramDurationSeconds - 6,
            onClick = state::addShot,
        ) { Text(stringResource(R.string.program_add)) }
        Button(enabled = program.shots.size > 1, onClick = state::removeSelected) {
            Text(stringResource(R.string.program_remove))
        }
    }
    if (state.editorOpen) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                enabled = program.canSchedule(index, shot.seconds - 1),
                onClick = { state.edit { it.copy(seconds = it.seconds - 1) } },
            ) { Text(stringResource(R.string.program_earlier)) }
            Button(
                enabled = program.canSchedule(index, shot.seconds + 1),
                onClick = { state.edit { it.copy(seconds = it.seconds + 1) } },
            ) { Text(stringResource(R.string.program_later)) }
            Button(onClick = {
                val shapes = BurstShape.entries
                state.edit { it.copy(shape = shapes[(it.shape.ordinal + 1) % shapes.size], recipe = null) }
            }) {
                val shapeTitle = shot.recipe?.pattern?.title ?: shot.shape.title
                Text(stringResource(R.string.program_shape, stringResource(shapeTitle)))
            }
            Button(onClick = {
                state.edit { shot ->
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
            }) { Text(stringResource(R.string.program_color, stringResource(shot.palette.title))) }
            Button(onClick = {
                val positions = LaunchPosition.entries
                state.edit { it.copy(position = positions[(it.position.ordinal + 1) % positions.size]) }
            }) { Text(stringResource(R.string.program_position, stringResource(shot.position.title))) }
        }
    }
}

@Composable
private fun FireworkPreview(shot: Shot?, modifier: Modifier) {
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
        while (elapsed < ShowSeconds) {
            withFrameNanos { elapsed = (it - start) / 1_000_000_000f }
        }
    }
    Canvas(modifier.clip(RoundedCornerShape(14.dp))) {
        drawRect(sky)
        for (i in 0 until 48) {
            val x = ((i * 79 + 13) % 503) / 503f * size.width
            val y = ((i * 37 + 19) % 317) / 317f * size.height * 0.85f
            val bright = i % 7 == 0
            drawCircle(ember.copy(alpha = if (bright) 0.52f else 0.2f),
                if (bright) 1.3.dp.toPx() else 0.65.dp.toPx(), Offset(x, y))
        }
        if (shot != null) {
            val displayElapsed = elapsed.coerceAtMost(FlightSeconds + 0.78f)
            drawShot(shot, displayElapsed, ember, rose, ice)
        }
    }
}

private fun DrawScope.drawShot(shot: Shot, elapsed: Float, ember: Color, rose: Color, ice: Color) {
    val scale = size.minDimension
    val origin = Offset(size.width * 0.5f, size.height * 0.44f)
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
        drawCircle(ember.copy(alpha = fade), width * 0.65f, position)
    }
}
