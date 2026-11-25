package app.yanhe.fireworks.content

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.unit.dp
import app.yanhe.fireworks.R
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.ToggleButton
import kotlin.math.exp
import kotlin.math.pow
import kotlin.random.Random

private const val FlightSeconds = 0.58f
private const val ShowSeconds = FlightSeconds + 2f

private data class Shot(val color: Color, val sparks: List<Spark>)

@Composable
fun HomePage() {
    var shape by rememberSaveable { mutableStateOf(BurstShape.Sphere) }
    var warm by rememberSaveable { mutableStateOf(true) }
    var shot by remember { mutableStateOf<Shot?>(null) }
    val launchColor = colorResource(if (warm) R.color.firework_gold else R.color.firework_blue)
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = PicoTheme.typography.titleMedium,
            color = PicoTheme.colorScheme.labelPrimary,
        )
        FireworkPreview(shot, Modifier.fillMaxWidth().weight(1f))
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
                        onCheckedChange = { if (it) shape = option },
                    ) {
                        Text(stringResource(option.title))
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Button(onClick = { warm = !warm }) {
                Text(stringResource(if (warm) R.string.color_gold else R.string.color_blue))
            }
            Button(onClick = {
                shot = Shot(launchColor, shape.sparks(Random.nextInt()))
            }) {
                Text(stringResource(R.string.launch_firework))
            }
        }
    }
}

@Composable
private fun FireworkPreview(shot: Shot?, modifier: Modifier) {
    val night = colorResource(R.color.firework_night)
    val horizon = colorResource(R.color.firework_horizon)
    val ember = colorResource(R.color.firework_ember)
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
        if (shot != null && elapsed < ShowSeconds) drawShot(shot, elapsed, ember)
    }
}

private fun DrawScope.drawShot(shot: Shot, elapsed: Float, ember: Color) {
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
    if (age < 0.18f) {
        val strength = 1f - age / 0.18f
        val radius = scale * (0.025f + age * 0.35f)
        val glow = Brush.radialGradient(
            listOf(ember.copy(alpha = 0.65f * strength), shot.color.copy(alpha = 0f)),
            center = origin,
            radius = radius,
        )
        drawCircle(glow, radius, origin)
    }
    val travel = 1f - exp(-age * 2.9f)
    val tailAge = (age - 0.07f).coerceAtLeast(0f)
    val tailTravel = 1f - exp(-tailAge * 2.9f)
    val drop = Offset(0f, scale * 0.080f * age * age)
    val tailDrop = Offset(0f, scale * 0.080f * tailAge * tailAge)
    for (spark in shot.sparks) {
        if (age >= spark.lifetime) continue
        val fade = (1f - age / spark.lifetime).pow(1.35f)
        val position = origin + spark.displacement * (scale * travel) + drop
        val tail = origin + spark.displacement * (scale * tailTravel) + tailDrop
        val width = spark.thickness.dp.toPx()
        drawLine(shot.color.copy(alpha = fade * 0.7f), tail, position, width)
        drawCircle(shot.color.copy(alpha = fade * 0.17f), width * 2.9f, position)
        drawCircle(ember.copy(alpha = fade), width * 0.55f, position)
    }
}
