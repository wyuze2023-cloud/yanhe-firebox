package app.yanhe.fireworks.content

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import kotlin.math.*
import kotlin.random.Random

private val Night = Color(0xFF090F22)
private val Horizon = Color(0xFF202B48)
private val Gold = Color(0xFFFFBA67)
private val Blue = Color(0xFF80C5FF)
private val Ember = Color(0xFFFFEDD0)

private data class Spark(val velocity: Offset, val lifetime: Float, val radius: Float)

@Composable
fun HomePage() {
    var selected by remember { mutableStateOf(Gold) }
    var firedColor by remember { mutableStateOf(Gold) }
    var launch by remember { mutableIntStateOf(0) }
    var elapsed by remember { mutableFloatStateOf(3f) }
    val sparks = remember(launch) {
        val random = Random(launch)
        List(144) {
            val angle = random.nextFloat() * (2 * PI).toFloat()
            val speed = 0.08f + sqrt(random.nextFloat()) * 0.31f
            Spark(Offset(cos(angle) * speed, sin(angle) * speed),
                0.8f + random.nextFloat() * 1.05f, 1f + random.nextFloat() * 2f)
        }
    }
    LaunchedEffect(launch) {
        if (launch > 0) {
            val start = withFrameNanos { it }
            while (elapsed < 2.6f) {
                elapsed = withFrameNanos { (it - start) / 1_000_000_000f }
            }
        }
    }
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("焰盒", style = PicoTheme.typography.titleMedium,
            color = PicoTheme.colorScheme.labelPrimary)
        Canvas(Modifier.fillMaxWidth().weight(1f)) {
            drawRect(Brush.verticalGradient(listOf(Night, Horizon)))
            val scale = size.minDimension
            val origin = Offset(size.width * 0.5f, size.height * 0.43f)
            for (i in 0 until 48) {
                val x = ((i * 79 + 13) % 503) / 503f * size.width
                val y = ((i * 37 + 19) % 317) / 317f * size.height * 0.82f
                drawCircle(Ember.copy(alpha = if (i % 7 == 0) 0.52f else 0.2f),
                    if (i % 7 == 0) 1.6f else 0.8f, Offset(x, y))
            }
            val flight = 0.65f
            if (elapsed < flight) {
                val fraction = elapsed / flight
                val position = Offset(origin.x, size.height * (0.97f - 0.54f * fraction))
                drawLine(firedColor.copy(alpha = 0.5f), position + Offset(0f, scale * 0.08f), position, 2f)
                drawCircle(Ember, 3.4f, position)
            } else {
                val age = elapsed - flight
                if (age < 0.18f) {
                    drawCircle(Ember.copy(alpha = 0.28f * (1f - age / 0.18f)), scale * (0.02f + age * 0.24f), origin)
                }
                for (spark in sparks) {
                    if (age >= spark.lifetime) continue
                    val fade = (1f - age / spark.lifetime).pow(1.5f)
                    val travel = 1f - exp(-age * 2.1f)
                    val position = origin + spark.velocity * (scale * travel) + Offset(0f, scale * 0.08f * age * age)
                    val tail = position - spark.velocity * (scale * 0.065f * (1f - travel))
                    drawLine(firedColor.copy(alpha = fade * 0.64f), tail, position, spark.radius)
                    drawCircle(firedColor.copy(alpha = fade * 0.21f), spark.radius * 2.7f, position)
                    drawCircle(Ember.copy(alpha = fade), spark.radius * 0.52f, position)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { selected = if (selected == Gold) Blue else Gold }) {
                Text(if (selected == Gold) "配色 · 暖金" else "配色 · 冰蓝")
            }
            Button(onClick = {
                firedColor = selected
                elapsed = 0f
                launch++
            }) { Text("发射") }
        }
    }
}
