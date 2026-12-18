package app.yanhe.fireworks.content

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sqrt

internal data class CoverBloom(val shot: ProgramShot, val x: Float, val y: Float, val scale: Float, val start: Float)

// Keep a finale together. For solo endings sample the beginning, middle and end.
internal fun coverBlooms(program: FireworkProgram): List<CoverBloom> {
    val shots = program.shots
    val finale = shots.takeLastWhile { it.seconds == shots.last().seconds }
    val picked = when {
        finale.size >= 2 -> finale
        else -> listOf(0, (shots.size - 1) / 2, shots.lastIndex).distinct().map(shots::get)
    }
    val lanes = picked.sortedBy { it.position.x }
    return picked.mapIndexed { index, shot ->
        if (finale.size >= 2) {
            val center = shot.position == LaunchPosition.Center
            val lift = shot.burstY - SalvoFormation.Flat.y(shot.position, 1f)
            return@mapIndexed CoverBloom(shot, .741f + shot.burstX / MainLaneSpacing * .118f,
                (if (finale.size == 2) .44f else .46f) - lift * .65f,
                if (center) .87f else if (finale.size == 2) .76f else .55f, .19f + shot.delaySeconds)
        }
        val main = shot == picked.last()
        val lane = lanes.indexOf(shot)
        val side = when (lanes.size) {
            1 -> shot.position.ordinal - 1
            2 -> lane * 2 - 1
            else -> lane - 1
        }
        val delay = index * .20f
        val lift = shot.burstY - SalvoFormation.Flat.y(shot.position, 1f)
        CoverBloom(shot, .741f + side * (if (main) .106f else .145f),
            (if (main) .39f else if (index == 0) .57f else .49f) - lift * .54f,
            if (main) .91f else if (index == 0) .49f else .61f, delay)
    }.sortedBy { it.scale }
}

internal fun ProgramShot.coverSparks(): List<Spark> {
    val pattern = recipe ?: return shape.sparks(seed)
    val phase = ((seed % 1024) / 1024.0 * 2.0 * PI).toFloat()
    val golden = (PI * (3.0 - sqrt(5.0))).toFloat()
    return List(216) { index ->
        val ray = recipeDirection(pattern, index, 216, golden, phase)
        val z = ray.z * pattern.depth
        val scale = .32f * sqrt(pattern.spread) * (1f + .13f * z)
        val tilt = if (pattern.pattern == FireworkPattern.SpiralGalaxy) .95f else .36f
        Spark(Offset(ray.x, -ray.y + tilt * z) * scale, 1.7f, 1.05f + .43f * z)
    }
}

private fun rgb(value: Int) = Color(0xff000000.toInt() or value)

@Composable
internal fun ShowCover(program: FireworkProgram) {
    val blooms = remember(program) {
        val reflected = ProgramClock(program).reflectedIds
        coverBlooms(program).map { bloom ->
            val sparks = bloom.shot.coverSparks()
            bloom to if (bloom.shot.id !in reflected) sparks else sparks.map { spark ->
                spark.copy(displacement = Offset(-spark.displacement.x, spark.displacement.y))
            }
        }
    }
    val sky = remember {
        Brush.verticalGradient(0f to Color(0xFF080F24), .62f to Color(0xFF152445),
            .82f to Color(0xFF384464), .83f to Color(0xFF182846), 1f to Color(0xFF0D172E))
    }
    val shade = remember {
        Brush.horizontalGradient(0f to Color(0xFF10182C), .32f to Color(0xF0121C32), .62f to Color.Transparent)
    }
    var time by remember(program) { mutableFloatStateOf(0f) }
    LaunchedEffect(program) {
        val start = withFrameNanos { it }
        // Settle into a still poster. Don't leave a loop running behind the volume.
        while (time < 1.80f) withFrameNanos { time = (it - start) * 1e-9f * StageEntrance.PreviewRate }
    }
    Canvas(Modifier.fillMaxSize().clip(RoundedCornerShape(24.dp))) {
        drawRect(sky)
        for (i in 0 until 100) {
            val x = .36f + ((i * 79 + 13) % 503) / 503f * .64f
            val y = ((i * 37 + 19) % 317) / 317f * .80f
            drawCircle(Color.White.copy(alpha = if (i % 9 == 0) .55f else .23f),
                if (i % 9 == 0) 1.dp.toPx() else .65.dp.toPx(), Offset(x * size.width, y * size.height))
        }
        for ((bloom, sparks) in blooms) drawBloom(bloom, sparks, time)
        drawRect(shade)
    }
}

private fun DrawScope.drawBloom(b: CoverBloom, sparks: List<Spark>, time: Float) {
    val t = ((time - b.start) * FireworkTiming.MotionRate).coerceIn(0f, .94f)
    val center = Offset(size.width * b.x, size.height * b.y)
    val scale = minOf(size.height, size.width * .35f) * b.scale
    val recipe = b.shot.recipe
    val tint = rgb(recipe?.primaryColor ?: b.shot.palette.spark)
    val light = rgb(recipe?.secondaryColor ?: b.shot.palette.core)
    val rise = (t / .27f).coerceIn(0f, 1f)
    val age = ((t - .27f) / .67f).coerceIn(0f, 1f)
    val reach = 1f - (1f - age) * (1f - age) * (1f - age)
    val source = Offset(center.x, size.height * .82f)
    val tip = center + (source - center) * ((1f - rise) * (1f - rise))
    val radius = scale * .57f
    drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = .23f), tint.copy(alpha = 0f)), center, radius),
        radius, center)
    if (t <= 0f) return
    drawLine(light.copy(alpha = .31f - age * .24f), source, tip, 1.dp.toPx())
    if (age == 0f) {
        drawCircle(Color.White, 1.8.dp.toPx(), tip)
        return
    }
    for ((i, spark) in sparks.withIndex()) {
        val delta = spark.displacement * scale
        val p = center + delta * reach
        val tail = p - delta * ((.06f + .18f * (1f - age)) * reach) + Offset(0f, -age * scale * .013f)
        val w = spark.thickness * (b.scale + .34f).dp.toPx()
        val color = if (recipe != null) rgb(recipe.colorAt(i.toFloat() / sparks.size, i % 9 == 0))
            else if (i % 4 == 0) light else tint
        drawLine(color.copy(alpha = .12f), tail, p, w * 3.1f)
        drawLine(color.copy(alpha = .68f), tail, p, w)
        drawCircle(color.copy(alpha = .11f), w * 3.6f, p)
        drawCircle(color.copy(alpha = .44f), w * 1.6f, p)
        drawCircle(Color.White.copy(alpha = .91f), w * .72f, p)
        if (i % 19 == 0) {
            val glint = Offset(0f, w * 3.4f)
            drawLine(light.copy(alpha = .73f), p - glint, p + glint, w * .55f)
        }
    }
    for (i in 0 until 54) {
        val depth = ((i * 31) % 59) / 59f
        val x = center.x + (((i * 73) % 97) / 97f - .5f) * scale * (.18f + .48f * depth)
        val y = size.height * (.832f + .168f * depth)
        val half = scale * (.006f + .053f * ((i * 17) % 43) / 43f)
        drawLine(light.copy(alpha = (.41f - .32f * depth) * reach),
            Offset(x - half, y), Offset(x + half, y), 1.dp.toPx())
    }
}
